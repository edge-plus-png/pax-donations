package uk.edge.donations.ui.admin

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.BackOfficeConnectionState
import uk.edge.donations.domain.model.ConfigSyncTrigger
import uk.edge.donations.domain.model.DonationAppConfig
import uk.edge.donations.domain.service.BackOfficeSyncService

data class AdminSettingsUiState(
    val config: DonationAppConfig = DonationAppConfig(
        merchantId = "",
        merchantName = PreferencesDataSource.DEFAULT_MERCHANT_NAME,
        merchantCode = "",
        terminalAssignmentId = "",
        terminalName = "",
        backOfficeUrl = "",
        terminalApiKey = "",
        fixedAmountCount = DonationAppConfig.defaultFixedAmountCount,
        donationAmounts = DonationAppConfig.defaultAmounts,
        customAmountEnabled = false,
        thankYouMessage = PreferencesDataSource.DEFAULT_THANK_YOU_MESSAGE,
    ),
    val connectionState: BackOfficeConnectionState = BackOfficeConnectionState(),
    val softwareVersion: String = "unknown",
)

class AdminSettingsViewModel(
    private val preferencesDataSource: PreferencesDataSource,
    private val backOfficeSyncService: BackOfficeSyncService,
    private val softwareVersion: String,
) : ViewModel() {
    companion object {
        private const val TAG = "AdminSettingsSync"
    }

    private val mutableMessages = MutableSharedFlow<String>()
    private val mutableUnpaired = MutableSharedFlow<Unit>()
    val messages: SharedFlow<String> = mutableMessages.asSharedFlow()
    val unpaired: SharedFlow<Unit> = mutableUnpaired.asSharedFlow()

    val uiState = combine(
        preferencesDataSource.config,
        backOfficeSyncService.connectionState,
    ) { config, connectionState ->
        AdminSettingsUiState(
            config = config,
            connectionState = connectionState,
            softwareVersion = softwareVersion,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AdminSettingsUiState(),
    )

    fun syncNow() {
        viewModelScope.launch {
            Log.i(TAG, "Sync now tapped")
            mutableMessages.emit("Syncing with Ops…")
            val message = runCatching {
                val synced = backOfficeSyncService.syncConfig(ConfigSyncTrigger.OWNER_SYNC_NOW)
                if (synced) "Ops profile synced." else "Terminal is paired, but no updated profile was available."
            }.getOrElse { error ->
                Log.e(TAG, "Sync now failed", error)
                error.message ?: "Ops sync failed."
            }
            Log.i(TAG, "Sync now result: $message")
            mutableMessages.emit(message)
        }
    }

    fun unpairTerminal() {
        viewModelScope.launch {
            val result = runCatching { backOfficeSyncService.unpairTerminal() }
            preferencesDataSource.clearPairing()
            mutableMessages.emit(
                if (result.isFailure) {
                    "Terminal cleared locally. Ops unpair is still pending."
                } else {
                    "Terminal unpaired."
                },
            )
            mutableUnpaired.emit(Unit)
        }
    }
}
