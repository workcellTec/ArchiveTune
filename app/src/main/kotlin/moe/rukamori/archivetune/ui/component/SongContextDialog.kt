/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.viewmodels.SongContextState

/** "Sobre a música": the short AI explanation of the song, with its loading and error states. */
@Composable
fun SongContextDialog(
    state: SongContextState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onConfigureAi: () -> Unit,
) {
    if (state == SongContextState.Hidden) return
    val (title, artist) =
        when (state) {
            is SongContextState.Loading -> state.title to state.artist
            is SongContextState.Ready -> state.title to state.artist
            is SongContextState.NeedsAiKey -> state.title to state.artist
            is SongContextState.Failed -> state.song.title to state.song.artists.joinToString(", ") { it.name }
            SongContextState.Hidden -> return
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.auto_awesome), contentDescription = null) },
        title = { Text(stringResource(R.string.song_context_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (state) {
                    is SongContextState.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.song_context_loading))
                        }
                    }

                    is SongContextState.Ready -> {
                        Text(state.text, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.song_context_footer),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is SongContextState.NeedsAiKey -> Text(stringResource(R.string.song_context_needs_key))

                    is SongContextState.Failed ->
                        Text(stringResource(if (state.providerBusy) R.string.song_context_busy else R.string.song_context_failed))

                    SongContextState.Hidden -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is SongContextState.NeedsAiKey -> TextButton(onClick = onConfigureAi) { Text(stringResource(R.string.song_context_configure)) }
                is SongContextState.Failed -> TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                else -> TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            }
        },
        dismissButton =
            if (state is SongContextState.NeedsAiKey || state is SongContextState.Failed) {
                { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
            } else {
                null
            },
    )
}
