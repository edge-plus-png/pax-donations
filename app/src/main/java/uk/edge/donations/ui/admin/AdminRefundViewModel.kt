package uk.edge.donations.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.DonationAppConfig
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.data.service.PositivePaymentCoordinator
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.model.RefundRecord
import uk.edge.donations.domain.repository.DonationRepository
import uk.edge.donations.domain.service.ReceiptPrinter

data class AdminRefundUiState(
    val isProcessing: Boolean = false,
    val isPrinting: Boolean = false,
    val terminalLabel: String = "",
)

class AdminRefundViewModel(
    private val preferencesDataSource: PreferencesDataSource,
    private val donationRepository: DonationRepository,
    private val receiptPrinter: ReceiptPrinter,
    private val positivePaymentCoordinator: PositivePaymentCoordinator,
    private val timeProvider: TimeProvider,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(AdminRefundUiState())
    val uiState = mutableUiState.asStateFlow()

    private val mutableMessages = MutableSharedFlow<AdminRefundFeedback>()
    val messages: SharedFlow<AdminRefundFeedback> = mutableMessages.asSharedFlow()

    init {
        viewModelScope.launch {
            mutableUiState.value = AdminRefundUiState(
                terminalLabel = buildTerminalLabel(preferencesDataSource.readConfig()),
            )
        }
    }

    fun startRefund(amountText: String) {
        if (mutableUiState.value.isProcessing || mutableUiState.value.isPrinting) return
        val amountMinor = parsePoundsToMinor(amountText)
        if (amountMinor == null || amountMinor <= 0L) {
            viewModelScope.launch {
                mutableMessages.emit(AdminRefundFeedback("Enter a valid refund amount first.", true))
            }
            return
        }

        viewModelScope.launch {
            mutableUiState.value = mutableUiState.value.copy(isProcessing = true, isPrinting = false)
            val result = runCatching {
                positivePaymentCoordinator.startRefund(amountMinor, null)
            }.getOrElse { error ->
                mutableUiState.value = mutableUiState.value.copy(isProcessing = false, isPrinting = false)
                mutableMessages.emit(AdminRefundFeedback(error.message ?: "Refund could not be started.", true))
                return@launch
            }

            val feedback = when (result.status) {
                PaymentStatus.APPROVED -> {
                    val config = preferencesDataSource.readConfig()
                    donationRepository.saveRefundRecord(
                        RefundRecord(
                            id = "refund-${timeProvider.now()}",
                            merchantId = config.merchantId,
                            merchantLabel = config.merchantName.ifBlank { "Edge Donations" },
                            terminalId = buildTerminalLabel(config),
                            amountMinor = amountMinor,
                            status = result.status,
                            createdAt = timeProvider.now(),
                            providerTransactionId = result.providerTransactionId,
                            message = result.message,
                            syncStatus = DonationSyncStatus.PENDING,
                            syncAttemptCount = 0,
                            syncedAt = null,
                        ),
                    )
                    mutableUiState.value = mutableUiState.value.copy(isProcessing = false, isPrinting = true)
                    val printed = receiptPrinter.printRefundReceipt(
                        merchantName = config.merchantName.ifBlank { "Edge Donations" },
                        terminalLabel = buildTerminalLabel(config),
                        amountMinor = amountMinor,
                        providerTransactionId = result.providerTransactionId,
                        createdAt = timeProvider.now(),
                        message = result.message.ifBlank { "Refund approved in POSitive." },
                    )
                    AdminRefundFeedback(
                        message = if (printed) {
                            "Refund approved in POSitive and refund receipt printed."
                        } else {
                            "Refund approved in POSitive, but the refund receipt did not print."
                        },
                        isError = !printed,
                        clearAmount = true,
                    )
                }
                PaymentStatus.CANCELLED,
                PaymentStatus.DECLINED,
                PaymentStatus.ERROR,
                PaymentStatus.UNKNOWN,
                -> {
                    val config = preferencesDataSource.readConfig()
                    donationRepository.saveRefundRecord(
                        RefundRecord(
                            id = "refund-${timeProvider.now()}",
                            merchantId = config.merchantId,
                            merchantLabel = config.merchantName.ifBlank { "Edge Donations" },
                            terminalId = buildTerminalLabel(config),
                            amountMinor = amountMinor,
                            status = result.status,
                            createdAt = timeProvider.now(),
                            providerTransactionId = result.providerTransactionId,
                            message = result.message,
                            syncStatus = DonationSyncStatus.LOCAL_ONLY,
                            syncAttemptCount = 0,
                            syncedAt = null,
                        ),
                    )
                    when (result.status) {
                        PaymentStatus.CANCELLED -> AdminRefundFeedback(result.message.ifBlank { "Refund was cancelled." }, true)
                        PaymentStatus.DECLINED -> AdminRefundFeedback(result.message.ifBlank { "Refund was declined." }, true)
                        PaymentStatus.ERROR,
                        PaymentStatus.UNKNOWN,
                        -> AdminRefundFeedback(result.message.ifBlank { "Refund could not be completed." }, true)
                        PaymentStatus.APPROVED -> error("unreachable")
                    }
                }
            }
            mutableUiState.value = mutableUiState.value.copy(isProcessing = false, isPrinting = false)
            mutableMessages.emit(feedback)
        }
    }

    private fun parsePoundsToMinor(value: String): Long? {
        val sanitized = value.replace("£", "").replace(",", "").trim()
        if (sanitized.isBlank()) return null
        return runCatching {
            BigDecimal(sanitized).setScale(2, RoundingMode.UNNECESSARY).movePointRight(2).longValueExact()
        }.getOrNull()
    }

    data class AdminRefundFeedback(
        val message: String,
        val isError: Boolean,
        val clearAmount: Boolean = false,
    )

    private fun buildTerminalLabel(config: DonationAppConfig): String {
        return config.terminalAssignmentId.ifBlank {
            config.processorTid.ifBlank { "Terminal not assigned" }
        }
    }
}
