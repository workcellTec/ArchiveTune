/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.sync

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Asks for a background sync as soon as a screen that shows recap numbers appears. */
@HiltViewModel
class RecapSyncViewModel @Inject constructor(val coordinator: RecapSyncCoordinator) : ViewModel() {
    init {
        coordinator.request()
    }
}
