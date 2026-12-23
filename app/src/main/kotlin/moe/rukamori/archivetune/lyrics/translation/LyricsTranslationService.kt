/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.lyrics.translation

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.ai.AiIntegrationSettingsRepository
import moe.rukamori.archivetune.ai.AiLyricsSongContext
import moe.rukamori.archivetune.ai.AiLyricsTranslator
import moe.rukamori.archivetune.ai.AiServiceException
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.TranslatorTargetLangKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.lyrics.LyricsUtils
import moe.rukamori.archivetune.utils.dataStore
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AutoTranslationResult {
    /** The translation was saved with the lyrics; [byAi] is false when the free translator was used. */
    data class Translated(
        val byAi: Boolean,
    ) : AutoTranslationResult

    /** The lyrics are already in the target language, so nothing was requested. */
    data object AlreadyInLanguage : AutoTranslationResult

    data class Failed(
        val providerBusy: Boolean,
    ) : AutoTranslationResult
}

/**
 * One place that translates and stores lyrics, shared by the Translate button (one tap, no dialog),
 * the advanced translation dialog and the share video. A translation is saved with the song's lyrics,
 * so each song is translated once.
 */
@Singleton
class LyricsTranslationService
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val aiSettings: AiIntegrationSettingsRepository,
        private val translateLyricsUseCase: TranslateLyricsUseCase,
    ) {
        /** The language chosen in the translation options, or the phone's language. */
        suspend fun targetLanguage(): String =
            context.dataStore.data
                .first()[TranslatorTargetLangKey]
                ?.takeIf { it.isNotBlank() }
                ?: defaultTargetLanguage()

        suspend fun isAiAvailable(): Boolean {
            val settings = aiSettings.currentSettings()
            return settings.toServiceConfig().canCallApi && settings.validationStatus != AiApiValidationStatus.FAILED
        }

        /**
         * Translates with the configured AI and saves the result. Throws when the AI call fails.
         * Returns false when the answer had no usable lyrics.
         */
        suspend fun translateWithAi(
            mediaId: String,
            title: String,
            artist: String,
            lyrics: String,
            targetLanguage: String,
        ): Boolean =
            withContext(Dispatchers.IO) {
                val settings = aiSettings.currentSettings()
                val translated =
                    AiLyricsTranslator().translate(
                        config = settings.toServiceConfig(),
                        lyrics = lyrics,
                        targetLanguage = targetLanguage.ifBlank { "ENGLISH" },
                        song = AiLyricsSongContext(title = title, artist = artist),
                        customPrompt = settings.customPrompt,
                    )
                val usable =
                    LyricsUtils
                        .normalizeLyricsText(translated)
                        .takeIf(LyricsUtils::hasMeaningfulLyricsContent)
                        ?: return@withContext false
                database.query {
                    replaceLyricsKeepingProvider(
                        id = mediaId,
                        lyrics = usable,
                        source = LyricsEntity.Source.AI_TRANSLATION.value,
                    )
                }
                true
            }

        /**
         * Background translation for the Translate button: skips lyrics already in the target language,
         * uses the AI when configured and falls back to the free translator when the AI fails.
         */
        suspend fun autoTranslate(
            mediaId: String,
            title: String,
            artist: String,
            lyrics: String,
        ): AutoTranslationResult {
            if (lyricsHaveTranslation(lyrics)) return AutoTranslationResult.Translated(byAi = false)
            val target = targetLanguage()
            if (LyricsLanguageGuess.isProbablyIn(target, lyrics)) return AutoTranslationResult.AlreadyInLanguage
            var aiBusy = false
            if (isAiAvailable()) {
                try {
                    if (translateWithAi(mediaId, title, artist, lyrics, target)) {
                        return AutoTranslationResult.Translated(byAi = true)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    aiBusy = e is AiServiceException && e.isProviderBusy
                    Timber.tag(TAG).w(e, "AI lyrics translation failed, trying the free translator")
                }
            }
            return try {
                when (translateLyricsUseCase(mediaId = mediaId, lyrics = lyrics, targetLanguage = target)) {
                    TranslateLyricsResult.Success -> AutoTranslationResult.Translated(byAi = false)
                    else -> AutoTranslationResult.Failed(providerBusy = aiBusy)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Free lyrics translation failed")
                AutoTranslationResult.Failed(providerBusy = aiBusy)
            }
        }

        private companion object {
            const val TAG = "LyricsTranslation"

            fun defaultTargetLanguage(): String =
                Locale
                    .getDefault()
                    .getDisplayLanguage(Locale.ENGLISH)
                    .uppercase(Locale.US)
                    .replace(' ', '_')
                    .ifBlank { "PORTUGUESE" }
        }
    }

/** True when the saved lyrics already carry a translation line (from the AI or the free translator). */
fun lyricsHaveTranslation(rawLyrics: String): Boolean =
    runCatching {
        val entries = if (LyricsUtils.isTtml(rawLyrics)) LyricsUtils.parseTtml(rawLyrics) else LyricsUtils.parseLyrics(rawLyrics)
        entries.any { LyricsUtils.providedTranslationTextForEntry(it) != null }
    }.getOrDefault(false)

/** Cheap word-count guess, only used to avoid translating songs that are already in Portuguese. */
internal object LyricsLanguageGuess {
    private val WordRegex = Regex("""[\p{L}']+""")

    private val Portuguese =
        setOf(
            "não", "você", "voce", "pra", "meu", "minha", "com", "uma", "está", "esta", "coração", "também",
            "então", "nós", "ele", "ela", "isso", "aqui", "quando", "sem", "mais", "vou", "tô", "tá", "vai",
            "seu", "sua", "eu", "é", "do", "da", "dos", "das", "os", "um", "mas", "saudade", "agora", "gente",
            "sempre", "nunca", "fazer", "tudo", "muito", "pelo", "pela", "teu", "tua", "estou", "sou", "ao",
        )
    private val Spanish =
        setOf(
            "y", "el", "yo", "tú", "pero", "eres", "quiero", "mi", "muy", "corazón", "contigo", "estoy",
            "soy", "los", "las", "una", "del", "como", "porque", "siempre", "nunca", "ahora", "también",
        )
    private val English =
        setOf(
            "the", "you", "i", "and", "to", "my", "me", "is", "it", "in", "of", "that", "your", "love",
            "don't", "i'm", "be", "we", "on", "all", "for", "this", "baby", "oh", "know", "with", "what",
        )

    fun isProbablyIn(
        targetLanguage: String,
        lyrics: String,
    ): Boolean {
        if (!targetLanguage.uppercase(Locale.US).startsWith("PORTUGUESE")) return false
        val text = LyricsUtils.displayLyricsText(lyrics).ifBlank { lyrics }
        val words = WordRegex.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
        if (words.size < 12) return false
        val pt = words.count { it in Portuguese }
        val others = words.count { it in English } + words.count { it in Spanish && it !in Portuguese }
        return pt >= 8 && pt > others * 2
    }
}
