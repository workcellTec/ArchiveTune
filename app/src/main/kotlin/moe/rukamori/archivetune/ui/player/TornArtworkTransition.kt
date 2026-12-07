/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import kotlin.math.pow
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Lets a swipe, which already slides the cover by itself, skip the tear for the change it causes. */
@Stable
class TornArtworkState {
    private var suppressUntil = 0L

    fun suppressNextChange() {
        suppressUntil = SystemClock.uptimeMillis() + SuppressWindowMs
    }

    internal fun consumeSuppress(): Boolean {
        val suppressed = SystemClock.uptimeMillis() < suppressUntil
        suppressUntil = 0L
        return suppressed
    }

    private companion object {
        const val SuppressWindowMs = 1500L
    }
}

@Composable
fun rememberTornArtworkState(): TornArtworkState = remember { TornArtworkState() }

/**
 * Draws over the artwork: when [artworkUrl] changes, the old cover stays for a moment and then is torn away in
 * strips, one after the other from top to bottom, each strip peeling off with a ragged paper edge and showing the
 * new cover that is already underneath. Draws nothing while idle.
 */
@Composable
fun TornArtworkTransition(
    artworkUrl: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    state: TornArtworkState = rememberTornArtworkState(),
) {
    var settledUrl by remember { mutableStateOf(artworkUrl) }
    var outgoingUrl by remember { mutableStateOf<String?>(null) }
    var seed by remember { mutableStateOf(0) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(artworkUrl) {
        val previous = settledUrl
        settledUrl = artworkUrl
        if (previous == null || artworkUrl == null || previous == artworkUrl || !enabled || state.consumeSuppress()) {
            outgoingUrl = null
            return@LaunchedEffect
        }
        outgoingUrl = previous
        seed = artworkUrl.hashCode()
        progress.snapTo(0f)
        // The new cover below needs a moment to settle before the hole starts to show it.
        delay(HoldMs)
        progress.animateTo(1f, tween(TearMs, easing = LinearEasing))
        outgoingUrl = null
    }

    val outgoing = outgoingUrl ?: return
    val request = rememberOfflineArtworkImageRequest(outgoing)
    val strips = remember(seed) { TornStrips.create(seed) }
    Box(modifier) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        val amount = progress.value
                        if (amount > 0f) drawStrips(strips, amount) else drawContent()
                    },
        )
    }
}

/** Fixed random layout of one tear: where each strip is cut, how ragged the cuts are and which way each strip leaves. */
private class TornStrips(
    /** Cut height of every boundary at every sample, as a fraction of the height. */
    val cuts: Array<FloatArray>,
    /** Thickness of the pale paper rim along every cut, as a fraction of the height. */
    val rims: Array<FloatArray>,
    val direction: FloatArray,
    val turn: FloatArray,
) {
    fun local(strip: Int, amount: Float): Float = ((amount - strip * Stagger) / StripShare).coerceIn(0f, 1f)

    private fun edge(boundary: Int, sample: Int, width: Float, height: Float, shift: Float): Offset =
        Offset(width * sample / Samples, (cuts[boundary][sample] + shift * rims[boundary][sample]) * height)

    fun strip(index: Int, width: Float, height: Float): Path = Path().apply {
        for (sample in 0..Samples) edge(index, sample, width, height, 0f).let { if (sample == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        for (sample in Samples downTo 0) edge(index + 1, sample, width, height, 0f).let { lineTo(it.x, it.y) }
        close()
    }

    /** Pale ribbon of torn paper fibres along cut [boundary]; [inward] is 1 below the cut and -1 above it. */
    fun rim(boundary: Int, inward: Float, width: Float, height: Float): Path = Path().apply {
        for (sample in 0..Samples) edge(boundary, sample, width, height, 0f).let { if (sample == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        for (sample in Samples downTo 0) edge(boundary, sample, width, height, inward).let { lineTo(it.x, it.y) }
        close()
    }

    companion object {
        fun create(seed: Int): TornStrips {
            val random = Random(seed)
            val heights = FloatArray(Strips) { 0.7f + 0.6f * random.nextFloat() }
            val total = heights.sum()
            val base = FloatArray(Strips + 1)
            for (index in 0 until Strips) base[index + 1] = base[index] + heights[index] / total
            val cuts = Array(Strips + 1) { boundary ->
                if (boundary == 0 || boundary == Strips) {
                    FloatArray(Samples + 1) { base[boundary] }
                } else {
                    val tilt = (random.nextFloat() - 0.5f) * 0.05f
                    var noise = 0f
                    FloatArray(Samples + 1) { sample ->
                        noise = noise * 0.55f + (random.nextFloat() - 0.5f) * 0.9f
                        base[boundary] + tilt * (sample.toFloat() / Samples - 0.5f) + noise * 0.012f
                    }
                }
            }
            val rims = Array(Strips + 1) { FloatArray(Samples + 1) { 0.003f + 0.008f * random.nextFloat() } }
            val direction = FloatArray(Strips) { if (it % 2 == 0) 1f else -1f }
            val turn = FloatArray(Strips) { 0.6f + 0.4f * random.nextFloat() }
            return TornStrips(cuts, rims, direction, turn)
        }
    }
}

/** Draws the old cover as strips; a strip that has started peels off around one end, falls away and leaves. */
private fun ContentDrawScope.drawStrips(strips: TornStrips, amount: Float) {
    val width = size.width
    val height = size.height
    for (index in 0 until Strips) {
        val local = strips.local(index, amount)
        if (local >= 1f) continue
        val previous = if (index > 0) strips.local(index - 1, amount) else 0f
        val shape = strips.strip(index, width, height)
        val pull = local.pow(2.2f)
        val direction = strips.direction[index]
        val middle = (strips.cuts[index][Samples / 2] + strips.cuts[index + 1][Samples / 2]) / 2f * height
        withTransform({
            translate(left = direction * width * 1.3f * pull.pow(1.3f), top = height * (0.14f * pull * pull - 0.05f * pull))
            rotate(direction * strips.turn[index] * 36f * pull, Offset(if (direction > 0f) 0f else width, middle))
        }) {
            if (local > 0f) {
                withTransform({ translate(left = width * 0.012f, top = height * 0.014f) }) {
                    drawPath(shape, Color.Black.copy(alpha = 0.24f))
                }
            }
            clipPath(shape) { this@drawStrips.drawContent() }
            if (index > 0 && previous > 0f) drawPath(strips.rim(index, 1f, width, height), PaperColor)
            if (local > 0f && index < Strips - 1) drawPath(strips.rim(index + 1, -1f, width, height), PaperColor)
        }
    }
}

private const val Strips = 10
private const val Samples = 44
private const val HoldMs = 250L
private const val TearMs = 3200
private const val StripShare = 0.36f
private const val Stagger = (1f - StripShare) / (Strips - 1)
private val PaperColor = Color(0xFFF3EEE4)
