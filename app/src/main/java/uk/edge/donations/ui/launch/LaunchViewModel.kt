package uk.edge.donations.ui.launch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import uk.edge.donations.data.local.PreferencesDataSource

data class LaunchUiState(
    val ready: Boolean = false,
    val destination: LaunchDestination = LaunchDestination.PAIRING,
)

enum class LaunchDestination {
    PAIRING,
    HOME,
}

class LaunchViewModel(
    private val preferencesDataSource: PreferencesDataSource,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(LaunchUiState())
    val uiState: StateFlow<LaunchUiState> = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesDataSource.ensureDefaults()
            val config = preferencesDataSource.readConfig()
            val isPaired = preferencesDataSource.isPaired(config)
            val isTerminalReady = preferencesDataSource.isTerminalReady.valueOrFalse()
            mutableUiState.value = LaunchUiState(
                ready = true,
                destination = when {
                    !isPaired || !isTerminalReady -> LaunchDestination.PAIRING
                    else -> LaunchDestination.HOME
                },
            )
        }
    }
}

private suspend fun kotlinx.coroutines.flow.Flow<Boolean>.valueOrFalse(): Boolean = runCatching { first() }.getOrDefault(false)
