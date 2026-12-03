/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.graphics.Brush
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

/** Big dismissible card shown on Home in December. */
@Composable
fun RecapHeroCard(onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val today = remember { LocalDate.now() }
    val year = if (today.month == Month.DECEMBER) today.year else null
    val (dismissedYear, setDismissedYear) = rememberPreference(RecapHeroDismissedYearKey, defaultValue = 0)
    val available = rememberRecapAvailable(year)
    if (year == null || !available || dismissedYear == year) return
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(colors.primary, colors.tertiary)))
            .clickable { onOpen(year) },
    ) {
        Column(Modifier.padding(24.dp).heightIn(min = 140.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.recap_home_title, year),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onPrimary,
                modifier = Modifier.padding(end = 40.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 20.dp)) {
                Text(
                    stringResource(R.string.recap_home_subtitle),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.weight(1f),
                )
                Icon(painterResource(R.drawable.arrow_forward), null, tint = colors.onPrimary)
            }
        }
        IconButton(
            onClick = { setDismissedYear(year) },
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
        ) {
            Icon(painterResource(R.drawable.close), stringResource(R.string.recap_home_dismiss), Modifier.size(20.dp), tint = colors.onPrimary)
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
            .clip(RoundedCornerShape(20.dp))
            .background(colors.primaryContainer)
            .clickable { onOpen(year) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.trending_up), null, tint = colors.onPrimaryContainer)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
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
