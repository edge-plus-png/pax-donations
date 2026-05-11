package uk.edge.donations.domain.model

data class ZReportMarker(
    val id: String,
    val completedAt: Long,
    val periodStartExclusiveAt: Long?,
    val totalMinor: Long,
    val donationCount: Int,
    val reportTitle: String,
    val tradingLabel: String,
    val processorCloseStatus: String,
    val syncStatus: DonationSyncStatus,
    val syncAttemptCount: Int,
    val syncedAt: Long?,
    val lastProcessorFailureMessage: String?,
)
