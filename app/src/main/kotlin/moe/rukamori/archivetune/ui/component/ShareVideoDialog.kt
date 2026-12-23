/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.share.VideoShareRenderer
import moe.rukamori.archivetune.share.VideoShareStyle
import moe.rukamori.archivetune.share.saveVideoToGallery
import moe.rukamori.archivetune.share.shareVideoFile
import moe.rukamori.archivetune.viewmodels.ShareLyricsProblem
import moe.rukamori.archivetune.viewmodels.ShareVideoUiState
import moe.rukamori.archivetune.viewmodels.ShareVideoViewModel
import moe.rukamori.archivetune.viewmodels.scene

private const val WATERMARK = "♪ Perfect Music"

private const val RESTART_MARGIN_MS = 200L

private enum class ShareVideoPanel { NONE, CLIP, STYLE }

@Composable
fun ShareVideoDialog(
    currentSong: MediaMetadata,
    onDismiss: () -> Unit,
    viewModel: ShareVideoViewModel = hiltViewModel(),
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The player moves on to the next song while the editor is open; keep the one being shared.
    val mediaMetadata = remember { currentSong }
    val artist = remember(mediaMetadata) { mediaMetadata.artists.joinToString { it.name } }

    val context = LocalContext.current
    val preview =
        remember {
            val player = playerConnection.player
            val item =
                (0 until player.mediaItemCount)
                    .map { player.getMediaItemAt(it) }
                    .firstOrNull { it.mediaId == mediaMetadata.id }
                    ?: mediaMetadata.toMediaItem()
            item to SharePreviewPlayer(context, item, playerConnection.service.createMediaSourceFactory())
        }
    val (audioItem, previewPlayer) = preview

    DisposableEffect(Unit) {
        val mainPlayer = playerConnection.player
        val resumeOnClose = mainPlayer.playWhenReady
        val position =
            mainPlayer
                .takeIf { it.currentMediaItem?.mediaId == mediaMetadata.id }
                ?.currentPosition ?: 0L
        // The song is stopped while editing so the clip can be heard on its own.
        mainPlayer.pause()
        viewModel.open(mediaMetadata, position)
        onDispose {
            viewModel.close()
            previewPlayer.release()
            if (resumeOnClose) mainPlayer.play()
        }
    }
    FollowPreviewPosition(previewPlayer)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
                    }
                    Text(stringResource(R.string.share_video_title), style = MaterialTheme.typography.titleLarge)
                }
                val video = state.video
                val progress = state.exportProgress
                when {
                    state.loading -> {
                        Spacer(Modifier.height(60.dp))
                        Text(
                            stringResource(if (state.fetchingLyrics) R.string.share_video_fetching_lyrics else R.string.share_video_preparing),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.6f))
                    }

                    state.lines.isEmpty() -> {
                        ShareLyricsProblemPane(
                            problem = state.lyricsProblem,
                            onRetry = {
                                val position =
                                    playerConnection.player
                                        .takeIf { it.currentMediaItem?.mediaId == mediaMetadata.id }
                                        ?.currentPosition ?: 0L
                                viewModel.open(mediaMetadata, position)
                            },
                            onShareLink = { shareSongLink(context, mediaMetadata) },
                        )
                    }

                    progress != null -> {
                        Spacer(Modifier.height(80.dp))
                        Text(stringResource(R.string.share_video_generating, progress))
                        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = viewModel::cancelExport) { Text(stringResource(android.R.string.cancel)) }
                    }

                    video != null -> {
                        ExportedVideoPlayer(file = video, durationMs = state.clipEndMs - state.clipStartMs)
                        ShareTargets(video = video, onBack = viewModel::backToEditor)
                    }

                    else -> {
                        ShareVideoEditor(
                            state = state,
                            viewModel = viewModel,
                            preview = previewPlayer,
                            title = mediaMetadata.title,
                            artist = artist,
                        )
                        state.exportError?.let {
                            Text(
                                stringResource(R.string.share_video_failed, it),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !state.translating,
                            onClick = {
                                previewPlayer.reset()
                                viewModel.export(
                                    title = mediaMetadata.title,
                                    artist = artist,
                                    watermark = WATERMARK,
                                    audioItem = audioItem,
                                    audioSourceFactory = playerConnection.service::createExportAudioSourceFactory,
                                )
                            },
                        ) {
                            Text(stringResource(R.string.share_video_generate))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareVideoEditor(
    state: ShareVideoUiState,
    viewModel: ShareVideoViewModel,
    preview: SharePreviewPlayer,
    title: String,
    artist: String,
) {
    val cover = state.cover ?: return
    var panelIndex by rememberSaveable { mutableIntStateOf(ShareVideoPanel.NONE.ordinal) }
    val panel = ShareVideoPanel.entries[panelIndex]
    val choosingClip = panel == ShareVideoPanel.CLIP

    fun toggle(target: ShareVideoPanel) {
        // Leaving the clip chooser stops the song and goes back to the selected part.
        if (choosingClip) preview.reset()
        panelIndex = (if (panel == target) ShareVideoPanel.NONE else target).ordinal
    }

    // While choosing the clip the frame follows the whole song, otherwise only the selected lines.
    val renderer =
        remember(cover, state.lines, state.first, state.last, state.style, state.showTranslation, state.translations, choosingClip) {
            VideoShareRenderer(state.scene(title, artist, WATERMARK, cover, wholeSong = choosingClip))
        }
    val position = preview.positionMs
    val still = state.lines.getOrNull(state.first)?.let { it.startMs + (it.endMs - it.startMs) / 2 } ?: 0L
    val time = if (position == SharePreviewPlayer.NOT_STARTED) still else position
    val current =
        if (position == SharePreviewPlayer.NOT_STARTED) {
            state.first
        } else {
            state.lines.indexOfLast { it.startMs <= position }.coerceAtLeast(0)
        }

    ShareVideoFrame(
        playing = preview.playing,
        progress =
            if (position == SharePreviewPlayer.NOT_STARTED) {
                0f
            } else {
                (position - state.clipStartMs).toFloat() / (state.clipEndMs - state.clipStartMs).coerceAtLeast(1L)
            },
        onToggle = {
            val until = state.clipEndMs.takeUnless { choosingClip }
            val resumable =
                position != SharePreviewPlayer.NOT_STARTED &&
                    (choosingClip || position in state.clipStartMs until state.clipEndMs - RESTART_MARGIN_MS)
            when {
                preview.playing -> preview.pause()
                resumable && !preview.failed -> preview.resume(until)
                else -> preview.play(if (choosingClip) state.lines[current].startMs else state.clipStartMs, until)
            }
        },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                renderer.draw(canvas.nativeCanvas, size.width.toInt(), size.height.toInt(), time)
            }
        }
    }
    if (preview.failed) {
        Text(
            stringResource(R.string.share_video_preview_failed),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }

    val seconds = ((state.clipEndMs - state.clipStartMs) / 1000L).toInt()
    OptionRow(
        title = stringResource(R.string.share_video_clip),
        value = "${formatTime(state.clipStartMs)} – ${formatTime(state.clipEndMs)} · ${seconds}s",
        onClick = { toggle(ShareVideoPanel.CLIP) },
    )
    if (choosingClip) {
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
        LaunchedEffect(current) { listState.animateScrollToItem((current - 1).coerceAtLeast(0)) }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().height(230.dp)) {
            itemsIndexed(state.lines) { index, line ->
                val selected = index in state.first..state.last
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                            ).clickable { preview.play(line.startMs) }
                            .padding(10.dp),
                ) {
                    Text(
                        formatTime(line.startMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(48.dp),
                    )
                    Text(
                        line.text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(modifier = Modifier.weight(1f), onClick = { viewModel.setStart(current) }) {
                Text(stringResource(R.string.share_video_start_here))
            }
            FilledTonalButton(modifier = Modifier.weight(1f), onClick = { viewModel.setEnd(current) }) {
                Text(stringResource(R.string.share_video_end_here))
            }
        }
        Text(
            stringResource(R.string.share_video_clip_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    OptionRow(
        title = stringResource(R.string.share_video_style),
        value = stringResource(styleName(state.style)),
        onClick = { toggle(ShareVideoPanel.STYLE) },
    )
    if (panel == ShareVideoPanel.STYLE) {
        Column(modifier = Modifier.fillMaxWidth()) {
            VideoShareStyle.entries.forEach { style ->
                OptionRow(
                    title = stringResource(styleName(style)),
                    value = if (style == state.style) "✓" else "",
                    onClick = { viewModel.setStyle(style) },
                )
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { viewModel.setShowTranslation(!state.showTranslation) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.share_video_translation))
            val status =
                when {
                    state.translating -> R.string.share_video_translating
                    state.translationFailed -> R.string.share_video_translation_failed
                    else -> null
                }
            status?.let {
                Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = state.showTranslation, onCheckedChange = viewModel::setShowTranslation)
    }
    if (state.showTranslation) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { viewModel.setShowOriginal(!state.showOriginal) }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.share_video_original_below))
                Text(
                    stringResource(R.string.share_video_original_below_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.showOriginal, onCheckedChange = viewModel::setShowOriginal)
        }
    }
}

@Composable
private fun ShareLyricsProblemPane(
    problem: ShareLyricsProblem?,
    onRetry: () -> Unit,
    onShareLink: () -> Unit,
) {
    Spacer(Modifier.height(40.dp))
    Text(
        stringResource(
            when (problem) {
                ShareLyricsProblem.FETCH_FAILED -> R.string.share_video_lyrics_fetch_failed
                ShareLyricsProblem.NOT_FOUND -> R.string.share_video_lyrics_not_found
                ShareLyricsProblem.NOT_SYNCED, null -> R.string.share_video_no_lyrics
            },
        ),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (problem == ShareLyricsProblem.FETCH_FAILED) {
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
        OutlinedButton(onClick = onShareLink) { Text(stringResource(R.string.share_video_share_link)) }
    }
}

private fun shareSongLink(
    context: Context,
    song: MediaMetadata,
) {
    val artist = song.artists.joinToString { it.name }
    val text = listOf("${song.title} - $artist".trim(' ', '-'), "https://music.youtube.com/watch?v=${song.id}").joinToString("\n")
    val intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
    context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
private fun ShareTargets(
    video: java.io.File,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        ShareTarget("Instagram", Color(0xFFA8346F), { shareVideoFile(context, video, "com.instagram.android") }) {
            Icon(painterResource(R.drawable.instagram), contentDescription = null)
        }
        ShareTarget("WhatsApp", Color(0xFF1F8F4E), { shareVideoFile(context, video, "com.whatsapp") }) {
            Text("WA", fontWeight = FontWeight.Bold)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ShareTarget(
                stringResource(R.string.share_video_save),
                Color(0xFF4B56C8),
                {
                    scope.launch {
                        val message =
                            runCatching { saveVideoToGallery(context, video) }
                                .fold({ R.string.share_video_saved }, { R.string.share_video_save_failed })
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                },
            ) {
                Icon(painterResource(R.drawable.download), contentDescription = null)
            }
        }
        ShareTarget(stringResource(R.string.share_video_other_apps), Color(0xFF3A3F70), { shareVideoFile(context, video) }) {
            Icon(painterResource(R.drawable.more_horiz), contentDescription = null)
        }
    }
    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = onBack) {
        Text(stringResource(R.string.share_video_edit_again))
    }
}

@Composable
private fun ShareTarget(
    label: String,
    color: Color,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.width(76.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(shape = CircleShape, color = color, contentColor = Color.White) {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { icon() }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun OptionRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onClick)
                .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun styleName(style: VideoShareStyle): Int =
    when (style) {
        VideoShareStyle.FULL_COVER -> R.string.share_video_style_full
        VideoShareStyle.CARD -> R.string.share_video_style_card
        VideoShareStyle.SPOTLIGHT -> R.string.share_video_style_spotlight
        VideoShareStyle.LYRICS_ONLY -> R.string.share_video_style_lyrics
    }

private fun formatTime(ms: Long): String = "%d:%02d".format(ms / 60_000L, (ms / 1000L) % 60L)
