/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap

import android.content.Context
import com.google.common.collect.ImmutableList
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ai.AiIntegrationSettingsRepository
import moe.rukamori.archivetune.ai.AiTextService
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.utils.reportException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds the "profile" and "sound analysis" slides from the year's most played songs.
 * Only aggregate data (title, artist, play count) is sent to the AI provider; with no provider,
 * a failed call or an unparsable answer a local template is used instead.
 */
class RecapInsightsUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: MusicDatabase,
    private val settings: AiIntegrationSettingsRepository,
) {
    internal suspend operator fun invoke(year: Int): RecapInsights.Ready? {
        val songs = loadSongs(year)
        if (songs.isEmpty()) return null
        val config = runCatching { settings.currentSettings() }.getOrNull()
        if (config != null && config.validationStatus != AiApiValidationStatus.FAILED) {
            val service = config.toServiceConfig()
            if (service.canCallApi) {
                try {
                    return withTimeout(AiTimeoutMs) { askAi(service, year, songs) }
                } catch (cancelled: CancellationException) {
                    if (cancelled !is kotlinx.coroutines.TimeoutCancellationException) throw cancelled
                } catch (failure: Exception) {
                    reportException(failure)
                }
            }
        }
        return fallback(songs)
    }

    private suspend fun loadSongs(year: Int): List<RecapInsightSongRow> = withContext(Dispatchers.IO) {
        val start = LocalDate.of(year, 1, 1).atStartOfDay()
        val end = minOf(start.plusYears(1), LocalDateTime.now())
        database.recapDao.topSongsForInsights(
            start.toInstant(ZoneOffset.UTC).toEpochMilli(),
            end.toInstant(ZoneOffset.UTC).toEpochMilli() + 1L,
            TopSongCount,
        )
    }

    private suspend fun askAi(
        config: moe.rukamori.archivetune.ai.AiServiceConfig,
        year: Int,
        songs: List<RecapInsightSongRow>,
    ): RecapInsights.Ready {
        val language = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH).ifBlank { "English" }
        val openers = if (Locale.getDefault().language == "pt") "\"Você é como …\"" else "\"You are like …\""
        val payload = JSONObject().put("year", year).put(
            "topSongs",
            JSONArray().apply {
                songs.forEachIndexed { index, song ->
                    put(JSONObject().put("rank", index + 1).put("title", song.title).put("artist", song.subtitle).put("plays", song.plays))
                }
            },
        )
        val answer = AiTextService.complete(
            config = config,
            systemPrompt = """
                You write a playful, warm "year in music" reading for one listener from their most played songs.
                Write every text value in $language.
                Return JSON only, with this shape:
                {"profile":"...","analysis":"...","moods":[{"label":"...","percent":0}]}
                - "profile": exactly three short sentences, entirely in $language. Sentence 1 compares the listener to a vivid personality image, opening with: $openers. Sentence 2 says what the listener likes, based on the songs. Sentence 3 starts with the $language equivalent of "but in the end you always" and reveals something the top songs share. Never leave English words in a non-English answer.
                - "analysis": two or three sentences about the mood, era and style of the songs.
                - "moods": exactly four entries, percent values between 0 and 100 describing how much each mood (for example energy, nostalgia, melancholy, joy) shows in the songs.
                Do not invent facts about the person beyond what the songs suggest. No markdown, no text outside the JSON.
            """.trimIndent(),
            userPrompt = payload.toString(),
            temperature = 0.7,
            maxTokens = 700,
        )
        val json = JSONObject(answer.substringAfter('{').substringBeforeLast('}').let { "{$it}" })
        val profile = json.getString("profile").trim()
        val analysis = json.getString("analysis").trim()
        require(profile.isNotEmpty() && analysis.isNotEmpty())
        val moods = json.optJSONArray("moods")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val label = item.optString("label").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                RecapMood(label, item.optInt("percent", 0).coerceIn(0, 100))
            }.take(4)
        }.orEmpty()
        return RecapInsights.Ready(profile, analysis, ImmutableList.copyOf(moods), generatedByAi = true)
    }

    private fun fallback(songs: List<RecapInsightSongRow>): RecapInsights.Ready {
        val first = songs[0]
        val second = songs.getOrNull(1) ?: first
        val third = songs.getOrNull(2) ?: second
        val artists = songs.map { it.subtitle.substringBefore(',').trim() }.filter { it.isNotEmpty() }.distinct()
        val lead = artists.getOrNull(0) ?: first.title
        val next = artists.getOrNull(1) ?: second.title
        return RecapInsights.Ready(
            profile = context.getString(R.string.recap_fallback_profile, lead, next, first.title),
            analysis = context.getString(R.string.recap_fallback_analysis, first.title, second.title, third.title),
            moods = ImmutableList.of(),
            generatedByAi = false,
        )
    }

    private companion object {
        const val TopSongCount = 10
        const val AiTimeoutMs = 45_000L
    }
}
