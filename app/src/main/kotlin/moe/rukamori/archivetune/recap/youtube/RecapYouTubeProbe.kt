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

    private class Variant(
        val name: String,
        val version: String,
        val userAgent: String,
        val number: String,
        val web: Boolean,
    )

    suspend fun run(): Uri = withContext(Dispatchers.IO) {
        val cookie = checkNotNull(YouTube.cookie?.takeIf { it.isNotBlank() }) { "No YouTube login" }
        val clients = JSONArray()
        Variants.forEach { clients.put(probe(cookie, it)) }
        val result = JSONObject()
            .put("generatedAt", System.currentTimeMillis())
            .put("locale", Locale.getDefault().toLanguageTag())
            .put("clients", clients)
        val directory = File(context.cacheDir, "recap")
        check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, "ytm-recap-probe.json")
        file.writeText(result.toString())
        FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
    }

    private fun probe(cookie: String, variant: Variant): JSONObject {
        val report = JSONObject().put("client", variant.name)
        val (homeStatus, home) = post(cookie, variant, "browse", JSONObject().put("browseId", "FEmusic_home"))
        report.put("homeStatus", homeStatus).put("homeBytes", home.length)

        // The Recap lives behind the "Sua Recap" button (FEmusic_listening_review). Start from every review-like
        // endpoint on the home plus the known page, then follow review-like links found inside the pages (2 levels).
        val queue = ArrayDeque<Pair<String, String?>>()
        val seen = linkedSetOf<Pair<String, String?>>()
        fun enqueue(endpoint: Pair<String, String?>) {
            if (seen.add(endpoint)) queue.addLast(endpoint)
        }
        runCatching { collectReviewEndpoints(JSONObject(home)).forEach(::enqueue) }
        KnownReviewParams.forEach { enqueue(ReviewId to it) }

        val pages = JSONArray()
        var depth = 0
        var level = queue.size
        while (queue.isNotEmpty() && pages.length() < MaxPages) {
            if (level == 0) { depth++; level = queue.size; if (depth > 2) break }
            val (id, params) = queue.removeFirst()
            level--
            val body = JSONObject().put("browseId", id)
            if (params != null) body.put("params", params)
            val (status, text) = post(cookie, variant, "browse", body)
            val response = parse(text)
            pages.put(JSONObject().put("browseId", id).put("params", params ?: JSONObject.NULL).put("depth", depth)
                .put("status", status).put("bytes", text.length).put("response", response))
            if (response is JSONObject) collectReviewEndpoints(response).forEach(::enqueue)
        }
        report.put("reviewPages", pages)

        val (status, text) = post(cookie, variant, "navigation/resolve_url", JSONObject().put("url", "https://music.youtube.com/recap"))
        report.put("resolveUrl", JSONObject().put("status", status).put("response", parse(text)))
        return report
    }

    private fun collectReviewEndpoints(root: Any): List<Pair<String, String?>> {
        val found = mutableListOf<Pair<String, String?>>()
        fun walk(node: Any?) {
            when (node) {
                is JSONObject -> {
                    node.optJSONObject("browseEndpoint")?.let { endpoint ->
                        val id = endpoint.optString("browseId")
                        if (id.isNotEmpty() && id != "FEmusic_home" && (id.contains("review", true) || id.contains("recap", true) ||
                                endpoint.toString().contains("LISTENING_REVIEW"))) {
                            found += id to endpoint.optString("params").ifEmpty { null }
                        }
                    }
                    node.keys().forEach { walk(node.opt(it)) }
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
            }
        }
        walk(root)
        return found
    }

    private fun parse(text: String): Any = try { JSONObject(text) } catch (_: Exception) { text.take(600) }

    /** Never throws: network or HTTP failures are part of what the report must show. */
    private fun post(cookie: String, variant: Variant, endpoint: String, payload: JSONObject): Pair<Int, String> {
        return try {
            val locale = Locale.getDefault()
            val client = JSONObject().put("clientName", variant.name).put("clientVersion", variant.version)
                .put("hl", locale.toLanguageTag()).put("gl", locale.country.ifBlank { "US" })
            when (variant.name) {
                "ANDROID_MUSIC" -> client.put("androidSdkVersion", 34).put("osName", "Android").put("osVersion", "14").put("platform", "MOBILE")
                "IOS_MUSIC" -> client.put("deviceMake", "Apple").put("deviceModel", "iPhone16,2").put("osName", "iOS")
                    .put("osVersion", "18.1.0.22B83").put("platform", "MOBILE")
            }
            payload.put("context", JSONObject().put("client", client))
            val request = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/$endpoint?key=$ApiKey&prettyPrint=false")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .header("Cookie", cookie)
                .header("X-Goog-AuthUser", "0")
                .header("X-Youtube-Client-Name", variant.number)
                .header("X-Youtube-Client-Version", variant.version)
                .header("User-Agent", variant.userAgent)
                .apply {
                    if (variant.web) header("Origin", Origin).header("X-Origin", Origin).header("Referer", "$Origin/")
                    authorization(cookie)?.let { header("Authorization", it) }
                }
                .build()
            this.client.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (failure: Exception) {
            -1 to failure.toString()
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
        val Variants = listOf(
            Variant("WEB_REMIX", "1.20251201.01.00",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36", "67", true),
            Variant("ANDROID_MUSIC", "7.27.52",
                "com.google.android.apps.youtube.music/7.27.52 (Linux; U; Android 14; pt_BR) gzip", "21", false),
            Variant("IOS_MUSIC", "7.27.0",
                "com.google.ios.youtubemusic/7.27.0 (iPhone16,2; U; CPU iOS 18_1 like Mac OS X; pt_BR)", "26", false),
        )
        const val ReviewId = "FEmusic_listening_review"
        val KnownReviewParams = listOf<String?>("ggMFkgECCAM%3D", "ggMFkgECCAM=", null)
        const val MaxPages = 14
    }
}
