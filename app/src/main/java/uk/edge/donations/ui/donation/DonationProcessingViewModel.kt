package uk.edge.donations.ui.donation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.repository.DonationRepository
import uk.edge.donations.domain.service.BackOfficeSyncService
import uk.edge.donations.domain.service.PaymentService
import java.util.UUID

data class DonationProcessingUiState(
    val amountMinor: Long = 0,
    val statusText: String = "Preparing donation...",
)

class DonationProcessingViewModel(
    private val preferencesDataSource: PreferencesDataSource,
    private val donationRepository: DonationRepository,
    private val paymentService: PaymentService,
    private val backOfficeSyncService: BackOfficeSyncService,
    private val sessionStore: DonationSessionStore,
    private val timeProvider: TimeProvider,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(DonationProcessingUiState())
    private val mutableNavigateToThankYou = MutableSharedFlow<Unit>()
    private var started = false

    val uiState: StateFlow<DonationProcessingUiState> = mutableUiState.asStateFlow()
    val navigateToThankYou: SharedFlow<Unit> = mutableNavigateToThankYou.asSharedFlow()

    fun startProcessing() {
        if (started) return
        started = true
        viewModelScope.launch {
            val amountMinor = sessionStore.state.value.selectedAmountMinor ?: run {
                mutableNavigateToThankYou.emit(Unit)
                return@launch
            }
            mutableUiState.value = DonationProcessingUiState(
                amountMinor = amountMinor,
                statusText = "Present card to donate.",
            )

            val paymentResult = paymentService.takeDonation(amountMinor)
            val record = paymentResult.committedRecord ?: run {
                val config = preferencesDataSource.readConfig()
                val now = timeProvider.now()
                DonationRecord(
                    id = UUID.randomUUID().toString(),
                    merchantId = config.merchantCode,
                    merchantLabel = config.merchantName,
                    terminalId = config.terminalAssignmentId,
                    amountMinor = amountMinor,
                    status = paymentResult.status,
                    createdAt = now,
                    providerTransactionId = paymentResult.providerTransactionId,
                    message = paymentResult.message,
                    thankYouMessage = config.thankYouMessage,
                    syncStatus = DonationSyncStatus.PENDING,
                    syncAttemptCount = 0,
                    syncedAt = null,
                ).also { donationRepository.saveDonation(it) }
            }
            sessionStore.setCompletedDonation(record)
            backOfficeSyncService.requestSync()

            mutableUiState.value = DonationProcessingUiState(
                amountMinor = amountMinor,
                statusText = when (paymentResult.status) {
                    PaymentStatus.APPROVED -> "Donation approved."
                    PaymentStatus.DECLINED -> "Donation not completed."
                    PaymentStatus.CANCELLED -> "Donation cancelled."
                    PaymentStatus.ERROR, PaymentStatus.UNKNOWN -> "Donation needs another try."
                },
            )

            delay(900)
            mutableNavigateToThankYou.emit(Unit)
        }
    }
}
