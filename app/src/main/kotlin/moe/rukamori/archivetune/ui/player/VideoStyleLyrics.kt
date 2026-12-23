/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import moe.rukamori.archivetune.lyrics.PreparedLyrics
import moe.rukamori.archivetune.lyrics.PreparedLyricsLine
import moe.rukamori.archivetune.lyrics.PreparedLyricsWord
import moe.rukamori.archivetune.ui.theme.rememberArchiveTuneLyricsFontFamily
import moe.rukamori.archivetune.viewmodels.LyricsPlaybackClock
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The whole lyrics as a list over the blurred cover. When the line changes, every line springs into its new
 * place one after another (a cascade), the far lines are blurred, and the word being sung lifts and glows.
 * With the translation on, the translated line is the big one and the original can show small under it.
 * The original lights up letter by letter with the singer (word timings); a translated line has no timings
 * of its own, so it fills as far as the singer has got through the original, holding still on a held note. The list can be dragged and comes back by itself.
 */
@Composable
fun VideoStyleLyrics(
    lyrics: PreparedLyrics,
    positionProvider: () -> Long,
    /** Whether the song is moving forward on its own (playing and not being scrubbed). */
    isAdvancing: () -> Boolean,
    playbackSpeed: () -> Float,
    showTranslation: Boolean,
    showOriginal: Boolean,
    textColor: Color,
    onLineClick: (PreparedLyricsLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = remember(lyrics) { lyrics.lines.filter { it.startMs >= 0L } }
    val latestPosition by rememberUpdatedState(positionProvider)
    val latestAdvancing by rememberUpdatedState(isAdvancing)
    val latestSpeed by rememberUpdatedState(playbackSpeed)
    val position = remember(lines) { mutableLongStateOf(0L) }
    // Changes every frame; only placement and layer properties read it, so nothing recomposes for it.
    val frameTime = remember(lines) { mutableLongStateOf(0L) }
    val motion = remember(lines) { LyricsListMotion(lines.size) }
    val current by remember(lines) { derivedStateOf { lines.indexOfLast { it.startMs <= position.longValue } } }
    LaunchedEffect(lines) {
        // The player reports its position in steps of about a tenth of a second; the clock moves it on smoothly
        // between reports, so the letters fill every frame instead of in jumps.
        val clock = LyricsPlaybackClock()
        clock.reset(latestPosition())
        var last = 0L
        while (isActive) {
            withFrameNanos { now ->
                position.longValue = clock.update(latestPosition(), now, latestSpeed(), latestAdvancing(), 0L)
                val dt = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                motion.step(now, dt, lines.indexOfLast { it.startMs <= position.longValue })
                frameTime.longValue = now
            }
        }
    }
    val fontFamily = rememberArchiveTuneLyricsFontFamily()
    val dragState = rememberDraggableState { delta -> motion.drag(delta) }

    Layout(
        content = {
            lines.forEachIndexed { index, line ->
                Column(
                    modifier =
                        Modifier.graphicsLayer {
                            frameTime.longValue
                            alpha = motion.alpha[index]
                            scaleX = motion.scale[index]
                            scaleY = motion.scale[index]
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            val blurPx = motion.blur[index] * density
                            renderEffect =
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
                                    BlurEffect(blurPx, blurPx)
                                } else {
                                    null
                                }
                        },
                ) {
                    LyricLine(
                        line = line,
                        showTranslation = showTranslation,
                        showOriginal = showOriginal,
                        textColor = textColor,
                        fontFamily = fontFamily,
                        onClick = onLineClick,
                        positionProvider = if (index == current) ({ position.longValue }) else null,
                    )
                }
            }
        },
        modifier =
            modifier
                .clipToBounds()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(brush = EdgeFade, blendMode = BlendMode.DstIn)
                }.draggable(
                    state = dragState,
                    orientation = Orientation.Vertical,
                    onDragStarted = { motion.dragging = true },
                    onDragStopped = { motion.endDrag() },
                ),
    ) { measurables, constraints ->
        val childConstraints = Constraints(maxWidth = constraints.maxWidth)
        val placeables = measurables.map { it.measure(childConstraints) }
        val gap = LineGap.roundToPx()
        motion.layoutLines(placeables.map { it.height }, gap)
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else placeables.sumOf { it.height + gap }
        layout(constraints.maxWidth, height) {
            frameTime.longValue
            val anchor = height * AnchorFraction
            placeables.forEachIndexed { index, placeable ->
                val y = motion.lineY(index, anchor)
                // Lines far off the screen are not placed, so they cost nothing to draw.
                if (y + placeable.height > -height && y < height * 2) placeable.place(0, y.roundToInt())
            }
        }
    }
}

/**
 * Where each line is and how it looks, stepped once a frame. Each line has its own spring towards the
 * current line, and a line further from the current one starts a little later, which makes the cascade.
 */
private class LyricsListMotion(
    count: Int,
) {
    private val tops = FloatArray(count)
    private val heights = FloatArray(count)
    private var measured = false

    /** The list scroll each line is at; a line sits at its own top minus this. */
    private val offset = FloatArray(count)
    private val velocity = FloatArray(count)
    private val target = FloatArray(count)
    private val pendingTarget = FloatArray(count)
    private val releaseAt = LongArray(count)
    val alpha = FloatArray(count) { 1f }
    val scale = FloatArray(count) { 1f }
    val blur = FloatArray(count)

    private var active = Int.MIN_VALUE
    private var scroll = 0f
    private var userOffset = 0f
    private var userIdleSince = 0L
    var dragging = false

    fun layoutLines(
        lineHeights: List<Int>,
        gap: Int,
    ) {
        var y = 0f
        lineHeights.forEachIndexed { index, h ->
            tops[index] = y
            heights[index] = h.toFloat()
            y += h + gap
        }
        measured = true
    }

    private fun centerOf(index: Int): Float = if (tops.isEmpty()) 0f else tops[index] + heights[index] / 2f

    fun lineY(
        index: Int,
        anchor: Float,
    ): Float = tops[index] - offset[index] + anchor + userOffset

    fun drag(delta: Float) {
        if (tops.isEmpty()) return
        userOffset = (userOffset + delta).coerceIn(scroll - centerOf(tops.lastIndex), scroll - centerOf(0))
        userIdleSince = 0L
    }

    fun endDrag() {
        dragging = false
        userIdleSince = 0L
    }

    fun step(
        now: Long,
        dt: Float,
        activeIndex: Int,
    ) {
        if (!measured || tops.isEmpty()) return
        val anchorIndex = activeIndex.coerceIn(0, tops.lastIndex)
        val newScroll = centerOf(anchorIndex)
        if (active == Int.MIN_VALUE) {
            // First frame: put everything in place without animating.
            offset.fill(newScroll)
            target.fill(newScroll)
            for (i in tops.indices) applyLook(i, anchorIndex, activeIndex, snap = true, dt = dt)
        } else if (activeIndex != active) {
            for (i in tops.indices) {
                pendingTarget[i] = newScroll
                releaseAt[i] = now + minOf(abs(i - anchorIndex), MaxStaggerSteps) * StaggerNanos
            }
        } else if (abs(newScroll - scroll) > 0.5f) {
            // Same line, different sizes (translation switched, text measured again): move without the cascade.
            for (i in tops.indices) if (releaseAt[i] == 0L) target[i] = newScroll else pendingTarget[i] = newScroll
        }
        active = activeIndex
        scroll = newScroll

        if (!dragging) {
            if (userIdleSince == 0L) userIdleSince = now
            if (now - userIdleSince > ReturnAfterNanos) userOffset *= exp(-dt * 6f)
            if (abs(userOffset) < 0.5f) userOffset = 0f
        }

        val damping = 2f * SpringDampingRatio * sqrt(SpringStiffness)
        val subDt = dt / 2f
        for (i in tops.indices) {
            if (releaseAt[i] != 0L && now >= releaseAt[i]) {
                target[i] = pendingTarget[i]
                releaseAt[i] = 0L
            }
            repeat(2) {
                val accel = -SpringStiffness * (offset[i] - target[i]) - damping * velocity[i]
                velocity[i] += accel * subDt
                offset[i] += velocity[i] * subDt
            }
            applyLook(i, anchorIndex, activeIndex, snap = false, dt = dt)
        }
    }

    private fun applyLook(
        i: Int,
        anchorIndex: Int,
        activeIndex: Int,
        snap: Boolean,
        dt: Float,
    ) {
        val distance = abs(i - anchorIndex)
        val browsing = dragging || userOffset != 0f
        val isCurrent = i == activeIndex
        val alphaTarget =
            when {
                isCurrent || browsing -> 1f
                distance > FadeAfterLines -> 0f
                else -> 1f
            }
        val scaleTarget = if (isCurrent) 1f else 0.94f
        val blurTarget = if (isCurrent || browsing) 0f else minOf(distance * 1.3f, 5f)
        if (snap) {
            alpha[i] = alphaTarget
            scale[i] = scaleTarget
            blur[i] = blurTarget
        } else {
            val k = 1f - exp(-dt * 9f)
            alpha[i] += (alphaTarget - alpha[i]) * k
            scale[i] += (scaleTarget - scale[i]) * k
            blur[i] += (blurTarget - blur[i]) * k
        }
    }
}

@Composable
private fun LyricLine(
    line: PreparedLyricsLine,
    showTranslation: Boolean,
    showOriginal: Boolean,
    textColor: Color,
    fontFamily: FontFamily,
    onClick: (PreparedLyricsLine) -> Unit,
    /** Playback position for the current line, which fills as it is sung; null for the other lines. */
    positionProvider: (() -> Long)?,
) {
    val clickModifier =
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick(line) }
    if (line.isInstrumental) {
        Text(
            text = "• • •",
            style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, fontFamily = fontFamily),
            color = textColor.copy(alpha = if (positionProvider != null) 1f else DimAlpha),
            modifier = clickModifier.padding(vertical = 4.dp),
        )
        return
    }
    val translation = line.translation?.takeIf { showTranslation && it.isNotBlank() }
    val original = line.main.text.ifBlank { line.text }
    val main = translation ?: original
    val under = original.takeIf { translation != null && showOriginal }
    val wordSpans = remember(line) { wordSpans(original, line.main.words) }
    Column(horizontalAlignment = Alignment.Start, modifier = clickModifier) {
        val mainStyle =
            TextStyle(
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = fontFamily,
                textAlign = TextAlign.Start,
            )
        val underStyle =
            TextStyle(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = fontFamily,
                textAlign = TextAlign.Start,
            )
        if (positionProvider == null) {
            Text(text = main, style = mainStyle, color = textColor.copy(alpha = DimAlpha))
            if (under != null) Text(text = under, style = underStyle, color = textColor.copy(alpha = DimAlpha))
        } else {
            val position = positionProvider()
            val originalSung = sungChars(original, wordSpans, line.startMs, line.endMs, position)
            if (translation != null) {
                val translationSung = if (original.isEmpty()) 0f else translation.length * (originalSung / original.length)
                KaraokeText(main, translationSung, mainStyle, textColor, 0.45f, liftWord = false)
                if (under != null) KaraokeText(under, originalSung, underStyle, textColor, 0.4f, liftWord = true)
            } else {
                KaraokeText(main, originalSung, mainStyle, textColor, 0.45f, liftWord = true)
            }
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
    /** Lift the word being sung a little and make it glow. */
    liftWord: Boolean,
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
            if (liftWord && lit > 0f && lit < text.length) {
                val wordStart = text.lastIndexOf(' ', (whole - 1).coerceAtLeast(0)).let { if (it < 0 || it >= whole) 0 else it + 1 }
                val wordEnd = text.indexOf(' ', whole).let { if (it < 0) text.length else it }
                if (wordEnd > wordStart && text[whole] != ' ') {
                    val swell = sin(((lit - wordStart) / (wordEnd - wordStart)).coerceIn(0f, 1f) * PI).toFloat()
                    addStyle(
                        SpanStyle(
                            baselineShift = BaselineShift(0.06f * swell),
                            shadow = Shadow(color = color.copy(alpha = 0.55f * swell), blurRadius = 18f * swell),
                        ),
                        wordStart,
                        wordEnd,
                    )
                }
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
private const val DimAlpha = 0.45f
private const val AnchorFraction = 0.36f
private const val SpringStiffness = 170f
private const val SpringDampingRatio = 0.68f
private const val StaggerNanos = 55_000_000L
private const val MaxStaggerSteps = 8
private const val FadeAfterLines = 6
private const val ReturnAfterNanos = 2_500_000_000L
private val LineGap = 22.dp
private val EdgeFade =
    Brush.verticalGradient(
        0f to Color.Transparent,
        0.12f to Color.Black,
        0.88f to Color.Black,
        1f to Color.Transparent,
    )
