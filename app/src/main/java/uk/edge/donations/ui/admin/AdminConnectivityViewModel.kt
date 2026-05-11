package uk.edge.donations.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uk.edge.donations.data.service.TerminalConnectivityService
import uk.edge.donations.domain.model.BackOfficeConnectionState
import uk.edge.donations.domain.model.TerminalConnectivityState
import uk.edge.donations.domain.service.BackOfficeSyncService

data class AdminConnectivityUiState(
    val backOfficeState: BackOfficeConnectionState = BackOfficeConnectionState(),
    val terminalConnectivityState: TerminalConnectivityState = TerminalConnectivityState(),
    val isSyncingNow: Boolean = false,
)

class AdminConnectivityViewModel(
    private val backOfficeSyncService: BackOfficeSyncService,
    terminalConnectivityService: TerminalConnectivityService,
) : ViewModel() {
    private val mutableMessages = MutableSharedFlow<String>()
    private val mutableSyncingNow = kotlinx.coroutines.flow.MutableStateFlow(false)

    val messages: SharedFlow<String> = mutableMessages.asSharedFlow()

    val uiState = combine(
        backOfficeSyncService.connectionState,
        terminalConnectivityService.state,
        mutableSyncingNow,
    ) { backOfficeState, terminalConnectivityState, isSyncingNow ->
        AdminConnectivityUiState(
            backOfficeState = backOfficeState,
            terminalConnectivityState = terminalConnectivityState,
            isSyncingNow = isSyncingNow,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AdminConnectivityUiState(),
    )

    fun syncNow() {
        if (mutableSyncingNow.value) return
        mutableSyncingNow.value = true
        viewModelScope.launch {
            backOfficeSyncService.requestSync()
            mutableMessages.emit("Sync requested. Check the top bar for status.")
            mutableSyncingNow.value = false
        }
    }
}
