/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.recap.sync

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NoRecapCloudSync @Inject constructor() : RecapCloudSync {
    override suspend fun sync(): RecapSyncResult = RecapSyncResult.NotAvailable
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RecapCloudSyncModule {
    @Binds
    abstract fun bindRecapCloudSync(impl: NoRecapCloudSync): RecapCloudSync
}
