package uk.edge.donations.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.PaymentStatus

@Entity(tableName = "donations")
data class DonationEntity(
    @PrimaryKey val id: String,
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

fun DonationEntity.toDomain(): DonationRecord = DonationRecord(
    id = id,
    merchantId = merchantId,
    merchantLabel = merchantLabel,
    terminalId = terminalId,
    amountMinor = amountMinor,
    status = status,
    createdAt = createdAt,
    providerTransactionId = providerTransactionId,
    message = message,
    thankYouMessage = thankYouMessage,
    syncStatus = syncStatus,
    syncAttemptCount = syncAttemptCount,
    syncedAt = syncedAt,
)

fun DonationRecord.toEntity(): DonationEntity = DonationEntity(
    id = id,
    merchantId = merchantId,
    merchantLabel = merchantLabel,
    terminalId = terminalId,
    amountMinor = amountMinor,
    status = status,
    createdAt = createdAt,
    providerTransactionId = providerTransactionId,
    message = message,
    thankYouMessage = thankYouMessage,
    syncStatus = syncStatus,
    syncAttemptCount = syncAttemptCount,
    syncedAt = syncedAt,
)
