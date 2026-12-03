/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.sync

sealed interface RecapSyncResult {
    /** This build has no cloud (F-Droid/FOSS flavor). */
    data object NotAvailable : RecapSyncResult

    /** No Google account is linked in the Google Drive backup settings. */
    data object NotLinked : RecapSyncResult

    data class Synced(val received: Int, val uploaded: Boolean) : RecapSyncResult

    data object Failed : RecapSyncResult
}

/** Keeps the listening history of one Google account identical on every device that uses it. */
interface RecapCloudSync {
    suspend fun sync(): RecapSyncResult
}
