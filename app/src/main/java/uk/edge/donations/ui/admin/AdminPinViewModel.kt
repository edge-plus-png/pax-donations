package uk.edge.donations.ui.admin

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

data class AdminPinUiState(
    val merchantLabel: String = "",
    val pin: String = "",
    val errorMessage: String? = null,
)

class AdminPinViewModel(
    private val preferencesDataSource: PreferencesDataSource,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(AdminPinUiState())
    private val mutableUnlocked = MutableSharedFlow<Unit>()

    val uiState: StateFlow<AdminPinUiState> = mutableUiState.asStateFlow()
    val unlocked: SharedFlow<Unit> = mutableUnlocked.asSharedFlow()

    init {
        viewModelScope.launch {
            preferencesDataSource.config.collect { config ->
                val merchantLabel = config.merchantName.trim().ifBlank { PreferencesDataSource.DEFAULT_MERCHANT_NAME }
                mutableUiState.value = mutableUiState.value.copy(merchantLabel = merchantLabel)
            }
        }
    }

    fun appendDigit(digit: Int) {
        val currentPin = mutableUiState.value.pin
        if (currentPin.length >= 8) return
        mutableUiState.value = mutableUiState.value.copy(
            pin = currentPin + digit.toString(),
            errorMessage = null,
        )
    }

    fun clear() {
        mutableUiState.value = mutableUiState.value.copy(
            pin = "",
            errorMessage = null,
        )
    }

    fun backspace() {
        mutableUiState.value = mutableUiState.value.copy(
            pin = mutableUiState.value.pin.dropLast(1),
            errorMessage = null,
        )
    }

    fun submit() {
        viewModelScope.launch {
            val valid = preferencesDataSource.verifyAdminPin(mutableUiState.value.pin)
            if (valid) {
                mutableUiState.value = mutableUiState.value.copy(
                    pin = "",
                    errorMessage = null,
                )
                mutableUnlocked.emit(Unit)
            } else {
                mutableUiState.value = mutableUiState.value.copy(errorMessage = "Incorrect terminal PIN.")
            }
        }
    }
}
