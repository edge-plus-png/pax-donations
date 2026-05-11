package uk.edge.donations.ui.donation

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uk.edge.donations.core.format.CurrencyFormatter

data class DonationCustomAmountUiState(
    val amountMinor: Long = 0,
    val displayAmount: String = CurrencyFormatter.formatMinor(0),
    val canConfirm: Boolean = false,
)

class DonationCustomAmountViewModel(
    private val sessionStore: DonationSessionStore,
) : ViewModel() {
    private var digits: String = ""
    private val mutableUiState = MutableStateFlow(DonationCustomAmountUiState())
    val uiState: StateFlow<DonationCustomAmountUiState> = mutableUiState.asStateFlow()

    fun appendDigit(digit: Int) {
        if (digits.length >= 6) return
        digits += digit.toString()
        refresh()
    }

    fun clear() {
        digits = ""
        refresh()
    }

    fun backspace() {
        digits = digits.dropLast(1)
        refresh()
    }

    fun confirmSelection() {
        val amountMinor = digits.toLongOrNull() ?: 0L
        if (amountMinor > 0L) {
            sessionStore.selectAmount(amountMinor)
        }
    }

    private fun refresh() {
        val amountMinor = digits.toLongOrNull() ?: 0L
        mutableUiState.value = DonationCustomAmountUiState(
            amountMinor = amountMinor,
            displayAmount = CurrencyFormatter.formatMinor(amountMinor),
            canConfirm = amountMinor > 0L,
        )
    }
}
