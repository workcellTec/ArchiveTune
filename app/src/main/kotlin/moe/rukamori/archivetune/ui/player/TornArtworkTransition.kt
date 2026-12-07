/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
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
 * Draws over the artwork: when [artworkUrl] changes, the old cover stays for a moment and then a torn hole opens
 * in it, from the middle outwards, showing the new cover that is already underneath. Draws nothing while idle.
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
        progress.animateTo(1f, tween(TearMs, easing = FastOutSlowInEasing))
        outgoingUrl = null
    }

    val outgoing = outgoingUrl ?: return
    val request = rememberOfflineArtworkImageRequest(outgoing)
    val shape = remember(seed) { TornShape.create(seed) }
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
                        drawContent()
                        val amount = progress.value
                        if (amount > 0f) drawTear(shape, amount)
                    },
        )
    }
}

/** Fixed random shape of one tear, so the edge keeps its look while the hole grows. */
private class TornShape(val radius: FloatArray, val paper: FloatArray, val centerX: Float, val centerY: Float) {
    companion object {
        fun create(seed: Int): TornShape {
            val random = Random(seed)
            val phaseA = random.nextFloat() * 2f * PI.toFloat()
            val phaseB = random.nextFloat() * 2f * PI.toFloat()
            val radius = FloatArray(Points) { index ->
                val angle = index * 2f * PI.toFloat() / Points
                val lobes = 1f + 0.12f * sin(3f * angle + phaseA) + 0.08f * sin(5f * angle + phaseB)
                lobes * (0.82f + 0.36f * random.nextFloat())
            }
            val paper = FloatArray(Points) { 0.012f + 0.03f * random.nextFloat() }
            return TornShape(radius, paper, 0.5f + (random.nextFloat() - 0.5f) * 0.12f, 0.45f + (random.nextFloat() - 0.5f) * 0.12f)
        }
    }
}

private fun DrawScope.drawTear(shape: TornShape, amount: Float) {
    val width = size.width
    val height = size.height
    val center = Offset(width * shape.centerX, height * shape.centerY)
    val base = hypot(width, height) * MaxRadiusFactor * amount
    fun outline(extra: Float): Path = Path().apply {
        for (index in 0 until Points) {
            val angle = index * 2f * PI.toFloat() / Points
            val radius = base * shape.radius[index] + extra * shape.paper[index] * width
            val x = center.x + cos(angle) * radius
            val y = center.y + sin(angle) * radius
            if (index == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    val paper = outline(extra = 1f)
    // Soft shadow of the torn edge on the old cover, the pale paper rim, then the hole itself.
    drawPath(paper, Color.Black.copy(alpha = 0.14f), style = Stroke(width = 18f))
    drawPath(paper, Color.Black.copy(alpha = 0.18f), style = Stroke(width = 8f))
    drawPath(paper, PaperColor)
    drawPath(outline(extra = 0f), Color.Black, blendMode = BlendMode.Clear)
}

private const val Points = 56
private const val HoldMs = 220L
private const val TearMs = 950
private const val MaxRadiusFactor = 0.78f
private val PaperColor = Color(0xFFF3EEE4)
