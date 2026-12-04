/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap

import androidx.compose.runtime.Immutable
import com.google.common.collect.ImmutableList
import java.time.LocalDate

enum class RecapEntryKind { SONG, ARTIST, ALBUM }

enum class RecapChapter { INTRO, TIME, TRACK, SONGS, ARTISTS, ALBUMS, MONTHS, HABITS, PROFILE, ANALYSIS, SUMMARY, END }

@Immutable
data class RecapEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val artwork: String?,
    val milliseconds: Long,
    val plays: Long,
    val kind: RecapEntryKind,
)

@Immutable
data class RecapMonth(
    val month: Int,
    val milliseconds: Long,
    val available: Boolean,
    val artist: RecapEntry? = null,
)

@Immutable
data class RecapHabits(
    val activeDays: Int,
    val longestStreak: Int,
    val busiestMonth: Int?,
    val weekday: Int?,
    val hour: Int?,
)

@Immutable
data class RecapData(
    val year: Int,
    val month: Int?,
    val throughDate: LocalDate,
    val milliseconds: Long,
    val plays: Long,
    val distinctTracks: Long,
    val songs: ImmutableList<RecapEntry>,
    val artists: ImmutableList<RecapEntry>,
    val albums: ImmutableList<RecapEntry>,
    val months: ImmutableList<RecapMonth>,
    val habits: RecapHabits,
    val chapters: ImmutableList<RecapChapter>,
)

@Immutable
data class RecapSelection(
    val year: Int,
    val years: ImmutableList<Int>,
    val story: Boolean = false,
    val chapter: RecapChapter = RecapChapter.INTRO,
    val month: Int? = null,
    val yearPickerOpen: Boolean = false,
    val sharing: Boolean = false,
    val actionMessage: Int? = null,
    val playback: RecapPlayback = RecapPlayback(),
    val soundtrackStarting: Boolean = false,
    val soundtrackFailed: Boolean = false,
    val insights: RecapInsights = RecapInsights.Idle,
    val choices: RecapChoices = RecapChoices.Closed,
)

@Immutable
data class RecapMood(val label: String, val percent: Int)

/** The "pick one of three texts" dialog of the profile slide. */
@Immutable
sealed interface RecapChoices {
    data object Closed : RecapChoices
    data object Loading : RecapChoices
    data class Open(val options: ImmutableList<RecapInsights.Ready>) : RecapChoices
}

@Immutable
sealed interface RecapInsights {
    data object Idle : RecapInsights
    data object Loading : RecapInsights

    /** [profile] is the three-sentence profile, [analysis] the short song analysis; [generatedByAi] false = local fallback. */
    data class Ready(
        val profile: String,
        val analysis: String,
        val moods: ImmutableList<RecapMood>,
        val generatedByAi: Boolean,
        /** Why the AI text is missing when [generatedByAi] is false; null when no provider is set up. */
        val failureReason: String? = null,
    ) : RecapInsights
}

@Immutable
data class RecapPlayback(
    val available: Boolean = false,
    val currentId: String? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val muted: Boolean = false,
    val failed: Boolean = false,
    val recapQueue: Boolean = false,
)

sealed interface RecapMonthState {
    data object Loading : RecapMonthState
    @Immutable data class Success(val data: RecapData) : RecapMonthState
    data object Empty : RecapMonthState
    @Immutable data class Error(val messageRes: Int) : RecapMonthState
}

data class RecapTotalsRow(val milliseconds: Long, val plays: Long, val tracks: Long)

data class RecapRankedRow(
    val id: String,
    val title: String,
    val subtitle: String,
    val artwork: String?,
    val milliseconds: Long,
    val plays: Long,
)

data class RecapInsightSongRow(
    val id: String,
    val title: String,
    val subtitle: String,
    val milliseconds: Long,
    val plays: Long,
)

/** One play as it travels between devices through the account's cloud copy. [timestamp] uses the same basis as `event.timestamp`. */
data class SyncedPlay(
    val videoId: String,
    val title: String,
    val artist: String?,
    val channelId: String?,
    val timestamp: Long,
    val playTime: Long,
)

data class ImportedEventStamp(val songId: String, val timestamp: Long)

data class ImportedArtistName(val id: String, val name: String)

data class RecapDayHourRow(val day: String, val hour: Int, val milliseconds: Long)

data class RecapMonthlyArtistRow(
    val month: Int,
    val id: String,
    val title: String,
    val artwork: String?,
    val milliseconds: Long,
    val plays: Long,
)

internal data class RecapSnapshot(
    val firstTimestamp: Long?,
    val totals: RecapTotalsRow,
    val songs: List<RecapRankedRow>,
    val artists: List<RecapRankedRow>,
    val albums: List<RecapRankedRow>,
    val dayHours: List<RecapDayHourRow>,
    val monthlyArtists: List<RecapMonthlyArtistRow>,
)

internal data class RecapResult(val data: RecapData, val years: ImmutableList<Int>)
