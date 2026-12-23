/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import moe.rukamori.archivetune.lyrics.PreparedLyrics
import moe.rukamori.archivetune.lyrics.PreparedLyricsLine
import moe.rukamori.archivetune.lyrics.PreparedLyricsWord
import moe.rukamori.archivetune.ui.theme.rememberArchiveTuneLyricsFontFamily

/**
 * Lyrics laid out like the share video: three big centred lines over the blurred cover, the middle one lit.
 * With the translation on, the translated line is the big one and the original can show small under it.
 * The original lights up letter by letter with the singer (word timings); a translated line has no timings
 * of its own, so it fills evenly across the line's time.
 */
@Composable
fun VideoStyleLyrics(
    lyrics: PreparedLyrics,
    positionProvider: () -> Long,
    showTranslation: Boolean,
    showOriginal: Boolean,
    textColor: Color,
    onLineClick: (PreparedLyricsLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = remember(lyrics) { lyrics.lines.filter { it.startMs >= 0L } }
    val latestPosition by rememberUpdatedState(positionProvider)
    // Read every frame; only the lit line reads it, so only that line redraws.
    val position = remember(lines) { mutableLongStateOf(0L) }
    LaunchedEffect(lines) {
        while (isActive) withFrameMillis { position.longValue = latestPosition() }
    }
    val current by remember(lines) { derivedStateOf { lines.indexOfLast { it.startMs <= position.longValue } } }
    val fontFamily = rememberArchiveTuneLyricsFontFamily()

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                val forward = targetState >= initialState
                (
                    slideInVertically(tween(380)) { height -> if (forward) height / 3 else -height / 3 } + fadeIn(tween(380))
                ) togetherWith (
                    slideOutVertically(tween(320)) { height -> if (forward) -height / 3 else height / 3 } + fadeOut(tween(240))
                )
            },
            contentAlignment = Alignment.Center,
            label = "video-style-lyrics",
        ) { index ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                lines.getOrNull(index - 1)?.let { line ->
                    LyricLine(line, emphasized = false, showTranslation, showOriginal, textColor, fontFamily, onLineClick, null)
                    Spacer(Modifier.height(22.dp))
                }
                val currentLine = lines.getOrNull(index)
                if (currentLine == null || currentLine.isInstrumental) {
                    // Before the first line or in an instrumental break.
                    Text(
                        text = "• • •",
                        style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, fontFamily = fontFamily),
                        color = textColor,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    LyricLine(currentLine, emphasized = true, showTranslation, showOriginal, textColor, fontFamily, onLineClick) {
                        position.longValue
                    }
                }
                lines.getOrNull(index + 1)?.let { line ->
                    Spacer(Modifier.height(22.dp))
                    LyricLine(line, emphasized = false, showTranslation, showOriginal, textColor, fontFamily, onLineClick, null)
                }
            }
        }
    }
}

@Composable
private fun LyricLine(
    line: PreparedLyricsLine,
    emphasized: Boolean,
    showTranslation: Boolean,
    showOriginal: Boolean,
    textColor: Color,
    fontFamily: FontFamily,
    onClick: (PreparedLyricsLine) -> Unit,
    /** Playback position for the lit line, which fills as it is sung; null for the dim lines around it. */
    positionProvider: (() -> Long)?,
) {
    if (line.isInstrumental) return
    val translation = line.translation?.takeIf { showTranslation && it.isNotBlank() }
    val original = line.main.text.ifBlank { line.text }
    val main = translation ?: original
    val under = original.takeIf { translation != null && showOriginal }
    val wordSpans = remember(line) { wordSpans(original, line.main.words) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onClick(line) },
    ) {
        val mainStyle =
            TextStyle(
                fontSize = if (emphasized) 30.sp else 20.sp,
                lineHeight = if (emphasized) 36.sp else 25.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = fontFamily,
                textAlign = TextAlign.Center,
            )
        val underStyle =
            TextStyle(
                fontSize = if (emphasized) 15.sp else 13.sp,
                lineHeight = if (emphasized) 20.sp else 17.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = fontFamily,
                textAlign = TextAlign.Center,
            )
        if (positionProvider == null) {
            Text(text = main, style = mainStyle, color = textColor.copy(alpha = 0.42f))
            if (under != null) Text(text = under, style = underStyle, color = textColor.copy(alpha = 0.34f))
        } else {
            val position = positionProvider()
            val originalSung = sungChars(original, wordSpans, line.startMs, line.endMs, position)
            val mainSung = if (translation != null) linearSungChars(translation, line.startMs, line.endMs, position) else originalSung
            KaraokeText(main, mainSung, mainStyle, textColor, unsungAlpha = 0.45f)
            if (under != null) KaraokeText(under, originalSung, underStyle, textColor, unsungAlpha = 0.4f)
        }
    }
}

/** Text whose first [sungChars] characters are lit; the character being sung fades in. */
@Composable
private fun KaraokeText(
    text: String,
    sungChars: Float,
    style: TextStyle,
    color: Color,
    unsungAlpha: Float,
) {
    val lit = sungChars.coerceIn(0f, text.length.toFloat())
    val whole = lit.toInt()
    val partial = lit - whole
    val annotated =
        buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(color = color), 0, whole)
            if (whole < text.length) {
                addStyle(SpanStyle(color = color.copy(alpha = unsungAlpha + (1f - unsungAlpha) * partial)), whole, whole + 1)
                addStyle(SpanStyle(color = color.copy(alpha = unsungAlpha)), whole + 1, text.length)
            }
        }
    Text(text = annotated, style = style)
}

/** Where each timed word sits in the line text. */
private class WordSpan(
    val start: Int,
    val end: Int,
    val startMs: Long,
    val endMs: Long,
)

private fun wordSpans(
    text: String,
    words: List<PreparedLyricsWord>,
): List<WordSpan> {
    var cursor = 0
    return words.mapNotNull { word ->
        val token = word.text.trim()
        if (token.isEmpty()) return@mapNotNull null
        val found = text.indexOf(token, cursor)
        // Text and word list disagree: give up on word timings so the line fills evenly instead.
        if (found < 0) return emptyList()
        cursor = found + token.length
        WordSpan(found, cursor, word.startMs, word.endMs)
    }
}

/** How many characters of the original line are sung at [positionMs], letter by letter inside each word. */
private fun sungChars(
    text: String,
    spans: List<WordSpan>,
    startMs: Long,
    endMs: Long,
    positionMs: Long,
): Float {
    if (spans.isEmpty()) return linearSungChars(text, startMs, endMs, positionMs)
    var sung = 0f
    for (span in spans) {
        if (positionMs < span.startMs) return sung
        if (positionMs < span.endMs) {
            val fraction = (positionMs - span.startMs).toFloat() / (span.endMs - span.startMs).coerceAtLeast(1L)
            return span.start + (span.end - span.start) * fraction
        }
        sung = span.end.toFloat()
    }
    return text.length.toFloat()
}

private fun linearSungChars(
    text: String,
    startMs: Long,
    endMs: Long,
    positionMs: Long,
): Float {
    if (positionMs <= startMs) return 0f
    val singingMs = ((endMs - startMs) * LINE_FILL_PORTION).coerceAtLeast(1f)
    return text.length * ((positionMs - startMs) / singingMs).coerceAtMost(1f)
}

private const val LINE_FILL_PORTION = 0.85f
