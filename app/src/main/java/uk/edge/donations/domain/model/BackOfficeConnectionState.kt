package uk.edge.donations.domain.model

enum class BackOfficeConnectionStatus {
    NEEDS_SETUP,
    READY_TO_SYNC,
    SYNCING,
    CONNECTED,
    RETRYING,
    OFFLINE,
}

enum class SyncLaneStatus {
    NEEDS_SETUP,
    READY_TO_SYNC,
    SYNCING,
    CONNECTED,
    RETRYING,
    OFFLINE,
    LOCAL_ONLY,
}

data class SyncLaneState(
    val status: SyncLaneStatus = SyncLaneStatus.NEEDS_SETUP,
    val pendingCount: Int = 0,
    val lastSuccessfulSyncAt: Long? = null,
    val detail: String? = null,
)

data class BackOfficeConnectionState(
    val status: BackOfficeConnectionStatus = BackOfficeConnectionStatus.NEEDS_SETUP,
    val pendingCount: Int = 0,
    val lastSuccessfulSyncAt: Long? = null,
    val detail: String? = null,
    val settingsLane: SyncLaneState = SyncLaneState(),
    val salesLane: SyncLaneState = SyncLaneState(),
    val closeLane: SyncLaneState = SyncLaneState(),
)
