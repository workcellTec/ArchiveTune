/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.ai.AiIntegrationSettingsRepository
import moe.rukamori.archivetune.ai.AiTextService
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.LyricsEntity
import org.json.JSONObject
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

class SongContextUnavailableException : Exception("AI provider is not configured")

/**
 * "Sobre a música": a short AI explanation of what a song is about. Each text is generated once and
 * kept on the device, so opening it again is instant and costs nothing.
 */
@Singleton
class SongContextRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val aiSettings: AiIntegrationSettingsRepository,
    ) {
        private val file = File(context.filesDir, "song_context.json")
        private val mutex = Mutex()
        private var cache: JSONObject? = null

        suspend fun cached(mediaId: String): String? = mutex.withLock { load().optString(mediaId).takeIf { it.isNotBlank() } }

        suspend fun isAiAvailable(): Boolean {
            val settings = aiSettings.currentSettings()
            return settings.toServiceConfig().canCallApi && settings.validationStatus != AiApiValidationStatus.FAILED
        }

        /** Returns the saved text, or asks the AI once. Throws [SongContextUnavailableException] without an AI key. */
        suspend fun explain(
            mediaId: String,
            title: String,
            artist: String,
        ): String {
            cached(mediaId)?.let { return it }
            if (!isAiAvailable()) throw SongContextUnavailableException()
            val lyrics =
                database
                    .lyrics(mediaId)
                    .first()
                    ?.lyrics
                    ?.takeIf { it != LyricsEntity.LYRICS_NOT_FOUND }
                    ?.let { LyricsUtils.displayLyricsText(it) }
                    .orEmpty()
                    .take(MAX_LYRICS_CHARS)
            val language = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH).ifBlank { "Portuguese" }
            val answer =
                AiTextService
                    .complete(
                        config = aiSettings.currentSettings().toServiceConfig(),
                        systemPrompt =
                            """
                            You explain songs to a curious listener, like a friend who knows music.
                            Write in $language, in plain everyday words, 3 or 4 short sentences, at most 70 words.
                            Say what the song is about and give one simple, interesting interpretation. If the meaning is open, say so.
                            Use your own words: never quote the lyrics, not even one full line.
                            Do not invent facts about the artist or the song's history; if you are not sure about a fact, leave it out.
                            No title, no markdown, no lists, no emoji. Plain text only.
                            """.trimIndent(),
                        userPrompt =
                            JSONObject()
                                .put("title", title)
                                .put("artist", artist)
                                .put("lyrics", lyrics)
                                .toString(),
                        temperature = 0.6,
                        maxTokens = 600,
                    ).trim()
                    .removeSurrounding("\"")
            require(answer.isNotBlank()) { "empty answer" }
            mutex.withLock {
                val json = load()
                json.put(mediaId, answer)
                // Keeps the file small: the oldest entries go first.
                while (json.length() > MAX_ENTRIES) json.remove(json.keys().next())
                withContext(Dispatchers.IO) { file.writeText(json.toString()) }
            }
            return answer
        }

        private suspend fun load(): JSONObject =
            cache ?: withContext(Dispatchers.IO) {
                runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
            }.also { cache = it }

        private companion object {
            const val MAX_ENTRIES = 500
            const val MAX_LYRICS_CHARS = 4_000
        }
    }
