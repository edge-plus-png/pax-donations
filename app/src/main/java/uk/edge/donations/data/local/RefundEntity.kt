package uk.edge.donations.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.model.RefundRecord

@Entity(tableName = "refunds")
data class RefundEntity(
    @PrimaryKey val id: String,
    val merchantId: String,
    val merchantLabel: String,
    val terminalId: String,
    val amountMinor: Long,
    val status: PaymentStatus,
    val createdAt: Long,
    val providerTransactionId: String,
    val message: String,
    val syncStatus: DonationSyncStatus,
    val syncAttemptCount: Int,
    val syncedAt: Long?,
)

fun RefundEntity.toDomain(): RefundRecord = RefundRecord(
    id = id,
    merchantId = merchantId,
    merchantLabel = merchantLabel,
    terminalId = terminalId,
    amountMinor = amountMinor,
    status = status,
    createdAt = createdAt,
    providerTransactionId = providerTransactionId,
    message = message,
    syncStatus = syncStatus,
    syncAttemptCount = syncAttemptCount,
    syncedAt = syncedAt,
)

fun RefundRecord.toEntity(): RefundEntity = RefundEntity(
    id = id,
    merchantId = merchantId,
    merchantLabel = merchantLabel,
    terminalId = terminalId,
    amountMinor = amountMinor,
    status = status,
    createdAt = createdAt,
    providerTransactionId = providerTransactionId,
    message = message,
    syncStatus = syncStatus,
    syncAttemptCount = syncAttemptCount,
    syncedAt = syncedAt,
)
