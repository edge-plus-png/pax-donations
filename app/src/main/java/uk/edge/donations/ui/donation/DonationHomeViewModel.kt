package uk.edge.donations.ui.donation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import uk.edge.donations.data.local.PreferencesDataSource

data class DonationHomeUiState(
    val merchantName: String = "",
    val supportingText: String = "",
    val terminalLabel: String = "",
    val fixedAmountCount: Int = 0,
    val donationAmounts: List<Long> = emptyList(),
    val customAmountEnabled: Boolean = false,
    val adminOptionsEnabled: Boolean = true,
)

class DonationHomeViewModel(
    preferencesDataSource: PreferencesDataSource,
    private val sessionStore: DonationSessionStore,
) : ViewModel() {
    val uiState: StateFlow<DonationHomeUiState> = preferencesDataSource.config.map { config ->
        val merchantName = config.merchantName.cleanedLabel()
        DonationHomeUiState(
            merchantName = merchantName,
            supportingText = buildSupportingText(
                merchantName = merchantName,
                locationLabel = config.locationLabel,
                campaignLabel = config.campaignLabel,
            ),
            terminalLabel = config.terminalName.ifBlank { config.terminalAssignmentId },
            fixedAmountCount = config.fixedAmountCount,
            donationAmounts = config.donationAmounts,
            customAmountEnabled = config.customAmountEnabled,
            adminOptionsEnabled = config.permissionsProfile.adminOptionsEnabled,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DonationHomeUiState(),
    )

    fun selectAmount(amountMinor: Long) {
        sessionStore.selectAmount(amountMinor)
    }

    private fun buildSupportingText(
        merchantName: String,
        locationLabel: String,
        campaignLabel: String,
    ): String {
        val cleanedMerchant = merchantName.cleanedLabel()
        val cleanedLocation = locationLabel.cleanedLabel()
        val cleanedCampaign = campaignLabel.cleanedLabel()
        val labels = linkedSetOf<String>()
        if (cleanedLocation.isNotBlank() && !cleanedLocation.equals(cleanedMerchant, ignoreCase = true)) {
            labels += cleanedLocation
        }
        if (cleanedCampaign.isNotBlank() && !cleanedCampaign.equals(cleanedMerchant, ignoreCase = true)) {
            labels += cleanedCampaign
        }
        labels += "Card donations only"
        return labels.joinToString(" • ")
    }

    private fun String.cleanedLabel(): String {
        val normalized = trim().trim('"', '\'')
        return when {
            normalized.isBlank() -> ""
            normalized.equals("null", ignoreCase = true) -> ""
            normalized.equals("none", ignoreCase = true) -> ""
            else -> normalized
        }
    }
}
