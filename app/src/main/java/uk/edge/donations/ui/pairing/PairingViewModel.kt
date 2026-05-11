package uk.edge.donations.ui.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.edge.donations.domain.model.ConfigSyncTrigger
import uk.edge.donations.domain.service.BackOfficeSyncService

data class PairingUiState(
    val setupCode: String = "",
    val isBusy: Boolean = false,
    val message: String? = null,
    val isPaired: Boolean = false,
    val terminalReady: Boolean = false,
    val statusNote: String = "",
)

class PairingViewModel(
    private val preferencesDataSource: uk.edge.donations.data.local.PreferencesDataSource,
    private val backOfficeSyncService: BackOfficeSyncService,
    private val softwareVersion: String,
) : ViewModel() {
    private val localState = MutableStateFlow(PairingUiState())
    private val mutablePaired = MutableSharedFlow<Unit>()

    val uiState: StateFlow<PairingUiState> = combine(
        localState,
        preferencesDataSource.config,
        preferencesDataSource.isTerminalReady,
    ) { local, config, terminalReady ->
        local.copy(
            isPaired = preferencesDataSource.isPaired(config),
            terminalReady = terminalReady,
            statusNote = when {
                terminalReady -> "Terminal paired and donation profile loaded from Ops."
                preferencesDataSource.isPaired(config) -> "Terminal paired. Waiting for donation profile from Ops."
                else -> "Enter the setup code from Ops to link this donation terminal."
            },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PairingUiState(),
    )

    val paired: SharedFlow<Unit> = mutablePaired.asSharedFlow()

    fun updateSetupCode(value: String) {
        localState.update { it.copy(setupCode = value, message = null) }
    }

    fun applyScannedSetupCode(value: String) {
        localState.update { it.copy(setupCode = value.trim(), message = null) }
        submit()
    }

    fun refreshProfileIfPaired() {
        viewModelScope.launch {
            val config = preferencesDataSource.readConfig()
            if (!preferencesDataSource.isPaired(config) || preferencesDataSource.hasPublicDonationProfile(config)) return@launch
            runCatching { backOfficeSyncService.syncConfig(ConfigSyncTrigger.APP_LAUNCH) }
        }
    }

    fun submit() {
        val code = uiState.value.setupCode.trim()
        if (code.isBlank()) {
            localState.update { it.copy(message = "Enter the setup code from Ops.") }
            return
        }

        viewModelScope.launch {
            localState.update { it.copy(isBusy = true, message = null) }
            val result = runCatching {
                val paired = backOfficeSyncService.pairTerminal(
                    setupCode = code,
                    softwareVersion = softwareVersion,
                )
                if (!paired) {
                    error("Could not link terminal.")
                }
                runCatching { backOfficeSyncService.syncConfig(ConfigSyncTrigger.INITIAL_SETUP) }
            }

            if (result.isSuccess) {
                val terminalReady = preferencesDataSource.isTerminalReady.first()
                localState.update {
                    it.copy(
                        setupCode = "",
                        isBusy = false,
                        message = if (terminalReady) null else "Terminal linked. Waiting for donation profile from Ops.",
                    )
                }
                if (terminalReady) {
                    mutablePaired.emit(Unit)
                }
            } else {
                localState.update {
                    it.copy(
                        isBusy = false,
                        message = result.exceptionOrNull()?.message ?: "Could not link terminal.",
                    )
                }
            }
        }
    }
}
