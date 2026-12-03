/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.takeout

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.recap.sync.RecapPlayLedger
import moe.rukamori.archivetune.utils.reportException

sealed interface TakeoutImportState {
    data object Idle : TakeoutImportState
    data class Running(val done: Int, val total: Int) : TakeoutImportState
    data class Done(val found: Int, val imported: Int, val duplicates: Int, val newSongs: Int) : TakeoutImportState
    data class Failed(val reason: TakeoutFailure) : TakeoutImportState
}

/**
 * Imports a Google Takeout YouTube Music history into the local `event` table so the yearly recap
 * can cover listening done outside the app. Re-importing the same file is safe: a play is skipped when
 * the same song already has an event within [DuplicateWindowMs].
 */
@Singleton
class TakeoutImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ledger: RecapPlayLedger,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    private var job: Job? = null
    private val mutableState = MutableStateFlow<TakeoutImportState>(TakeoutImportState.Idle)
    val state: StateFlow<TakeoutImportState> = mutableState.asStateFlow()

    fun start(uri: Uri) {
        if (!running.compareAndSet(false, true)) return
        mutableState.value = TakeoutImportState.Running(0, 0)
        job = scope.launch {
            try {
                mutableState.value = run(uri)
            } catch (failure: CancellationException) {
                mutableState.value = TakeoutImportState.Idle
                throw failure
            } catch (failure: TakeoutFormatException) {
                mutableState.value = TakeoutImportState.Failed(failure.reason)
            } catch (failure: Throwable) {
                reportException(failure)
                mutableState.value = TakeoutImportState.Failed(TakeoutFailure.UNREADABLE)
            } finally {
                running.set(false)
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismiss() {
        if (!running.get()) mutableState.value = TakeoutImportState.Idle
    }

    private suspend fun run(uri: Uri): TakeoutImportState.Done {
        val plays = context.contentResolver.openInputStream(uri)?.use(TakeoutParser::parse)
            ?: throw TakeoutFormatException(TakeoutFailure.UNREADABLE)
        val zone = ZoneId.systemDefault()
        // The app stores local wall-clock time as if it were UTC (see MusicService), so imports must do the same.
        val stamps = LongArray(plays.size) {
            LocalDateTime.ofInstant(plays[it].at, zone).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
        val playTimes = LongArray(plays.size) { index ->
            val gap = if (index + 1 < plays.size) stamps[index + 1] - stamps[index] else DefaultPlayMs
            gap.coerceIn(MinPlayMs, MaxPlayMs)
        }
        mutableState.value = TakeoutImportState.Running(0, plays.size)
        val outcome = ledger.insert(plays, stamps, playTimes) { done, total ->
            mutableState.value = TakeoutImportState.Running(done, total)
        }
        return TakeoutImportState.Done(plays.size, outcome.imported, outcome.duplicates, outcome.newSongs)
    }

    private companion object {
        const val MinPlayMs = 30_000L
        const val MaxPlayMs = 5 * 60_000L
        const val DefaultPlayMs = 210_000L
    }
}
