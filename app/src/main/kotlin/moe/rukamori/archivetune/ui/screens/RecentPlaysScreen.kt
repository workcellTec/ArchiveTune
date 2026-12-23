/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.extensions.togglePlayPause
import moe.rukamori.archivetune.playback.RecentPlayItem
import moe.rukamori.archivetune.playback.RecentPlaysRepository
import moe.rukamori.archivetune.playback.queues.ListQueue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

const val RecentPlaysRoute = "recent_plays"

@HiltViewModel
class RecentPlaysViewModel
    @Inject
    constructor(
        repository: RecentPlaysRepository,
    ) : ViewModel() {
        val plays =
            repository
                .observe()
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    }

/** "Tocadas recentemente > Ver todas": the last 100 songs, grouped by day, with the time each one played. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun RecentPlaysScreen(
    navController: NavController,
    viewModel: RecentPlaysViewModel = hiltViewModel(),
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val plays by viewModel.plays.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val title = stringResource(R.string.recently_played)
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val visible =
        remember(plays, query) {
            val text = query.trim()
            if (text.isEmpty()) {
                plays
            } else {
                plays.filter { item ->
                    item.song.song.title.contains(text, ignoreCase = true) ||
                        item.song.artists.any { it.name.contains(text, ignoreCase = true) }
                }
            }
        }
    val mediaItems = remember(visible) { visible.map { it.song.toMediaItem() } }
    val activeIndex = visible.indexOfFirst { it.song.id == mediaMetadata?.id }
    val today = LocalDate.now()
    val todayLabel = stringResource(R.string.today)
    val yesterdayLabel = stringResource(R.string.yesterday)
    val dayFormatter = remember { DateTimeFormatter.ofPattern("d 'de' MMMM", Locale.getDefault()) }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }

    fun play(
        index: Int,
        shuffle: Boolean = false,
    ) {
        if (mediaItems.isEmpty()) return
        playerConnection.playQueue(
            ListQueue(
                title = title,
                items = if (shuffle) mediaItems.shuffled() else mediaItems,
                startIndex = if (shuffle) 0 else index,
            ),
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = navController::navigateUp) {
                    Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
                }
            },
            title = {
                if (searching) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.search)) },
                        singleLine = true,
                        colors =
                            TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Column {
                        Text(title, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            stringResource(R.string.recent_plays_subtitle, RecentPlaysRepository.MAX_ENTRIES),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        if (searching) query = ""
                        searching = !searching
                    },
                ) {
                    Icon(painterResource(if (searching) R.drawable.close else R.drawable.search), contentDescription = null)
                }
            },
        )

        LazyColumn(
            contentPadding =
                PaddingValues(
                    bottom =
                        LocalPlayerAwareWindowInsets.current
                            .only(WindowInsetsSides.Bottom)
                            .asPaddingValues()
                            .calculateBottomPadding() + 16.dp,
                ),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (!searching) {
                item(key = "actions") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Button(onClick = { play(0) }, enabled = visible.isNotEmpty(), modifier = Modifier.weight(1f)) {
                            Icon(painterResource(R.drawable.play), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.play_all))
                        }
                        FilledTonalButton(onClick = { play(0, shuffle = true) }, enabled = visible.isNotEmpty(), modifier = Modifier.weight(1f)) {
                            Icon(painterResource(R.drawable.shuffle), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.shuffle))
                        }
                    }
                }
            }
            if (visible.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(R.string.recent_plays_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            var lastDay: LocalDate? = null
            visible.forEachIndexed { index, item ->
                val playedAt = Instant.ofEpochMilli(item.play.playedAt).atZone(ZoneId.systemDefault())
                val day = playedAt.toLocalDate()
                if (day != lastDay) {
                    lastDay = day
                    val label =
                        when (day) {
                            today -> todayLabel
                            today.minusDays(1) -> yesterdayLabel
                            else -> day.format(dayFormatter)
                        }
                    stickyHeader(key = "day_$day") {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                item(key = "${item.play.songId}_${item.play.playedAt}") {
                    val active = index == activeIndex
                    RecentPlayRow(
                        item = item,
                        time = playedAt.format(timeFormatter),
                        active = active,
                        onClick = {
                            if (active) playerConnection.player.togglePlayPause() else play(index)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentPlayRow(
    item: RecentPlayItem,
    time: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 7.dp),
    ) {
        AsyncImage(
            model = item.song.song.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.song.song.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.song.artists.joinToString(", ") { it.name },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (active) stringResource(R.string.recent_plays_now) else time,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
