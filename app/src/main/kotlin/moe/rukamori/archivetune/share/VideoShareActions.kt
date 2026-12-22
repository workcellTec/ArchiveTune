/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.share

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val VIDEO_MIME_TYPE = "video/mp4"

/** Opens the system share sheet, or [targetPackage] directly when that app is installed. */
fun shareVideoFile(
    context: Context,
    file: File,
    targetPackage: String? = null,
) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
    val send =
        Intent(Intent.ACTION_SEND).apply {
            type = VIDEO_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    if (targetPackage != null) {
        try {
            context.startActivity(Intent(send).setPackage(targetPackage).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            // App not installed: fall through to the system chooser.
        }
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Copies the video to Movies/Perfect Music. Scoped storage only, so Android 10 or newer. */
@RequiresApi(Build.VERSION_CODES.Q)
suspend fun saveVideoToGallery(
    context: Context,
    file: File,
) = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val values =
        ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, VIDEO_MIME_TYPE)
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Perfect Music")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
    val target =
        resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore refused the video")
    try {
        resolver.openOutputStream(target)?.use { output -> file.inputStream().use { it.copyTo(output) } }
            ?: throw IOException("Could not open the gallery file")
        resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
    } catch (error: Exception) {
        resolver.delete(target, null, null)
        throw error
    }
}
