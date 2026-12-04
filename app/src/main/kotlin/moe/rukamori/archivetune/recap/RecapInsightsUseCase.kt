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
import kotlinx.coroutines.sync.withLock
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
    private val store: RecapInsightsStore,
) {
    /** The saved AI text of [year] when there is one, otherwise a fresh answer that is saved if it came from the AI. */
    internal suspend operator fun invoke(year: Int): RecapInsights.Ready? = store.lock.withLock {
        store.load(year)?.let { return@withLock it }
        val result = generate(year)
        if (result != null && result.generatedByAi) store.save(year, result)
        result
    }

    /**
     * One more AI text for [year], different from [avoid]; nothing is saved until [choose]. Null when the AI is
     * unavailable or fails.
     */
    internal suspend fun fresh(year: Int, avoid: List<String>): RecapInsights.Ready? {
        val songs = loadSongs(year)
        if (songs.isEmpty()) return null
        val config = runCatching { settings.currentSettings() }.getOrNull() ?: return null
        if (config.validationStatus == AiApiValidationStatus.FAILED) return null
        val service = config.toServiceConfig()
        if (!service.canCallApi) return null
        return try {
            withTimeout(AiTimeoutMs) { askAi(service, year, songs, avoid) }
        } catch (cancelled: CancellationException) {
            if (cancelled !is kotlinx.coroutines.TimeoutCancellationException) throw cancelled
            null
        } catch (failure: Exception) {
            reportException(failure)
            null
        }
    }

    /** Replaces the saved text of [year] by the one the person picked. */
    internal suspend fun choose(year: Int, insights: RecapInsights.Ready) = store.lock.withLock { store.save(year, insights) }

    private suspend fun generate(year: Int): RecapInsights.Ready? {
        val songs = loadSongs(year)
        if (songs.isEmpty()) return null
        val config = runCatching { settings.currentSettings() }.getOrNull()
        var reason: String? = null
        if (config != null && config.validationStatus == AiApiValidationStatus.FAILED) {
            reason = "chave marcada como inválida nas configurações"
        } else if (config != null) {
            val service = config.toServiceConfig()
            if (service.canCallApi) {
                try {
                    return withTimeout(AiTimeoutMs) { askAi(service, year, songs) }
                } catch (cancelled: CancellationException) {
                    if (cancelled !is kotlinx.coroutines.TimeoutCancellationException) throw cancelled
                    reason = "sem resposta em ${AiTimeoutMs / 1000}s (${service.model.ifBlank { service.provider.name }})"
                } catch (failure: Exception) {
                    reportException(failure)
                    reason = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}".take(220)
                }
            }
        }
        return fallback(songs, reason)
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

    /** Models sometimes answer in plain text instead of JSON; one more try is enough to get a valid answer. */
    private suspend fun askAi(
        config: moe.rukamori.archivetune.ai.AiServiceConfig,
        year: Int,
        songs: List<RecapInsightSongRow>,
        avoid: List<String> = emptyList(),
    ): RecapInsights.Ready = try {
        askAiOnce(config, year, songs, avoid)
    } catch (invalid: org.json.JSONException) {
        askAiOnce(config, year, songs, avoid)
    } catch (invalid: IllegalArgumentException) {
        askAiOnce(config, year, songs, avoid)
    }

    private suspend fun askAiOnce(
        config: moe.rukamori.archivetune.ai.AiServiceConfig,
        year: Int,
        songs: List<RecapInsightSongRow>,
        avoid: List<String> = emptyList(),
    ): RecapInsights.Ready {
        val language = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH).ifBlank { "English" }
        val payload = JSONObject().put("year", year).put("alreadyUsed", JSONArray(avoid)).put(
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
                You are a witty friend roasting one listener's "year in music" using only their most played songs.
                Tone: light, funny and affectionately sarcastic, like a stand-up comedian who likes the person. Teasing is about habits (repeats, obsessions, taste swings), never about the person's body, identity, health or beliefs. Never cruel.
                Write every text value in $language, in natural everyday spoken style with slang that fits $language. Never leave English words in a non-English answer.
                Never mention any music or streaming service, app, platform or company (such as Spotify, Apple Music, Deezer, YouTube, Tidal, Amazon or this app itself). The only names allowed are the artists and songs given.
                Return JSON only, in this shape:
                {"profile":"...","analysis":"...","moods":[{"label":"...","percent":0}]}
                "alreadyUsed" lists texts already shown to this listener: use a completely different joke angle and different wording from all of them.
                - "profile": two or three short sentences with one clear joke or sarcastic punchline that uses the real top song titles or artists and the play counts. Do not start with a generic comparison.
                - "analysis": two or three short sentences, funny and sarcastic, about the mood, era and style of the songs and about how much they were repeated.
                - "moods": exactly four entries with short funny labels, percent values between 0 and 100 describing how much each mood (for example energy, nostalgia, melancholy, joy) shows in the songs.
                Use only the data given. Do not invent facts about the person beyond what the songs and play counts suggest. No markdown, no text outside the JSON.
            """.trimIndent(),
            userPrompt = payload.toString(),
            temperature = if (avoid.isEmpty()) 0.7 else 1.0,
            maxTokens = 2000,
            jsonOutput = true,
        )
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) throw org.json.JSONException("resposta da IA sem JSON")
        val json = JSONObject(answer.substring(start, end + 1))
        val profile = json.optString("profile").trim()
        val analysis = json.optString("analysis").trim()
        require(profile.isNotEmpty() && analysis.isNotEmpty()) { "resposta da IA sem texto válido" }
        require(!BlockedNames.containsMatchIn("$profile $analysis")) { "resposta da IA citou outro serviço de música" }
        val moods = json.optJSONArray("moods")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val mood = array.optJSONObject(index) ?: return@mapNotNull null
                val label = mood.optString("label").trim().takeIf { it.isNotEmpty() && !BlockedNames.containsMatchIn(it) } ?: return@mapNotNull null
                RecapMood(label, mood.optInt("percent", 0).coerceIn(0, 100))
            }.take(4)
        }.orEmpty()
        return RecapInsights.Ready(profile, analysis, ImmutableList.copyOf(moods), generatedByAi = true)
    }

    private fun fallback(songs: List<RecapInsightSongRow>, reason: String?): RecapInsights.Ready {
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
            failureReason = reason,
        )
    }

    private companion object {
        const val TopSongCount = 10
        const val AiTimeoutMs = 60_000L
        /** Other music services must never show up in the text, whatever the model writes. */
        val BlockedNames = Regex("spotify|deezer|apple\\s*music|youtube|you\\s*tube|tidal|soundcloud|amazon|napster|itunes|shazam|last\\.?fm", RegexOption.IGNORE_CASE)
    }
}
