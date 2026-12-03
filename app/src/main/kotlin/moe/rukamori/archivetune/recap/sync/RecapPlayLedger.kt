/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.sync

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Event
import moe.rukamori.archivetune.db.entities.SongArtistMap
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.recap.SyncedPlay
import moe.rukamori.archivetune.recap.takeout.TakeoutPlay

internal data class InsertOutcome(val imported: Int, val duplicates: Int, val newSongs: Int)

/**
 * Single place that writes plays that did not originate in this app (Takeout files and plays received from the
 * account's cloud copy) into the local `event` table. A play is skipped when the same song already has an event
 * within [DuplicateWindowMs], so running the same input twice, or two devices merging each other, never duplicates.
 */
@Singleton
class RecapPlayLedger @Inject constructor(private val database: MusicDatabase) {

    /** Every YouTube Music play stored on this device, oldest first. */
    suspend fun export(): List<SyncedPlay> = database.recapDao.exportPlays()

    /** Adds the plays this device does not know yet and returns how many were new. */
    suspend fun merge(remote: List<SyncedPlay>): Int {
        if (remote.isEmpty()) return 0
        val sorted = remote.sortedBy { it.timestamp }
        val plays = sorted.map { TakeoutPlay(it.videoId, it.title, it.artist, it.channelId, Instant.EPOCH) }
        val stamps = LongArray(sorted.size) { sorted[it].timestamp }
        val playTimes = LongArray(sorted.size) { sorted[it].playTime.coerceAtLeast(1L) }
        return insert(plays, stamps, playTimes) { _, _ -> }.imported
    }

    /** [plays], [stamps] and [playTimes] are parallel arrays sorted by time and not empty. */
    internal suspend fun insert(
        plays: List<TakeoutPlay>,
        stamps: LongArray,
        playTimes: LongArray,
        onProgress: (done: Int, total: Int) -> Unit,
    ): InsertOutcome = database.withTransaction {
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
            onProgress(done, plays.size)
        }
        playTimeBySong.forEach { (id, total) -> if (id in existingSongs) dao.addTotalPlayTime(id, total) }
        InsertOutcome(fresh.size, duplicates, newSongs.size)
    }

    private fun fromMillis(value: Long): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(value), ZoneOffset.UTC)

    private fun localArtistId(name: String): String {
        val hash = MessageDigest.getInstance("SHA-1").digest(name.lowercase().toByteArray())
        return "takeout_" + hash.take(8).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val DuplicateWindowMs = 5 * 60_000L
        const val SqlChunk = 500
        const val EventChunk = 500
    }
}
