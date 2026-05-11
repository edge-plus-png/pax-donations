package uk.edge.donations.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.ZReportMarker

@Entity(tableName = "z_report_markers")
data class ZReportMarkerEntity(
    @PrimaryKey val id: String,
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

fun ZReportMarkerEntity.toDomain(): ZReportMarker = ZReportMarker(
    id = id,
    completedAt = completedAt,
    periodStartExclusiveAt = periodStartExclusiveAt,
    totalMinor = totalMinor,
    donationCount = donationCount,
    reportTitle = reportTitle,
    tradingLabel = tradingLabel,
    processorCloseStatus = processorCloseStatus,
    syncStatus = syncStatus,
    syncAttemptCount = syncAttemptCount,
    syncedAt = syncedAt,
    lastProcessorFailureMessage = lastProcessorFailureMessage,
)

fun ZReportMarker.toEntity(): ZReportMarkerEntity = ZReportMarkerEntity(
    id = id,
    completedAt = completedAt,
    periodStartExclusiveAt = periodStartExclusiveAt,
    totalMinor = totalMinor,
    donationCount = donationCount,
    reportTitle = reportTitle,
    tradingLabel = tradingLabel,
    processorCloseStatus = processorCloseStatus,
    syncStatus = syncStatus,
    syncAttemptCount = syncAttemptCount,
    syncedAt = syncedAt,
    lastProcessorFailureMessage = lastProcessorFailureMessage,
)
