/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import moe.rukamori.archivetune.db.entities.ArtistEntity
import moe.rukamori.archivetune.db.entities.Event
import moe.rukamori.archivetune.db.entities.SongArtistMap
import moe.rukamori.archivetune.db.entities.SongEntity

private const val EligibleMusic = """
    s.isPodcast = 0 AND e.playTime > 0
    AND NOT EXISTS (
        SELECT 1 FROM song_artist_map blocked
        JOIN artist ON artist.id = blocked.artistId
        WHERE blocked.songId = s.id AND artist.blockedAt IS NOT NULL
    )
"""

private const val RecapPeriod = "e.timestamp >= :start AND e.timestamp < :end AND " + EligibleMusic

@Dao
interface RecapDao {
    @Query("SELECT MIN(e.timestamp) FROM event e JOIN song s ON s.id = e.songId WHERE " + EligibleMusic)
    suspend fun firstTimestamp(): Long?

    @Query("""
        SELECT COALESCE(SUM(e.playTime), 0) AS milliseconds,
               COUNT(*) AS plays, COUNT(DISTINCT s.id) AS tracks
        FROM event e JOIN song s ON s.id = e.songId WHERE
    """ + RecapPeriod)
    suspend fun totals(start: Long, end: Long): RecapTotalsRow

    @Query("""
        SELECT s.id, s.title, s.thumbnailUrl AS artwork,
               COALESCE((SELECT GROUP_CONCAT(artist.name, ', ')
                         FROM song_artist_map names JOIN artist ON artist.id = names.artistId
                         WHERE names.songId = s.id), '') AS subtitle,
               SUM(e.playTime) AS milliseconds, COUNT(*) AS plays
        FROM event e JOIN song s ON s.id = e.songId WHERE
    """ + RecapPeriod + " GROUP BY s.id ORDER BY milliseconds DESC, plays DESC, s.id ASC LIMIT 5")
    suspend fun songs(start: Long, end: Long): List<RecapRankedRow>

    @Query("""
        SELECT a.id, a.name AS title, '' AS subtitle, a.thumbnailUrl AS artwork,
               SUM(e.playTime) AS milliseconds, COUNT(*) AS plays
        FROM event e JOIN song s ON s.id = e.songId
        JOIN song_artist_map map ON map.songId = s.id JOIN artist a ON a.id = map.artistId
        WHERE
    """ + RecapPeriod + " GROUP BY a.id ORDER BY milliseconds DESC, plays DESC, a.id ASC LIMIT 5")
    suspend fun artists(start: Long, end: Long): List<RecapRankedRow>

    @Query("""
        SELECT CAST(strftime('%m', e.timestamp / 1000, 'unixepoch') AS INTEGER) AS month,
               a.id, a.name AS title, a.thumbnailUrl AS artwork,
               SUM(e.playTime) AS milliseconds, COUNT(*) AS plays
        FROM event e JOIN song s ON s.id = e.songId
        JOIN song_artist_map map ON map.songId = s.id JOIN artist a ON a.id = map.artistId
        WHERE
    """ + RecapPeriod + " GROUP BY month, a.id ORDER BY month, milliseconds DESC, plays DESC, a.id ASC")
    suspend fun monthlyArtists(start: Long, end: Long): List<RecapMonthlyArtistRow>

    @Query("""
        SELECT a.id, a.title, a.thumbnailUrl AS artwork,
               COALESCE((SELECT GROUP_CONCAT(artist.name, ', ')
                         FROM album_artist_map names JOIN artist ON artist.id = names.artistId
                         WHERE names.albumId = a.id), '') AS subtitle,
               SUM(e.playTime) AS milliseconds, COUNT(*) AS plays
        FROM event e JOIN song s ON s.id = e.songId
        JOIN song_album_map map ON map.songId = s.id JOIN album a ON a.id = map.albumId
        WHERE
    """ + RecapPeriod + """
        AND NOT EXISTS (
            SELECT 1 FROM album_artist_map blocked JOIN artist ON artist.id = blocked.artistId
            WHERE blocked.albumId = a.id AND artist.blockedAt IS NOT NULL
        )
        GROUP BY a.id ORDER BY milliseconds DESC, plays DESC, a.id ASC LIMIT 5
    """)
    suspend fun albums(start: Long, end: Long): List<RecapRankedRow>

    @Query("""
        SELECT strftime('%Y-%m-%d', e.timestamp / 1000, 'unixepoch') AS day,
               CAST(strftime('%H', e.timestamp / 1000, 'unixepoch') AS INTEGER) AS hour,
               SUM(e.playTime) AS milliseconds
        FROM event e JOIN song s ON s.id = e.songId WHERE
    """ + RecapPeriod + " GROUP BY day, hour ORDER BY day, hour")
    suspend fun dayHours(start: Long, end: Long): List<RecapDayHourRow>

    @Query("""
        SELECT s.id, s.title,
               COALESCE((SELECT GROUP_CONCAT(artist.name, ', ')
                         FROM song_artist_map names JOIN artist ON artist.id = names.artistId
                         WHERE names.songId = s.id), '') AS subtitle,
               SUM(e.playTime) AS milliseconds, COUNT(*) AS plays
        FROM event e JOIN song s ON s.id = e.songId WHERE
    """ + RecapPeriod + " GROUP BY s.id ORDER BY milliseconds DESC, plays DESC, s.id ASC LIMIT :limit")
    suspend fun topSongsForInsights(start: Long, end: Long, limit: Int): List<RecapInsightSongRow>

    @Query("""
        SELECT s.id AS videoId, s.title AS title, a.name AS artist, a.channelId AS channelId,
               e.timestamp AS timestamp, e.playTime AS playTime
        FROM event e JOIN song s ON s.id = e.songId
        LEFT JOIN song_artist_map m ON m.songId = s.id AND m.position = 0
        LEFT JOIN artist a ON a.id = m.artistId
        WHERE s.isPodcast = 0 AND e.playTime > 0 AND LENGTH(s.id) = 11
        ORDER BY e.timestamp ASC, s.id ASC
    """)
    suspend fun exportPlays(): List<SyncedPlay>

    @Query("SELECT songId, timestamp FROM event WHERE timestamp >= :start AND timestamp <= :end")
    suspend fun eventStamps(start: Long, end: Long): List<ImportedEventStamp>

    @Query("SELECT id FROM song WHERE id IN (:ids)")
    suspend fun existingSongIds(ids: List<String>): List<String>

    @Query("SELECT id, name FROM artist")
    suspend fun artistNames(): List<ImportedArtistName>

    @Query("SELECT id FROM artist WHERE id IN (:ids)")
    suspend fun existingArtistIds(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedSongs(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedArtists(artists: List<ArtistEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedMaps(maps: List<SongArtistMap>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImportedEvents(events: List<Event>)

    @Query("UPDATE song SET totalPlayTime = totalPlayTime + :milliseconds WHERE id = :songId")
    suspend fun addTotalPlayTime(songId: String, milliseconds: Long)
}
