package uk.edge.donations.domain.model

data class PaymentResult(
    val status: PaymentStatus,
    val providerTransactionId: String,
    val message: String,
    val responseCode: String? = null,
    val terminalBatchClosed: Boolean = false,
    val reportSavedNotSubmitted: Boolean = false,
    val committedRecord: DonationRecord? = null,
)
