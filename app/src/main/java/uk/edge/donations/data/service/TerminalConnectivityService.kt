package uk.edge.donations.data.service

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.provider.Settings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uk.edge.donations.domain.model.TerminalConnectivityState

class TerminalConnectivityService(
    context: Context,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    enum class Shortcut(val action: String) {
        WIFI(Settings.ACTION_WIFI_SETTINGS),
        NETWORK(Settings.ACTION_WIRELESS_SETTINGS),
        APN(Settings.ACTION_APN_SETTINGS),
    }

    private val appContext = context.applicationContext
    private val connectivityManager = appContext.getSystemService(ConnectivityManager::class.java)
    private val serviceScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutableState = MutableStateFlow(snapshot())
    val state: StateFlow<TerminalConnectivityState> = mutableState.asStateFlow()

    private val networkRequest = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .build()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = emitSnapshot()
        override fun onLost(network: Network) = emitSnapshot()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = emitSnapshot()
    }

    init {
        runCatching { connectivityManager?.registerNetworkCallback(networkRequest, networkCallback) }
        emitSnapshot()
    }

    fun buildShortcutIntent(shortcut: Shortcut): Intent? {
        val intent = Intent(shortcut.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val packageManager = appContext.packageManager
        return intent.takeIf { intent.resolveActivity(packageManager) != null }
    }

    private fun emitSnapshot() {
        serviceScope.launch {
            mutableState.value = snapshot()
        }
    }

    @Suppress("DEPRECATION")
    private fun snapshot(): TerminalConnectivityState {
        val activeInfo = connectivityManager?.activeNetworkInfo
        val connectedCapabilities = connectivityManager?.allNetworks.orEmpty().mapNotNull { network ->
            connectivityManager?.getNetworkCapabilities(network)
                ?.takeIf { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
        }
        val isWifiConnected = connectedCapabilities.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } ||
            activeInfo?.type == ConnectivityManager.TYPE_WIFI
        val isMobileConnected = connectedCapabilities.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } ||
            activeInfo?.type == ConnectivityManager.TYPE_MOBILE

        return TerminalConnectivityState(
            isNetworkConnected = activeInfo?.isConnected == true,
            isWifiConnected = isWifiConnected,
            isMobileConnected = isMobileConnected,
            wifiSettingsAvailable = buildShortcutIntent(Shortcut.WIFI) != null,
            networkSettingsAvailable = buildShortcutIntent(Shortcut.NETWORK) != null,
            apnSettingsAvailable = buildShortcutIntent(Shortcut.APN) != null,
        )
    }
}
