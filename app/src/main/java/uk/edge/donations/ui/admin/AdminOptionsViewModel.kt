package uk.edge.donations.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import uk.edge.donations.data.local.PreferencesDataSource

data class AdminOptionsUiState(
    val reportsEnabled: Boolean = true,
    val historyEnabled: Boolean = true,
    val settingsEnabled: Boolean = true,
    val connectivityEnabled: Boolean = true,
    val refundsEnabled: Boolean = false,
    val exitAppEnabled: Boolean = false,
)

class AdminOptionsViewModel(
    preferencesDataSource: PreferencesDataSource,
) : ViewModel() {
    val uiState: StateFlow<AdminOptionsUiState> = preferencesDataSource.config.map { config ->
        AdminOptionsUiState(
            reportsEnabled = config.permissionsProfile.reportsEnabled,
            historyEnabled = config.permissionsProfile.reportsEnabled,
            settingsEnabled = config.permissionsProfile.terminalSettingsEnabled,
            connectivityEnabled = config.permissionsProfile.connectivityToolsEnabled,
            refundsEnabled = config.permissionsProfile.refundsEnabled,
            exitAppEnabled = config.permissionsProfile.exitAppEnabled,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AdminOptionsUiState(),
    )
}
