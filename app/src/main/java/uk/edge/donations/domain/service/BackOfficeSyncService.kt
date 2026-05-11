package uk.edge.donations.domain.service

import kotlinx.coroutines.flow.StateFlow
import uk.edge.donations.domain.model.BackOfficeConnectionState
import uk.edge.donations.domain.model.ConfigSyncTrigger

interface BackOfficeSyncService {
    val connectionState: StateFlow<BackOfficeConnectionState>
    fun requestSync()
    suspend fun flushPendingDonations(): Boolean
    suspend fun pairTerminal(setupCode: String, softwareVersion: String): Boolean
    suspend fun unpairTerminal(): Boolean
    suspend fun syncConfig(trigger: ConfigSyncTrigger): Boolean
}
