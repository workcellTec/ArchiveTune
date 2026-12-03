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
import java.security.MessageDigest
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
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Event
import moe.rukamori.archivetune.db.entities.SongArtistMap
import moe.rukamori.archivetune.db.entities.SongEntity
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
    private val database: MusicDatabase,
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

        return database.withTransaction {
            val dao = recapDao
            val known = dao.eventStamps(stamps.first() - DuplicateWindowMs, stamps.last() + DuplicateWindowMs)
                .groupBy({ it.songId }, { it.timestamp })

            val fresh = plays.indices.filter { index ->
                known[plays[index].videoId]?.none { kotlin.math.abs(it - stamps[index]) <= DuplicateWindowMs } ?: true
            }
            val duplicates = plays.size - fresh.size

            val songIds = fresh.map { plays[it].videoId }.distinct()
            val existingSongs = songIds.chunked(SqlChunk).flatMap { dao.existingSongIds(it) }.toHashSet()
            val firstPlay = HashMap<String, TakeoutPlay>().also { map -> fresh.forEach { map.putIfAbsent(plays[it].videoId, plays[it]) } }
            val newPlays = songIds.filter { it !in existingSongs }.associateWith { firstPlay.getValue(it) }
            val playTimeBySong = fresh.groupBy({ plays[it].videoId }, { playTimes[it] }).mapValues { it.value.sum() }

            val artistsByName = dao.artistNames().groupBy({ it.name.lowercase() }, { it.id }).mapValues { it.value.first() }.toMutableMap()
            val newArtists = LinkedHashMap<String, ArtistEntity>()
            val maps = ArrayList<SongArtistMap>()
            val newSongs = newPlays.values.map { play ->
                val name = play.artist
                if (name != null) {
                    val artistId = artistsByName[name.lowercase()] ?: run {
                        val id = play.channelId?.takeIf { it.startsWith("UC") } ?: localArtistId(name)
                        newArtists.getOrPut(id) { ArtistEntity(id = id, name = name, channelId = id.takeIf { it.startsWith("UC") }) }
                        artistsByName[name.lowercase()] = id
                        id
                    }
                    maps += SongArtistMap(play.videoId, artistId, 0)
                }
                SongEntity(
                    id = play.videoId,
                    title = play.title,
                    thumbnailUrl = "https://i.ytimg.com/vi/${play.videoId}/mqdefault.jpg",
                    totalPlayTime = playTimeBySong[play.videoId] ?: 0L,
                    dateDownload = null,
                    inLibrary = null,
                )
            }
            // Channel ids can clash with an artist already stored under a different name; INSERT IGNORE keeps the stored one.
            val storedIds = newArtists.keys.chunked(SqlChunk).flatMap { dao.existingArtistIds(it) }.toHashSet()
            dao.insertImportedArtists(newArtists.values.filter { it.id !in storedIds })
            newSongs.chunked(SqlChunk).forEach { dao.insertImportedSongs(it) }
            maps.chunked(SqlChunk).forEach { dao.insertImportedMaps(it) }

            var done = duplicates
            fresh.chunked(EventChunk).forEach { chunk ->
                dao.insertImportedEvents(chunk.map { Event(songId = plays[it].videoId, timestamp = fromMillis(stamps[it]), playTime = playTimes[it]) })
                done += chunk.size
                mutableState.value = TakeoutImportState.Running(done, plays.size)
            }
            playTimeBySong.forEach { (id, total) -> if (id in existingSongs) dao.addTotalPlayTime(id, total) }
            TakeoutImportState.Done(plays.size, fresh.size, duplicates, newSongs.size)
        }
    }

    private fun fromMillis(value: Long): LocalDateTime =
        LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(value), ZoneOffset.UTC)

    private fun localArtistId(name: String): String {
        val hash = MessageDigest.getInstance("SHA-1").digest(name.lowercase().toByteArray())
        return "takeout_" + hash.take(8).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val DuplicateWindowMs = 5 * 60_000L
        const val MinPlayMs = 30_000L
        const val MaxPlayMs = 5 * 60_000L
        const val DefaultPlayMs = 210_000L
        const val SqlChunk = 500
        const val EventChunk = 500
    }
}
