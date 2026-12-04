/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DisableAnimationsKey
import moe.rukamori.archivetune.recap.RecapChapter
import moe.rukamori.archivetune.recap.RecapData
import moe.rukamori.archivetune.recap.RecapDraft
import moe.rukamori.archivetune.recap.RecapEntry
import moe.rukamori.archivetune.recap.RecapInsights
import moe.rukamori.archivetune.recap.RecapSelection
import moe.rukamori.archivetune.recap.RecapText
import moe.rukamori.archivetune.utils.rememberPreference

private val Gold = Color(0xFFE9C84F)
private val GoldLight = Color(0xFFF6E391)
private val GoldSoft = Color(0xFFEADFB8)
private val GoldInk = Color(0xFF2B2100)
private val CreamInk = Color(0xFF2A2616)
private val WarmBlack = Color(0xFF120E07)

private val EqHeights = intArrayOf(6, 11, 16, 9, 14, 7, 12)
private val CoverBars = intArrayOf(60, 110, 170, 90, 150, 70, 120, 190, 100, 140, 64, 96, 48)

private const val MotionFullMs = 12_000L

@Composable
internal fun RecapStories(
    data: RecapData,
    selection: RecapSelection,
    text: RecapText,
    callbacks: RecapCallbacks,
    shareChooserOpen: Boolean,
) {
    val chapter = selection.chapter
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val index = data.chapters.indexOf(chapter).coerceAtLeast(0)
    var elapsed by rememberSaveable(data.year, chapter) { mutableLongStateOf(0L) }
    var pressing by remember(chapter) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val context = LocalContext.current
    val accessibility = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    var touchExploration by remember(accessibility) { mutableStateOf(accessibility.isTouchExplorationEnabled) }
    DisposableEffect(lifecycle, accessibility) {
        val observer = LifecycleEventObserver { _, event -> resumed = event.targetState.isAtLeast(Lifecycle.State.RESUMED) }
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { touchExploration = it }
        lifecycle.addObserver(observer)
        accessibility.addTouchExplorationStateChangeListener(listener)
        onDispose {
            lifecycle.removeObserver(observer)
            accessibility.removeTouchExplorationStateChangeListener(listener)
        }
    }
    val scroll = key(chapter) { rememberScrollState() }
    val move = rememberUpdatedState<(Int) -> Unit> { direction ->
        data.chapters.getOrNull(index + direction)?.let(callbacks.chapter)
    }
    val duration = when (chapter) {
        RecapChapter.INTRO -> 6_000L
        RecapChapter.SUMMARY -> 0L
        RecapChapter.PROFILE -> 12_000L
        else -> 8_000L
    }
    val running = resumed && !pressing && !selection.sharing && !shareChooserOpen && selection.draft == null &&
        !touchExploration && !scroll.isScrollInProgress
    val disableAnimations by rememberPreference(DisableAnimationsKey, false)
    val durationScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionEnabled = !disableAnimations && durationScale > 0f && !touchExploration
    var motionElapsed by rememberSaveable(data.year, chapter) {
        mutableLongStateOf(if (running && motionEnabled) 0L else MotionFullMs)
    }
    val motion = remember(chapter, motionEnabled) { { if (motionEnabled) motionElapsed else MotionFullMs } }
    LaunchedEffect(chapter, running, motionEnabled, durationScale) {
        if (!motionEnabled) {
            motionElapsed = MotionFullMs
            return@LaunchedEffect
        }
        if (!running) return@LaunchedEffect
        val startedAt = withFrameNanos { it }
        val beforeResume = motionElapsed
        while (motionElapsed < MotionFullMs) {
            val now = withFrameNanos { it }
            motionElapsed = (beforeResume + ((now - startedAt) / 1_000_000.0 / durationScale).toLong())
                .coerceAtMost(MotionFullMs)
        }
    }
    LaunchedEffect(chapter, running) {
        if (!running || duration == 0L) return@LaunchedEffect
        val startedAt = withFrameNanos { it }
        val elapsedBeforeResume = elapsed
        while (elapsed < duration) {
            val now = withFrameNanos { it }
            elapsed = (elapsedBeforeResume + (now - startedAt) / 1_000_000L).coerceAtMost(duration)
        }
        move.value(1)
    }
    val foreground = if (chapter == RecapChapter.TRACK) CreamInk else Color.White
    Box(Modifier.fillMaxSize().background(WarmBlack)) {
        AnimatedContent(chapter, transitionSpec = {
            fadeIn(tween(if (motionEnabled) 560 else 0)) togetherWith fadeOut(tween(if (motionEnabled) 560 else 0))
        }, label = "recap_scene_background") { scene ->
            Box(Modifier.fillMaxSize().sceneBackground(scene))
        }
        Column(Modifier.align(Alignment.Center).widthIn(max = 1000.dp).fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Vertical))) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    EqMark(foreground)
                    Text(stringResource(R.string.recap_reel_label, (data.year % 100).toString().padStart(2, '0')),
                        Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    GlassButton(R.drawable.close, stringResource(R.string.close), { callbacks.story(false) }, 44.dp, foreground)
                }
                val progressDescription = stringResource(R.string.recap_progress, index + 1, data.chapters.size)
                WaveProgress(
                    progress = {
                        (index + if (duration > 0L) elapsed.toFloat() / duration else 1f) / data.chapters.size
                    },
                    color = foreground, rtl = rtl, description = progressDescription,
                )
            }
            val previousLabel = stringResource(R.string.recap_previous)
            val nextLabel = stringResource(R.string.recap_next)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().semantics {
                customActions = buildList {
                    if (index > 0) add(CustomAccessibilityAction(previousLabel) { move.value(-1); true })
                    if (index < data.chapters.lastIndex) add(CustomAccessibilityAction(nextLabel) { move.value(1); true })
                }
            }.pointerInput(chapter, rtl, touchExploration) {
                if (touchExploration) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    pressing = true
                    var position = down.position
                    var cancelled = false
                    var dragging = false
                    var releasedAt = down.uptimeMillis
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) { cancelled = true; break }
                            position = change.position
                            releasedAt = change.uptimeMillis
                            val distance = position - down.position
                            if (change.isConsumed) { cancelled = true; break }
                            if (abs(distance.x) > viewConfiguration.touchSlop && abs(distance.x) > abs(distance.y)) {
                                dragging = true
                                change.consume()
                            } else if (abs(distance.y) > viewConfiguration.touchSlop && !dragging) {
                                cancelled = true
                                break
                            }
                        } while (event.changes.any { it.id == down.id && it.pressed })
                        if (!cancelled) {
                            val distance = position.x - down.position.x
                            if (dragging && abs(distance) > viewConfiguration.touchSlop * 3) {
                                move.value(if ((distance < 0) != rtl) 1 else -1)
                            } else if (!dragging && releasedAt - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                                val previousSide = if (rtl) down.position.x > size.width * 0.65f else down.position.x < size.width * 0.35f
                                move.value(if (previousSide) -1 else 1)
                            }
                        }
                    } finally {
                        pressing = false
                    }
                }
            }) {
                key(chapter) {
                    RecapScene(data, chapter, text, scroll, motion, selection, callbacks, onNext = { move.value(1) })
                }
            }
            val soundtrackError = selection.soundtrackFailed || selection.playback.failed ||
                (!selection.soundtrackStarting && !selection.playback.recapQueue)
            if (soundtrackError) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.recap_soundtrack_error), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium, color = foreground.copy(alpha = 0.8f))
                    TextButton(callbacks.retrySoundtrack) {
                        Text(stringResource(R.string.recap_retry_soundtrack), color = foreground, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else if (selection.soundtrackStarting || selection.playback.buffering) {
                Text(stringResource(R.string.recap_soundtrack_loading), Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium, color = foreground.copy(alpha = 0.8f))
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val muted = selection.playback.muted
                GlassButton(if (muted) R.drawable.volume_off else R.drawable.volume_up,
                    stringResource(if (muted) R.string.recap_unmute else R.string.recap_mute), callbacks.mute, 52.dp, foreground,
                    enabled = selection.playback.recapQueue)
                Spacer(Modifier.weight(1f))
                if (touchExploration) {
                    GlassButton(if (rtl) R.drawable.arrow_forward else R.drawable.arrow_back,
                        stringResource(R.string.recap_previous), { move.value(-1) }, 52.dp, foreground, enabled = index > 0)
                    Spacer(Modifier.width(10.dp))
                    GlassButton(if (rtl) R.drawable.arrow_back else R.drawable.arrow_forward,
                        stringResource(R.string.recap_next), { move.value(1) }, 52.dp, foreground,
                        enabled = index < data.chapters.lastIndex)
                    Spacer(Modifier.weight(1f))
                }
                if (chapter == RecapChapter.INTRO || chapter == RecapChapter.SUMMARY) Spacer(Modifier.size(52.dp))
                else if (selection.sharing) ShareProgress()
                else GlassButton(R.drawable.share, stringResource(R.string.share), callbacks.share, 52.dp, foreground)
            }
        }
    }
}

private fun Modifier.glass(shape: Shape): Modifier =
    clip(shape).background(Color.White.copy(alpha = 0.14f)).border(1.dp, Color.White.copy(alpha = 0.3f), shape)

@Composable
private fun GlassButton(icon: Int, label: String, onClick: () -> Unit, size: Dp, tint: Color, enabled: Boolean = true) {
    Box(Modifier.size(size).glass(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), label, Modifier.size(22.dp), tint = tint.copy(alpha = if (enabled) 1f else 0.4f))
    }
}

@Composable
private fun EqMark(color: Color) {
    Row(Modifier.height(18.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        EqHeights.forEach { Box(Modifier.width(2.5.dp).height(it.dp).clip(CircleShape).background(color)) }
    }
}

@Composable
private fun WaveProgress(progress: () -> Float, color: Color, rtl: Boolean, description: String) {
    Canvas(Modifier.fillMaxWidth().height(16.dp).semantics { contentDescription = description }) {
        val amplitude = 3.dp.toPx()
        val half = 15.dp.toPx()
        val middle = size.height / 2f
        val path = Path().apply {
            moveTo(0f, middle)
            var x = 0f
            var up = true
            while (x < size.width) {
                val next = minOf(x + half, size.width)
                quadraticTo((x + next) / 2f, if (up) middle - amplitude * 2f else middle + amplitude * 2f, next, middle)
                x = next
                up = !up
            }
        }
        val stroke = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round)
        drawPath(path, color.copy(alpha = 0.3f), style = stroke)
        val fraction = progress().coerceIn(0f, 1f)
        clipRect(
            left = if (rtl) size.width * (1f - fraction) else 0f,
            right = if (rtl) size.width else size.width * fraction,
        ) { drawPath(path, color, style = stroke) }
    }
}

private fun Modifier.sceneBackground(chapter: RecapChapter): Modifier = drawBehind {
    val brush = when (chapter) {
        RecapChapter.INTRO -> Brush.radialGradient(
            0f to Color(0xFF7A5F06), 0.45f to Color(0xFF2B2204), 1f to WarmBlack,
            center = Offset(size.width / 2f, size.height), radius = size.height * 0.75f,
        )
        RecapChapter.TIME -> Brush.radialGradient(
            0f to Color(0xFF6B5206), 0.5f to Color(0xFF241C05), 1f to WarmBlack,
            center = Offset(size.width * 0.2f, size.height), radius = size.height * 0.8f,
        )
        RecapChapter.TRACK -> Brush.verticalGradient(
            0f to Color(0xFFEFE7C9), 0.38f to Color(0xFFDCD2AC), 0.66f to Color(0xFFB7B093), 1f to Color(0xFF6D6852),
        )
        RecapChapter.ARTISTS -> Brush.radialGradient(
            0f to Color(0xFF6A4F06), 0.55f to Color(0xFF241C05), 1f to WarmBlack,
            center = Offset(size.width / 2f, size.height * 0.3f), radius = size.height * 0.7f,
        )
        RecapChapter.PROFILE -> Brush.radialGradient(
            0f to Color(0xFF8AA56F), 0.48f to Color(0xFF42532F), 1f to Color(0xFF171D11),
            center = Offset(size.width * 0.8f, size.height * 0.1f), radius = size.height * 0.9f,
        )
        else -> Brush.radialGradient(
            0f to Color(0xFF5A4606), 0.55f to Color(0xFF1D1705), 1f to WarmBlack,
            center = Offset(size.width / 2f, 0f), radius = size.height * 0.8f,
        )
    }
    drawRect(brush)
}

private fun springCurve(t: Float): Float = if (t >= 1f) 1f else 1f - exp(-6.5f * t) * cos(9.5f * t)

private fun Modifier.storyEntrance(
    motion: () -> Long,
    delay: Int = 0,
    fromX: Float = 0f,
    fromY: Float = 32f,
    initialScale: Float = 1f,
    blur: Float = 14f,
): Modifier = graphicsLayer {
    val elapsed = motion()
    val fraction = ((elapsed - delay) / 900f).coerceIn(0f, 1f)
    val progress = springCurve(fraction)
    alpha = (fraction * 2.4f).coerceIn(0f, 1f)
    translationY = (1f - progress) * fromY.dp.toPx()
    translationX = (1f - progress) * fromX.dp.toPx()
    scaleX = initialScale + (1f - initialScale) * progress
    scaleY = scaleX
    val radius = (1f - fraction * 1.6f).coerceIn(0f, 1f) * blur.dp.toPx()
    renderEffect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && radius > 0.5f) {
        BlurEffect(radius, radius, TileMode.Decal)
    } else null
}

/** Bar that rises from its base once [motion] passes [delay]. */
private fun Modifier.growBar(motion: () -> Long, delay: Int): Modifier = graphicsLayer {
    scaleY = springCurve(((motion() - delay) / 900f).coerceIn(0f, 1f)).coerceAtLeast(0f)
    transformOrigin = TransformOrigin(0.5f, 1f)
}

@Composable
private fun RecapScene(
    data: RecapData,
    chapter: RecapChapter,
    text: RecapText,
    scroll: ScrollState,
    motion: () -> Long,
    selection: RecapSelection,
    callbacks: RecapCallbacks,
    onNext: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val minHeight = maxHeight
        when (chapter) {
            RecapChapter.INTRO -> IntroScene(data, motion, onNext, minHeight, scroll)
            RecapChapter.TIME -> TimeScene(data, text, motion, minHeight, scroll)
            RecapChapter.TRACK -> data.songs.firstOrNull()?.let { TrackScene(it, text, motion, callbacks.play, minHeight, scroll) }
            RecapChapter.ARTISTS -> ArtistsScene(data.artists.take(5), text, motion)
            RecapChapter.PROFILE -> ProfileScene(selection.insights, selection.draft, motion, minHeight, scroll, callbacks)
            else -> SummaryScene(data, selection.sharing, text, motion, callbacks, minHeight, scroll)
        }
    }
}

@Composable
private fun IntroScene(data: RecapData, motion: () -> Long, onNext: () -> Unit, minHeight: Dp, scroll: ScrollState) {
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = minHeight).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Row(Modifier.height(200.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.Bottom) {
            CoverBars.forEachIndexed { position, height ->
                Box(Modifier.width(14.dp).height(height.dp).growBar(motion, position * 50).clip(RoundedCornerShape(7.dp))
                    .background(Brush.verticalGradient(listOf(GoldLight, Color(0xFFC9A52E)))))
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(data.year.toString(), Modifier.storyEntrance(motion, delay = 300, initialScale = 0.9f, blur = 20f).semantics { heading() },
            style = TextStyle(fontSize = 112.sp, lineHeight = 112.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-5).sp),
            color = GoldLight)
        Text(stringResource(R.string.recap_s_cover_subtitle), Modifier.storyEntrance(motion, delay = 420),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium, color = Color.White)
        Spacer(Modifier.height(36.dp))
        Row(Modifier.storyEntrance(motion, delay = 700).glass(CircleShape).clickable(role = Role.Button, onClick = onNext)
            .padding(start = 24.dp, end = 30.dp, top = 15.dp, bottom = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.play), null, Modifier.size(22.dp), tint = Color.White)
            Text(stringResource(R.string.recap_s_start), Modifier.padding(start = 10.dp),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, color = Color.White)
        }
    }
}

@Composable
private fun TimeScene(data: RecapData, text: RecapText, motion: () -> Long, minHeight: Dp, scroll: ScrollState) {
    val minutes = text.number(data.milliseconds / 60_000)
    val peak = data.habits.busiestMonth.takeIf { data.month == null }
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = minHeight).padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            Text(stringResource(R.string.recap_s_listened), Modifier.storyEntrance(motion), style = MaterialTheme.typography.titleMedium,
                color = GoldSoft)
            Text(minutes, Modifier.storyEntrance(motion, delay = 120, blur = 18f).semantics { heading() },
                style = TextStyle(fontSize = 84.sp, lineHeight = 88.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-4).sp),
                color = GoldLight, maxLines = 1)
            Text(stringResource(R.string.recap_s_minutes_in, data.year.toString()), Modifier.storyEntrance(motion, delay = 220),
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium, color = Color.White)
            Text(text.plays(data.plays) + " · " + stringResource(R.string.recap_distinct_tracks) + " " + text.number(data.distinctTracks),
                Modifier.padding(top = 8.dp).storyEntrance(motion, delay = 300), style = MaterialTheme.typography.bodyMedium, color = GoldSoft)
        }
        Column(Modifier.padding(vertical = 24.dp)) {
            val biggest = data.months.maxOfOrNull { it.milliseconds }?.coerceAtLeast(1L) ?: 1L
            Row(Modifier.fillMaxWidth().height(150.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom) {
                data.months.forEachIndexed { position, month ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.fillMaxWidth().widthIn(max = 20.dp).height((14 + 106 * month.milliseconds.toFloat() / biggest).dp)
                            .growBar(motion, 200 + position * 50).clip(CircleShape)
                            .background(if (month.month == peak) GoldLight else Color.White.copy(alpha = 0.34f)))
                        Text(text.month(month.month, short = true).take(1).uppercase(), style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFE6DCC0), maxLines = 1)
                    }
                }
            }
            if (peak != null) Text(stringResource(R.string.recap_s_peak_month, text.month(peak)), Modifier.padding(top = 12.dp)
                .storyEntrance(motion, delay = 800), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = GoldLight)
        }
        Row(Modifier.fillMaxWidth().storyEntrance(motion, delay = 900), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            data.habits.hour?.let { FactChip(stringResource(R.string.recap_s_hour_value, it), stringResource(R.string.recap_s_fav_hour), Modifier.weight(1f)) }
            data.habits.weekday?.let { FactChip(text.weekday(it), stringResource(R.string.recap_s_fav_day), Modifier.weight(1f)) }
            if (data.habits.longestStreak > 0) FactChip(text.days(data.habits.longestStreak), stringResource(R.string.recap_s_streak), Modifier.weight(1f))
        }
    }
}

@Composable
private fun FactChip(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier.glass(RoundedCornerShape(22.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = GoldLight,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelSmall, color = GoldSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TrackScene(entry: RecapEntry, text: RecapText, motion: () -> Long, onPlay: () -> Unit, minHeight: Dp, scroll: ScrollState) {
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = minHeight).padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        RecapArtwork(entry, Modifier.fillMaxWidth(0.78f).widthIn(max = 320.dp).aspectRatio(1f)
            .storyEntrance(motion, delay = 100, initialScale = 0.84f, blur = 0f).shadow(24.dp, RoundedCornerShape(26.dp)), radius = 26)
        Column(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.year_in_music_top_track), Modifier.storyEntrance(motion, delay = 260),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = CreamInk)
            Text(entry.title, Modifier.storyEntrance(motion, delay = 340).semantics { heading() },
                style = TextStyle(fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.SemiBold), color = Color.White,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (entry.subtitle.isNotBlank()) Text(entry.subtitle, Modifier.storyEntrance(motion, delay = 420),
                style = MaterialTheme.typography.titleMedium, color = Color(0xFFF4EFD9), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.fillMaxWidth().storyEntrance(motion, delay = 520), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(text.minutes(entry.milliseconds) + " · " + text.plays(entry.plays),
                Modifier.weight(1f).glass(CircleShape).padding(horizontal = 18.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Color.White, textAlign = TextAlign.Center)
            GlassButton(R.drawable.play, stringResource(R.string.play), onPlay, 64.dp, Color.White)
        }
    }
}

private class ArtistSpot(val x: Float, val y: Float, val size: Int)

private val ArtistSpots = listOf(
    ArtistSpot(0.5f, 0.27f, 160), ArtistSpot(0.22f, 0.58f, 112), ArtistSpot(0.78f, 0.6f, 104),
    ArtistSpot(0.36f, 0.85f, 84), ArtistSpot(0.68f, 0.86f, 76),
)

@Composable
private fun ArtistsScene(artists: List<RecapEntry>, text: RecapText, motion: () -> Long) {
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        Text(stringResource(R.string.recap_s_your_artists), Modifier.padding(start = 24.dp, top = 8.dp).storyEntrance(motion).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = Color.White)
        artists.forEachIndexed { position, artist ->
            val spot = ArtistSpots[position]
            val width = spot.size.dp + 60.dp
            Column(Modifier.width(width).offset(x = maxWidth * spot.x - width / 2, y = maxHeight * spot.y - spot.size.dp / 2)
                .storyEntrance(motion, delay = 150 + position * 130, initialScale = 0.7f, blur = 0f),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    RecapArtwork(artist, Modifier.size(spot.size.dp).border(if (position == 0) 4.dp else 3.dp,
                        Gold.copy(alpha = if (position < 3) 1f else 0.6f), CircleShape).padding(3.dp))
                    Box(Modifier.align(Alignment.TopEnd).size(30.dp).clip(CircleShape).background(Gold), contentAlignment = Alignment.Center) {
                        Text(text.number((position + 1).toLong()), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = GoldInk)
                    }
                }
                Text(artist.title, Modifier.padding(top = 6.dp), style = if (position == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                if (position < 3) Text(text.minutes(artist.milliseconds), style = MaterialTheme.typography.labelMedium, color = GoldSoft)
            }
        }
    }
}

@Composable
private fun ProfileScene(
    saved: RecapInsights,
    draft: RecapDraft?,
    motion: () -> Long,
    minHeight: Dp,
    scroll: ScrollState,
    callbacks: RecapCallbacks,
) {
    val insights: RecapInsights = draft?.current ?: saved
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = minHeight).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.storyEntrance(motion).glass(CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.small_icon), null, Modifier.size(16.dp), tint = Color.White)
                Text(stringResource(R.string.recap_s_profile_tag), Modifier.padding(start = 6.dp),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = Color.White)
            }
            when (insights) {
                is RecapInsights.Ready -> {
                    DustSwapText(insights.profile, Modifier.storyEntrance(motion, delay = 240, blur = 18f).semantics { heading() },
                        style = TextStyle(fontSize = 25.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold), color = Color.White)
                    DustSwapText(insights.analysis, Modifier.storyEntrance(motion, delay = 520),
                        style = MaterialTheme.typography.bodyLarge, color = Color(0xFFEDE6C2))
                }
                else -> Text(stringResource(R.string.recap_ai_loading), Modifier.storyEntrance(motion, delay = 240),
                    style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.85f))
            }
        }
        if (insights is RecapInsights.Ready) Column(Modifier.padding(top = 20.dp)) {
            if (insights.moods.isNotEmpty()) {
                Text(stringResource(R.string.recap_s_mood_title), Modifier.padding(start = 4.dp, bottom = 10.dp).storyEntrance(motion, delay = 700),
                    style = MaterialTheme.typography.bodyMedium, color = Color(0xFFEDE6C2))
                insights.moods.chunked(2).forEachIndexed { row, pair ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEachIndexed { column, mood ->
                            Box(Modifier.weight(1f).storyEntrance(motion, delay = 800 + (row * 2 + column) * 120)
                                .clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.1f))
                                .drawBehind {
                                    drawRect(GoldLight.copy(alpha = 0.28f), size = Size(size.width * mood.percent / 100f, size.height))
                                }.border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(22.dp))) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(mood.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${mood.percent}%", style = MaterialTheme.typography.bodyMedium, color = GoldLight)
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Text(if (insights.generatedByAi) stringResource(R.string.recap_ai_disclaimer)
                else insights.failureReason?.let { stringResource(R.string.recap_ai_failed, it) } ?: stringResource(R.string.recap_local_disclaimer),
                Modifier.padding(start = 4.dp, top = 4.dp).storyEntrance(motion, delay = 1200),
                style = MaterialTheme.typography.bodySmall, color = Color(0xFFE6E0C0))
            val loading = draft?.loading == true
            Column(Modifier.padding(top = 8.dp).storyEntrance(motion, delay = 1300), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassButton(R.drawable.arrow_back, stringResource(R.string.recap_regen_previous), { callbacks.moveDraft(-1) }, 44.dp,
                        Color.White, enabled = draft != null && draft.index > 0 && !loading)
                    Row(Modifier.height(44.dp).glass(CircleShape)
                        .clickable(enabled = !loading, role = Role.Button, onClick = callbacks.regenerate)
                        .padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        else Icon(painterResource(R.drawable.auto_awesome), null, Modifier.size(18.dp), tint = Color.White)
                        Text(stringResource(if (loading) R.string.recap_regen_loading else R.string.recap_regen_button),
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                    GlassButton(R.drawable.arrow_forward, stringResource(R.string.recap_regen_next), { callbacks.moveDraft(1) }, 44.dp,
                        Color.White, enabled = draft != null && draft.index < draft.history.lastIndex && !loading)
                }
                if (draft != null) Row(Modifier.height(44.dp).glass(CircleShape)
                    .clickable(enabled = !loading, role = Role.Button, onClick = callbacks.keepDraft)
                    .padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.check), null, Modifier.size(18.dp), tint = GoldLight)
                    Text(stringResource(R.string.recap_regen_keep), style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold, color = GoldLight)
                }
            }
        }
    }
}

/**
 * Text that, when [text] changes, turns to dust: every glyph breaks off, left to right, and drifts away
 * (like a snap of the fingers) while the new text fades in.
 */
@Composable
private fun DustSwapText(text: String, modifier: Modifier, style: TextStyle, color: Color) {
    val measurer = rememberTextMeasurer()
    val textStyle = remember(style, color) { style.merge(TextStyle(color = color)) }
    var width by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf(text) }
    var leaving by remember { mutableStateOf<String?>(null) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(text) {
        if (text == current) return@LaunchedEffect
        leaving = current
        current = text
        progress.snapTo(0f)
        progress.animateTo(1f, tween(DustMs, easing = LinearEasing))
        leaving = null
    }
    val outgoing = remember(leaving, width, textStyle) {
        leaving?.takeIf { width > 0 }?.let { measurer.measure(AnnotatedString(it), textStyle, constraints = Constraints(maxWidth = width)) }
    }
    val glyphs = remember(textStyle) { HashMap<Char, TextLayoutResult>() }
    Box(modifier.fillMaxWidth().onSizeChanged { width = it.width }.drawWithContent {
        drawContent()
        val layout = outgoing ?: return@drawWithContent
        val t = progress.value
        val unit = density
        val source = layout.layoutInput.text.text
        for (index in source.indices) {
            val char = source[index]
            if (char.isWhitespace()) continue
            val box = layout.getBoundingBox(index)
            val glyph = glyphs.getOrPut(char) { measurer.measure(char.toString(), textStyle) }
            val a = dustSeed(index, 1)
            val b = dustSeed(index, 2)
            val c = dustSeed(index, 3)
            val local = ((t - (box.left / layout.size.width.coerceAtLeast(1)) * 0.45f - a * 0.12f) / 0.43f).coerceIn(0f, 1f)
            if (local <= 0f) {
                drawText(glyph, topLeft = box.topLeft)
                continue
            }
            val dx = local * (70f + 110f * b) * unit
            val dy = (local * (c - 0.5f) * 70f - local * local * 45f) * unit
            val alpha = (1f - local).let { it * it }
            val size = 1f - 0.5f * local
            withTransform({
                translate(dx, dy)
                rotate((c - 0.5f) * 110f * local, box.center)
                scale(size, size, box.center)
            }) { drawText(glyph, topLeft = box.topLeft, alpha = alpha) }
            for (speck in 0 until 2) {
                val s = dustSeed(index, 10 + speck)
                drawCircle(color.copy(alpha = alpha * 0.8f), radius = (1f + 1.4f * s) * unit,
                    center = box.center + Offset(dx * (1.15f + 0.6f * s), dy * (0.8f + 0.9f * b) - 10f * unit * local * s))
            }
        }
    }) {
        Text(current, Modifier.graphicsLayer { alpha = if (leaving == null) 1f else ((progress.value - 0.4f) / 0.5f).coerceIn(0f, 1f) },
            style = textStyle)
    }
}

/** Stable pseudo random number in 0..1 for glyph [index], so the dust looks the same on every frame. */
private fun dustSeed(index: Int, salt: Int): Float {
    var h = index * 374761393 + salt * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

private const val DustMs = 1300

@Composable
private fun SummaryScene(
    data: RecapData,
    sharing: Boolean,
    text: RecapText,
    motion: () -> Long,
    callbacks: RecapCallbacks,
    minHeight: Dp,
    scroll: ScrollState,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = minHeight).padding(horizontal = 30.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
        Column(Modifier.fillMaxWidth().storyEntrance(motion, initialScale = 0.94f, blur = 16f)
            .clip(RoundedCornerShape(36.dp)).border(1.dp, Gold.copy(alpha = 0.35f), RoundedCornerShape(36.dp))
            .background(Brush.radialGradient(0f to Color(0xFF8A6C0B), 0.55f to Color(0xFF3D3005), 1f to Color(0xFF1C1604),
                center = Offset(900f, 0f), radius = 1400f))
            .padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EqMark(GoldLight)
                Text(stringResource(R.string.app_name), Modifier.padding(start = 8.dp).weight(1f),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = GoldLight)
                Text(data.year.toString(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = GoldLight)
            }
            Column {
                Text(text.number(data.milliseconds / 60_000), style = TextStyle(fontSize = 52.sp, lineHeight = 54.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (-2).sp), color = GoldLight, maxLines = 1)
                Text(stringResource(R.string.year_in_music_minutes_unit), style = MaterialTheme.typography.bodyMedium, color = GoldSoft)
            }
            data.artists.firstOrNull()?.let { artist ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RecapArtwork(artist, Modifier.size(72.dp).border(3.dp, Gold, CircleShape).padding(3.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.recap_s_artist_of_year), style = MaterialTheme.typography.labelMedium, color = GoldSoft)
                        Text(artist.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                data.songs.take(3).forEachIndexed { position, song ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(text.number((position + 1).toLong()), Modifier.width(22.dp), style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold, color = GoldLight)
                        RecapArtwork(song, Modifier.size(44.dp), radius = 10)
                        Column(Modifier.weight(1f)) {
                            Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (song.subtitle.isNotBlank()) Text(song.subtitle, style = MaterialTheme.typography.labelMedium,
                                color = GoldSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().storyEntrance(motion, delay = 400), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(CircleShape).background(Gold).clickable(enabled = !sharing, role = Role.Button, onClick = callbacks.share)
                .padding(vertical = 15.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (sharing) ShareProgress() else Icon(painterResource(R.drawable.share), null, Modifier.size(20.dp), tint = GoldInk)
                Text(stringResource(R.string.share), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = GoldInk)
            }
            Row(Modifier.weight(1f).glass(CircleShape).clickable(role = Role.Button, onClick = callbacks.replay).padding(vertical = 15.dp),
                horizontalArrangement = Arrangement.Center) {
                Text(stringResource(R.string.recap_s_rewatch), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium, color = Color.White)
            }
        }
    }
}
