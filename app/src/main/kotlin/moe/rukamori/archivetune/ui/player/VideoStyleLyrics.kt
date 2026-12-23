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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import moe.rukamori.archivetune.lyrics.PreparedLyrics
import moe.rukamori.archivetune.lyrics.PreparedLyricsLine
import moe.rukamori.archivetune.ui.theme.rememberArchiveTuneLyricsFontFamily

/**
 * Lyrics laid out like the share video: three big centred lines over the blurred cover, the middle one lit.
 * With the translation on, the translated line is the big one and the original can show small under it.
 * Translated words have no timings of their own, so the whole line lights up on time.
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
    var current by remember(lines) { mutableIntStateOf(-1) }
    LaunchedEffect(lines) {
        while (isActive) {
            val position = latestPosition()
            current = lines.indexOfLast { it.startMs <= position }
            delay(POLL_MS)
        }
    }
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
                    LyricLine(line, emphasized = false, showTranslation, showOriginal, textColor, fontFamily, onLineClick)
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
                    LyricLine(currentLine, emphasized = true, showTranslation, showOriginal, textColor, fontFamily, onLineClick)
                }
                lines.getOrNull(index + 1)?.let { line ->
                    Spacer(Modifier.height(22.dp))
                    LyricLine(line, emphasized = false, showTranslation, showOriginal, textColor, fontFamily, onLineClick)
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
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    onClick: (PreparedLyricsLine) -> Unit,
) {
    if (line.isInstrumental) return
    val translation = line.translation?.takeIf { showTranslation && it.isNotBlank() }
    val main = translation ?: line.text
    val under = line.text.takeIf { translation != null && showOriginal }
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
        Text(
            text = main,
            style =
                TextStyle(
                    fontSize = if (emphasized) 30.sp else 20.sp,
                    lineHeight = if (emphasized) 36.sp else 25.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = fontFamily,
                ),
            color = textColor.copy(alpha = if (emphasized) 1f else 0.42f),
            textAlign = TextAlign.Center,
        )
        if (under != null) {
            Text(
                text = under,
                style =
                    TextStyle(
                        fontSize = if (emphasized) 15.sp else 13.sp,
                        lineHeight = if (emphasized) 20.sp else 17.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = fontFamily,
                    ),
                color = textColor.copy(alpha = if (emphasized) 0.78f else 0.34f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

private const val POLL_MS = 100L
