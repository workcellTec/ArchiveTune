/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.effect.CanvasOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Renders the share video with Media3 Transformer: a blank 9:16 image track receives the animated
 * overlay, and the selected part of the song is transcoded to AAC next to it.
 */
@OptIn(UnstableApi::class)
class VideoShareExporter(
    private val context: Context,
) {
    suspend fun export(
        scene: VideoShareScene,
        audioItem: MediaItem,
        audioSourceFactory: MediaSource.Factory,
        durationMs: Long,
        clipStartMs: Long,
        onProgress: (Int) -> Unit,
    ): File {
        val directory = File(context.cacheDir, DIRECTORY)
        val (blank, output) =
            withContext(Dispatchers.IO) {
                directory.mkdirs()
                // Only the newest video is kept; older ones were already shared or saved.
                directory.listFiles()?.forEach { it.delete() }
                val blank = File(directory, "blank.png")
                val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
                FileOutputStream(blank).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
                blank to File(directory, "musica_${System.currentTimeMillis()}.mp4")
            }
        withContext(Dispatchers.Main) {
            transform(composition(scene, blank, audioItem, durationMs, clipStartMs), audioSourceFactory, output, onProgress)
        }
        return output
    }

    private fun composition(
        scene: VideoShareScene,
        blank: File,
        audioItem: MediaItem,
        durationMs: Long,
        clipStartMs: Long,
    ): Composition {
        val renderer = VideoShareRenderer(scene)
        val overlay =
            object : CanvasOverlay(true) {
                private var originUs = Long.MIN_VALUE

                override fun onDraw(
                    canvas: Canvas,
                    presentationTimeUs: Long,
                ) {
                    if (originUs == Long.MIN_VALUE) originUs = presentationTimeUs
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    renderer.draw(canvas, canvas.width, canvas.height, clipStartMs + (presentationTimeUs - originUs) / 1_000L)
                }
            }
        val video =
            EditedMediaItem
                .Builder(
                    MediaItem
                        .Builder()
                        .setUri(Uri.fromFile(blank))
                        .setMimeType(MimeTypes.IMAGE_PNG)
                        .setImageDurationMs(durationMs)
                        .build(),
                ).setDurationUs(durationMs * 1_000L)
                .setFrameRate(FRAME_RATE)
                .setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(overlay)))))
                .build()
        val audio = EditedMediaItem.Builder(audioItem).setRemoveVideo(true).build()
        return Composition
            .Builder(
                EditedMediaItemSequence.withVideoFrom(listOf(video)),
                EditedMediaItemSequence.withAudioFrom(listOf(audio)),
            ).build()
    }

    private suspend fun transform(
        composition: Composition,
        audioSourceFactory: MediaSource.Factory,
        output: File,
        onProgress: (Int) -> Unit,
    ) = coroutineScope {
        var transformer: Transformer? = null
        val poll =
            launch {
                val holder = ProgressHolder()
                while (true) {
                    delay(PROGRESS_INTERVAL_MS)
                    val running = transformer ?: continue
                    if (running.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                }
            }
        try {
            suspendCancellableCoroutine { continuation ->
                val listener =
                    object : Transformer.Listener {
                        override fun onCompleted(
                            composition: Composition,
                            exportResult: ExportResult,
                        ) {
                            continuation.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            continuation.resumeWithException(exportException)
                        }
                    }
                val assetLoaderFactory =
                    DefaultAssetLoaderFactory(
                        context,
                        DefaultDecoderFactory.Builder(context).build(),
                        Clock.DEFAULT,
                        audioSourceFactory,
                        DataSourceBitmapLoader.Builder(context).build(),
                    )
                val created =
                    Transformer
                        .Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setAssetLoaderFactory(assetLoaderFactory)
                        .addListener(listener)
                        .build()
                transformer = created
                // Cancellation arrives on the caller's (main) dispatcher, as Transformer requires.
                continuation.invokeOnCancellation { created.cancel() }
                created.start(composition, output.absolutePath)
            }
        } finally {
            poll.cancel()
        }
    }

    private companion object {
        const val DIRECTORY = "share_video"
        const val WIDTH = 720
        const val HEIGHT = 1280
        const val FRAME_RATE = 30
        const val PROGRESS_INTERVAL_MS = 300L
    }
}
