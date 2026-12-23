/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.ai.AiServiceException
import moe.rukamori.archivetune.lyrics.SongContextRepository
import moe.rukamori.archivetune.lyrics.SongContextUnavailableException
import moe.rukamori.archivetune.lyrics.translation.AutoTranslationResult
import moe.rukamori.archivetune.lyrics.translation.LyricsTranslationService
import moe.rukamori.archivetune.models.MediaMetadata
import timber.log.Timber
import javax.inject.Inject

/** Where the background translation of the song on screen stands. */
sealed interface AutoTranslationState {
    data object Idle : AutoTranslationState

    data class Working(
        val mediaId: String,
    ) : AutoTranslationState

    data class AlreadyInLanguage(
        val mediaId: String,
    ) : AutoTranslationState

    data class Failed(
        val mediaId: String,
        val providerBusy: Boolean,
    ) : AutoTranslationState
}

sealed interface SongContextState {
    data object Hidden : SongContextState

    data class Loading(
        val title: String,
        val artist: String,
    ) : SongContextState

    data class Ready(
        val title: String,
        val artist: String,
        val text: String,
    ) : SongContextState

    data class NeedsAiKey(
        val title: String,
        val artist: String,
    ) : SongContextState

    data class Failed(
        val song: MediaMetadata,
        val providerBusy: Boolean,
    ) : SongContextState
}

@HiltViewModel
class LyricsExtrasViewModel
    @Inject
    constructor(
        private val translationService: LyricsTranslationService,
        private val songContextRepository: SongContextRepository,
    ) : ViewModel() {
        private val mutableTranslation = MutableStateFlow<AutoTranslationState>(AutoTranslationState.Idle)
        val translation: StateFlow<AutoTranslationState> = mutableTranslation.asStateFlow()

        private val mutableContext = MutableStateFlow<SongContextState>(SongContextState.Hidden)
        val songContext: StateFlow<SongContextState> = mutableContext.asStateFlow()

        private var translationJob: Job? = null
        private var translationKey: String? = null
        private var contextJob: Job? = null

        /** Songs already sent for translation in this session, so a song is never translated twice in a row. */
        private val attempted = HashSet<String>()

        /**
         * Translates the song on screen once. Called again for the same lyrics it does nothing, so a failure
         * is not retried in a loop; a new song (or new lyrics) cancels the old work and starts again.
         */
        fun ensureTranslated(
            song: MediaMetadata,
            rawLyrics: String,
        ) {
            val key = song.id + ":" + rawLyrics.hashCode()
            if (key == translationKey) return
            if (song.id in attempted && mutableTranslation.value !is AutoTranslationState.Failed) return
            translationKey = key
            attempted += song.id
            translationJob?.cancel()
            mutableTranslation.value = AutoTranslationState.Working(song.id)
            translationJob =
                viewModelScope.launch {
                    val result =
                        try {
                            translationService.autoTranslate(
                                mediaId = song.id,
                                title = song.title,
                                artist = song.artists.joinToString(", ") { it.name },
                                lyrics = rawLyrics,
                            )
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Timber.tag(TAG).w(error, "Automatic lyrics translation failed")
                            AutoTranslationResult.Failed(providerBusy = false)
                        }
                    mutableTranslation.value =
                        when (result) {
                            // The saved lyrics now carry the translation; the screen shows it from there.
                            is AutoTranslationResult.Translated -> AutoTranslationState.Idle
                            AutoTranslationResult.AlreadyInLanguage -> AutoTranslationState.AlreadyInLanguage(song.id)
                            is AutoTranslationResult.Failed -> AutoTranslationState.Failed(song.id, result.providerBusy)
                        }
                }
        }

        /** Nothing to translate (translation off, already translated, or no lyrics). */
        fun clearTranslation() {
            translationJob?.cancel()
            translationJob = null
            translationKey = null
            mutableTranslation.value = AutoTranslationState.Idle
        }

        /** The Translate button tapped again after a failure: forget the attempt so it runs once more. */
        fun retryTranslation() {
            translationKey = null
            (mutableTranslation.value as? AutoTranslationState.Failed)?.let { attempted -= it.mediaId }
        }

        fun showSongContext(song: MediaMetadata) {
            val artist = song.artists.joinToString(", ") { it.name }
            contextJob?.cancel()
            mutableContext.value = SongContextState.Loading(song.title, artist)
            contextJob =
                viewModelScope.launch {
                    mutableContext.value =
                        try {
                            SongContextState.Ready(song.title, artist, songContextRepository.explain(song.id, song.title, artist))
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: SongContextUnavailableException) {
                            SongContextState.NeedsAiKey(song.title, artist)
                        } catch (error: Exception) {
                            Timber.tag(TAG).w(error, "Song context failed")
                            SongContextState.Failed(song, error is AiServiceException && error.isProviderBusy)
                        }
                }
        }

        fun hideSongContext() {
            contextJob?.cancel()
            mutableContext.value = SongContextState.Hidden
        }

        private companion object {
            const val TAG = "LyricsExtras"
        }
    }
