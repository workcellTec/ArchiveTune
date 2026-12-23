/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.MediaSource
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.db.entities.needsRemoteFetch
import moe.rukamori.archivetune.lyrics.LyricsHelper
import moe.rukamori.archivetune.lyrics.translation.StandardLyricsTranslationRepository
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.share.ShareLine
import moe.rukamori.archivetune.share.VideoShareExporter
import moe.rukamori.archivetune.share.VideoShareScene
import moe.rukamori.archivetune.share.VideoShareStyle
import moe.rukamori.archivetune.share.parseShareLines
import moe.rukamori.archivetune.ui.utils.resize
import timber.log.Timber
import java.io.File
import java.util.Locale
import javax.inject.Inject

/** Why the clip editor has no lines to show. */
enum class ShareLyricsProblem {
    /** The lyrics could not be fetched (no internet or the providers failed): worth trying again. */
    FETCH_FAILED,

    /** No provider has lyrics for this song. */
    NOT_FOUND,

    /** There are lyrics, but without timings, so they cannot follow the music in a video. */
    NOT_SYNCED,
}

data class ShareVideoUiState(
    val loading: Boolean = true,
    /** True while the lyrics are being fetched for a song that had none saved yet. */
    val fetchingLyrics: Boolean = false,
    val lyricsProblem: ShareLyricsProblem? = null,
    val lines: List<ShareLine> = emptyList(),
    val cover: Bitmap? = null,
    val first: Int = 0,
    val last: Int = 0,
    val style: VideoShareStyle = VideoShareStyle.FULL_COVER,
    val showTranslation: Boolean = true,
    /** With the translation on, the translated line is the big one and the original line can show under it. */
    val showOriginal: Boolean = true,
    val translations: Map<Int, String> = emptyMap(),
    val translating: Boolean = false,
    val translationFailed: Boolean = false,
    val exportProgress: Int? = null,
    val video: File? = null,
    val exportError: String? = null,
) {
    val clipStartMs: Long
        get() = lines.getOrNull(first)?.let { (it.startMs - CLIP_PADDING_MS).coerceAtLeast(0L) } ?: 0L

    val clipEndMs: Long
        get() {
            val end = lines.getOrNull(last)?.let { it.endMs + CLIP_PADDING_MS } ?: 0L
            return end.coerceIn(clipStartMs + MIN_CLIP_MS, clipStartMs + MAX_CLIP_MS)
        }

    val translatedLines: List<ShareLine>
        get() = lines.mapIndexed { index, line -> line.copy(translation = line.translation ?: translations[index]) }

    val selectedLines: List<ShareLine>
        get() = if (lines.isEmpty()) emptyList() else translatedLines.subList(first, last + 1)

    companion object {
        const val CLIP_PADDING_MS = 250L
        const val MIN_CLIP_MS = 3_000L
        const val MAX_CLIP_MS = 30_000L
    }
}

@HiltViewModel
class ShareVideoViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val translationRepository: StandardLyricsTranslationRepository,
        private val lyricsHelper: LyricsHelper,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(ShareVideoUiState())
        val state = mutableState.asStateFlow()

        private var loadJob: Job? = null
        private var translationJob: Job? = null
        private var exportJob: Job? = null

        fun open(
            song: MediaMetadata,
            positionMs: Long,
        ) {
            close()
            loadJob =
                viewModelScope.launch {
                    val coverJob = async { loadCover(song.thumbnailUrl) }
                    val (rawLyrics, problem) = lyricsFor(song)
                    val lines = withContext(Dispatchers.Default) { parseShareLines(rawLyrics) }
                    val cover = coverJob.await()
                    val first = lines.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)
                    var last = first
                    while (last + 1 <= lines.lastIndex && lines[last + 1].endMs - lines[first].startMs <= DEFAULT_CLIP_MS) last++
                    mutableState.update {
                        it.copy(
                            loading = false,
                            fetchingLyrics = false,
                            lyricsProblem = if (lines.isEmpty()) problem ?: ShareLyricsProblem.NOT_SYNCED else null,
                            lines = lines,
                            cover = cover,
                            first = first,
                            last = last,
                        )
                    }
                    translateSelection()
                }
        }

        /** Saved lyrics, or lyrics fetched now when the song has none yet (the share screen shows "Buscando a letra"). */
        private suspend fun lyricsFor(song: MediaMetadata): Pair<String?, ShareLyricsProblem?> {
            val saved = database.lyrics(song.id).first()
            if (!saved.needsRemoteFetch()) {
                return if (saved?.lyrics == LyricsEntity.LYRICS_NOT_FOUND) null to ShareLyricsProblem.NOT_FOUND else saved?.lyrics to null
            }
            mutableState.update { it.copy(fetchingLyrics = true) }
            val fetched =
                try {
                    withTimeoutOrNull(LYRICS_TIMEOUT_MS) { lyricsHelper.getLyrics(song) }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Timber.tag(TAG).w(error, "Lyrics fetch for the video failed")
                    null
                }
            if (fetched == null || !fetched.isConclusive) {
                // A stale copy is still better than nothing.
                return saved?.lyrics?.takeIf { it != LyricsEntity.LYRICS_NOT_FOUND } to ShareLyricsProblem.FETCH_FAILED
            }
            withContext(Dispatchers.IO) {
                database.query {
                    saveFetchedLyrics(
                        id = song.id,
                        lyrics = fetched.lyrics,
                        provider = fetched.providerName,
                        providerUrl = fetched.providerUrl,
                        providerAuthor = fetched.author,
                        providerAuthorUrl = fetched.authorUrl,
                    )
                }
            }
            return if (fetched.lyrics == LyricsEntity.LYRICS_NOT_FOUND) null to ShareLyricsProblem.NOT_FOUND else fetched.lyrics to null
        }

        fun close() {
            loadJob?.cancel()
            translationJob?.cancel()
            exportJob?.cancel()
            mutableState.update {
                ShareVideoUiState(style = it.style, showTranslation = it.showTranslation, showOriginal = it.showOriginal)
            }
        }

        /** The clip starts at this line; the end moves along if it no longer fits. */
        fun setStart(index: Int) {
            val current = mutableState.value
            val lines = current.lines
            if (index !in lines.indices) return
            var last = maxOf(current.last, index)
            while (last > index && lines[last].endMs - lines[index].startMs > ShareVideoUiState.MAX_CLIP_MS) last--
            select(index, last)
        }

        /** The clip ends after this line; the start moves along if it no longer fits. */
        fun setEnd(index: Int) {
            val current = mutableState.value
            val lines = current.lines
            if (index !in lines.indices) return
            var first = minOf(current.first, index)
            while (first < index && lines[index].endMs - lines[first].startMs > ShareVideoUiState.MAX_CLIP_MS) first++
            select(first, index)
        }

        private fun select(
            first: Int,
            last: Int,
        ) {
            mutableState.update { it.copy(first = first, last = last, video = null, exportError = null) }
            translateSelection()
        }

        fun setStyle(style: VideoShareStyle) {
            mutableState.update { it.copy(style = style) }
        }

        fun setShowTranslation(show: Boolean) {
            mutableState.update { it.copy(showTranslation = show) }
            translateSelection()
        }

        fun setShowOriginal(show: Boolean) {
            mutableState.update { it.copy(showOriginal = show, video = null) }
        }

        private fun translateSelection() {
            translationJob?.cancel()
            val current = mutableState.value
            val missing =
                if (current.showTranslation && current.lines.isNotEmpty()) {
                    (current.first..current.last).filter {
                        current.lines[it].translation == null && it !in current.translations
                    }
                } else {
                    emptyList()
                }
            mutableState.update { it.copy(translating = missing.isNotEmpty(), translationFailed = false) }
            if (missing.isEmpty()) return
            translationJob =
                viewModelScope.launch {
                    val language = Locale.getDefault().language
                    try {
                        val translated =
                            coroutineScope {
                                missing
                                    .map { index ->
                                        val text = current.lines[index].text
                                        async {
                                            val result = translationRepository.translate(text, language).trim()
                                            // An empty entry records "nothing to show" so the line is not requested again.
                                            index to result.takeUnless { it.equals(text, ignoreCase = true) }.orEmpty()
                                        }
                                    }.awaitAll()
                            }
                        mutableState.update { it.copy(translations = it.translations + translated, translating = false) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Timber.tag(TAG).w(error, "Lyric translation for the video failed")
                        mutableState.update { it.copy(translating = false, translationFailed = true) }
                    }
                }
        }

        fun export(
            title: String,
            artist: String,
            watermark: String,
            audioItem: MediaItem,
            audioSourceFactory: (startMs: Long, endMs: Long) -> MediaSource.Factory,
        ) {
            if (exportJob?.isActive == true) return
            val current = mutableState.value
            val cover = current.cover ?: return
            if (current.lines.isEmpty() || current.translating) return
            val start = current.clipStartMs
            val end = current.clipEndMs
            val scene = current.scene(title, artist, watermark, cover)
            mutableState.update { it.copy(exportProgress = 0, exportError = null, video = null) }
            exportJob =
                viewModelScope.launch(Dispatchers.Main) {
                    try {
                        val file =
                            VideoShareExporter(context).export(
                                scene = scene,
                                audioItem = audioItem,
                                audioSourceFactory = audioSourceFactory(start, end),
                                durationMs = end - start,
                                clipStartMs = start,
                                onProgress = { progress -> mutableState.update { it.copy(exportProgress = progress) } },
                            )
                        mutableState.update { it.copy(exportProgress = null, video = file) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Timber.tag(TAG).e(error, "Share video export failed")
                        mutableState.update {
                            it.copy(exportProgress = null, exportError = error.cause?.message ?: error.message ?: error.javaClass.simpleName)
                        }
                    }
                }
        }

        fun cancelExport() {
            exportJob?.cancel()
            mutableState.update { it.copy(exportProgress = null) }
        }

        fun backToEditor() {
            mutableState.update { it.copy(video = null) }
        }

        private suspend fun loadCover(url: String?): Bitmap {
            val loaded =
                url?.takeIf { it.isNotBlank() }?.let { source ->
                    runCatching {
                        SingletonImageLoader
                            .get(context)
                            .execute(
                                ImageRequest
                                    .Builder(context)
                                    .data(source.resize(COVER_SIZE, COVER_SIZE))
                                    .size(COVER_SIZE)
                                    .allowHardware(false)
                                    .build(),
                            ).image
                            ?.toBitmap()
                    }.getOrNull()
                }
            return loaded ?: fallbackCover()
        }

        private fun fallbackCover(): Bitmap {
            val bitmap = Bitmap.createBitmap(COVER_SIZE, COVER_SIZE, Bitmap.Config.ARGB_8888)
            val paint =
                Paint().apply {
                    shader =
                        LinearGradient(
                            0f,
                            0f,
                            COVER_SIZE.toFloat(),
                            COVER_SIZE.toFloat(),
                            0xFF5A3FD2.toInt(),
                            0xFF1B1240.toInt(),
                            Shader.TileMode.CLAMP,
                        )
                }
            Canvas(bitmap).drawPaint(paint)
            return bitmap
        }

        private companion object {
            const val TAG = "ShareVideo"
            const val COVER_SIZE = 1080
            const val DEFAULT_CLIP_MS = 18_000L
            const val LYRICS_TIMEOUT_MS = 20_000L
        }
    }

fun ShareVideoUiState.scene(
    title: String,
    artist: String,
    watermark: String,
    cover: Bitmap,
    wholeSong: Boolean = false,
): VideoShareScene =
    VideoShareScene(
        title = title,
        artist = artist,
        watermark = watermark,
        cover = cover,
        lines =
            (if (wholeSong) translatedLines else selectedLines).map { line ->
                val translation = line.translation?.takeIf { it.isNotBlank() }
                if (showTranslation && translation != null) {
                    // The translation is the line that follows the music; the original goes small underneath.
                    // Translated words have no timings of their own, so the line follows how far the original is sung.
                    line.copy(text = translation, words = emptyList(), translation = line.text.takeIf { showOriginal }, pacedBy = line)
                } else {
                    line.copy(translation = null)
                }
            },
        style = style,
        showTranslation = showTranslation && showOriginal,
    )
