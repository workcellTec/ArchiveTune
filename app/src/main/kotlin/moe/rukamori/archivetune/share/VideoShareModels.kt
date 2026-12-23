/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.share

import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.lyrics.LyricsEntry
import moe.rukamori.archivetune.lyrics.LyricsUtils

/** One lyric word mapped onto the line text: it ends at [endChar] and is sung in [startMs, endMs]. */
data class ShareWord(
    val endChar: Int,
    val startMs: Long,
    val endMs: Long,
)

data class ShareLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<ShareWord>,
    val translation: String?,
    /**
     * For a translated line, which has no timings of its own: the original sung line. The translation then fills
     * as far as the singer has got through the original, so it holds still while a note is held.
     */
    val pacedBy: ShareLine? = null,
) {
    /** How many characters of [text] are already sung at [timeMs]. */
    fun sungChars(timeMs: Long): Float {
        if (timeMs <= startMs) return 0f
        if (pacedBy != null && pacedBy.text.isNotEmpty()) return text.length * (pacedBy.sungChars(timeMs) / pacedBy.text.length)
        if (words.isEmpty()) {
            val singingMs = ((endMs - startMs) * LINE_FILL_PORTION).coerceAtLeast(1f)
            return text.length * ((timeMs - startMs) / singingMs).coerceAtMost(1f)
        }
        var previousEnd = 0
        for (word in words) {
            if (timeMs < word.startMs) break
            if (timeMs < word.endMs) {
                val fraction = (timeMs - word.startMs).toFloat() / (word.endMs - word.startMs).coerceAtLeast(1L)
                return previousEnd + (word.endChar - previousEnd) * fraction
            }
            previousEnd = word.endChar
        }
        return previousEnd.toFloat()
    }

    private companion object {
        const val LINE_FILL_PORTION = 0.85f
    }
}

enum class VideoShareStyle {
    FULL_COVER,
    CARD,
    SPOTLIGHT,
    LYRICS_ONLY,
}

private const val DEFAULT_LINE_MS = 4_000L
private const val MAX_LINE_MS = 12_000L

/** Turns stored lyrics into timed lines. Returns an empty list when the lyrics are not time-synced. */
fun parseShareLines(rawLyrics: String?): List<ShareLine> {
    if (rawLyrics.isNullOrBlank() || rawLyrics == LyricsEntity.LYRICS_NOT_FOUND) return emptyList()
    val entries: List<LyricsEntry> =
        runCatching {
            if (LyricsUtils.isTtml(rawLyrics)) LyricsUtils.parseTtml(rawLyrics) else LyricsUtils.parseLyrics(rawLyrics)
        }.getOrDefault(emptyList())
            .filter { !it.isInstrumental && it.text.isNotBlank() }
            .sortedBy { it.time }
    return entries.mapIndexed { index, entry ->
        val text = entry.text.trim()
        val words = mapWords(text, entry)
        val nextStart = entries.getOrNull(index + 1)?.time?.takeIf { it > entry.time }
        val ownEnd =
            words.lastOrNull()?.endMs
                ?: entry.durationMs.takeIf { it > 0L }?.let { entry.time + it }
        val endMs =
            (ownEnd ?: nextStart ?: (entry.time + DEFAULT_LINE_MS))
                .coerceIn(entry.time + 1L, entry.time + MAX_LINE_MS)
        ShareLine(
            startMs = entry.time,
            endMs = endMs,
            text = text,
            words = words,
            translation = entry.providerTranslationText?.trim()?.takeIf { it.isNotEmpty() && it != text },
        )
    }
}

private fun mapWords(
    lineText: String,
    entry: LyricsEntry,
): List<ShareWord> {
    val source = entry.words?.filter { !it.isBackground && it.text.isNotBlank() } ?: return emptyList()
    var cursor = 0
    return source.map { word ->
        val token = word.text.trim()
        val found = lineText.indexOf(token, cursor)
        // Line text and word list disagree: fall back to a linear fill of the whole line.
        if (found < 0) return emptyList()
        cursor = found + token.length
        ShareWord(
            endChar = cursor,
            startMs = (word.startTime * 1000.0).toLong(),
            endMs = (word.endTime * 1000.0).toLong(),
        )
    }
}
