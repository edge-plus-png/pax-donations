package uk.edge.donations.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.edge.donations.data.service.TerminalWifiSetupService
import uk.edge.donations.data.service.WifiConnectResult
import uk.edge.donations.data.service.WifiNetworkOption

data class AdminWifiSetupUiState(
    val currentSsid: String? = null,
    val wifiEnabled: Boolean = true,
    val networks: List<WifiNetworkOption> = emptyList(),
    val isRefreshing: Boolean = false,
    val isConnecting: Boolean = false,
    val isSwitchingWifi: Boolean = false,
    val permissionsRequired: Boolean = false,
    val unsupportedMessage: String? = null,
)

class AdminWifiSetupViewModel(
    private val wifiSetupService: TerminalWifiSetupService,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(
        AdminWifiSetupUiState(
            permissionsRequired = wifiSetupService.requiresLocationPermission() && !wifiSetupService.hasRequiredPermissions(),
        ),
    )
    private val mutableMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    val uiState: StateFlow<AdminWifiSetupUiState> =
        mutableUiState.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), mutableUiState.value)
    val messages = mutableMessages.asSharedFlow()

    fun refreshNetworks() {
        viewModelScope.launch {
            if (wifiSetupService.requiresLocationPermission() && !wifiSetupService.hasRequiredPermissions()) {
                mutableUiState.update { it.copy(permissionsRequired = true) }
                return@launch
            }
            mutableUiState.update { it.copy(isRefreshing = true, permissionsRequired = false) }
            val snapshot = wifiSetupService.refreshNetworks()
            val unsupportedMessage = if (snapshot.networks.isEmpty() && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                "Wi-Fi setup inside Donations is not supported on this Android version."
            } else {
                null
            }
            mutableUiState.update {
                it.copy(
                    isRefreshing = false,
                    currentSsid = snapshot.currentSsid,
                    wifiEnabled = snapshot.wifiEnabled,
                    networks = snapshot.networks,
                    unsupportedMessage = unsupportedMessage,
                )
            }
        }
    }

    fun onPermissionsUpdated() {
        mutableUiState.update {
            it.copy(permissionsRequired = wifiSetupService.requiresLocationPermission() && !wifiSetupService.hasRequiredPermissions())
        }
        if (!mutableUiState.value.permissionsRequired) {
            refreshNetworks()
        }
    }

    fun connectToNetwork(network: WifiNetworkOption, password: String?) {
        viewModelScope.launch {
            mutableUiState.update { it.copy(isConnecting = true) }
            val result = wifiSetupService.connect(network, password)
            mutableUiState.update { it.copy(isConnecting = false) }
            when (result) {
                is WifiConnectResult.Success -> {
                    mutableMessages.tryEmit(result.message)
                    delay(900)
                    refreshNetworks()
                }
                is WifiConnectResult.Failure -> mutableMessages.tryEmit(result.message)
            }
        }
    }

    fun toggleWifi() {
        viewModelScope.launch {
            mutableUiState.update { it.copy(isSwitchingWifi = true) }
            val result = if (mutableUiState.value.wifiEnabled) {
                wifiSetupService.disableWifi()
            } else {
                wifiSetupService.enableWifi()
            }
            mutableUiState.update { it.copy(isSwitchingWifi = false) }
            when (result) {
                is WifiConnectResult.Success -> {
                    mutableMessages.tryEmit(result.message)
                    refreshNetworks()
                }
                is WifiConnectResult.Failure -> mutableMessages.tryEmit(result.message)
            }
        }
    }
}
