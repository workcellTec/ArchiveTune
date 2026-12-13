/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player.immersive

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.extensions.metadata
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.ui.component.BackAwareModalBottomSheet
import timber.log.Timber

private const val VibeSuggestionCount = 15
private val SheetColor = Color(0xFF1E1E20)
private val SheetSecondary = Color.White.copy(alpha = 0.66f)

private sealed interface SuggestionsLoad {
    data object Loading : SuggestionsLoad
    data object Failed : SuggestionsLoad
    data class Ready(val items: List<MediaItem>) : SuggestionsLoad
}

/**
 * Long-press list of the "Vibe" chip: 15 songs in the vibe of the current one as cover cards.
 * Tapping covers picks them (in tap order); "Tocar em seguida" puts them right after the current song.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VibeSuggestionsSheet(
    connection: PlayerConnection,
    seedId: String,
    seedTitle: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var load by remember(seedId) { mutableStateOf<SuggestionsLoad>(SuggestionsLoad.Loading) }
    val picked = remember(seedId) { mutableStateListOf<String>() }
    LaunchedEffect(seedId) {
        load =
            try {
                SuggestionsLoad.Ready(connection.vibeSuggestions(VibeSuggestionCount))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.e(error, "Failed to load vibe suggestions")
                SuggestionsLoad.Failed
            }
    }

    BackAwareModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
        contentColor = Color.White,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = stringResource(R.string.vibe_list_title, seedTitle),
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Text(
                text = stringResource(R.string.vibe_list_subtitle),
                color = SheetSecondary,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 14.dp),
            )
            when (val state = load) {
                SuggestionsLoad.Loading ->
                    Box(Modifier.fillMaxWidth().height(196.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    }
                SuggestionsLoad.Failed ->
                    SheetMessage(stringResource(R.string.vibe_list_failed))
                is SuggestionsLoad.Ready ->
                    if (state.items.isEmpty()) {
                        SheetMessage(stringResource(R.string.vibe_list_empty))
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.items, key = { it.mediaId }) { item ->
                                val order = picked.indexOf(item.mediaId)
                                VibeCard(
                                    item = item,
                                    order = order,
                                    onClick = { if (order >= 0) picked.remove(item.mediaId) else picked.add(item.mediaId) },
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        PlayNextButton(
                            count = picked.size,
                            onClick = {
                                val byId = state.items.associateBy { it.mediaId }
                                val chosen = picked.mapNotNull { byId[it] }
                                connection.playNext(chosen)
                                Toast
                                    .makeText(
                                        context,
                                        context.resources.getQuantityString(R.plurals.vibe_list_added, chosen.size, chosen.size),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                onDismiss()
                            },
                        )
                    }
            }
        }
    }
}

@Composable
private fun SheetMessage(text: String) {
    Box(Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        Text(text, color = SheetSecondary, fontSize = 14.sp)
    }
}

@Composable
private fun VibeCard(
    item: MediaItem,
    order: Int,
    onClick: () -> Unit,
) {
    val metadata = item.metadata
    val selected = order >= 0
    val label = stringResource(if (selected) R.string.vibe_list_unpick else R.string.vibe_list_pick, metadata?.title.orEmpty())
    Column(
        modifier =
            Modifier
                .width(138.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClickLabel = label, onClick = onClick),
    ) {
        Box(Modifier.size(138.dp)) {
            AsyncImage(
                model = metadata?.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .size(138.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .then(if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier),
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(if (selected) Color.White else Color(0xFF1E1E20).copy(alpha = 0.6f))
                        .border(1.dp, Color.White.copy(alpha = if (selected) 0f else 0.35f), CircleShape),
            ) {
                if (selected) {
                    Text("${order + 1}", color = Color(0xFF262626), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(painterResource(R.drawable.add), null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
        Text(
            text = metadata?.title.orEmpty(),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = metadata?.artists?.joinToString(" • ") { it.name }.orEmpty(),
            color = SheetSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlayNextButton(
    count: Int,
    onClick: () -> Unit,
) {
    val enabled = count > 0
    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .height(48.dp)
                .clip(CircleShape)
                .background(if (enabled) Color.White else Color.White.copy(alpha = 0.1f))
                .clickable(enabled = enabled, onClick = onClick),
    ) {
        Icon(
            painterResource(R.drawable.playlist_play),
            null,
            tint = if (enabled) Color(0xFF262626) else SheetSecondary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (enabled) stringResource(R.string.vibe_list_play_next_count, count) else stringResource(R.string.vibe_list_play_next),
            color = if (enabled) Color(0xFF262626) else SheetSecondary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
