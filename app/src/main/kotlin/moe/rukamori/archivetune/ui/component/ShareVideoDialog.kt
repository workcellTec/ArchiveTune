/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import moe.rukamori.archivetune.viewmodels.ShareVideoUiState
import moe.rukamori.archivetune.viewmodels.ShareVideoViewModel
import moe.rukamori.archivetune.viewmodels.scene

private const val WATERMARK = "♪ Perfect Music"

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

    DisposableEffect(mediaMetadata.id) {
        val position =
            playerConnection.player
                .takeIf { it.currentMediaItem?.mediaId == mediaMetadata.id }
                ?.currentPosition ?: 0L
        viewModel.open(mediaMetadata.id, mediaMetadata.thumbnailUrl, position)
        onDispose { viewModel.close() }
    }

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
                        LinearProgressIndicator(modifier = Modifier.padding(top = 40.dp))
                    }

                    state.lines.isEmpty() -> {
                        Text(
                            stringResource(R.string.share_video_no_lyrics),
                            modifier = Modifier.padding(top = 40.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }

                    progress != null -> {
                        Spacer(Modifier.height(80.dp))
                        Text(stringResource(R.string.share_video_generating, progress))
                        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = viewModel::cancelExport) { Text(stringResource(android.R.string.cancel)) }
                    }

                    video != null -> {
                        VideoPreview(state, mediaMetadata.title, artist)
                        ShareTargets(video = video, onBack = viewModel::backToEditor)
                    }

                    else -> {
                        VideoPreview(state, mediaMetadata.title, artist)
                        ShareVideoOptions(state = state, viewModel = viewModel)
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
                                val player = playerConnection.player
                                val item =
                                    (0 until player.mediaItemCount)
                                        .map { player.getMediaItemAt(it) }
                                        .firstOrNull { it.mediaId == mediaMetadata.id }
                                        ?: mediaMetadata.toMediaItem()
                                viewModel.export(
                                    title = mediaMetadata.title,
                                    artist = artist,
                                    watermark = WATERMARK,
                                    audioItem = item,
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
private fun VideoPreview(
    state: ShareVideoUiState,
    title: String,
    artist: String,
) {
    val cover = state.cover ?: return
    val renderer =
        remember(cover, state.lines, state.first, state.last, state.style, state.showTranslation, state.translations) {
            VideoShareRenderer(state.scene(title, artist, WATERMARK, cover))
        }
    var playing by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    val duration = (state.clipEndMs - state.clipStartMs).coerceAtLeast(1L)

    LaunchedEffect(playing, state.first, state.last) {
        if (!playing) return@LaunchedEffect
        val origin = withFrameMillis { it }
        while (elapsedMs < duration) {
            elapsedMs = withFrameMillis { it } - origin
        }
        playing = false
    }

    val still = state.lines.getOrNull(state.first)?.let { it.startMs + (it.endMs - it.startMs) / 2 } ?: 0L
    Canvas(
        modifier =
            Modifier
                .size(width = 198.dp, height = 352.dp)
                .clip(RoundedCornerShape(16.dp)),
    ) {
        val time = if (playing) state.clipStartMs + elapsedMs else still
        drawIntoCanvas { canvas ->
            renderer.draw(canvas.nativeCanvas, size.width.toInt(), size.height.toInt(), time)
        }
    }
    if (state.video == null) {
        TextButton(
            onClick = {
                elapsedMs = 0L
                playing = !playing
            },
        ) {
            Text(stringResource(if (playing) R.string.share_video_stop_preview else R.string.share_video_preview))
        }
    }
}

@Composable
private fun ShareVideoOptions(
    state: ShareVideoUiState,
    viewModel: ShareVideoViewModel,
) {
    var panelIndex by remember { mutableIntStateOf(ShareVideoPanel.NONE.ordinal) }
    val panel = ShareVideoPanel.entries[panelIndex]

    fun toggle(target: ShareVideoPanel) {
        panelIndex = (if (panel == target) ShareVideoPanel.NONE else target).ordinal
    }

    val seconds = ((state.clipEndMs - state.clipStartMs) / 1000L).toInt()
    OptionRow(
        title = stringResource(R.string.share_video_clip),
        value = "${formatTime(state.clipStartMs)} – ${formatTime(state.clipEndMs)} · ${seconds}s",
        onClick = { toggle(ShareVideoPanel.CLIP) },
    )
    if (panel == ShareVideoPanel.CLIP) {
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = (state.first - 1).coerceAtLeast(0))
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
            itemsIndexed(state.lines) { index, line ->
                val selected = index in state.first..state.last
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                            ).clickable { viewModel.selectLine(index) }
                            .padding(10.dp),
                ) {
                    Text(
                        formatTime(line.startMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(48.dp),
                    )
                    Text(line.text, style = MaterialTheme.typography.bodyMedium)
                }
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
}

@Composable
private fun ShareTargets(
    video: java.io.File,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    OptionRow(title = "Instagram", value = "›", onClick = { shareVideoFile(context, video, "com.instagram.android") })
    OptionRow(title = "WhatsApp", value = "›", onClick = { shareVideoFile(context, video, "com.whatsapp") })
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        OptionRow(
            title = stringResource(R.string.share_video_save),
            value = "›",
            onClick = {
                scope.launch {
                    val message =
                        runCatching { saveVideoToGallery(context, video) }
                            .fold({ R.string.share_video_saved }, { R.string.share_video_save_failed })
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    OptionRow(title = stringResource(R.string.share_video_other_apps), value = "›", onClick = { shareVideoFile(context, video) })
    TextButton(onClick = onBack) { Text(stringResource(R.string.share_video_edit_again)) }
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
