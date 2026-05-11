package uk.edge.donations.domain.model

data class TerminalConnectivityState(
    val isNetworkConnected: Boolean = false,
    val isWifiConnected: Boolean = false,
    val isMobileConnected: Boolean = false,
    val wifiSettingsAvailable: Boolean = false,
    val networkSettingsAvailable: Boolean = false,
    val apnSettingsAvailable: Boolean = false,
)
