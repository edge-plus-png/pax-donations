package uk.edge.donations.ui.main

import android.content.res.ColorStateList
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.NavHostFragment
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uk.edge.donations.R
import uk.edge.donations.data.service.ScheduledZReportReceiver
import uk.edge.donations.domain.model.BackOfficeConnectionState
import uk.edge.donations.domain.model.BackOfficeConnectionStatus
import uk.edge.donations.domain.model.ConfigSyncTrigger
import uk.edge.donations.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var connectivityManager: ConnectivityManager
    private var isNetworkConnected = false
    private var hasWifiTransport = false
    private var hasCellularTransport = false
    private var networkDetailRes = R.string.connection_detail_offline
    private var backOfficeConnectionState = BackOfficeConnectionState()
    private var statusClockJob: Job? = null
    private val publicDestinations = setOf(
        R.id.launchRouterFragment,
        R.id.pairingFragment,
        R.id.donationHomeFragment,
        R.id.donationCustomAmountFragment,
        R.id.donationProcessingFragment,
        R.id.donationThankYouFragment,
        R.id.adminPinFragment,
    )
    private val networkRequest = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .build()
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = runOnUiThread(::updateConnectionStatus)
        override fun onLost(network: Network) = runOnUiThread(::updateConnectionStatus)
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            runOnUiThread(::updateConnectionStatus)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        connectivityManager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager

        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        updateConnectionStatus()

        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        val navController = navHost.navController

        navController.addOnDestinationChangedListener { _, destination, _ ->
            hideSystemBars()
            binding.connectionStatusBar.isVisible = destination.id != R.id.launchRouterFragment
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                (application as uk.edge.donations.EdgeDonationsApplication)
                    .appContainer
                    .backOfficeSyncService
                    .connectionState
                    .collect { state ->
                        backOfficeConnectionState = state
                        renderConnectionStatus()
                    }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val currentDestinationId = navController.currentDestination?.id ?: return
                if (currentDestinationId in publicDestinations) return
                if (!navController.popBackStack()) finish()
            }
        })

        handleScheduledZLaunchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleScheduledZLaunchIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        updateConnectionStatus()
        updateBatteryAndClock()
    }

    override fun onStart() {
        super.onStart()
        runCatching { connectivityManager.registerNetworkCallback(networkRequest, networkCallback) }
        updateConnectionStatus()
        updateBatteryAndClock()
        lifecycleScope.launch {
            runCatching {
                (application as uk.edge.donations.EdgeDonationsApplication)
                    .appContainer
                    .backOfficeSyncService
                    .syncConfig(ConfigSyncTrigger.APP_LAUNCH)
            }.onFailure { error ->
                Log.w(TAG, "Foreground Ops config sync failed", error)
            }
        }
        statusClockJob?.cancel()
        statusClockJob = lifecycleScope.launch {
            while (isActive) {
                updateBatteryAndClock()
                delay(15_000)
            }
        }
    }

    override fun onStop() {
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        statusClockJob?.cancel()
        statusClockJob = null
        super.onStop()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, binding.root).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    @Suppress("DEPRECATION")
    private fun updateConnectionStatus() {
        val activeNetworkInfo = connectivityManager.activeNetworkInfo
        val activeNetwork = connectivityManager.activeNetwork
        val activeCapabilities = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val connectedCapabilities = connectivityManager.allNetworks.mapNotNull { network ->
            connectivityManager.getNetworkCapabilities(network)
                ?.takeIf { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
        }
        hasWifiTransport = connectedCapabilities.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
        hasCellularTransport = connectedCapabilities.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }
        isNetworkConnected = activeNetworkInfo?.isConnected == true
        networkDetailRes = when {
            !isNetworkConnected -> R.string.connection_detail_offline
            activeCapabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true && hasCellularTransport ->
                R.string.connection_detail_wifi_mobile_ready
            activeCapabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true && hasWifiTransport ->
                R.string.connection_detail_mobile_wifi_ready
            activeCapabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                activeNetworkInfo?.type == ConnectivityManager.TYPE_WIFI ->
                R.string.connection_detail_wifi
            activeCapabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true ||
                activeNetworkInfo?.type == ConnectivityManager.TYPE_MOBILE ->
                R.string.connection_detail_mobile
            else -> R.string.connection_detail_online
        }
        renderConnectionStatus()
    }

    private fun renderConnectionStatus() {
        val (labelRes, colorRes) = when {
            !isNetworkConnected -> R.string.ops_status_offline_short to R.color.error_text
            backOfficeConnectionState.status == BackOfficeConnectionStatus.NEEDS_SETUP ->
                R.string.ops_status_setup_short to R.color.warning_text
            backOfficeConnectionState.status == BackOfficeConnectionStatus.READY_TO_SYNC ||
                backOfficeConnectionState.status == BackOfficeConnectionStatus.SYNCING ->
                R.string.ops_status_syncing_short to R.color.warning_text
            backOfficeConnectionState.status == BackOfficeConnectionStatus.RETRYING ->
                R.string.ops_status_retrying_short to R.color.warning_text
            backOfficeConnectionState.status == BackOfficeConnectionStatus.CONNECTED ->
                R.string.ops_status_connected_short to R.color.success_text
            else -> R.string.ops_status_setup_short to R.color.warning_text
        }
        binding.connectionLabel.text = getString(labelRes)
        binding.connectionDetailLabel.text = getString(networkDetailRes)
        binding.connectionIndicator.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
        val activeColor = ContextCompat.getColor(this, R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)
        binding.wifiStatusIcon.imageTintList = ColorStateList.valueOf(
            if (hasWifiTransport) activeColor else inactiveColor,
        )
        binding.mobileStatusIcon.imageTintList = ColorStateList.valueOf(
            if (hasCellularTransport) activeColor else inactiveColor,
        )
    }

    private fun updateBatteryAndClock() {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else null
        binding.batteryPercentText.text = percent?.let { getString(R.string.battery_percent, it) }.orEmpty()
        binding.clockText.text = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.UK))
    }

    private fun handleScheduledZLaunchIntent(intent: Intent?) {
        if (intent?.action != ScheduledZReportReceiver.ACTION_START_SCHEDULED_Z_REPORT) return
        intent.action = null
        lifecycleScope.launch {
            val appContainer = (application as uk.edge.donations.EdgeDonationsApplication).appContainer
            runCatching {
                appContainer.zReportRequestRunner.requestPositiveEndOfDay()
            }.onSuccess { result ->
                Log.i(
                    TAG,
                    "Scheduled Donations end of day finished launched=${result.positiveLaunched} " +
                        "printed=${result.totalsPrinted} message=${result.message}",
                )
            }.onFailure { error ->
                Log.w(TAG, "Scheduled Donations end of day failed", error)
            }
        }
    }

    private companion object {
        private const val TAG = "DonationsMain"
    }
}
