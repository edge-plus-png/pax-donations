package uk.edge.donations.domain.model

data class DonationRecord(
    val id: String,
    val merchantId: String,
    val merchantLabel: String,
    val terminalId: String,
    val amountMinor: Long,
    val status: PaymentStatus,
    val createdAt: Long,
    val providerTransactionId: String,
    val message: String,
    val thankYouMessage: String,
    val syncStatus: DonationSyncStatus,
    val syncAttemptCount: Int,
    val syncedAt: Long?,
)
