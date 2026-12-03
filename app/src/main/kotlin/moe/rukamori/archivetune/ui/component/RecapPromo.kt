/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.RecapHeroDismissedYearKey
import moe.rukamori.archivetune.recap.RecapEntry
import moe.rukamori.archivetune.recap.RecapEntryKind
import moe.rukamori.archivetune.recap.sync.RecapSyncState
import moe.rukamori.archivetune.recap.sync.RecapSyncViewModel
import moe.rukamori.archivetune.ui.screens.RecapArtwork
import moe.rukamori.archivetune.utils.rememberPreference

private val Gold = Color(0xFFE9C84F)
private val GoldLight = Color(0xFFF6E391)
private val GoldSoft = Color(0xFFEADFB8)
private val GoldInk = Color(0xFF2B2100)
private val GoldBorder = Color(0x4DE9C84F)
private val CardBrush = Brush.radialGradient(
    0f to Color(0xFF80640A), 0.52f to Color(0xFF3B2E05), 1f to Color(0xFF1C1604),
    center = Offset(900f, 0f), radius = 1100f,
)

/** Which year's recap is being promoted: December for the current year, January for the year that just ended. */
internal fun recapPromoYear(today: LocalDate = LocalDate.now()): Int? = when (today.month) {
    Month.DECEMBER -> today.year
    Month.JANUARY -> today.year - 1
    else -> null
}

/** Top artists of [year] when it has listening data to show, null while loading or when there is none. */
@Composable
internal fun rememberRecapPromoArtists(year: Int?, refresh: Any?): List<RecapEntry>? {
    val database = LocalDatabase.current
    var artists by remember(year) { mutableStateOf<List<RecapEntry>?>(null) }
    LaunchedEffect(year, refresh) {
        artists = if (year == null) null else withContext(Dispatchers.IO) {
            val start = LocalDate.of(year, 1, 1).atStartOfDay()
            val from = start.toInstant(ZoneOffset.UTC).toEpochMilli()
            val to = minOf(start.plusYears(1), LocalDateTime.now()).toInstant(ZoneOffset.UTC).toEpochMilli() + 1L
            if (database.recapDao.totals(from, to).milliseconds <= 0L) null
            else database.recapDao.artists(from, to).take(3).map {
                RecapEntry(it.id, it.title, it.subtitle, it.artwork, it.milliseconds, it.plays, RecapEntryKind.ARTIST)
            }
        }
    }
    return artists
}

/** Starts the account sync while a recap promo is on screen and returns its state, so the promo refreshes when it ends. */
@Composable
private fun rememberRecapSyncState(year: Int?): RecapSyncState {
    if (year == null) return RecapSyncState.Idle
    val model = hiltViewModel<RecapSyncViewModel>()
    val state by model.coordinator.state.collectAsStateWithLifecycle()
    return state
}

private val HeroBars = floatArrayOf(0.35f, 0.55f, 0.8f, 0.5f, 0.95f, 0.65f, 1f, 0.7f, 0.9f, 0.45f, 0.75f, 0.4f, 0.6f, 0.3f)

/** Decorative equalizer bars that grow in and then breathe, echoing the app logo. */
@Composable
private fun RecapBars(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "recap_bars")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "recap_bars_phase",
    )
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        val count = HeroBars.size
        val slot = size.width / count
        val barWidth = slot * 0.62f
        HeroBars.forEachIndexed { index, base ->
            val wave = 0.88f + 0.12f * kotlin.math.sin((phase * 2f * Math.PI + index * 0.55).toFloat())
            val height = size.height * base * wave * grow.value
            drawRoundRect(
                color = color,
                topLeft = Offset(index * slot + (slot - barWidth) / 2f, size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

@Composable
private fun GoldRingArtist(entry: RecapEntry, size: Dp, ringAlpha: Float, modifier: Modifier = Modifier) {
    RecapArtwork(entry, modifier.size(size).border(3.dp, Gold.copy(alpha = ringAlpha), CircleShape).padding(3.dp))
}

/** Big dismissible card shown on Home in December. */
@Composable
fun RecapHeroCard(onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val today = remember { LocalDate.now() }
    val year = if (today.month == Month.DECEMBER) today.year else null
    val (dismissedYear, setDismissedYear) = rememberPreference(RecapHeroDismissedYearKey, defaultValue = 0)
    val syncState = rememberRecapSyncState(year)
    val artists = rememberRecapPromoArtists(year, syncState)
    if (year == null || artists == null || dismissedYear == year) return
    val pop = remember { Animatable(0.92f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 300f)) }
    val shape = RoundedCornerShape(34.dp)
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                alpha = ((pop.value - 0.92f) * 12.5f).coerceIn(0f, 1f)
            }
            .height(236.dp)
            .clip(shape)
            .background(CardBrush)
            .border(1.dp, GoldBorder, shape)
            .clickable(role = Role.Button) { onOpen(year) },
    ) {
        RecapBars(
            color = GoldLight.copy(alpha = 0.22f),
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(70.dp).padding(horizontal = 20.dp),
        )
        artists.getOrNull(0)?.let { GoldRingArtist(it, 104.dp, 1f, Modifier.align(Alignment.TopEnd).offset(x = (-76).dp, y = 60.dp)) }
        artists.getOrNull(1)?.let { GoldRingArtist(it, 78.dp, 0.75f, Modifier.align(Alignment.TopEnd).offset(x = (-20).dp, y = 110.dp)) }
        artists.getOrNull(2)?.let { GoldRingArtist(it, 62.dp, 0.55f, Modifier.align(Alignment.TopEnd).offset(x = (-112).dp, y = 150.dp)) }
        Column(Modifier.padding(start = 22.dp, top = 20.dp)) {
            Text(
                stringResource(R.string.recap_home_tag),
                Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.14f))
                    .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape).padding(horizontal = 13.dp, vertical = 5.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFF6E7A8),
            )
            Text(
                year.toString(),
                Modifier.padding(top = 8.dp),
                style = TextStyle(fontSize = 84.sp, lineHeight = 86.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-3).sp),
                color = GoldLight,
            )
            Text(stringResource(R.string.recap_home_subtitle), style = MaterialTheme.typography.bodyMedium, color = GoldSoft)
        }
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 22.dp, bottom = 20.dp).clip(CircleShape).background(Gold)
                .padding(start = 18.dp, end = 22.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.play), null, Modifier.size(18.dp), tint = GoldInk)
            Text(
                stringResource(R.string.recap_home_cta),
                Modifier.padding(start = 8.dp),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = GoldInk,
            )
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(14.dp).size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))
                .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                .clickable(role = Role.Button) { setDismissedYear(year) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.close), stringResource(R.string.recap_home_dismiss), Modifier.size(18.dp), tint = Color.White)
        }
    }
}

/** Compact tile for the Library, shown December 1 to January 31. */
@Composable
fun RecapLibraryTile(onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val year = remember { recapPromoYear() }
    val syncState = rememberRecapSyncState(year)
    val artists = rememberRecapPromoArtists(year, syncState)
    if (year == null || artists == null) return
    val shape = RoundedCornerShape(28.dp)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(shape)
            .background(CardBrush)
            .border(1.dp, GoldBorder, shape)
            .clickable(role = Role.Button) { onOpen(year) }
            .padding(start = 18.dp, end = 14.dp, top = 18.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(84.dp).height(52.dp)) {
            artists.getOrNull(0)?.let { GoldRingArtist(it, 52.dp, 1f) }
            artists.getOrNull(1)?.let { GoldRingArtist(it, 44.dp, 0.75f, Modifier.align(Alignment.CenterStart).offset(x = 34.dp)) }
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.recap_library_title, year),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = GoldLight,
            )
            Text(stringResource(R.string.recap_home_subtitle), style = MaterialTheme.typography.bodySmall, color = GoldSoft)
        }
        Box(Modifier.size(44.dp).clip(CircleShape).background(Gold), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.arrow_forward), stringResource(R.string.recap_home_cta), Modifier.size(22.dp), tint = GoldInk)
        }
    }
}
