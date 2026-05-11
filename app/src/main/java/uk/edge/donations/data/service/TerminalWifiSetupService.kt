package uk.edge.donations.data.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat

data class WifiNetworkOption(
    val ssid: String,
    val signalLevel: Int,
    val isConnected: Boolean,
    val security: WifiSecurity,
)

enum class WifiSecurity {
    OPEN,
    PASSWORD,
    UNSUPPORTED,
}

data class WifiScanSnapshot(
    val currentSsid: String?,
    val wifiEnabled: Boolean,
    val networks: List<WifiNetworkOption>,
)

sealed class WifiConnectResult {
    data class Success(val message: String) : WifiConnectResult()
    data class Failure(val message: String) : WifiConnectResult()
}

class TerminalWifiSetupService(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(WifiManager::class.java)

    fun requiresLocationPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M

    fun hasRequiredPermissions(): Boolean = hasLocationPermission()

    fun refreshNetworks(): WifiScanSnapshot {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return WifiScanSnapshot(
                currentSsid = currentSsid(),
                wifiEnabled = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false),
                networks = emptyList(),
            )
        }

        val manager = wifiManager ?: return WifiScanSnapshot(currentSsid = null, wifiEnabled = false, networks = emptyList())
        val wifiEnabled = manager.isWifiEnabled
        if (!wifiEnabled) {
            return WifiScanSnapshot(
                currentSsid = null,
                wifiEnabled = false,
                networks = emptyList(),
            )
        }
        runCatching { manager.startScan() }
        val currentSsid = currentSsid()
        val networks = manager.scanResults
            .asSequence()
            .filter { it.SSID.isNotBlank() }
            .groupBy { it.SSID }
            .mapNotNull { (_, entries) -> entries.maxByOrNull { it.level } }
            .map { scanResult ->
                WifiNetworkOption(
                    ssid = scanResult.SSID,
                    signalLevel = WifiManager.calculateSignalLevel(scanResult.level, 4),
                    isConnected = currentSsid == scanResult.SSID,
                    security = scanResult.toSecurity(),
                )
            }
            .sortedWith(
                compareByDescending<WifiNetworkOption> { it.isConnected }
                    .thenByDescending { it.signalLevel }
                    .thenBy { it.ssid.lowercase() },
            )
            .toList()

        return WifiScanSnapshot(currentSsid = currentSsid, wifiEnabled = true, networks = networks)
    }

    fun connect(network: WifiNetworkOption, password: String?): WifiConnectResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return WifiConnectResult.Failure("Wi-Fi setup is not supported on this Android version inside Donations.")
        }

        val manager = wifiManager ?: return WifiConnectResult.Failure("Wi-Fi manager is not available on this terminal.")
        val ssid = network.ssid.trim()
        if (ssid.isBlank()) return WifiConnectResult.Failure("Wi-Fi network name is missing.")
        if (network.security == WifiSecurity.UNSUPPORTED) {
            return WifiConnectResult.Failure("This Wi-Fi security type is not supported in Donations yet.")
        }
        if (network.security == WifiSecurity.PASSWORD && password.isNullOrBlank()) {
            return WifiConnectResult.Failure("Enter the Wi-Fi password.")
        }

        if (!manager.isWifiEnabled) {
            @Suppress("DEPRECATION")
            manager.isWifiEnabled = true
        }

        val quotedSsid = "\"$ssid\""
        runCatching {
            manager.configuredNetworks
                ?.firstOrNull { it.SSID == quotedSsid }
                ?.let { existing ->
                    manager.disableNetwork(existing.networkId)
                    manager.removeNetwork(existing.networkId)
                }
        }

        val config = WifiConfiguration().apply {
            SSID = quotedSsid
            status = WifiConfiguration.Status.ENABLED
            priority = 40
            when (network.security) {
                WifiSecurity.OPEN -> {
                    allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                }
                WifiSecurity.PASSWORD -> {
                    preSharedKey = "\"${password.orEmpty()}\""
                    allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK)
                }
                WifiSecurity.UNSUPPORTED -> Unit
            }
        }

        val networkId = manager.addNetwork(config)
        if (networkId < 0) {
            return WifiConnectResult.Failure("Donations could not save that Wi-Fi network.")
        }

        val enabled = manager.enableNetwork(networkId, true)
        val reconnected = manager.reconnect()
        @Suppress("DEPRECATION")
        manager.saveConfiguration()

        return if (enabled && reconnected) {
            WifiConnectResult.Success("Connecting to $ssid…")
        } else {
            WifiConnectResult.Failure("Donations could not connect to $ssid.")
        }
    }

    fun disableWifi(): WifiConnectResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return WifiConnectResult.Failure("Turning Wi-Fi off inside Donations is not supported on this Android version.")
        }

        val manager = wifiManager ?: return WifiConnectResult.Failure("Wi-Fi manager is not available on this terminal.")
        if (!manager.isWifiEnabled) {
            return WifiConnectResult.Success("Wi-Fi is already off.")
        }

        val disabled = requestWifiEnabled(manager, enabled = false)
        val finalState = waitForWifiState(manager, expectedEnabled = false)

        return if (disabled && finalState != WifiTargetState.FAILED) {
            WifiConnectResult.Success("Wi-Fi turned off.")
        } else {
            WifiConnectResult.Failure("Donations could not turn Wi-Fi off.")
        }
    }

    fun enableWifi(): WifiConnectResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return WifiConnectResult.Failure("Turning Wi-Fi on inside Donations is not supported on this Android version.")
        }

        val manager = wifiManager ?: return WifiConnectResult.Failure("Wi-Fi manager is not available on this terminal.")
        if (manager.isWifiEnabled) {
            return WifiConnectResult.Success("Wi-Fi is already on.")
        }

        val enabled = requestWifiEnabled(manager, enabled = true)
        val finalState = waitForWifiState(manager, expectedEnabled = true)

        return if (enabled && finalState != WifiTargetState.FAILED) {
            WifiConnectResult.Success("Turning Wi-Fi on…")
        } else {
            WifiConnectResult.Failure("Donations could not turn Wi-Fi on.")
        }
    }

    fun currentSsid(): String? {
        val ssid = wifiManager?.connectionInfo?.ssid ?: return null
        return ssid.removePrefix("\"").removeSuffix("\"").takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }

    private fun hasLocationPermission(): Boolean {
        val fineGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fineGranted || coarseGranted
    }

    private fun waitForWifiState(manager: WifiManager, expectedEnabled: Boolean): WifiTargetState {
        repeat(14) {
            when (runCatching { manager.wifiState }.getOrDefault(WifiManager.WIFI_STATE_UNKNOWN)) {
                WifiManager.WIFI_STATE_ENABLED ->
                    if (expectedEnabled) return WifiTargetState.REACHED else Unit
                WifiManager.WIFI_STATE_DISABLED ->
                    if (!expectedEnabled) return WifiTargetState.REACHED else Unit
                WifiManager.WIFI_STATE_ENABLING ->
                    if (expectedEnabled) return WifiTargetState.IN_PROGRESS
                WifiManager.WIFI_STATE_DISABLING ->
                    if (!expectedEnabled) return WifiTargetState.IN_PROGRESS
            }
            SystemClock.sleep(150)
        }
        return when (runCatching { manager.wifiState }.getOrDefault(WifiManager.WIFI_STATE_UNKNOWN)) {
            WifiManager.WIFI_STATE_ENABLED -> if (expectedEnabled) WifiTargetState.REACHED else WifiTargetState.FAILED
            WifiManager.WIFI_STATE_DISABLED -> if (!expectedEnabled) WifiTargetState.REACHED else WifiTargetState.FAILED
            WifiManager.WIFI_STATE_ENABLING -> if (expectedEnabled) WifiTargetState.IN_PROGRESS else WifiTargetState.FAILED
            WifiManager.WIFI_STATE_DISABLING -> if (!expectedEnabled) WifiTargetState.IN_PROGRESS else WifiTargetState.FAILED
            else -> WifiTargetState.FAILED
        }
    }

    private fun requestWifiEnabled(manager: WifiManager, enabled: Boolean): Boolean {
        repeat(3) { attempt ->
            val requestSucceeded = runCatching {
                @Suppress("DEPRECATION")
                manager.isWifiEnabled = enabled
                true
            }.getOrDefault(false)
            if (!requestSucceeded) {
                return@repeat
            }
            if (waitForWifiState(manager, expectedEnabled = enabled) != WifiTargetState.FAILED) {
                return true
            }
            if (attempt < 2) {
                SystemClock.sleep(250)
            }
        }
        return false
    }

    private fun ScanResult.toSecurity(): WifiSecurity {
        val capabilities = capabilities.uppercase()
        return when {
            capabilities.contains("WEP") || capabilities.contains("EAP") || capabilities.contains("SAE") ->
                WifiSecurity.UNSUPPORTED
            capabilities.contains("PSK") || capabilities.contains("WPA") || capabilities.contains("RSN") ->
                WifiSecurity.PASSWORD
            else -> WifiSecurity.OPEN
        }
    }
}

private enum class WifiTargetState {
    REACHED,
    IN_PROGRESS,
    FAILED,
}
