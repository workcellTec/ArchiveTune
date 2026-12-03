/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.recap.youtube.RecapYouTubeProbe
import moe.rukamori.archivetune.utils.reportException
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.recap.sync.RecapSyncCoordinator
import moe.rukamori.archivetune.recap.sync.RecapSyncResult
import moe.rukamori.archivetune.recap.sync.RecapSyncState
import moe.rukamori.archivetune.recap.takeout.TakeoutFailure
import moe.rukamori.archivetune.recap.takeout.TakeoutImportState
import moe.rukamori.archivetune.recap.takeout.TakeoutImporter
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup

@HiltViewModel
class TakeoutImportViewModel @Inject constructor(
    val importer: TakeoutImporter,
    val sync: RecapSyncCoordinator,
    private val probe: RecapYouTubeProbe,
) : ViewModel() {
    private val _probe = MutableStateFlow<ProbeState>(ProbeState.Idle)
    val probeState: StateFlow<ProbeState> = _probe

    fun runProbe() {
        if (_probe.value is ProbeState.Running) return
        _probe.value = ProbeState.Running
        viewModelScope.launch {
            _probe.value = try {
                ProbeState.Ready(probe.run())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                reportException(failure)
                ProbeState.Failed
            }
        }
    }

    fun probeHandled() {
        if (_probe.value !is ProbeState.Running) _probe.value = ProbeState.Idle
    }
}

sealed interface ProbeState {
    data object Idle : ProbeState
    data object Running : ProbeState
    data class Ready(val uri: Uri) : ProbeState
    data object Failed : ProbeState
}

@Composable
fun TakeoutImportGroup(viewModel: TakeoutImportViewModel = hiltViewModel()) {
    val state by viewModel.importer.state.collectAsStateWithLifecycle()
    val syncState by viewModel.sync.state.collectAsStateWithLifecycle()
    val probeState by viewModel.probeState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(probeState) {
        val ready = probeState as? ProbeState.Ready ?: return@LaunchedEffect
        val send = Intent(Intent.ACTION_SEND).setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, ready.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        viewModel.probeHandled()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importer.start(uri)
    }
    PreferenceGroup(title = stringResource(R.string.takeout_import_group)) {
        item {
            val running = state as? TakeoutImportState.Running
            PreferenceEntry(
                title = { Text(stringResource(R.string.takeout_import_title)) },
                description = when (val current = state) {
                    is TakeoutImportState.Running -> stringResource(R.string.takeout_import_running, current.done, current.total)
                    is TakeoutImportState.Done ->
                        stringResource(R.string.takeout_import_done, current.imported, current.duplicates, current.newSongs)
                    is TakeoutImportState.Failed -> stringResource(
                        when (current.reason) {
                            TakeoutFailure.NOT_JSON -> R.string.takeout_import_err_json
                            TakeoutFailure.NO_MUSIC -> R.string.takeout_import_err_empty
                            TakeoutFailure.UNREADABLE -> R.string.takeout_import_err_read
                        },
                    )
                    TakeoutImportState.Idle -> stringResource(R.string.takeout_import_desc)
                },
                icon = { Icon(painterResource(R.drawable.history), null) },
                trailingContent = if (running != null) {
                    { TextButton(onClick = viewModel.importer::cancel) { Text(stringResource(R.string.takeout_import_cancel)) } }
                } else null,
                isEnabled = running == null,
                onClick = {
                    viewModel.importer.dismiss()
                    picker.launch(arrayOf("*/*"))
                },
            )
        }
        item {
            val syncing = syncState is RecapSyncState.Running
            PreferenceEntry(
                title = { Text(stringResource(R.string.recap_sync_title)) },
                description = when (val current = syncState) {
                    RecapSyncState.Idle -> stringResource(R.string.recap_sync_desc)
                    RecapSyncState.Running -> stringResource(R.string.recap_sync_running)
                    is RecapSyncState.Finished -> when (val result = current.result) {
                        is RecapSyncResult.Synced -> stringResource(R.string.recap_sync_done, result.received)
                        RecapSyncResult.NotLinked -> stringResource(R.string.recap_sync_not_linked)
                        RecapSyncResult.NotAvailable -> stringResource(R.string.recap_sync_unavailable)
                        RecapSyncResult.Failed -> stringResource(R.string.recap_sync_failed)
                    }
                },
                icon = { Icon(painterResource(R.drawable.sync), null) },
                isEnabled = !syncing,
                onClick = { viewModel.sync.request(force = true) },
            )
        }
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.recap_probe_title)) },
                description = stringResource(
                    when (probeState) {
                        ProbeState.Running -> R.string.recap_probe_running
                        ProbeState.Failed -> R.string.recap_probe_failed
                        else -> R.string.recap_probe_desc
                    },
                ),
                icon = { Icon(painterResource(R.drawable.history), null) },
                isEnabled = probeState !is ProbeState.Running,
                onClick = viewModel::runProbe,
            )
        }
    }
}
