package uk.edge.donations.data.local

import androidx.room.TypeConverter
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.PaymentStatus

class RoomConverters {
    @TypeConverter
    fun toPaymentStatus(value: String): PaymentStatus = PaymentStatus.valueOf(value)

    @TypeConverter
    fun fromPaymentStatus(value: PaymentStatus): String = value.name

    @TypeConverter
    fun toDonationSyncStatus(value: String): DonationSyncStatus = DonationSyncStatus.valueOf(value)

    @TypeConverter
    fun fromDonationSyncStatus(value: DonationSyncStatus): String = value.name
}
