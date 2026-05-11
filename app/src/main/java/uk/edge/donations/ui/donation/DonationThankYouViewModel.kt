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
import kotlinx.coroutines.launch
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.service.ReceiptPrinter

data class DonationThankYouUiState(
    val title: String = "Thank you",
    val message: String = "",
    val amountMinor: Long = 0,
    val showPrintReceipt: Boolean = false,
    val printButtonLabel: String = "Print receipt",
    val footerMessage: String = "",
)

class DonationThankYouViewModel(
    private val sessionStore: DonationSessionStore,
    private val preferencesDataSource: PreferencesDataSource,
    private val receiptPrinter: ReceiptPrinter,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(DonationThankYouUiState())
    private val mutableReturnHome = MutableSharedFlow<Unit>()
    private var started = false
    private var returnedHome = false
    private var printingInProgress = false

    val uiState: StateFlow<DonationThankYouUiState> = mutableUiState.asStateFlow()
    val returnHome: SharedFlow<Unit> = mutableReturnHome.asSharedFlow()

    init {
        viewModelScope.launch {
            val record = sessionStore.state.value.lastCompletedDonation
            val printEnabled = runCatching { preferencesDataSource.readConfig().receiptSettings.printEnabled }.getOrDefault(true)
            mutableUiState.value = if (record == null) {
                DonationThankYouUiState(message = "Ready for the next donation.")
            } else {
                DonationThankYouUiState(
                    title = if (record.status == PaymentStatus.APPROVED) "Thank you" else "Donation not completed",
                    message = if (record.status == PaymentStatus.APPROVED) record.thankYouMessage else record.message,
                    amountMinor = record.amountMinor,
                    showPrintReceipt = record.status == PaymentStatus.APPROVED && printEnabled,
                    footerMessage = if (record.status == PaymentStatus.APPROVED) {
                        if (printEnabled) "Print a receipt or return to donations." else "Returning to donation tiles."
                    } else {
                        "Returning to donation tiles."
                    },
                )
            }
        }
    }

    fun startAutoReturn() {
        if (started) return
        started = true
        viewModelScope.launch {
            delay(5_000)
            if (printingInProgress) return@launch
            returnHome()
        }
    }

    fun printReceipt() {
        val record = sessionStore.state.value.lastCompletedDonation ?: return
        if (record.status != PaymentStatus.APPROVED) return
        viewModelScope.launch {
            if (printingInProgress) return@launch
            printingInProgress = true
            mutableUiState.value = mutableUiState.value.copy(
                printButtonLabel = "Printing…",
                footerMessage = "Sending receipt to printer…",
            )
            val printed = receiptPrinter.printDonationReceipt(record)
            mutableUiState.value = mutableUiState.value.copy(
                printButtonLabel = if (printed) "Receipt printed" else "Print receipt",
                footerMessage = if (printed) "Receipt sent. Returning to donation tiles." else "Receipt could not be printed.",
            )
            if (printed) {
                delay(1_000)
                returnHome()
            } else {
                printingInProgress = false
            }
        }
    }

    fun done() {
        viewModelScope.launch { returnHome() }
    }

    private suspend fun returnHome() {
        if (returnedHome) return
        returnedHome = true
        sessionStore.clear()
        mutableReturnHome.emit(Unit)
    }
}
