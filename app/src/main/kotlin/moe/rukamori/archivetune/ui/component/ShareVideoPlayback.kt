/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import android.content.Context
import android.view.TextureView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import moe.rukamori.archivetune.R
import java.io.File

internal val ShareVideoFrameWidth = 200.dp
internal val ShareVideoFrameHeight = 356.dp

/** A short-lived player used only while the share screen is open, with its position as Compose state. */
internal class SharePreviewPlayer(
    context: Context,
    mediaItem: MediaItem,
    sourceFactory: MediaSource.Factory? = null,
) : Player.Listener {
    val player: ExoPlayer =
        ExoPlayer
            .Builder(context)
            .apply { sourceFactory?.let { setMediaSourceFactory(it) } }
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            ).setHandleAudioBecomingNoisy(true)
            .build()

    var playing by mutableStateOf(false)
        private set

    /** -1 until something was played. */
    var positionMs by mutableLongStateOf(NOT_STARTED)
        private set
    var failed by mutableStateOf(false)
        private set

    private var stopAtMs: Long? = null

    init {
        player.addListener(this)
        player.setMediaItem(mediaItem)
    }

    fun play(
        fromMs: Long,
        untilMs: Long? = null,
    ) {
        stopAtMs = untilMs
        failed = false
        positionMs = fromMs
        player.seekTo(fromMs)
        player.prepare()
        player.play()
    }

    fun resume(untilMs: Long? = null) {
        stopAtMs = untilMs
        player.play()
    }

    fun pause() {
        player.pause()
    }

    fun reset() {
        player.pause()
        positionMs = NOT_STARTED
    }

    /** Called once per frame while playing. */
    fun tick() {
        positionMs = player.currentPosition
        val stopAt = stopAtMs ?: return
        if (positionMs >= stopAt) player.pause()
    }

    fun release() {
        player.removeListener(this)
        player.release()
    }

    override fun onPlayWhenReadyChanged(
        playWhenReady: Boolean,
        reason: Int,
    ) {
        playing = playWhenReady && player.playbackState != Player.STATE_ENDED
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) player.pause()
        playing = player.playWhenReady && playbackState != Player.STATE_ENDED
    }

    override fun onPlayerError(error: PlaybackException) {
        failed = true
        playing = false
        player.pause()
    }

    companion object {
        const val NOT_STARTED = -1L
    }
}

@Composable
internal fun FollowPreviewPosition(preview: SharePreviewPlayer) {
    LaunchedEffect(preview, preview.playing) {
        while (preview.playing) {
            withFrameMillis { preview.tick() }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.pause() }
}

/** The 9:16 frame: tap to play or pause, with the play button shown while paused. */
@Composable
internal fun ShareVideoFrame(
    playing: Boolean,
    progress: Float,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(ShareVideoFrameWidth, ShareVideoFrameHeight)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (!playing) {
            Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), contentColor = Color.White) {
                Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.play), contentDescription = null, modifier = Modifier.size(28.dp))
                }
            }
        }
    }
    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.width(ShareVideoFrameWidth))
}

/** Plays the exported file itself, so what is heard and seen is exactly what will be shared. */
@Composable
internal fun ExportedVideoPlayer(
    file: File,
    durationMs: Long,
) {
    val context = LocalContext.current
    val preview = remember(file) { SharePreviewPlayer(context, MediaItem.fromUri(android.net.Uri.fromFile(file))) }
    DisposableEffect(preview) {
        preview.player.prepare()
        onDispose { preview.release() }
    }
    FollowPreviewPosition(preview)
    ShareVideoFrame(
        playing = preview.playing,
        progress = preview.positionMs.toFloat() / durationMs.coerceAtLeast(1L),
        onToggle = {
            when {
                preview.playing -> preview.pause()
                preview.player.playbackState == Player.STATE_ENDED -> preview.play(0L)
                else -> preview.resume()
            }
        },
    ) {
        AndroidView(
            factory = { TextureView(it).also { view -> preview.player.setVideoTextureView(view) } },
            modifier = Modifier.fillMaxSize(),
        )
    }
}
