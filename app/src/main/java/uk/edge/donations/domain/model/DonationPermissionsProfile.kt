package uk.edge.donations.domain.model

data class DonationPermissionsProfile(
    val adminOptionsEnabled: Boolean = true,
    val reportsEnabled: Boolean = true,
    val refundsEnabled: Boolean = false,
    val terminalSettingsEnabled: Boolean = true,
    val connectivityToolsEnabled: Boolean = true,
    val syncNowEnabled: Boolean = true,
    val unpairTerminalEnabled: Boolean = false,
    val exitAppEnabled: Boolean = false,
    val receiptSettingsVisible: Boolean = true,
)
