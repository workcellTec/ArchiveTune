/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import android.graphics.RenderEffect as PlatformRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Cover effects.
 *
 * Smoke: when the song changes, the old cover dissolves into the new one through a blurred, organic noise mask.
 * The AGSL noise field and the tuning numbers are ported from BitChord's AutoMix artwork reveal
 * (github.com/kushagrasinghx/BitChord, AndroidAutoMixReveal.kt, GPL-3.0).
 *
 * Tear: an ambient animation of a still cover. The paper tears open from the middle, shows the blurred cover
 * behind it, and closes again. It never changes the cover.
 */

/** Holds what the smoke transition remembers between songs. Keep it above anything that is recreated per song. */
@Stable
class CoverFxState(
    private val scope: CoroutineScope,
) {
    var outgoingUrl by mutableStateOf<String?>(null)
        private set
    /** The last frame of an animated cover that is being left, so a video can dissolve too. */
    var outgoingFrame by mutableStateOf<ImageBitmap?>(null)
        private set
    var generation by mutableIntStateOf(0)
        private set
    val progress = Animatable(0f)

    private var initialized = false
    private var settledKey: String? = null
    private var settledUrl: String? = null
    private var job: Job? = null
    private var suppressUntil = 0L

    /** A swipe already slides the cover by itself, so it skips the smoke for the change it causes. */
    fun suppressNextChange() {
        suppressUntil = SystemClock.uptimeMillis() + SuppressWindowMs
    }

    internal fun onCover(
        key: String?,
        url: String?,
        enabled: Boolean,
        frame: ImageBitmap?,
        prepare: suspend () -> Unit,
    ) {
        val previousUrl = settledUrl
        val previousKey = settledKey
        val first = !initialized
        initialized = true
        settledKey = key
        settledUrl = url
        // Same song (the cover only got a better source): leave a running dissolve alone.
        if (first || previousKey == key) return

        val suppressed = SystemClock.uptimeMillis() < suppressUntil
        suppressUntil = 0L
        job?.cancel()
        if (previousUrl == null || url == null || !enabled || suppressed) {
            outgoingUrl = null
            outgoingFrame = null
            return
        }
        outgoingUrl = previousUrl
        outgoingFrame = frame
        generation++
        job =
            scope.launch {
                progress.snapTo(0f)
                // The new cover underneath must be decoded before the old one starts to go.
                prepare()
                progress.animateTo(1f, tween(SmokeMs, easing = LinearEasing))
                outgoingUrl = null
                outgoingFrame = null
            }
    }

    private companion object {
        const val SuppressWindowMs = 1500L
        const val SmokeMs = 1900
    }
}

@Composable
fun rememberCoverFxState(): CoverFxState {
    val scope = rememberCoroutineScope()
    return remember(scope) { CoverFxState(scope) }
}

val LocalCoverFxState = compositionLocalOf<CoverFxState?> { null }

/**
 * Draws over the artwork: when the cover changes, the old one stays on top and dissolves away with blur, leaving
 * the new cover that is already underneath. Draws nothing while idle.
 */
@Composable
fun CoverSmokeTransition(
    artworkUrl: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    state: CoverFxState = LocalCoverFxState.current ?: rememberCoverFxState(),
    mediaKey: String? = null,
    leavingFrame: ImageBitmap? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val incoming = rememberOfflineArtworkImageRequest(artworkUrl)
    LaunchedEffect(mediaKey ?: artworkUrl, artworkUrl, enabled) {
        state.onCover(mediaKey ?: artworkUrl, artworkUrl, enabled, leavingFrame) {
            if (incoming != null) {
                withTimeoutOrNull(PrepareTimeoutMs) { SingletonImageLoader.get(context).execute(incoming) }
            }
        }
    }

    val outgoing = state.outgoingUrl ?: return
    val request = rememberOfflineArtworkImageRequest(outgoing)
    val smoke = remember(state.generation) { SmokeMask.create(state.generation) }
    val smokeModifier =
        modifier.graphicsLayer {
                val eased = revealProgress(state.progress.value)
                val blurPx = SmokeBlurDp * density * (eased / SmokeBlurEndProgress).coerceIn(0f, 1f)
                if (smoke != null) {
                    renderEffect = smoke.effect(size.width, size.height, eased, blurPx)
                } else {
                    alpha = 1f - eased
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
                        renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
                    }
                }
            }
    val frame = state.outgoingFrame
    if (frame != null) {
        Image(bitmap = frame, contentDescription = null, contentScale = ContentScale.Crop, modifier = smokeModifier)
    } else {
        AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = smokeModifier)
    }
}

/**
 * Plays the tear every now and then over a still cover: opens from the middle, holds, closes. [active] is false
 * while nothing plays; animated covers must not pass [enabled] = true.
 */
@Composable
fun CoverTearAnimation(
    mediaKey: String?,
    artworkUrl: String?,
    enabled: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val request = rememberOfflineArtworkImageRequest(artworkUrl)
    val on = enabled && active && request != null
    val amount = remember(mediaKey) { Animatable(0f) }
    LaunchedEffect(mediaKey, on) {
        if (!on) {
            // Never pop: a tear that is open when it has to stop closes first.
            amount.animateTo(0f, tween(TearStopMs, easing = FastOutSlowInEasing))
            return@LaunchedEffect
        }
        delay(Random.nextLong(FirstTearMinMs, FirstTearMaxMs))
        while (true) {
            amount.animateTo(1f, tween(TearOpenMs, easing = FastOutSlowInEasing))
            delay(TearHoldMs)
            amount.animateTo(0f, tween(TearCloseMs, easing = FastOutSlowInEasing))
            delay(Random.nextLong(NextTearMinMs, NextTearMaxMs))
        }
    }
    if (amount.value <= 0f) return
    val tear = remember(mediaKey) { TearShader.create(mediaKey.hashCode()) } ?: return
    // The tear is the reveal mask below, lit over the cover with a strongly blurred copy of the same cover.
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier =
            modifier.graphicsLayer {
                val blurPx = TearBackdropBlurDp * density
                renderEffect = tear.effect(size.width, size.height, amount.value * TearMaxProgress, blurPx)
            },
    )
}

private const val PrepareTimeoutMs = 1500L
private const val SmokeBlurDp = 20f
private const val SmokeBlurEndProgress = 0.85f
private const val TearBackdropBlurDp = 26f
private const val TearMaxProgress = 0.36f
private const val FirstTearMinMs = 6_000L
private const val FirstTearMaxMs = 12_000L
private const val NextTearMinMs = 30_000L
private const val NextTearMaxMs = 55_000L
private const val TearOpenMs = 3400
private const val TearHoldMs = 900L
private const val TearCloseMs = 3600
private const val TearStopMs = 1200

private fun smooth(progress: Float): Float = progress * progress * (3f - 2f * progress)

/** Gentle start and finish without hiding most of a short window in the tails (same curve as BitChord). */
private fun revealProgress(progress: Float): Float {
    val eased = smooth(progress.coerceIn(0f, 1f))
    return eased + (progress - eased) * 0.25f
}

private const val NoiseLib = """
    uniform float2 bounds;

    float hashCell(float2 cell) {
        float n = mod(cell.x * 127.0 + cell.y * 197.0, 251.0);
        n = mod(n * (n + 73.0) + cell.x * 97.0 + cell.y * 53.0, 251.0);
        n = mod(n * (n + 37.0) + cell.x * 31.0 + cell.y * 109.0, 251.0);
        return n / 251.0;
    }

    float valueNoise(float2 point) {
        float2 cell = floor(point);
        float2 f = fract(point);
        f = f * f * (3.0 - 2.0 * f);
        return mix(mix(hashCell(cell), hashCell(cell + float2(1.0, 0.0)), f.x),
                   mix(hashCell(cell + float2(0.0, 1.0)), hashCell(cell + float2(1.0)), f.x), f.y);
    }
"""

private const val SmokeAgsl = """
    uniform shader content;
    uniform float progress;
    uniform float2 seedOffset;
    $NoiseLib

    float revealCoverage(float2 xy) {
        float2 point = xy / bounds * 2.6 + seedOffset;
        float noise = 0.0;
        float weight = 0.5;
        float total = 0.0;
        for (int i = 0; i < 3; ++i) {
            noise += valueNoise(point) * weight;
            total += weight;
            point = point * 2.0 + float2(3.9, 5.1);
            weight *= 0.5;
        }
        float softness = 0.20;
        float threshold = mix(1.0 + softness, -softness, progress);
        float field = clamp((noise / total - 0.18) / (0.82 - 0.18), 0.0, 1.0);
        return smoothstep(threshold - softness, threshold + softness, field);
    }

    half4 main(float2 xy) {
        return content.eval(xy) * half(1.0 - revealCoverage(xy));
    }
"""

/** The old cover is what is left where the new one has not been revealed yet. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class SmokeMask(
    generation: Int,
) {
    private val shader =
        RuntimeShader(SmokeAgsl).apply {
            val random = Random(generation.toLong())
            setFloatUniform("seedOffset", random.nextFloat() * 32f, random.nextFloat() * 32f)
        }

    fun effect(
        width: Float,
        height: Float,
        progress: Float,
        blurPx: Float,
    ): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("bounds", width, height)
        shader.setFloatUniform("progress", progress)
        val mask = PlatformRenderEffect.createRuntimeShaderEffect(shader, "content")
        val chained =
            if (blurPx > 0.5f) {
                // Blur first, then cut the mask out of the blurred cover.
                PlatformRenderEffect.createChainEffect(
                    mask,
                    PlatformRenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP),
                )
            } else {
                mask
            }
        return chained.asComposeRenderEffect()
    }

    companion object {
        fun create(generation: Int): SmokeMask? =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                null
            } else {
                runCatching { SmokeMask(generation) }.getOrNull()
            }
    }
}

/**
 * The tear is BitChord's reveal mask (same field, same threshold sweep) with a crisper edge (softness 0.06 instead
 * of 0.20, five octaves instead of three) and a pale rim along the edge. It only sweeps far enough to open a hole.
 */
private const val TearAgsl = """
    uniform shader content;
    uniform float progress;
    uniform float2 seedOffset;
    $NoiseLib

    float revealCoverage(float2 xy) {
        float2 point = xy / bounds * 2.6 + seedOffset;
        float noise = 0.0;
        float weight = 0.5;
        float total = 0.0;
        for (int i = 0; i < 5; ++i) {
            noise += valueNoise(point) * weight;
            total += weight;
            point = point * 2.0 + float2(3.9, 5.1);
            weight *= 0.5;
        }
        float softness = 0.06;
        float threshold = mix(1.0 + softness, -softness, progress);
        float field = clamp((noise / total - 0.18) / (0.82 - 0.18), 0.0, 1.0);
        return smoothstep(threshold - softness, threshold + softness, field);
    }

    half4 main(float2 xy) {
        half4 c = content.eval(xy);
        float cover = revealCoverage(xy);
        float edge = cover * (1.0 - cover) * 4.0;
        float alpha = max(cover, edge * 0.9);
        float3 rim = float3(0.91, 0.87, 0.97);
        float3 rgb = mix(c.rgb, rim, clamp(edge * 1.4, 0.0, 1.0));
        return half4(half3(rgb * alpha), half(alpha));
    }
"""

/** Seeds whose first blob opens near the middle of the cover (picked by running the field offline). */
private val TearSeeds =
    arrayOf(
        3.63f to 13.11f, 14.17f to 27.83f, 26.33f to 2.42f, 23.33f to 13.58f, 15.85f to 21.67f, 0.54f to 15.67f,
        4.22f to 19.89f, 25.25f to 9.78f, 6.33f to 12.82f, 23.43f to 27.4f, 20.03f to 27.87f, 23.79f to 27.4f,
    )

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class TearShader(
    seedKey: Int,
) {
    private val shader =
        RuntimeShader(TearAgsl).apply {
            val seed = TearSeeds[Math.floorMod(seedKey, TearSeeds.size)]
            setFloatUniform("seedOffset", seed.first, seed.second)
        }

    fun effect(
        width: Float,
        height: Float,
        progress: Float,
        blurPx: Float,
    ): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("bounds", width, height)
        shader.setFloatUniform("progress", progress)
        val mask = PlatformRenderEffect.createRuntimeShaderEffect(shader, "content")
        val chained =
            PlatformRenderEffect.createChainEffect(
                mask,
                PlatformRenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP),
            )
        return chained.asComposeRenderEffect()
    }

    companion object {
        fun create(seedKey: Int): TearShader? =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                null
            } else {
                runCatching { TearShader(seedKey) }.getOrNull()
            }
    }
}
