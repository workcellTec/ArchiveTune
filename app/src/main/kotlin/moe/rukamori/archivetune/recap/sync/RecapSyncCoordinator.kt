/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.sync

import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.utils.reportException

sealed interface RecapSyncState {
    data object Idle : RecapSyncState
    data object Running : RecapSyncState
    data class Finished(val result: RecapSyncResult) : RecapSyncState
}

/** Runs at most one sync at a time and skips automatic requests made shortly after the last one. */
@Singleton
class RecapSyncCoordinator @Inject constructor(private val cloud: RecapCloudSync) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    @Volatile private var lastStartedAt = 0L
    private val mutableState = MutableStateFlow<RecapSyncState>(RecapSyncState.Idle)
    val state: StateFlow<RecapSyncState> = mutableState.asStateFlow()

    fun request(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastStartedAt < MinIntervalMs) return
        if (!running.compareAndSet(false, true)) return
        lastStartedAt = now
        mutableState.value = RecapSyncState.Running
        scope.launch {
            try {
                mutableState.value = RecapSyncState.Finished(cloud.sync())
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                reportException(failure)
                mutableState.value = RecapSyncState.Finished(RecapSyncResult.Failed)
            } finally {
                running.set(false)
            }
        }
    }

    private companion object {
        const val MinIntervalMs = 10 * 60_000L
    }
}
