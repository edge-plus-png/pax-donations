package uk.edge.donations.domain.repository

import kotlinx.coroutines.flow.Flow
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSummary
import uk.edge.donations.domain.model.RefundRecord
import uk.edge.donations.domain.model.ZReportMarker

interface DonationRepository {
    fun observeAllDonations(): Flow<List<DonationRecord>>
    fun observeRecentDonations(limit: Int = 10): Flow<List<DonationRecord>>
    fun observeRecentRefunds(limit: Int = 10): Flow<List<RefundRecord>>
    fun observeRecentZReportMarkers(limit: Int = 10): Flow<List<ZReportMarker>>
    fun observeTodaySummary(): Flow<DonationSummary>
    fun observePendingSyncCount(): Flow<Int>
    fun observePendingCloseSyncCount(): Flow<Int>
    suspend fun saveDonation(record: DonationRecord)
    suspend fun saveRefundRecord(record: RefundRecord)
    suspend fun saveZReportMarker(marker: ZReportMarker)
    suspend fun getLatestZReportMarker(): ZReportMarker?
    suspend fun getPendingDonations(limit: Int = 25): List<DonationRecord>
    suspend fun getPendingRefunds(limit: Int = 25): List<RefundRecord>
    suspend fun getPendingZReportMarkers(limit: Int = 25): List<ZReportMarker>
    suspend fun getSummaryForPeriod(startExclusiveMillis: Long?, endInclusiveMillis: Long): DonationSummary
    suspend fun markDonationSynced(id: String, syncedAt: Long)
    suspend fun markDonationSyncFailed(id: String)
    suspend fun markRefundSynced(id: String, syncedAt: Long)
    suspend fun markRefundSyncFailed(id: String)
    suspend fun markZReportMarkerSynced(id: String, syncedAt: Long)
    suspend fun markZReportMarkerFailed(id: String)
}
