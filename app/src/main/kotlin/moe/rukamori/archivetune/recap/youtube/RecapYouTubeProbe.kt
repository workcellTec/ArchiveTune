/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.youtube

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.innertube.YouTube
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Exploratory tool: fetches the YouTube Music home with the logged-in account, finds every page linked next to the
 * word "recap", fetches those too and writes the raw responses to one JSON file, so the real structure of the
 * YouTube Music Recap can be inspected before building the native import.
 */
@Singleton
class RecapYouTubeProbe @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    suspend fun run(): Uri = withContext(Dispatchers.IO) {
        val cookie = checkNotNull(YouTube.cookie?.takeIf { it.isNotBlank() }) { "No YouTube login" }
        val home = browse(cookie, "FEmusic_home", null)
        val candidates = findRecapEndpoints(home).filter { it.first != "FEmusic_home" }.take(MaxPages)
        val pages = JSONArray()
        candidates.forEach { (id, params) ->
            val entry = JSONObject().put("browseId", id).put("params", params ?: JSONObject.NULL)
            try {
                entry.put("response", JSONObject(browse(cookie, id, params)))
            } catch (failure: Exception) {
                entry.put("error", failure.toString())
            }
            pages.put(entry)
        }
        val result = JSONObject()
            .put("generatedAt", System.currentTimeMillis())
            .put("locale", Locale.getDefault().toLanguageTag())
            .put("recapPages", pages)
            .put("home", JSONObject(home))
        val directory = File(context.cacheDir, "recap")
        check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, "ytm-recap-probe.json")
        file.writeText(result.toString())
        FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
    }

    private fun findRecapEndpoints(raw: String): List<Pair<String, String?>> {
        val found = linkedSetOf<Pair<String, String?>>()
        val endpoint = Regex("\"browseEndpoint\":\\{[^{}]*\\}")
        val id = Regex("\"browseId\":\"([^\"]+)\"")
        val params = Regex("\"params\":\"([^\"]+)\"")
        Regex("recap", RegexOption.IGNORE_CASE).findAll(raw).forEach { hit ->
            val window = raw.substring((hit.range.first - WindowSize).coerceAtLeast(0), (hit.range.last + WindowSize).coerceAtMost(raw.length))
            endpoint.findAll(window).forEach { block ->
                val browseId = id.find(block.value)?.groupValues?.get(1) ?: return@forEach
                found += browseId to params.find(block.value)?.groupValues?.get(1)
            }
        }
        return found.toList()
    }

    private fun browse(cookie: String, browseId: String, params: String?): String {
        val locale = Locale.getDefault()
        val body = JSONObject()
            .put("context", JSONObject().put("client", JSONObject()
                .put("clientName", "WEB_REMIX").put("clientVersion", ClientVersion)
                .put("hl", locale.toLanguageTag()).put("gl", locale.country.ifBlank { "US" })))
            .put("browseId", browseId)
        if (params != null) body.put("params", params)
        val request = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/browse?key=$ApiKey&prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("Cookie", cookie)
            .header("Origin", Origin)
            .header("X-Origin", Origin)
            .header("Referer", "$Origin/")
            .header("X-Goog-AuthUser", "0")
            .header("X-Youtube-Client-Name", "67")
            .header("X-Youtube-Client-Version", ClientVersion)
            .header("User-Agent", UserAgent)
            .apply { authorization(cookie)?.let { header("Authorization", it) } }
            .build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            return checkNotNull(response.body).string()
        }
    }

    private fun authorization(cookie: String): String? {
        val sapisid = Regex("(?:^|;\\s*)(?:SAPISID|__Secure-3PAPISID)=([^;]+)").find(cookie)?.groupValues?.get(1) ?: return null
        val timestamp = System.currentTimeMillis() / 1000
        val hash = MessageDigest.getInstance("SHA-1").digest("$timestamp $sapisid $Origin".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${timestamp}_$hash"
    }

    private companion object {
        const val Origin = "https://music.youtube.com"
        const val ApiKey = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
        const val ClientVersion = "1.20251201.01.00"
        const val UserAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val MaxPages = 8
        const val WindowSize = 1500
    }
}
