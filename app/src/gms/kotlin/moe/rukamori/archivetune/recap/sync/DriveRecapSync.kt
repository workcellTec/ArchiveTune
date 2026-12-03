/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.sync

import javax.inject.Inject
import javax.inject.Singleton
import moe.rukamori.archivetune.backup.drive.DriveAuthorizationRepository
import moe.rukamori.archivetune.backup.drive.DriveBackupException
import moe.rukamori.archivetune.backup.drive.DriveBackupSettingsRepository

/**
 * Merges this device's plays with the copy kept in the linked Google account, then stores the union back.
 * Every device runs the same merge, so the devices converge on the same history. Two devices writing at the same
 * moment can overwrite each other once; the next sync of either device restores whatever was lost.
 */
@Singleton
class DriveRecapSync @Inject constructor(
    private val settings: DriveBackupSettingsRepository,
    private val authorization: DriveAuthorizationRepository,
    private val store: DriveRecapRepository,
    private val ledger: RecapPlayLedger,
) : RecapCloudSync {
    override suspend fun sync(): RecapSyncResult {
        val account = settings.get().account ?: return RecapSyncResult.NotLinked
        return try {
            val token = authorization.token(account)
            val remote = store.read(token)
            val received = ledger.merge(remote.plays)
            val uploaded = store.write(token, remote, ledger.export())
            RecapSyncResult.Synced(received, uploaded)
        } catch (failure: DriveBackupException) {
            RecapSyncResult.Failed
        }
    }
}
