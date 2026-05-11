package uk.edge.donations.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import uk.edge.donations.core.format.CurrencyFormatter
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.model.RefundRecord
import uk.edge.donations.domain.model.ZReportMarker
import uk.edge.donations.domain.repository.DonationRepository

data class AdminHistoryUiState(
    val items: List<AdminHistoryItem> = emptyList(),
)

data class AdminHistoryItem(
    val title: String,
    val subtitle: String,
    val meta: String,
    val timestamp: Long,
)

class AdminHistoryViewModel(
    donationRepository: DonationRepository,
) : ViewModel() {
    val uiState: StateFlow<AdminHistoryUiState> = combine(
        donationRepository.observeRecentDonations(limit = 50),
        donationRepository.observeRecentRefunds(limit = 50),
        donationRepository.observeRecentZReportMarkers(limit = 20),
    ) { donations, refunds, zMarkers ->
        val items = buildList {
            addAll(donations.map { it.toHistoryItem() })
            addAll(refunds.map { it.toHistoryItem() })
            addAll(zMarkers.map { it.toHistoryItem() })
        }.sortedByDescending { it.timestamp }

        AdminHistoryUiState(items = items)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AdminHistoryUiState(),
    )

    private fun DonationRecord.toHistoryItem(): AdminHistoryItem {
        val statusLabel = when (status) {
            PaymentStatus.APPROVED -> "Approved donation"
            PaymentStatus.DECLINED -> "Declined donation"
            PaymentStatus.CANCELLED -> "Cancelled donation"
            PaymentStatus.ERROR -> "Donation error"
            PaymentStatus.UNKNOWN -> "Donation needs attention"
        }
        val syncLabel = when (syncStatus) {
            DonationSyncStatus.PENDING -> "Pending sync"
            DonationSyncStatus.FAILED -> "Sync failed"
            DonationSyncStatus.SYNCED -> "Synced"
            DonationSyncStatus.LOCAL_ONLY -> "Local only"
        }
        val detailBits = listOfNotNull(
            CurrencyFormatter.formatMinor(amountMinor),
            providerTransactionId.takeIf { it.isNotBlank() && it != "UNKNOWN" },
            message.takeIf {
                it.isNotBlank() &&
                    !it.equals("Approved", ignoreCase = true) &&
                    !it.equals("Declined", ignoreCase = true) &&
                    !it.equals("Cancelled", ignoreCase = true)
            },
        )

        return AdminHistoryItem(
            title = statusLabel,
            subtitle = detailBits.joinToString(" • "),
            meta = "${formatTimestamp(createdAt)} • $syncLabel",
            timestamp = createdAt,
        )
    }

    private fun RefundRecord.toHistoryItem(): AdminHistoryItem {
        val statusLabel = when (status) {
            PaymentStatus.APPROVED -> "Approved refund"
            PaymentStatus.DECLINED -> "Declined refund"
            PaymentStatus.CANCELLED -> "Cancelled refund"
            PaymentStatus.ERROR -> "Refund error"
            PaymentStatus.UNKNOWN -> "Refund needs attention"
        }
        val detailBits = listOfNotNull(
            CurrencyFormatter.formatMinor(amountMinor),
            providerTransactionId.takeIf { it.isNotBlank() && it != "UNKNOWN" },
            message.takeIf {
                it.isNotBlank() &&
                    !it.equals("Approved", ignoreCase = true) &&
                    !it.equals("Declined", ignoreCase = true) &&
                    !it.equals("Cancelled", ignoreCase = true)
            },
        )

        val syncLabel = when (syncStatus) {
            DonationSyncStatus.PENDING -> "Pending sync"
            DonationSyncStatus.FAILED -> "Sync failed"
            DonationSyncStatus.SYNCED -> "Synced"
            DonationSyncStatus.LOCAL_ONLY -> "Local only"
        }

        return AdminHistoryItem(
            title = statusLabel,
            subtitle = detailBits.joinToString(" • "),
            meta = "${formatTimestamp(createdAt)} • $syncLabel",
            timestamp = createdAt,
        )
    }

    private fun ZReportMarker.toHistoryItem(): AdminHistoryItem = AdminHistoryItem(
        title = reportTitle.ifBlank { "Z-report completed" },
        subtitle = "${CurrencyFormatter.formatMinor(totalMinor)} • $donationCount donation(s)",
        meta = "${formatTimestamp(completedAt)} • ${when (syncStatus) {
            DonationSyncStatus.PENDING -> "Pending close sync"
            DonationSyncStatus.FAILED -> "Close sync failed"
            DonationSyncStatus.SYNCED -> "Close synced"
            DonationSyncStatus.LOCAL_ONLY -> "Local only"
        }}",
        timestamp = completedAt,
    )

    private fun formatTimestamp(value: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(value))
}
