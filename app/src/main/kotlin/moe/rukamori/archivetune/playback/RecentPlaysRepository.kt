/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.models.MediaMetadata
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class RecentPlay(
    val songId: String,
    val playedAt: Long,
)

data class RecentPlayItem(
    val play: RecentPlay,
    val song: Song,
)

/**
 * "Tocadas recentemente": every song that started playing, in order, whether it was picked by hand,
 * played as next or reached on its own. A song played twice in a row (repeat one) counts once; played
 * again later it shows again. Only the last [MAX_ENTRIES] are kept, on the device.
 *
 * The listening history used by the recap and the stats is separate and still needs the minimum
 * listening time, so a skipped song never counts there.
 */
@Singleton
class RecentPlaysRepository
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val database: MusicDatabase,
    ) {
        private val file = File(context.filesDir, "recent_plays.json")
        private val mutex = Mutex()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val mutableEntries = MutableStateFlow<List<RecentPlay>>(emptyList())
        val entries: StateFlow<List<RecentPlay>> = mutableEntries.asStateFlow()

        init {
            scope.launch { mutex.withLock { mutableEntries.value = loadOrSeed() } }
        }

        /** Newest first, with the song details; songs missing from the database are left out. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observe(limit: Int = MAX_ENTRIES): Flow<List<RecentPlayItem>> =
            entries.flatMapLatest { plays ->
                val shown = plays.take(limit)
                if (shown.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    database.songsByIds(shown.map { it.songId }.distinct()).map { songs ->
                        val byId = songs.associateBy { it.id }
                        shown.mapNotNull { play -> byId[play.songId]?.let { RecentPlayItem(play, it) } }
                    }
                }
            }

        suspend fun record(media: MediaMetadata) {
            withContext(Dispatchers.IO) {
                // The list shows songs from the database, so a song played from a search is saved first.
                runCatching { database.withTransaction { if (song(media.id).first() == null) insert(media) } }
                    .onFailure { Timber.tag(TAG).w(it, "Could not save the song") }
                mutex.withLock {
                    val now = System.currentTimeMillis()
                    val current = mutableEntries.value
                    val updated =
                        if (current.firstOrNull()?.songId == media.id) {
                            listOf(RecentPlay(media.id, now)) + current.drop(1)
                        } else {
                            (listOf(RecentPlay(media.id, now)) + current).take(MAX_ENTRIES)
                        }
                    mutableEntries.value = updated
                    save(updated)
                }
            }
        }

        private suspend fun loadOrSeed(): List<RecentPlay> {
            if (file.exists()) {
                return runCatching {
                    val array = JSONArray(file.readText())
                    (0 until array.length()).map { index ->
                        val item = array.getJSONObject(index)
                        RecentPlay(item.getString("id"), item.getLong("t"))
                    }
                }.getOrElse { error ->
                    Timber.tag(TAG).w(error, "Recent plays file unreadable")
                    emptyList()
                }
            }
            // First run after the update: start from the listening history so the list is not empty.
            val seeded =
                runCatching {
                    database.events(MAX_ENTRIES, 0).map { event ->
                        RecentPlay(
                            songId = event.event.songId,
                            playedAt = event.event.timestamp.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                        )
                    }
                }.getOrDefault(emptyList())
            save(seeded)
            return seeded
        }

        private fun save(plays: List<RecentPlay>) {
            runCatching {
                val array = JSONArray()
                plays.forEach { array.put(JSONObject().put("id", it.songId).put("t", it.playedAt)) }
                file.writeText(array.toString())
            }.onFailure { Timber.tag(TAG).w(it, "Could not save recent plays") }
        }

        companion object {
            const val MAX_ENTRIES = 100
            private const val TAG = "RecentPlays"
        }
    }
