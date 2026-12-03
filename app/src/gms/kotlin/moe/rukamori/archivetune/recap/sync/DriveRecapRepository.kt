/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.backup.drive.DriveBackupException
import moe.rukamori.archivetune.backup.drive.DriveBackupFailure
import moe.rukamori.archivetune.recap.SyncedPlay
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal data class RemotePlays(val fileId: String?, val checksum: String?, val plays: List<SyncedPlay>)

/** Reads and writes the account's play history as one small gzip file in the private Drive app-data folder. */
@Singleton
class DriveRecapRepository @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    internal suspend fun read(token: String): RemotePlays = withContext(Dispatchers.IO) {
        val listing = FILES_URL.toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("q", "name = '$FILE_NAME' and trashed = false")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", "1")
            .addQueryParameter("fields", "files(id,size,md5Checksum)")
            .build()
        val files = JSONObject(execute(Request.Builder().url(listing).header("Authorization", "Bearer $token").build()).string())
            .getJSONArray("files")
        if (files.length() == 0) return@withContext RemotePlays(null, null, emptyList())
        val file = files.getJSONObject(0)
        if (file.optString("size", "0").toLong() > MAX_BYTES) throw DriveBackupException(DriveBackupFailure.INVALID)
        val media = FILES_URL.toHttpUrl().newBuilder().addPathSegment(file.getString("id")).addQueryParameter("alt", "media").build()
        val bytes = execute(Request.Builder().url(media).header("Authorization", "Bearer $token").build(), MAX_BYTES).bytes()
        RemotePlays(file.getString("id"), file.optString("md5Checksum").ifBlank { null }, decode(bytes))
    }

    /** Returns true when the file was written, false when [remote] already holds exactly [plays]. */
    internal suspend fun write(token: String, remote: RemotePlays, plays: List<SyncedPlay>): Boolean = withContext(Dispatchers.IO) {
        val bytes = encode(plays)
        if (remote.checksum != null && remote.checksum.equals(md5(bytes), ignoreCase = true)) return@withContext false
        if (bytes.size > MAX_BYTES) throw DriveBackupException(DriveBackupFailure.STORAGE)
        val media = bytes.toRequestBody(GZIP_TYPE)
        val request = if (remote.fileId == null) {
            val metadata = JSONObject().put("name", FILE_NAME).put("parents", JSONArray().put("appDataFolder"))
            val body = MultipartBody.Builder().setType("multipart/related".toMediaType())
                .addPart(metadata.toString().toRequestBody(JSON_TYPE))
                .addPart(media)
                .build()
            Request.Builder().url("$UPLOAD_URL?uploadType=multipart&fields=id").header("Authorization", "Bearer $token").post(body).build()
        } else {
            Request.Builder().url("$UPLOAD_URL/${remote.fileId}?uploadType=media&fields=id").header("Authorization", "Bearer $token")
                .patch(media).build()
        }
        execute(request).close()
        true
    }

    private fun execute(request: Request, limit: Long = ERROR_LIMIT): okhttp3.ResponseBody {
        val response = try {
            client.newCall(request).execute()
        } catch (failure: IOException) {
            throw DriveBackupException(DriveBackupFailure.NETWORK)
        }
        if (!response.isSuccessful) {
            val failure = response.use {
                when {
                    it.code == 401 || it.code == 403 -> DriveBackupFailure.AUTHORIZATION
                    it.code == 404 -> DriveBackupFailure.MISSING
                    it.code == 429 || it.code >= 500 -> DriveBackupFailure.NETWORK
                    else -> DriveBackupFailure.UNKNOWN
                }
            }
            throw DriveBackupException(failure)
        }
        val body = requireNotNull(response.body)
        if (body.contentLength() > limit.coerceAtLeast(ERROR_LIMIT)) {
            response.close()
            throw DriveBackupException(DriveBackupFailure.INVALID)
        }
        return body
    }

    private fun encode(plays: List<SyncedPlay>): ByteArray {
        val rows = JSONArray()
        plays.forEach {
            rows.put(JSONArray().put(it.videoId).put(it.title).put(it.artist ?: JSONObject.NULL)
                .put(it.channelId ?: JSONObject.NULL).put(it.timestamp).put(it.playTime))
        }
        val json = JSONObject().put("v", 1).put("plays", rows).toString()
        return ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toByteArray(Charsets.UTF_8)) } }.toByteArray()
    }

    private fun decode(bytes: ByteArray): List<SyncedPlay> {
        val json = try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { String(it.readBytes(), Charsets.UTF_8) }
        } catch (failure: IOException) {
            throw DriveBackupException(DriveBackupFailure.INVALID)
        }
        val rows = JSONObject(json).getJSONArray("plays")
        return List(rows.length()) { index ->
            val row = rows.getJSONArray(index)
            SyncedPlay(
                videoId = row.getString(0),
                title = row.getString(1),
                artist = row.optString(2).takeIf { !row.isNull(2) && it.isNotBlank() },
                channelId = row.optString(3).takeIf { !row.isNull(3) && it.isNotBlank() },
                timestamp = row.getLong(4),
                playTime = row.getLong(5),
            )
        }
    }

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val FILE_NAME = "recap-plays.json.gz"
        const val FILES_URL = "https://www.googleapis.com/drive/v3/files"
        const val UPLOAD_URL = "https://www.googleapis.com/upload/drive/v3/files"
        const val MAX_BYTES = 64L * 1024 * 1024
        const val ERROR_LIMIT = 1L * 1024 * 1024
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        val GZIP_TYPE = "application/gzip".toMediaType()
    }
}
