package uk.edge.donations.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [DonationEntity::class, RefundEntity::class, ZReportMarkerEntity::class],
    version = 4,
    exportSchema = false,
)
@TypeConverters(RoomConverters::class)
abstract class EdgeDonationsDatabase : RoomDatabase() {
    abstract fun donationDao(): DonationDao
}
