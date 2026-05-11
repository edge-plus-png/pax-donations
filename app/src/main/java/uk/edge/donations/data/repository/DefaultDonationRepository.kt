package uk.edge.donations.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.DonationDao
import uk.edge.donations.data.local.toDomain
import uk.edge.donations.data.local.toEntity
import uk.edge.donations.domain.model.DonationSummary
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.model.RefundRecord
import uk.edge.donations.domain.model.ZReportMarker
import uk.edge.donations.domain.repository.DonationRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DefaultDonationRepository(
    private val donationDao: DonationDao,
    private val timeProvider: TimeProvider,
) : DonationRepository {

    override fun observeAllDonations(): Flow<List<uk.edge.donations.domain.model.DonationRecord>> =
        donationDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    override fun observeRecentDonations(limit: Int): Flow<List<uk.edge.donations.domain.model.DonationRecord>> =
        donationDao.observeRecent(limit).map { entities -> entities.map { it.toDomain() } }

    override fun observeRecentRefunds(limit: Int): Flow<List<RefundRecord>> =
        donationDao.observeRecentRefunds(limit).map { entities -> entities.map { it.toDomain() } }

    override fun observeRecentZReportMarkers(limit: Int): Flow<List<ZReportMarker>> =
        donationDao.observeRecentZReportMarkers(limit).map { entities -> entities.map { it.toDomain() } }

    override fun observeTodaySummary(): Flow<DonationSummary> =
        donationDao.observeAll().map { entities ->
            val zoneId = ZoneId.systemDefault()
            val today = LocalDate.ofInstant(Instant.ofEpochMilli(timeProvider.now()), zoneId)
            val todaysApproved = entities.map { it.toDomain() }.filter { record ->
                record.status == PaymentStatus.APPROVED &&
                    LocalDate.ofInstant(Instant.ofEpochMilli(record.createdAt), zoneId) == today
            }
            DonationSummary(
                todayApprovedCount = todaysApproved.size,
                todayApprovedTotalMinor = todaysApproved.sumOf { it.amountMinor },
            )
        }

    override fun observePendingSyncCount(): Flow<Int> = combine(
        donationDao.observePendingDonationSyncCount(),
        donationDao.observePendingRefundSyncCount(),
        donationDao.observePendingCloseSyncCount(),
    ) { donationCount, refundCount, closeCount ->
        donationCount + refundCount + closeCount
    }

    override fun observePendingCloseSyncCount(): Flow<Int> = donationDao.observePendingCloseSyncCount()

    override suspend fun saveDonation(record: uk.edge.donations.domain.model.DonationRecord) {
        donationDao.upsert(record.toEntity())
    }

    override suspend fun saveRefundRecord(record: RefundRecord) {
        donationDao.upsertRefund(record.toEntity())
    }

    override suspend fun saveZReportMarker(marker: ZReportMarker) {
        donationDao.upsertZReportMarker(marker.toEntity())
    }

    override suspend fun getLatestZReportMarker(): ZReportMarker? =
        donationDao.getLatestZReportMarker()?.toDomain()

    override suspend fun getPendingDonations(limit: Int): List<uk.edge.donations.domain.model.DonationRecord> =
        donationDao.getPendingDonations(limit).map { it.toDomain() }

    override suspend fun getPendingRefunds(limit: Int): List<RefundRecord> =
        donationDao.getPendingRefunds(limit).map { it.toDomain() }

    override suspend fun getPendingZReportMarkers(limit: Int): List<ZReportMarker> =
        donationDao.getPendingZReportMarkers(limit).map { it.toDomain() }

    override suspend fun getSummaryForPeriod(startExclusiveMillis: Long?, endInclusiveMillis: Long): DonationSummary {
        val records = donationDao.observeAll().map { entities -> entities.map { it.toDomain() } }
        val allDonations = records.first()
        val approvedInRange = allDonations.filter { record ->
            record.status == PaymentStatus.APPROVED &&
                record.createdAt <= endInclusiveMillis &&
                (startExclusiveMillis == null || record.createdAt > startExclusiveMillis)
        }
        return DonationSummary(
            todayApprovedCount = approvedInRange.size,
            todayApprovedTotalMinor = approvedInRange.sumOf { it.amountMinor },
        )
    }

    override suspend fun markDonationSynced(id: String, syncedAt: Long) {
        donationDao.markSynced(id, syncedAt)
    }

    override suspend fun markDonationSyncFailed(id: String) {
        donationDao.markFailed(id)
    }

    override suspend fun markRefundSynced(id: String, syncedAt: Long) {
        donationDao.markRefundSynced(id, syncedAt)
    }

    override suspend fun markRefundSyncFailed(id: String) {
        donationDao.markRefundFailed(id)
    }

    override suspend fun markZReportMarkerSynced(id: String, syncedAt: Long) {
        donationDao.markZReportMarkerSynced(id, syncedAt)
    }

    override suspend fun markZReportMarkerFailed(id: String) {
        donationDao.markZReportMarkerFailed(id)
    }
}
