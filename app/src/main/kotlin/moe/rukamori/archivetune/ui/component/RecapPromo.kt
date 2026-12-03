/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.background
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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.RecapHeroDismissedYearKey
import moe.rukamori.archivetune.utils.rememberPreference

/** Which year's recap is being promoted: December for the current year, January for the year that just ended. */
internal fun recapPromoYear(today: LocalDate = LocalDate.now()): Int? = when (today.month) {
    Month.DECEMBER -> today.year
    Month.JANUARY -> today.year - 1
    else -> null
}

/** True when the promoted year has listening data to show. */
@Composable
internal fun rememberRecapAvailable(year: Int?): Boolean {
    val database = LocalDatabase.current
    var available by remember(year) { mutableStateOf(false) }
    LaunchedEffect(year) {
        available = year != null && withContext(Dispatchers.IO) {
            val start = LocalDate.of(year, 1, 1).atStartOfDay()
            database.recapDao.totals(
                start.toInstant(ZoneOffset.UTC).toEpochMilli(),
                minOf(start.plusYears(1), LocalDateTime.now()).toInstant(ZoneOffset.UTC).toEpochMilli() + 1L,
            ).milliseconds > 0L
        }
    }
    return available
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
        val barWidth = slot * 0.56f
        HeroBars.forEachIndexed { index, base ->
            val wave = 0.84f + 0.16f * kotlin.math.sin((phase * 2f * Math.PI + index * 0.55).toFloat())
            val height = size.height * base * wave * grow.value
            drawRoundRect(
                color = color.copy(alpha = 0.35f + 0.5f * base),
                topLeft = Offset(index * slot + (slot - barWidth) / 2f, size.height - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

/** Big dismissible card shown on Home in December. */
@Composable
fun RecapHeroCard(onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val today = remember { LocalDate.now() }
    val year = if (today.month == Month.DECEMBER) today.year else null
    val (dismissedYear, setDismissedYear) = rememberPreference(RecapHeroDismissedYearKey, defaultValue = 0)
    val available = rememberRecapAvailable(year)
    if (year == null || !available || dismissedYear == year) return
    val colors = MaterialTheme.colorScheme
    val pop = remember { Animatable(0.9f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 300f)) }
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                alpha = ((pop.value - 0.9f) * 10f).coerceIn(0f, 1f)
            }.clip(RoundedCornerShape(32.dp))
            .background(colors.primaryContainer)
            .clickable { onOpen(year) },
    ) {
        RecapBars(
            color = colors.primary,
            modifier = Modifier.align(Alignment.BottomEnd).fillMaxWidth(0.62f).height(120.dp).padding(end = 12.dp, bottom = 0.dp),
        )
        Column(Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.recap_home_tag),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = colors.onPrimary,
                    modifier = Modifier.clip(CircleShape).background(colors.primary).padding(horizontal = 12.dp, vertical = 4.dp),
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { setDismissedYear(year) }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painterResource(R.drawable.close),
                        stringResource(R.string.recap_home_dismiss),
                        Modifier.size(18.dp),
                        tint = colors.onPrimaryContainer,
                    )
                }
            }
            Text(
                year.toString(),
                style = MaterialTheme.typography.displayLarge.copy(fontSize = 84.sp, letterSpacing = (-3).sp, lineHeight = 84.sp),
                fontWeight = FontWeight.Medium,
                color = colors.onPrimaryContainer,
                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
            )
            Row(
                Modifier.clip(CircleShape).background(colors.primary).padding(horizontal = 22.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.play), null, Modifier.size(18.dp), tint = colors.onPrimary)
                Text(
                    stringResource(R.string.recap_home_cta),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.onPrimary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

/** Compact tile for the Library, shown December 1 to January 31. */
@Composable
fun RecapLibraryTile(onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val year = remember { recapPromoYear() }
    val available = rememberRecapAvailable(year)
    if (year == null || !available) return
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(colors.primaryContainer)
            .border(1.5.dp, colors.primary, RoundedCornerShape(28.dp))
            .clickable { onOpen(year) }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RecapBars(color = colors.primary, modifier = Modifier.size(width = 44.dp, height = 32.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                stringResource(R.string.recap_library_title, year),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onPrimaryContainer,
            )
            Text(
                stringResource(R.string.recap_home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimaryContainer.copy(alpha = 0.8f),
            )
        }
        Icon(painterResource(R.drawable.navigate_next), null, tint = colors.onPrimaryContainer)
    }
}
