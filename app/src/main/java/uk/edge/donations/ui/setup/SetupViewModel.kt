package uk.edge.donations.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.ConfigSyncTrigger
import uk.edge.donations.domain.model.DonationAppConfig
import uk.edge.donations.domain.service.BackOfficeSyncService

data class SetupUiState(
    val ownerName: String = "",
    val pin: String = "",
    val confirmPin: String = "",
    val amount1: String = "1",
    val amount2: String = "2",
    val amount3: String = "5",
    val amount4: String = "10",
    val fixedAmountCount: Int = DonationAppConfig.defaultFixedAmountCount,
    val customAmountEnabled: Boolean = true,
)

class SetupViewModel(
    private val preferencesDataSource: PreferencesDataSource,
    private val backOfficeSyncService: BackOfficeSyncService,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(SetupUiState())
    private val mutableMessages = MutableSharedFlow<String>()
    private val mutableCompleted = MutableSharedFlow<Unit>()

    val uiState: StateFlow<SetupUiState> = mutableUiState.asStateFlow()
    val messages: SharedFlow<String> = mutableMessages.asSharedFlow()
    val completed: SharedFlow<Unit> = mutableCompleted.asSharedFlow()

    fun updateOwnerName(value: String) {
        mutableUiState.value = mutableUiState.value.copy(ownerName = value)
    }

    fun appendPinDigit(digit: Int) {
        val current = mutableUiState.value.pin
        if (current.length >= 8) return
        mutableUiState.value = mutableUiState.value.copy(pin = current + digit.toString())
    }

    fun backspacePin() {
        mutableUiState.value = mutableUiState.value.copy(pin = mutableUiState.value.pin.dropLast(1))
    }

    fun clearPin() {
        mutableUiState.value = mutableUiState.value.copy(pin = "")
    }

    fun acceptPin() {
        mutableUiState.value = mutableUiState.value.copy(confirmPin = "")
    }

    fun appendConfirmPinDigit(digit: Int) {
        val current = mutableUiState.value.confirmPin
        if (current.length >= 8) return
        mutableUiState.value = mutableUiState.value.copy(confirmPin = current + digit.toString())
    }

    fun backspaceConfirmPin() {
        mutableUiState.value = mutableUiState.value.copy(confirmPin = mutableUiState.value.confirmPin.dropLast(1))
    }

    fun clearConfirmPin() {
        mutableUiState.value = mutableUiState.value.copy(confirmPin = "")
    }

    fun updateAmounts(amount1: String, amount2: String, amount3: String, amount4: String) {
        mutableUiState.value = mutableUiState.value.copy(
            amount1 = amount1,
            amount2 = amount2,
            amount3 = amount3,
            amount4 = amount4,
        )
    }

    fun updateFixedAmountCount(count: Int) {
        mutableUiState.value = mutableUiState.value.copy(fixedAmountCount = count.coerceIn(1, 4))
    }

    fun updateCustomAmountEnabled(enabled: Boolean) {
        mutableUiState.value = mutableUiState.value.copy(customAmountEnabled = enabled)
    }

    fun validateOwnerName(onValid: () -> Unit) {
        viewModelScope.launch {
            if (mutableUiState.value.ownerName.trim().isBlank()) {
                mutableMessages.emit("Enter the owner name to continue.")
                return@launch
            }
            onValid()
        }
    }

    fun validatePin(onValid: () -> Unit) {
        viewModelScope.launch {
            if (mutableUiState.value.pin.length < 4) {
                mutableMessages.emit("Use a PIN with at least 4 digits.")
                return@launch
            }
            onValid()
        }
    }

    fun validateConfirmPin(onValid: () -> Unit) {
        viewModelScope.launch {
            if (mutableUiState.value.confirmPin != mutableUiState.value.pin) {
                mutableMessages.emit("PINs do not match.")
                return@launch
            }
            onValid()
        }
    }

    fun validateAmounts(onValid: () -> Unit) {
        viewModelScope.launch {
            val amounts = parseAmounts(requiredCount = mutableUiState.value.fixedAmountCount) ?: run {
                mutableMessages.emit(invalidAmountMessage(mutableUiState.value.fixedAmountCount))
                return@launch
            }
            if (amounts.distinct().size != amounts.size) {
                mutableMessages.emit("Use different donation amounts.")
                return@launch
            }
            onValid()
        }
    }

    fun finishSetup() {
        viewModelScope.launch {
            val currentState = mutableUiState.value
            val amounts = parseAmounts(requiredCount = currentState.fixedAmountCount) ?: run {
                mutableMessages.emit(invalidAmountMessage(currentState.fixedAmountCount))
                return@launch
            }
            preferencesDataSource.completeInitialSetup(
                ownerName = currentState.ownerName,
                adminPin = currentState.pin,
                donationAmounts = amounts,
                fixedAmountCount = currentState.fixedAmountCount,
                customAmountEnabled = currentState.customAmountEnabled,
            )
            runCatching { backOfficeSyncService.syncConfig(ConfigSyncTrigger.INITIAL_SETUP) }
            mutableCompleted.emit(Unit)
        }
    }

    private fun parseAmounts(requiredCount: Int): List<Long>? {
        val values = listOf(
            mutableUiState.value.amount1,
            mutableUiState.value.amount2,
            mutableUiState.value.amount3,
            mutableUiState.value.amount4,
        )
            .take(requiredCount.coerceIn(1, 4))
            .map { input -> input.trim().toLongOrNull()?.times(100) ?: -1L }
        return if (values.any { it <= 0L }) null else values
    }

    private fun invalidAmountMessage(requiredCount: Int): String = if (requiredCount == 1) {
        "Enter one whole donation amount greater than zero."
    } else {
        "Enter $requiredCount whole donation amounts greater than zero."
    }
}
