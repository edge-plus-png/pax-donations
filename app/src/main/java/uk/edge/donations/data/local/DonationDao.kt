package uk.edge.donations.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DonationDao {
    @Query("SELECT * FROM donations ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DonationEntity>>

    @Query("SELECT * FROM donations ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DonationEntity>>

    @Query("SELECT * FROM refunds ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentRefunds(limit: Int): Flow<List<RefundEntity>>

    @Query("SELECT * FROM z_report_markers ORDER BY completedAt DESC LIMIT :limit")
    fun observeRecentZReportMarkers(limit: Int): Flow<List<ZReportMarkerEntity>>

    @Query("SELECT COUNT(*) FROM donations WHERE syncStatus IN ('PENDING', 'FAILED')")
    fun observePendingDonationSyncCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM refunds WHERE syncStatus IN ('PENDING', 'FAILED')")
    fun observePendingRefundSyncCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM z_report_markers WHERE syncStatus IN ('PENDING', 'FAILED')")
    fun observePendingCloseSyncCount(): Flow<Int>

    @Query("SELECT * FROM donations WHERE syncStatus IN ('PENDING', 'FAILED') ORDER BY createdAt ASC LIMIT :limit")
    suspend fun getPendingDonations(limit: Int): List<DonationEntity>

    @Query("SELECT * FROM refunds WHERE syncStatus IN ('PENDING', 'FAILED') ORDER BY createdAt ASC LIMIT :limit")
    suspend fun getPendingRefunds(limit: Int): List<RefundEntity>

    @Query("SELECT * FROM z_report_markers WHERE syncStatus IN ('PENDING', 'FAILED') ORDER BY completedAt ASC LIMIT :limit")
    suspend fun getPendingZReportMarkers(limit: Int): List<ZReportMarkerEntity>

    @Query("SELECT * FROM z_report_markers ORDER BY completedAt DESC LIMIT 1")
    suspend fun getLatestZReportMarker(): ZReportMarkerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DonationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRefund(entity: RefundEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertZReportMarker(entity: ZReportMarkerEntity)

    @Query("UPDATE donations SET syncStatus = 'SYNCED', syncedAt = :syncedAt, syncAttemptCount = syncAttemptCount + 1 WHERE id = :id")
    suspend fun markSynced(id: String, syncedAt: Long)

    @Query("UPDATE donations SET syncStatus = 'FAILED', syncAttemptCount = syncAttemptCount + 1 WHERE id = :id")
    suspend fun markFailed(id: String)

    @Query("UPDATE refunds SET syncStatus = 'SYNCED', syncedAt = :syncedAt, syncAttemptCount = syncAttemptCount + 1 WHERE id = :id")
    suspend fun markRefundSynced(id: String, syncedAt: Long)

    @Query("UPDATE refunds SET syncStatus = 'FAILED', syncAttemptCount = syncAttemptCount + 1 WHERE id = :id")
    suspend fun markRefundFailed(id: String)

    @Query("UPDATE z_report_markers SET syncStatus = 'SYNCED', syncedAt = :syncedAt, syncAttemptCount = syncAttemptCount + 1 WHERE id = :id")
    suspend fun markZReportMarkerSynced(id: String, syncedAt: Long)

    @Query("UPDATE z_report_markers SET syncStatus = 'FAILED', syncAttemptCount = syncAttemptCount + 1 WHERE id = :id")
    suspend fun markZReportMarkerFailed(id: String)
}
