package uk.edge.donations.data.service

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uk.edge.donations.core.crypto.sha256
import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.BackOfficeConnectionState
import uk.edge.donations.domain.model.BackOfficeConnectionStatus
import uk.edge.donations.domain.model.ConfigSyncTrigger
import uk.edge.donations.domain.model.DonationAppConfig
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.SyncLaneState
import uk.edge.donations.domain.model.SyncLaneStatus
import uk.edge.donations.domain.model.RefundRecord
import uk.edge.donations.domain.model.TerminalUser
import uk.edge.donations.domain.model.TerminalUserRole
import uk.edge.donations.domain.repository.DonationRepository
import uk.edge.donations.domain.service.BackOfficeSyncService
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class QueuedBackOfficeSyncService(
    context: Context,
    private val preferencesDataSource: PreferencesDataSource,
    private val donationRepository: DonationRepository,
    private val scheduledZReportScheduler: ScheduledZReportScheduler,
    private val timeProvider: TimeProvider,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BackOfficeSyncService {
    private val appContext = context.applicationContext
    private val connectivityManager = appContext.getSystemService(ConnectivityManager::class.java)
    private val serviceScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutableConnectionState = MutableStateFlow(BackOfficeConnectionState())
    private val syncMutex = Mutex()
    @Volatile
    private var appLaunchSyncAttempted = false
    @Volatile
    private var settingsLaneState = SyncLaneState(detail = "Waiting for Ops profile.")
    @Volatile
    private var salesLaneState = SyncLaneState(detail = "Waiting for Donations activity.")
    @Volatile
    private var closeLaneState = SyncLaneState(detail = "Waiting for end of day.")

    override val connectionState: StateFlow<BackOfficeConnectionState> = mutableConnectionState.asStateFlow()

    init {
        registerNetworkCallback()
        serviceScope.launch {
            while (true) {
                refreshConnectionState()
                if (hasNetworkConnection()) {
                    syncPendingDonations()
                }
                delay(30_000)
            }
        }
        serviceScope.launch {
            preferencesDataSource.config.collect {
                refreshConnectionState()
                if (preferencesDataSource.isPaired(it) && !appLaunchSyncAttempted) {
                    appLaunchSyncAttempted = true
                    runCatching { syncConfig(ConfigSyncTrigger.APP_LAUNCH) }
                }
            }
        }
        serviceScope.launch {
            donationRepository.observePendingSyncCount().collect {
                refreshConnectionState()
            }
        }
    }

    override fun requestSync() {
        serviceScope.launch { syncPendingDonations() }
    }

    override suspend fun flushPendingDonations(): Boolean = withContext(ioDispatcher) {
        syncPendingDonations()
        donationRepository.observePendingSyncCount().first() == 0
    }

    override suspend fun pairTerminal(setupCode: String, softwareVersion: String): Boolean = withContext(ioDispatcher) {
        val parsedPayload = TerminalSetupCodeParser.parse(setupCode)
        if (parsedPayload != null) {
            val current = preferencesDataSource.readConfig()
            preferencesDataSource.updateConfig(
                current.copy(
                    merchantId = current.merchantId.ifBlank { parsedPayload.merchantCode },
                    merchantName = current.merchantName.ifBlank {
                        parsedPayload.merchantName.orEmpty()
                    },
                    merchantCode = parsedPayload.merchantCode,
                    terminalAssignmentId = parsedPayload.terminalId,
                    backOfficeUrl = parsedPayload.baseUrl,
                    terminalApiKey = parsedPayload.apiKey,
                ),
            )
            settingsLaneState = SyncLaneState(
                status = SyncLaneStatus.READY_TO_SYNC,
                detail = "Terminal linked. Sync profile next.",
            )
            salesLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Waiting for Donations profile.",
            )
            closeLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Waiting for Donations profile.",
            )
            publishConnectionState(
                status = BackOfficeConnectionStatus.READY_TO_SYNC,
                pendingCount = donationRepository.observePendingSyncCount().first(),
                detail = "Terminal linked. Syncing config next.",
            )
            return@withContext true
        }

        val existingConfig = preferencesDataSource.readConfig()
        val baseUrl = existingConfig.backOfficeUrl.ifBlank { defaultPairBaseUrl() }
        val apiKey = existingConfig.terminalApiKey.ifBlank { defaultPairApiKey() }
        val connection = (URL("${baseUrl.trimEnd('/')}/api/terminal/pair").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-edge-terminal-key", apiKey)
        }

        try {
            OutputStreamWriter(connection.outputStream).use { writer ->
                writer.write(
                    JSONObject()
                        .put("setupCode", setupCode.trim().uppercase())
                        .put("terminalId", deviceTerminalId())
                        .put("softwareVersion", softwareVersion)
                        .put("productType", "DONATIONS")
                        .toString(),
                )
                writer.flush()
            }

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                val errorBody = runCatching {
                    connection.errorStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
                }.getOrDefault("")
                val message = parsePairingErrorMessage(responseCode, errorBody)
                mutableConnectionState.value = mutableConnectionState.value.copy(
                    status = BackOfficeConnectionStatus.RETRYING,
                    detail = message,
                )
                throw IllegalStateException(message)
            }

            val payload = JSONObject(connection.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty())
            val credentialsNode = payload.optJSONObject("credentials")
            val merchantNode = payload.optJSONObject("merchant")
            val pairedMerchantCode = payload.findString("merchantCode")
                .ifBlank { merchantNode?.findString("merchantCode", "code").orEmpty() }
            val pairedTerminalId = payload.findString("terminalAssignmentId", "terminalId")
                .ifBlank { merchantNode?.findString("terminalAssignmentId", "terminalId").orEmpty() }
            val pairedMerchantName = payload.findString("merchantName")
                .ifBlank { merchantNode?.findString("name", "merchantName").orEmpty() }
            val pairedBaseUrl = credentialsNode?.findString("baseUrl", "backOfficeUrl", "url").orEmpty().ifBlank { baseUrl }
            val pairedApiKey = credentialsNode?.findString("apiKey", "terminalApiKey", "key").orEmpty().ifBlank { apiKey }
            val pairedMid = payload.findString("mid", "merchantMid")
                .ifBlank { merchantNode?.findString("mid", "merchantMid").orEmpty() }
            val terminalUsers = payload.parseTerminalUsers()

            if (pairedMerchantCode.isBlank() || pairedTerminalId.isBlank()) {
                error("Terminal pairing response missing merchantCode or terminalAssignmentId")
            }

            preferencesDataSource.updateConfig(
                existingConfig.copy(
                    merchantId = payload.findString("merchantId", "merchant_id")
                        .ifBlank { merchantNode?.findString("merchantId", "merchant_id", "id").orEmpty() }
                        .ifBlank { existingConfig.merchantId.ifBlank { pairedMerchantCode } },
                    merchantName = pairedMerchantName.ifBlank { existingConfig.merchantName },
                    merchantCode = pairedMerchantCode,
                    terminalAssignmentId = pairedTerminalId,
                    terminalName = payload.findString("terminalName", "terminalLabel", "label")
                        .ifBlank { payload.optNestedString("terminal", "name") }
                        .ifBlank { existingConfig.terminalName },
                    locationId = payload.findString("locationId", "defaultLocationId")
                        .ifBlank { payload.optNestedString("location", "id") }
                        .ifBlank { existingConfig.locationId },
                    locationLabel = payload.findString("locationName", "locationLabel")
                        .ifBlank { payload.optNestedString("location", "name") }
                        .ifBlank { existingConfig.locationLabel },
                    campaignId = payload.findString("campaignId", "eventId", "tradingPeriodId")
                        .ifBlank { payload.optNestedString("campaign", "id") }
                        .ifBlank { payload.optNestedString("tradingPeriod", "id") }
                        .ifBlank { existingConfig.campaignId },
                    campaignLabel = payload.findString("campaignName", "eventName", "tradingPeriodName")
                        .ifBlank { payload.optNestedString("campaign", "name") }
                        .ifBlank { payload.optNestedString("tradingPeriod", "name") }
                        .ifBlank { existingConfig.campaignLabel },
                    backOfficeUrl = pairedBaseUrl,
                    terminalApiKey = pairedApiKey,
                    processorMid = pairedMid.ifBlank { existingConfig.processorMid },
                    processorTid = payload.findString("terminalTid", "processorTid")
                        .ifBlank { merchantNode?.findString("terminalTid", "processorTid").orEmpty() }
                        .ifBlank { existingConfig.processorTid },
                    terminalUsers = terminalUsers.ifEmpty { existingConfig.terminalUsers },
                ).normalizedDisplayLabels(),
            )

            settingsLaneState = SyncLaneState(
                status = SyncLaneStatus.READY_TO_SYNC,
                detail = "Terminal paired. Sync profile next.",
            )
            salesLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Waiting for Donations profile.",
            )
            closeLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Waiting for Donations profile.",
            )
            publishConnectionState(
                status = BackOfficeConnectionStatus.READY_TO_SYNC,
                pendingCount = donationRepository.observePendingSyncCount().first(),
                detail = "Terminal paired with Ops.",
            )
            true
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun unpairTerminal(): Boolean = withContext(ioDispatcher) {
        val config = preferencesDataSource.readConfig()
        if (!preferencesDataSource.isPaired(config)) {
            return@withContext false
        }

        val connection = (URL("${config.backOfficeUrl.trimEnd('/')}/api/terminal/unpair").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-edge-terminal-key", config.terminalApiKey)
        }

        try {
            OutputStreamWriter(connection.outputStream).use { writer ->
                writer.write(
                    JSONObject()
                        .put("merchantCode", config.merchantCode)
                        .put("terminalId", config.terminalAssignmentId)
                        .put("productType", "DONATIONS")
                        .toString(),
                )
                writer.flush()
            }

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                val errorBody = runCatching {
                    connection.errorStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
                }.getOrDefault("")
                val message = parseUnpairErrorMessage(responseCode, errorBody)
                mutableConnectionState.value = mutableConnectionState.value.copy(
                    status = BackOfficeConnectionStatus.RETRYING,
                    detail = message,
                )
                throw IllegalStateException(message)
            }

            connection.inputStream?.bufferedReader()?.use { it.readText() }
            settingsLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Terminal unpaired.",
            )
            salesLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Terminal unpaired.",
            )
            closeLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Terminal unpaired.",
            )
            publishConnectionState(
                status = BackOfficeConnectionStatus.NEEDS_SETUP,
                pendingCount = donationRepository.observePendingSyncCount().first(),
                detail = "Terminal unpaired.",
            )
            true
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun syncConfig(trigger: ConfigSyncTrigger): Boolean = withContext(ioDispatcher) {
        val config = preferencesDataSource.readConfig().normalizedForSync()
        if (config != preferencesDataSource.readConfig()) {
            preferencesDataSource.updateConfig(config)
        }
        if (!preferencesDataSource.isPaired(config)) {
            Log.i(TAG, "syncConfig skipped: terminal not paired, trigger=$trigger")
            settingsLaneState = SyncLaneState(
                status = SyncLaneStatus.NEEDS_SETUP,
                detail = "Link this terminal with Ops.",
            )
            publishConnectionState(
                status = BackOfficeConnectionStatus.NEEDS_SETUP,
                pendingCount = donationRepository.observePendingSyncCount().first(),
                detail = "Link this terminal with Ops.",
            )
            return@withContext false
        }

        settingsLaneState = settingsLaneState.copy(
            status = SyncLaneStatus.SYNCING,
            detail = "Syncing Donations profile…",
        )
        publishConnectionState(
            status = BackOfficeConnectionStatus.SYNCING,
            pendingCount = donationRepository.observePendingSyncCount().first(),
            detail = "Syncing Donations profile…",
        )

        val terminalIdForConfig = config.processorTid.ifBlank { config.terminalAssignmentId }
        val query = buildString {
            append("merchantCode=").append(config.merchantCode.urlEncode())
            append("&terminalId=").append(terminalIdForConfig.urlEncode())
            append("&trigger=").append(trigger.name.urlEncode())
            append("&productType=DONATIONS")
        }

        val connection = (URL("${config.backOfficeUrl.trimEnd('/')}/api/terminal/config?$query").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-edge-terminal-key", config.terminalApiKey)
        }

        try {
            Log.i(
                TAG,
                "syncConfig request: trigger=$trigger merchantCode=${config.merchantCode} terminalId=$terminalIdForConfig assignmentId=${config.terminalAssignmentId} baseUrl=${config.backOfficeUrl}",
            )
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                val errorBody = runCatching {
                    connection.errorStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
                }.getOrDefault("")
                Log.e(TAG, "syncConfig failed: responseCode=$responseCode body=$errorBody")
                settingsLaneState = settingsLaneState.copy(
                    status = SyncLaneStatus.RETRYING,
                    detail = "Donations profile retrying.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.RETRYING,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    detail = "Ops config sync failed.",
                )
                error("Back office config sync failed with $responseCode $errorBody")
            }

            val body = connection.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (body.isBlank()) {
                val syncedAt = timeProvider.now()
                settingsLaneState = settingsLaneState.copy(
                    status = SyncLaneStatus.CONNECTED,
                    lastSuccessfulSyncAt = syncedAt,
                    detail = "Donations profile up to date.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.CONNECTED,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    lastSuccessfulSyncAt = syncedAt,
                    detail = "Ops linked.",
                )
                return@withContext false
            }

            val payload = JSONObject(body)
            val merchantNode = payload.optJSONObject("merchant")
            val syncNode = payload.optJSONObject("sync")
            val assignmentNode = payload.optJSONObject("assignment")
            val terminalNode = payload.optJSONObject("terminal")
            val profileNode = payload.resolveDonationProfileNode()
            val receiptSettings = payload.resolveReceiptSettings(config.receiptSettings)
            val permissionsProfile = payload.resolvePermissionsProfile(config.permissionsProfile)
            val fixedDonationAmounts = payload.resolveDonationAmounts(config.donationAmounts)
            val fixedAmountCount = payload.resolveFixedAmountCount(fixedDonationAmounts, config.fixedAmountCount)
            val terminalUsers = payload.parseTerminalUsers()
            val scheduledPositiveZScheduleStatus = applyScheduledPositiveZConfig(payload)
            Log.i(
                TAG,
                "syncConfig payload: trigger=$trigger configVersion=${syncNode?.optIntOrDefault("configVersion", -1)} profileVersion=${payload.optIntOrDefault("profileVersion", -1)} customAmountEnabled=${payload.findBoolean("customAmountEnabled", "openAmountEnabled") ?: profileNode?.findBoolean("customAmountEnabled", "openAmountEnabled")} amounts=$fixedDonationAmounts",
            )
            val updatedConfig = config.copy(
                merchantId = payload.findString("merchantId", "merchant_id")
                    .ifBlank { assignmentNode?.findString("merchantId", "merchant_id").orEmpty() }
                    .ifBlank { merchantNode?.findString("merchantId", "merchant_id", "id").orEmpty() }
                    .ifBlank { config.merchantId.ifBlank { config.merchantCode } },
                merchantName = payload.findString("merchantName", "merchantLabel")
                    .ifBlank { assignmentNode?.findString("merchantName", "merchantLabel").orEmpty() }
                    .ifBlank { merchantNode?.findString("name", "merchantName", "businessName").orEmpty() }
                    .ifBlank { config.merchantName },
                merchantCode = payload.findString("merchantCode", "merchant_id")
                    .ifBlank { assignmentNode?.findString("merchantCode", "merchant_id").orEmpty() }
                    .ifBlank { merchantNode?.findString("code", "merchantCode", "merchant_id").orEmpty() }
                    .ifBlank { config.merchantCode },
                terminalAssignmentId = payload.findString("terminalAssignmentId", "terminalId")
                    .ifBlank { assignmentNode?.findString("terminalAssignmentId", "terminalId").orEmpty() }
                    .ifBlank { terminalNode?.findString("terminalAssignmentId", "terminalId", "id").orEmpty() }
                    .ifBlank { config.terminalAssignmentId },
                terminalName = payload.findString("terminalName", "terminalLabel", "label")
                    .ifBlank { assignmentNode?.findString("terminalName", "terminalLabel", "label").orEmpty() }
                    .ifBlank { terminalNode?.findString("terminalName", "terminalLabel", "label", "name").orEmpty() }
                    .ifBlank { config.terminalName },
                locationId = payload.findString("locationId", "defaultLocationId")
                    .ifBlank { assignmentNode?.findString("locationId", "defaultLocationId").orEmpty() }
                    .ifBlank { payload.optNestedString("location", "id") }
                    .ifBlank { config.locationId },
                locationLabel = payload.findString("locationName", "locationLabel")
                    .ifBlank { assignmentNode?.findString("locationName", "locationLabel").orEmpty() }
                    .ifBlank { payload.optNestedString("location", "name") }
                    .ifBlank { config.locationLabel },
                campaignId = payload.findString("campaignId", "eventId", "tradingPeriodId")
                    .ifBlank { assignmentNode?.findString("campaignId", "eventId", "tradingPeriodId").orEmpty() }
                    .ifBlank { payload.optNestedString("campaign", "id") }
                    .ifBlank { payload.optNestedString("tradingPeriod", "id") }
                    .ifBlank { config.campaignId },
                campaignLabel = payload.findString("campaignName", "eventName", "tradingPeriodName")
                    .ifBlank { assignmentNode?.findString("campaignName", "eventName", "tradingPeriodName").orEmpty() }
                    .ifBlank { payload.optNestedString("campaign", "name") }
                    .ifBlank { payload.optNestedString("tradingPeriod", "name") }
                    .ifBlank { config.campaignLabel },
                fixedAmountCount = fixedAmountCount,
                donationAmounts = fixedDonationAmounts,
                customAmountEnabled = payload.findBoolean(
                    "customAmountEnabled",
                    "openAmountEnabled",
                ) ?: profileNode?.findBoolean("customAmountEnabled", "openAmountEnabled")
                    ?: config.customAmountEnabled,
                defaultDonationAmount = payload.findLong("defaultDonationAmount", "defaultAmountMinor")
                    ?: profileNode?.findLong("defaultDonationAmount", "defaultAmountMinor")
                    ?: config.defaultDonationAmount,
                thankYouMessage = payload.findString("thankYouMessage")
                    .ifBlank { profileNode?.findString("thankYouMessage").orEmpty() }
                    .ifBlank { config.thankYouMessage },
                receiptSettings = receiptSettings,
                permissionsProfile = permissionsProfile,
                configVersion = syncNode?.optIntOrDefault("configVersion", 0)
                    ?: payload.optIntOrDefault("configVersion", config.configVersion),
                profileVersion = payload.optIntOrDefault("profileVersion", -1)
                    .takeIf { it >= 0 }
                    ?: profileNode?.optIntOrDefault("profileVersion", -1)?.takeIf { it >= 0 }
                    ?: syncNode?.optIntOrDefault("profileVersion", -1)?.takeIf { it >= 0 }
                    ?: config.profileVersion,
                processorMid = payload.findString("processorMid", "mid", "merchantMid")
                    .ifBlank { assignmentNode?.findString("processorMid", "mid", "merchantMid").orEmpty() }
                    .ifBlank { merchantNode?.findString("processorMid", "mid", "merchantMid").orEmpty() }
                    .ifBlank { config.processorMid },
                processorTid = payload.findString("processorTid", "terminalTid")
                    .ifBlank { assignmentNode?.findString("processorTid", "terminalTid").orEmpty() }
                    .ifBlank { merchantNode?.findString("processorTid", "terminalTid").orEmpty() }
                    .ifBlank { terminalNode?.findString("processorTid", "terminalTid").orEmpty() }
                    .ifBlank { config.processorTid },
                terminalUsers = terminalUsers.ifEmpty { config.terminalUsers },
            )
            preferencesDataSource.updateConfig(updatedConfig.normalizedDisplayLabels())

            syncNode?.optIntOrDefault("configVersion", -1)
                ?.takeIf { it >= 0 }
                ?.let { configVersion ->
                    Log.i(
                        TAG,
                        "syncConfig applying: configVersion=$configVersion profileVersion=${updatedConfig.profileVersion} processorTid=${updatedConfig.processorTid} fallbackDeviceTerminalId=${deviceTerminalId()}",
                    )
                    postAppliedConfigVersion(
                        baseUrl = updatedConfig.backOfficeUrl,
                        apiKey = updatedConfig.terminalApiKey,
                        terminalId = updatedConfig.terminalAssignmentId.ifBlank {
                            updatedConfig.processorTid.ifBlank { deviceTerminalId() }
                        },
                        deviceTerminalId = deviceTerminalId(),
                        appliedConfigVersion = configVersion,
                        appliedProfileVersion = updatedConfig.profileVersion,
                        scheduledPositiveZScheduleStatus = scheduledPositiveZScheduleStatus,
                    )
                }

            val syncedAt = timeProvider.now()
            settingsLaneState = settingsLaneState.copy(
                status = SyncLaneStatus.CONNECTED,
                lastSuccessfulSyncAt = syncedAt,
                detail = "Donations profile up to date.",
            )
            publishConnectionState(
                status = BackOfficeConnectionStatus.CONNECTED,
                pendingCount = donationRepository.observePendingSyncCount().first(),
                lastSuccessfulSyncAt = syncedAt,
                detail = "Ops config synced.",
            )
            Log.i(
                TAG,
                "syncConfig success: trigger=$trigger appliedConfigVersion=${updatedConfig.configVersion} appliedProfileVersion=${updatedConfig.profileVersion} customAmountEnabled=${updatedConfig.customAmountEnabled}",
            )
            true
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun syncPendingDonations() = syncMutex.withLock {
        val config = preferencesDataSource.readConfig()
        val pendingCount = donationRepository.observePendingSyncCount().first()
        val pendingCloseCount = donationRepository.observePendingCloseSyncCount().first()
        val pendingDonations = donationRepository.getPendingDonations()
        val pendingRefunds = donationRepository.getPendingRefunds()
        val pendingCloseMarkers = donationRepository.getPendingZReportMarkers()

        when {
            !isConfigured(config) -> {
                salesLaneState = SyncLaneState(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Waiting for Donations profile.",
                )
                closeLaneState = SyncLaneState(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Waiting for Donations profile.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.NEEDS_SETUP,
                    pendingCount = pendingCount,
                    detail = if (!preferencesDataSource.isPaired(config)) {
                        "Link this terminal with Ops."
                    } else {
                        "Waiting for donation profile from Ops."
                    },
                )
                return
            }

            !hasNetworkConnection() -> {
                salesLaneState = salesLaneState.copy(
                    status = if (pendingDonations.isNotEmpty() || pendingRefunds.isNotEmpty()) {
                        SyncLaneStatus.READY_TO_SYNC
                    } else {
                        SyncLaneStatus.CONNECTED
                    },
                    pendingCount = pendingDonations.size + pendingRefunds.size,
                    detail = if (pendingDonations.isNotEmpty() || pendingRefunds.isNotEmpty()) {
                        "Will sync sales when online."
                    } else {
                        "Sales up to date on terminal."
                    },
                )
                closeLaneState = closeLaneState.copy(
                    status = when {
                        pendingCloseMarkers.isNotEmpty() -> SyncLaneStatus.READY_TO_SYNC
                        closeLaneState.lastSuccessfulSyncAt != null -> SyncLaneStatus.CONNECTED
                        else -> SyncLaneStatus.LOCAL_ONLY
                    },
                    pendingCount = pendingCloseCount,
                    detail = when {
                        pendingCloseMarkers.isNotEmpty() -> "End of day waiting for upload."
                        closeLaneState.lastSuccessfulSyncAt != null -> "Close events up to date."
                        else -> "No end of day uploaded yet."
                    },
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.OFFLINE,
                    pendingCount = pendingCount,
                    detail = if (pendingCount > 0) "$pendingCount item(s) queued offline." else "Terminal is offline.",
                )
                return
            }
        }

        val pendingTotal = pendingDonations.size + pendingRefunds.size
        if (pendingTotal == 0 && pendingCloseMarkers.isEmpty()) {
            salesLaneState = salesLaneState.copy(
                status = SyncLaneStatus.CONNECTED,
                pendingCount = 0,
                lastSuccessfulSyncAt = salesLaneState.lastSuccessfulSyncAt,
                detail = "Sales up to date.",
            )
            closeLaneState = closeLaneState.copy(
                status = if (closeLaneState.lastSuccessfulSyncAt != null) SyncLaneStatus.CONNECTED else SyncLaneStatus.LOCAL_ONLY,
                pendingCount = 0,
                detail = if (closeLaneState.lastSuccessfulSyncAt != null) "Close events up to date." else "No end of day uploaded yet.",
            )
            publishConnectionState(
                status = BackOfficeConnectionStatus.CONNECTED,
                pendingCount = 0,
                detail = "Back office connected.",
            )
            return
        }

        if (pendingTotal > 0) {
            salesLaneState = salesLaneState.copy(
                status = SyncLaneStatus.SYNCING,
                pendingCount = pendingTotal,
                detail = "Syncing sales activity…",
            )
        }
        if (pendingCloseMarkers.isNotEmpty()) {
            closeLaneState = closeLaneState.copy(
                status = SyncLaneStatus.SYNCING,
                pendingCount = pendingCloseMarkers.size,
                detail = "Syncing end of day…",
            )
        }
        publishConnectionState(
            status = BackOfficeConnectionStatus.SYNCING,
            pendingCount = pendingCount,
            detail = buildSyncingDetail(pendingTotal, pendingCloseMarkers.size),
        )

        for (record in pendingDonations) {
            val posted = runCatching { postDonation(config, record) }.getOrElse { error ->
                donationRepository.markDonationSyncFailed(record.id)
                salesLaneState = salesLaneState.copy(
                    status = SyncLaneStatus.RETRYING,
                    pendingCount = donationRepository.getPendingDonations().size + donationRepository.getPendingRefunds().size,
                    detail = "Sales retrying.",
                )
                publishConnectionState(
                    status = if (hasNetworkConnection()) BackOfficeConnectionStatus.RETRYING else BackOfficeConnectionStatus.OFFLINE,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    lastSuccessfulSyncAt = mutableConnectionState.value.lastSuccessfulSyncAt,
                    detail = error.message ?: "Sync failed. Will retry automatically.",
                )
                return
            }

            if (!posted) {
                donationRepository.markDonationSyncFailed(record.id)
                salesLaneState = salesLaneState.copy(
                    status = SyncLaneStatus.RETRYING,
                    pendingCount = donationRepository.getPendingDonations().size + donationRepository.getPendingRefunds().size,
                    detail = "Sales retrying.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.RETRYING,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    lastSuccessfulSyncAt = mutableConnectionState.value.lastSuccessfulSyncAt,
                    detail = "Back office rejected a donation sync. Will retry automatically.",
                )
                return
            }

            donationRepository.markDonationSynced(record.id, timeProvider.now())
        }

        for (record in pendingRefunds) {
            val posted = runCatching { postRefund(config, record) }.getOrElse { error ->
                donationRepository.markRefundSyncFailed(record.id)
                salesLaneState = salesLaneState.copy(
                    status = SyncLaneStatus.RETRYING,
                    pendingCount = donationRepository.getPendingDonations().size + donationRepository.getPendingRefunds().size,
                    detail = "Sales retrying.",
                )
                publishConnectionState(
                    status = if (hasNetworkConnection()) BackOfficeConnectionStatus.RETRYING else BackOfficeConnectionStatus.OFFLINE,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    lastSuccessfulSyncAt = mutableConnectionState.value.lastSuccessfulSyncAt,
                    detail = error.message ?: "Refund sync failed. Will retry automatically.",
                )
                return
            }

            if (!posted) {
                donationRepository.markRefundSyncFailed(record.id)
                salesLaneState = salesLaneState.copy(
                    status = SyncLaneStatus.RETRYING,
                    pendingCount = donationRepository.getPendingDonations().size + donationRepository.getPendingRefunds().size,
                    detail = "Sales retrying.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.RETRYING,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    lastSuccessfulSyncAt = mutableConnectionState.value.lastSuccessfulSyncAt,
                    detail = "Back office rejected a refund sync. Will retry automatically.",
                )
                return
            }

            donationRepository.markRefundSynced(record.id, timeProvider.now())
        }

        val closeSyncedAt = timeProvider.now()
        for (marker in pendingCloseMarkers) {
            val posted = runCatching { postZReportMarker(config, marker) }.getOrElse { error ->
                donationRepository.markZReportMarkerFailed(marker.id)
                closeLaneState = closeLaneState.copy(
                    status = SyncLaneStatus.RETRYING,
                    pendingCount = donationRepository.observePendingCloseSyncCount().first(),
                    detail = "End of day retrying.",
                )
                publishConnectionState(
                    status = if (hasNetworkConnection()) BackOfficeConnectionStatus.RETRYING else BackOfficeConnectionStatus.OFFLINE,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    lastSuccessfulSyncAt = mutableConnectionState.value.lastSuccessfulSyncAt,
                    detail = error.message ?: "End of day sync failed. Will retry automatically.",
                )
                return
            }

            if (!posted) {
                donationRepository.markZReportMarkerFailed(marker.id)
                closeLaneState = closeLaneState.copy(
                    status = SyncLaneStatus.RETRYING,
                    pendingCount = donationRepository.observePendingCloseSyncCount().first(),
                    detail = "End of day retrying.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.RETRYING,
                    pendingCount = donationRepository.observePendingSyncCount().first(),
                    lastSuccessfulSyncAt = mutableConnectionState.value.lastSuccessfulSyncAt,
                    detail = "Back office rejected an end of day sync. Will retry automatically.",
                )
                return
            }

            donationRepository.markZReportMarkerSynced(marker.id, closeSyncedAt)
        }

        runCatching { syncConfig(ConfigSyncTrigger.TRANSACTION_SYNC) }
        val syncedAt = timeProvider.now()
        salesLaneState = salesLaneState.copy(
            status = SyncLaneStatus.CONNECTED,
            pendingCount = 0,
            lastSuccessfulSyncAt = syncedAt,
            detail = "Sales up to date.",
        )
        closeLaneState = closeLaneState.copy(
            status = SyncLaneStatus.CONNECTED,
            pendingCount = 0,
            lastSuccessfulSyncAt = closeSyncedAt,
            detail = "End of day up to date.",
        )
        publishConnectionState(
            status = BackOfficeConnectionStatus.CONNECTED,
            pendingCount = 0,
            lastSuccessfulSyncAt = syncedAt,
            detail = "All queued activity synced.",
        )
    }

    private suspend fun refreshConnectionState() {
        val config = preferencesDataSource.readConfig()
        val pendingCount = donationRepository.observePendingSyncCount().first()
        val pendingCloseCount = donationRepository.observePendingCloseSyncCount().first()
        val lastSuccessfulSyncAt = mutableConnectionState.value.lastSuccessfulSyncAt

        when {
            !preferencesDataSource.isPaired(config) -> {
                settingsLaneState = SyncLaneState(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Link this terminal with Ops.",
                )
                salesLaneState = SyncLaneState(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Link this terminal with Ops.",
                )
                closeLaneState = SyncLaneState(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Link this terminal with Ops.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.NEEDS_SETUP,
                    pendingCount = pendingCount,
                    lastSuccessfulSyncAt = lastSuccessfulSyncAt,
                    detail = "Link this terminal with Ops.",
                )
            }
            !isConfigured(config) -> {
                settingsLaneState = settingsLaneState.copy(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Waiting for Donations profile.",
                )
                salesLaneState = salesLaneState.copy(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Waiting for Donations profile.",
                )
                closeLaneState = closeLaneState.copy(
                    status = SyncLaneStatus.NEEDS_SETUP,
                    detail = "Waiting for Donations profile.",
                )
                publishConnectionState(
                    status = BackOfficeConnectionStatus.NEEDS_SETUP,
                    pendingCount = pendingCount,
                    lastSuccessfulSyncAt = lastSuccessfulSyncAt,
                    detail = "Waiting for donation profile from Ops.",
                )
            }
            !hasNetworkConnection() -> {
                if (salesLaneState.status !in listOf(SyncLaneStatus.RETRYING, SyncLaneStatus.SYNCING)) {
                    salesLaneState = salesLaneState.copy(
                        status = if (pendingCount - pendingCloseCount > 0) SyncLaneStatus.READY_TO_SYNC else SyncLaneStatus.CONNECTED,
                        pendingCount = (pendingCount - pendingCloseCount).coerceAtLeast(0),
                        detail = if (pendingCount - pendingCloseCount > 0) "Sales will sync when online." else salesLaneState.detail,
                    )
                }
                if (closeLaneState.status !in listOf(SyncLaneStatus.RETRYING, SyncLaneStatus.SYNCING)) {
                    closeLaneState = closeLaneState.copy(
                        status = when {
                            pendingCloseCount > 0 -> SyncLaneStatus.READY_TO_SYNC
                            closeLaneState.lastSuccessfulSyncAt != null -> SyncLaneStatus.CONNECTED
                            else -> SyncLaneStatus.LOCAL_ONLY
                        },
                        pendingCount = pendingCloseCount,
                        detail = when {
                            pendingCloseCount > 0 -> "End of day will sync when online."
                            closeLaneState.lastSuccessfulSyncAt != null -> "End of day up to date."
                            else -> "No end of day uploaded yet."
                        },
                    )
                }
                publishConnectionState(
                    status = BackOfficeConnectionStatus.OFFLINE,
                    pendingCount = pendingCount,
                    lastSuccessfulSyncAt = lastSuccessfulSyncAt,
                    detail = if (pendingCount > 0) "$pendingCount item(s) queued offline." else "Waiting for network.",
                )
            }
            pendingCount > 0 -> {
                if (salesLaneState.status !in listOf(SyncLaneStatus.RETRYING, SyncLaneStatus.SYNCING)) {
                    salesLaneState = salesLaneState.copy(
                        status = if (pendingCount - pendingCloseCount > 0) SyncLaneStatus.READY_TO_SYNC else SyncLaneStatus.CONNECTED,
                        pendingCount = (pendingCount - pendingCloseCount).coerceAtLeast(0),
                        detail = if (pendingCount - pendingCloseCount > 0) "${(pendingCount - pendingCloseCount).coerceAtLeast(0)} sales item(s) ready." else "Sales up to date.",
                    )
                }
                if (closeLaneState.status !in listOf(SyncLaneStatus.RETRYING, SyncLaneStatus.SYNCING)) {
                    closeLaneState = closeLaneState.copy(
                        status = when {
                            pendingCloseCount > 0 -> SyncLaneStatus.READY_TO_SYNC
                            closeLaneState.lastSuccessfulSyncAt != null -> SyncLaneStatus.CONNECTED
                            else -> SyncLaneStatus.LOCAL_ONLY
                        },
                        pendingCount = pendingCloseCount,
                        detail = when {
                            pendingCloseCount > 0 -> "$pendingCloseCount end of day item(s) ready."
                            closeLaneState.lastSuccessfulSyncAt != null -> "End of day up to date."
                            else -> "No end of day uploaded yet."
                        },
                    )
                }
                publishConnectionState(
                    status = BackOfficeConnectionStatus.READY_TO_SYNC,
                    pendingCount = pendingCount,
                    lastSuccessfulSyncAt = lastSuccessfulSyncAt,
                    detail = "$pendingCount item(s) ready to sync.",
                )
            }
            else -> {
                if (salesLaneState.status !in listOf(SyncLaneStatus.RETRYING, SyncLaneStatus.SYNCING)) {
                    salesLaneState = salesLaneState.copy(
                        status = SyncLaneStatus.CONNECTED,
                        pendingCount = 0,
                        detail = "Sales up to date.",
                    )
                }
                if (closeLaneState.status !in listOf(SyncLaneStatus.RETRYING, SyncLaneStatus.SYNCING)) {
                    closeLaneState = closeLaneState.copy(
                        status = if (closeLaneState.lastSuccessfulSyncAt != null) SyncLaneStatus.CONNECTED else SyncLaneStatus.LOCAL_ONLY,
                        pendingCount = 0,
                        detail = if (closeLaneState.lastSuccessfulSyncAt != null) "End of day up to date." else "No end of day uploaded yet.",
                    )
                }
                publishConnectionState(
                    status = BackOfficeConnectionStatus.CONNECTED,
                    pendingCount = 0,
                    lastSuccessfulSyncAt = lastSuccessfulSyncAt,
                    detail = "Back office connected.",
                )
            }
        }
    }

    private suspend fun postDonation(
        config: DonationAppConfig,
        record: DonationRecord,
    ): Boolean = withContext(ioDispatcher) {
        val connection = (URL("${config.backOfficeUrl.trimEnd('/')}/api/terminal/transactions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-edge-terminal-key", config.terminalApiKey)
        }

        try {
            OutputStreamWriter(connection.outputStream).use { writer ->
                writer.write(
                    JSONObject()
                        .put("productType", "DONATIONS")
                        .put("terminalProductType", "DONATIONS")
                        .put("id", record.id)
                        .put("merchantId", record.merchantId.ifBlank { config.merchantId.ifBlank { config.merchantCode } })
                        .put("merchantLabel", record.merchantLabel.ifBlank { config.merchantName })
                        .put("merchantCode", config.merchantCode)
                        .put("merchantMid", config.processorMid)
                        .put("processorMid", config.processorMid)
                        .put("terminalId", record.terminalId.ifBlank { config.terminalAssignmentId })
                        .put("terminalAssignmentId", config.terminalAssignmentId)
                        .put("processorTid", config.processorTid)
                        .put("amountMinor", record.amountMinor)
                        .put("cardAmountMinor", if (record.status == uk.edge.donations.domain.model.PaymentStatus.APPROVED) record.amountMinor else 0L)
                        .put("cashAmountMinor", 0L)
                        .put("status", record.status.name)
                        .put("type", "DONATION")
                        .put("paymentMethod", "CARD")
                        .put("reference", JSONObject.NULL)
                        .put("createdAt", record.createdAt)
                        .put("transactionId", record.providerTransactionId)
                        .put("originalTransactionId", JSONObject.NULL)
                        .put("message", record.message)
                        .toString(),
                )
                writer.flush()
            }
            connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun postRefund(
        config: DonationAppConfig,
        record: RefundRecord,
    ): Boolean = withContext(ioDispatcher) {
        val connection = (URL("${config.backOfficeUrl.trimEnd('/')}/api/terminal/transactions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-edge-terminal-key", config.terminalApiKey)
        }

        try {
            OutputStreamWriter(connection.outputStream).use { writer ->
                writer.write(
                    JSONObject()
                        .put("productType", "DONATIONS")
                        .put("terminalProductType", "DONATIONS")
                        .put("id", record.id)
                        .put("merchantId", record.merchantId.ifBlank { config.merchantId.ifBlank { config.merchantCode } })
                        .put("merchantLabel", record.merchantLabel.ifBlank { config.merchantName })
                        .put("merchantCode", config.merchantCode)
                        .put("merchantMid", config.processorMid)
                        .put("processorMid", config.processorMid)
                        .put("terminalId", record.terminalId.ifBlank { config.terminalAssignmentId })
                        .put("terminalAssignmentId", config.terminalAssignmentId)
                        .put("processorTid", config.processorTid)
                        .put("amountMinor", record.amountMinor)
                        .put("cardAmountMinor", if (record.status == uk.edge.donations.domain.model.PaymentStatus.APPROVED) record.amountMinor else 0L)
                        .put("cashAmountMinor", 0L)
                        .put("status", record.status.name)
                        .put("type", "REFUND")
                        .put("paymentMethod", "CARD")
                        .put("reference", JSONObject.NULL)
                        .put("createdAt", record.createdAt)
                        .put("transactionId", record.providerTransactionId)
                        .put("originalTransactionId", JSONObject.NULL)
                        .put("message", record.message)
                        .toString(),
                )
                writer.flush()
            }
            connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun postZReportMarker(
        config: DonationAppConfig,
        marker: uk.edge.donations.domain.model.ZReportMarker,
    ): Boolean = withContext(ioDispatcher) {
        val connection = (URL("${config.backOfficeUrl.trimEnd('/')}/api/terminal/trading-day-close").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-edge-terminal-key", config.terminalApiKey)
        }

        try {
            val closedAt = Instant.ofEpochMilli(marker.completedAt).atZone(ZoneId.systemDefault())
            OutputStreamWriter(connection.outputStream).use { writer ->
                writer.write(
                    JSONObject()
                        .put("merchantCode", config.merchantCode)
                        .put("terminalId", config.processorTid.ifBlank { config.terminalAssignmentId })
                        .put("closedAt", closedAt.toInstant().toString())
                        .put("tradingDate", closedAt.toLocalDate().toString())
                        .put("summary", marker.reportTitle)
                        .put("totalValueMinor", marker.totalMinor)
                        .put("cardTotalMinor", marker.totalMinor)
                        .put("cashTotalMinor", 0L)
                        .put("transactionCount", marker.donationCount)
                        .put("approvedCount", marker.donationCount)
                        .put("declinedCount", 0)
                        .put("refundedTotalMinor", 0L)
                        .put("processorCloseStatus", marker.processorCloseStatus)
                        .put("processorAttemptCount", 1)
                        .put("lastProcessorAttemptAt", closedAt.toInstant().toString())
                        .put(
                            "processorCloseConfirmedAt",
                            if (marker.processorCloseStatus == "COMPLETED") closedAt.toInstant().toString() else JSONObject.NULL,
                        )
                        .put("lastProcessorFailureMessage", marker.lastProcessorFailureMessage ?: JSONObject.NULL)
                        .toString(),
                )
                writer.flush()
            }
            connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }

    private fun publishConnectionState(
        status: BackOfficeConnectionStatus,
        pendingCount: Int,
        lastSuccessfulSyncAt: Long? = mutableConnectionState.value.lastSuccessfulSyncAt,
        detail: String? = null,
    ) {
        mutableConnectionState.value = BackOfficeConnectionState(
            status = status,
            pendingCount = pendingCount,
            lastSuccessfulSyncAt = lastSuccessfulSyncAt,
            detail = detail,
            settingsLane = settingsLaneState,
            salesLane = salesLaneState,
            closeLane = closeLaneState,
        )
    }

    private fun buildSyncingDetail(salesCount: Int, closeCount: Int): String = when {
        salesCount > 0 && closeCount > 0 -> "Syncing sales and end of day…"
        salesCount > 0 -> "Syncing sales…"
        closeCount > 0 -> "Syncing end of day…"
        else -> "Syncing with Ops…"
    }

    private fun registerNetworkCallback() {
        connectivityManager?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                requestSync()
            }

            override fun onLost(network: Network) {
                serviceScope.launch { refreshConnectionState() }
            }
        })
    }

    private fun hasNetworkConnection(): Boolean {
        val manager = connectivityManager ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isConfigured(config: DonationAppConfig): Boolean =
        preferencesDataSource.hasPublicDonationProfile(config)

    private suspend fun applyScheduledPositiveZConfig(payload: JSONObject): String? {
        val featureNode = payload.resolveFeatureConfigNode()
        val scheduleNodes = listOfNotNull(
            featureNode,
            payload.optJSONObject("scheduledPositiveZ"),
            payload.optJSONObject("autoEndOfDay"),
            payload.optJSONObject("endOfDay"),
            payload.optJSONObject("zReport"),
            payload,
        )
        val lateNightCloseEnabled = scheduleNodes.firstNotNullOfOrNull { node ->
            node.findBoolean("lateNightCloseEnabled", "lateNightCloseMode", "lateNightVenueModeEnabled", "nightclubCloseEnabled")
        } ?: false
        val explicitEnabled = scheduleNodes.firstNotNullOfOrNull { node ->
            node.findBoolean(
                "scheduledPositiveZEnabled",
                "automaticPositiveZEnabled",
                "autoPositiveZEnabled",
                "autoEndOfDayEnabled",
                "scheduledEndOfDayEnabled",
            )
        }
        val controlsEnabled = scheduleNodes.firstNotNullOfOrNull { node ->
            node.findBoolean("scheduledPositiveZControlsEnabled", "scheduledZControlsEnabled", "autoZControlsEnabled")
        } ?: false
        val configuredMinutes = scheduleNodes.firstNotNullOfOrNull { node ->
            node.findIntOrNull(
                "scheduledPositiveZMinutes",
                "scheduledPositiveZMinutesAfterMidnight",
                "scheduledEndOfDayMinutes",
                "autoEndOfDayMinutes",
            )
        } ?: scheduleNodes.firstNotNullOfOrNull { node ->
            node.findString(
                "scheduledPositiveZTime",
                "scheduledEndOfDayTime",
                "autoEndOfDayTime",
                "positiveZTime",
            ).parseTimeToMinutesOrNull()
        }

        if (explicitEnabled == null && configuredMinutes == null && !lateNightCloseEnabled) return null

        val existingMinutes = preferencesDataSource.readScheduledPositiveZMinutes()
        val enabled = !lateNightCloseEnabled && (explicitEnabled ?: (controlsEnabled && configuredMinutes != null))
        val appliedMinutes = configuredMinutes ?: existingMinutes
        preferencesDataSource.updateScheduledPositiveZ(
            enabled = enabled,
            minutesAfterMidnight = appliedMinutes,
        )
        scheduledZReportScheduler.rescheduleFromPreferences()
        Log.i(
            TAG,
            "Applied Ops scheduled POSitive Z config enabled=$enabled minutes=$appliedMinutes " +
                "lateNightClose=$lateNightCloseEnabled",
        )
        return when {
            lateNightCloseEnabled -> "disabled_late_night"
            enabled -> "scheduled ${formatMinutes(appliedMinutes)}"
            else -> "disabled"
        }
    }

    private fun postAppliedConfigVersion(
        baseUrl: String,
        apiKey: String,
        terminalId: String,
        deviceTerminalId: String,
        appliedConfigVersion: Int,
        appliedProfileVersion: Int,
        scheduledPositiveZScheduleStatus: String?,
    ) {
        Log.i(
            TAG,
            "postAppliedConfigVersion request: terminalId=$terminalId appliedConfigVersion=$appliedConfigVersion appliedProfileVersion=$appliedProfileVersion baseUrl=$baseUrl",
        )
        val connection = (URL("${baseUrl.trimEnd('/')}/api/terminal/config/applied").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-edge-terminal-key", apiKey)
        }

        try {
            OutputStreamWriter(connection.outputStream).use { writer ->
                writer.write(
                    JSONObject()
                        .put("terminalId", terminalId)
                        .put("deviceTerminalId", deviceTerminalId)
                        .put("appliedConfigVersion", appliedConfigVersion)
                        .put("appliedProfileVersion", appliedProfileVersion)
                        .put("appliedAt", Instant.ofEpochMilli(timeProvider.now()).toString())
                        .put("configApplyStatus", "APPLIED")
                        .apply {
                            if (!scheduledPositiveZScheduleStatus.isNullOrBlank()) {
                                put("scheduledPositiveZScheduleStatus", scheduledPositiveZScheduleStatus)
                            }
                        }
                        .toString(),
                )
                writer.flush()
            }
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                val errorBody = runCatching {
                    connection.errorStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
                }.getOrDefault("")
                Log.e(TAG, "postAppliedConfigVersion failed: responseCode=$responseCode body=$errorBody")
                error("Back office applied-config sync failed with $responseCode $errorBody")
            }
            val responseBody = connection.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            Log.i(TAG, "postAppliedConfigVersion success: responseCode=$responseCode body=$responseBody")
        } finally {
            connection.disconnect()
        }
    }

    private fun String.urlEncode(): String = URLEncoder.encode(this, Charsets.UTF_8.name())

    private fun parsePairingErrorMessage(responseCode: Int, errorBody: String): String {
        val messageFromPayload = runCatching {
            val payload = JSONObject(errorBody)
            listOf(
                payload.optString("error"),
                payload.optString("message"),
                payload.optString("detail"),
                payload.optJSONObject("error")?.optString("message").orEmpty(),
            ).firstOrNull { it.isNotBlank() }.orEmpty()
        }.getOrDefault("").trim()

        if (messageFromPayload.isNotBlank()) {
            return messageFromPayload
        }

        return when (responseCode) {
            404 -> "Setup code not found."
            410 -> "Setup code is no longer active."
            401 -> "Terminal key was rejected."
            400 -> "Ops rejected this setup code. Check the Donations terminal assignment."
            403 -> "This terminal is not allowed to pair with that setup code."
            409 -> "This setup code cannot be used for Donations on this terminal."
            else -> "Ops could not pair this terminal right now. Check the setup code and Donations assignment in Ops."
        }
    }

    private fun parseUnpairErrorMessage(responseCode: Int, errorBody: String): String {
        val messageFromPayload = runCatching {
            val payload = JSONObject(errorBody)
            listOf(
                payload.optString("error"),
                payload.optString("message"),
                payload.optString("detail"),
            ).firstOrNull { it.isNotBlank() }.orEmpty()
        }.getOrDefault("").trim()

        if (messageFromPayload.isNotBlank()) {
            return messageFromPayload
        }

        return when (responseCode) {
            404 -> "Terminal assignment not found."
            401 -> "Terminal key was rejected."
            else -> "Could not unpair terminal right now."
        }
    }

    private fun JSONObject.optIntOrDefault(key: String, defaultValue: Int): Int {
        return if (has(key) && !isNull(key)) optInt(key, defaultValue) else defaultValue
    }

    private fun JSONObject.findBoolean(vararg keys: String): Boolean? {
        keys.forEach { key ->
            if (has(key) && !isNull(key)) {
                return when (val value = opt(key)) {
                    is Boolean -> value
                    is String -> value.equals("true", ignoreCase = true)
                    is Number -> value.toInt() != 0
                    else -> null
                }
            }
        }
        return null
    }

    private fun JSONObject.findLong(vararg keys: String): Long? {
        keys.forEach { key ->
            if (!has(key) || isNull(key)) return@forEach
            when (val value = opt(key)) {
                is Number -> return value.toLong()
                is String -> value.toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun JSONObject.findIntOrNull(vararg keys: String): Int? =
        findLong(*keys)?.toInt()

    private fun JSONObject.findString(vararg keys: String): String {
        keys.forEach { key ->
            when (val value = opt(key)) {
                is String -> value.normalizedScalarString().takeIf { it.isNotBlank() }?.let { return it }
                is Number -> value.toString().normalizedScalarString().takeIf { it.isNotBlank() }?.let { return it }
                is Boolean -> value.toString()
                    .normalizedScalarString()
                    .takeIf { it.isNotBlank() }
                    ?.let { return it }
            }
        }
        return ""
    }

    private fun JSONObject.optNestedString(nodeKey: String, fieldKey: String): String =
        optJSONObject(nodeKey)?.findString(fieldKey).orEmpty()

    private fun JSONObject.resolveFeatureConfigNode(): JSONObject? {
        return listOf(
            optJSONObject("features"),
            optJSONObject("featureFlags"),
            optJSONObject("terminalFeatures"),
            optJSONObject("flags"),
            optJSONObject("config"),
        ).firstOrNull { it != null }
    }

    private fun String.parseTimeToMinutesOrNull(): Int? {
        val trimmed = trim()
        if (trimmed.isBlank()) return null
        val parts = trimmed.split(":")
        if (parts.size < 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    private fun formatMinutes(minutesAfterMidnight: Int): String {
        val minuteOfDay = minutesAfterMidnight.coerceIn(0, MINUTES_PER_DAY - 1)
        return "%02d:%02d".format(Locale.UK, minuteOfDay / 60, minuteOfDay % 60)
    }

    private fun String.normalizedScalarString(): String {
        val trimmed = trim()
        return if (trimmed.equals("null", ignoreCase = true)) "" else trimmed
    }

    private fun String.toPermissionEnabled(): Boolean? {
        if (isBlank()) return null
        return when (trim().uppercase()) {
            "NONE", "DISABLED", "OFF", "NO", "FALSE" -> false
            else -> true
        }
    }

    private fun DonationAppConfig.normalizedForSync(): DonationAppConfig {
        val merchantBlob = merchantCode.takeIf { it.trim().startsWith("{") } ?: return this
        val merchantJson = runCatching { JSONObject(merchantBlob) }.getOrNull() ?: return this
        return copy(
            merchantName = merchantJson.findString("name", "merchantName").ifBlank { merchantName },
            merchantCode = merchantJson.findString("code", "merchantCode", "merchant_id").ifBlank { merchantCode },
            terminalAssignmentId = merchantJson.findString("terminalAssignmentId", "terminalId")
                .ifBlank { terminalAssignmentId },
            terminalName = merchantJson.findString("terminalName", "terminalLabel", "label")
                .ifBlank { terminalName },
            locationLabel = merchantJson.findString("locationName", "locationLabel").ifBlank { locationLabel },
            processorMid = merchantJson.findString("mid", "merchantMid").ifBlank { processorMid },
            processorTid = merchantJson.findString("terminalTid", "processorTid").ifBlank { processorTid },
        ).normalizedDisplayLabels()
    }

    private fun DonationAppConfig.normalizedDisplayLabels(): DonationAppConfig = copy(
        merchantName = merchantName.normalizedScalarString(),
        merchantCode = merchantCode.normalizedScalarString(),
        terminalName = terminalName.normalizedScalarString(),
        locationLabel = locationLabel.normalizedScalarString(),
        campaignLabel = campaignLabel.normalizedScalarString(),
        processorMid = processorMid.normalizedScalarString(),
        processorTid = processorTid.normalizedScalarString(),
    )

    private fun JSONObject.resolveDonationProfileNode(): JSONObject? {
        return listOf(
            optJSONObject("donationsProfile"),
            optJSONObject("donationProfile"),
            optJSONObject("profile"),
            optJSONObject("donations"),
            optJSONObject("config"),
        ).firstOrNull { it != null }
    }

    private fun JSONObject.resolveReceiptSettings(current: uk.edge.donations.domain.model.DonationReceiptSettings): uk.edge.donations.domain.model.DonationReceiptSettings {
        val receiptNode = listOf(
            optJSONObject("receiptSettings"),
            optJSONObject("receipt"),
            resolveDonationProfileNode()?.optJSONObject("receiptSettings"),
            resolveDonationProfileNode()?.optJSONObject("receipt"),
        ).firstOrNull { it != null } ?: return current

        return current.copy(
            printEnabled = receiptNode.findBoolean("printEnabled", "printingEnabled", "allowPrint")
                ?: current.printEnabled,
            reprintEnabled = receiptNode.findBoolean("reprintEnabled", "allowReprint")
                ?: current.reprintEnabled,
            donationReceiptMode = receiptNode.findString("donationReceiptMode", "mode")
                .ifBlank { current.donationReceiptMode },
        )
    }

    private fun JSONObject.resolvePermissionsProfile(current: uk.edge.donations.domain.model.DonationPermissionsProfile): uk.edge.donations.domain.model.DonationPermissionsProfile {
        val permissionsNode = listOf(
            optJSONObject("permissionsProfile"),
            optJSONObject("permissions"),
            resolveDonationProfileNode()?.optJSONObject("permissionsProfile"),
            resolveDonationProfileNode()?.optJSONObject("permissions"),
        ).firstOrNull { it != null } ?: return current

        val refundsRole = permissionsNode.findString("refunds", "refundAccess", "refundsAccess")
        val settingsRole = permissionsNode.findString("settings", "settingsAccess", "terminalSettingsAccess")
        val syncRole = permissionsNode.findString("sync", "syncAccess", "syncNowAccess")
        val unpairRole = permissionsNode.findString("unpair", "unpairAccess", "unpairTerminalAccess")

        return current.copy(
            adminOptionsEnabled = permissionsNode.findBoolean("adminOptionsEnabled", "adminEnabled")
                ?: current.adminOptionsEnabled,
            reportsEnabled = permissionsNode.findBoolean("reportsEnabled", "zReportEnabled")
                ?: current.reportsEnabled,
            refundsEnabled = permissionsNode.findBoolean("refundsEnabled")
                ?: refundsRole.toPermissionEnabled()
                ?: current.refundsEnabled,
            terminalSettingsEnabled = permissionsNode.findBoolean("terminalSettingsEnabled", "settingsEnabled")
                ?: settingsRole.toPermissionEnabled()
                ?: current.terminalSettingsEnabled,
            connectivityToolsEnabled = permissionsNode.findBoolean("connectivityToolsEnabled", "connectivityEnabled")
                ?: current.connectivityToolsEnabled,
            syncNowEnabled = permissionsNode.findBoolean("syncNowEnabled")
                ?: syncRole.toPermissionEnabled()
                ?: current.syncNowEnabled,
            unpairTerminalEnabled = permissionsNode.findBoolean("unpairTerminalEnabled")
                ?: unpairRole.toPermissionEnabled()
                ?: settingsRole.toPermissionEnabled()
                ?: current.unpairTerminalEnabled,
            exitAppEnabled = permissionsNode.findBoolean("exitAppEnabled")
                ?: current.exitAppEnabled,
            receiptSettingsVisible = permissionsNode.findBoolean("receiptSettingsVisible")
                ?: current.receiptSettingsVisible,
        )
    }

    private fun JSONObject.resolveDonationAmounts(current: List<Long>): List<Long> {
        val profileNode = resolveDonationProfileNode()
        val amountArray = listOf(
            optJSONArray("fixedDonationAmounts"),
            optJSONArray("donationAmounts"),
            profileNode?.optJSONArray("fixedDonationAmounts"),
            profileNode?.optJSONArray("donationAmounts"),
        ).firstOrNull { it != null }

        val parsed = amountArray?.toLongList().orEmpty()
        if (parsed.isNotEmpty()) return parsed

        val csv = findString("fixedDonationAmounts", "donationAmounts")
            .ifBlank { profileNode?.findString("fixedDonationAmounts", "donationAmounts").orEmpty() }
        if (csv.isNotBlank()) {
            return csv.split(",").mapNotNull { it.trim().toLongOrNull() }
        }
        return current
    }

    private fun JSONObject.resolveFixedAmountCount(amounts: List<Long>, currentCount: Int): Int {
        val profileNode = resolveDonationProfileNode()
        val explicit = findLong("fixedAmountCount", "numberOfFixedAmounts")?.toInt()
            ?: profileNode?.findLong("fixedAmountCount", "numberOfFixedAmounts")?.toInt()
        return explicit?.coerceIn(1, amounts.size.coerceAtLeast(1)) ?: amounts.size.coerceAtLeast(currentCount).coerceAtLeast(1)
    }

    private fun JSONObject.parseTerminalUsers(): List<TerminalUser> {
        val usersArray = resolveTerminalUsersArray()
        val parsedFromArray = buildList {
            if (usersArray == null) return@buildList
            for (index in 0 until usersArray.length()) {
                val item = usersArray.optJSONObject(index) ?: continue
                val pinHash = item.resolvePinHash()
                if (pinHash.isBlank()) continue
                val role = when (item.findString("role").uppercase()) {
                    "OWNER" -> TerminalUserRole.OWNER
                    "MANAGER" -> TerminalUserRole.MANAGER
                    else -> TerminalUserRole.USER
                }
                add(
                    TerminalUser(
                        id = item.findString("id", "userId").ifBlank { roleDefaultId(role, index) },
                        name = item.findString("name", "fullName", "email").ifBlank { roleDefaultName(role, index) },
                        role = role,
                        pinHash = pinHash,
                        terminalAccessProfileId = item.findString("terminalAccessProfileId").ifBlank { null },
                        terminalAccessProfileName = item.findString("terminalAccessProfileName").ifBlank { null },
                        terminalAccessProfileKind = item.findString("terminalAccessProfileKind").ifBlank { null },
                    ),
                )
            }
        }
        if (parsedFromArray.isNotEmpty()) return parsedFromArray

        val fallbackRolePins = buildList {
            val rolesNode = optJSONObject("access")?.optJSONObject("roles")
            maybeRoleUser(TerminalUserRole.OWNER, rolesNode?.optJSONObject("owner"), this@parseTerminalUsers)?.let { add(it) }
            maybeRoleUser(TerminalUserRole.MANAGER, rolesNode?.optJSONObject("manager"), this@parseTerminalUsers)?.let { add(it) }
            maybeRoleUser(TerminalUserRole.USER, rolesNode?.optJSONObject("user"), this@parseTerminalUsers)?.let { add(it) }
        }
        return fallbackRolePins.distinctBy { it.role }
    }

    private fun roleDefaultId(role: TerminalUserRole, index: Int): String = when (role) {
        TerminalUserRole.OWNER -> "owner"
        TerminalUserRole.MANAGER -> "manager_${index + 1}"
        TerminalUserRole.USER -> "user_${index + 1}"
    }

    private fun roleDefaultName(role: TerminalUserRole, index: Int): String = when (role) {
        TerminalUserRole.OWNER -> "Owner"
        TerminalUserRole.MANAGER -> "Manager ${index + 1}"
        TerminalUserRole.USER -> "User ${index + 1}"
    }

    private fun maybeRoleUser(role: TerminalUserRole, roleNode: JSONObject?, payload: JSONObject): TerminalUser? {
        val pinHash = roleNode.resolvePinHashOrBlank().ifBlank {
            when (role) {
                TerminalUserRole.OWNER -> payload.resolvePinHashByAliases("ownerPinHash", "ownerHash", "ownerPin")
                TerminalUserRole.MANAGER -> payload.resolvePinHashByAliases("managerPinHash", "managerHash", "managerPin")
                TerminalUserRole.USER -> payload.resolvePinHashByAliases("userPinHash", "staffPinHash", "userPin", "staffPin")
            }
        }
        if (pinHash.isBlank()) return null
        return TerminalUser(
            id = roleDefaultId(role, 0),
            name = roleDefaultName(role, 0),
            role = role,
            pinHash = pinHash,
        )
    }

    private fun JSONObject.resolveTerminalUsersArray(): JSONArray? {
        return optJSONArray("terminalUsers")
            ?: optJSONArray("users")
            ?: optJSONObject("access")?.optJSONArray("users")
            ?: optJSONObject("auth")?.optJSONArray("users")
            ?: optJSONObject("profile")?.optJSONArray("users")
            ?: optJSONObject("terminalProfile")?.optJSONArray("users")
            ?: optJSONObject("defaultProfile")?.optJSONArray("users")
    }

    private fun JSONObject.resolvePinHash(): String = resolvePinHashOrBlank()

    private fun JSONObject?.resolvePinHashOrBlank(): String {
        if (this == null) return ""
        val explicitHash = findString("pinHash", "terminalPinHash", "hash", "passwordHash").trim()
        if (explicitHash.isNotBlank()) return normalizePinHash(explicitHash)
        val plainPin = findString("pin", "terminalPin", "passcode", "code").trim()
        if (plainPin.isBlank()) return ""
        return sha256(plainPin)
    }

    private fun JSONObject.resolvePinHashByAliases(vararg aliases: String): String {
        val value = findString(*aliases).trim()
        return normalizePinHash(value)
    }

    private fun normalizePinHash(value: String): String {
        if (value.isBlank()) return ""
        val isSha256Hex = value.length == 64 && value.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        return if (isSha256Hex) value.lowercase() else sha256(value)
    }

    private fun JSONArray.toLongList(): List<Long> {
        val values = mutableListOf<Long>()
        for (index in 0 until length()) {
            when (val value = opt(index)) {
                is Number -> values += value.toLong()
                is String -> value.toLongOrNull()?.let(values::add)
                is JSONObject -> value.findLong("amountMinor", "amount", "valueMinor", "value")?.let(values::add)
            }
        }
        return values
    }

    private fun deviceTerminalId(): String {
        val androidId = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        return listOf(appContext.packageName, androidId.ifBlank { Build.MODEL ?: "unknown" })
            .joinToString("-")
    }

    companion object {
        private const val TAG = "DonationsSync"
        private const val DEFAULT_PAIR_BASE_URL = "https://ops.getedge.uk"
        private const val DEFAULT_PAIR_API_KEY = "3eb56d94296f6269fce8113e"
        private const val DEBUG_PAIR_BASE_URL = "https://ops-staging.getedge.uk"
        private const val DEBUG_PAIR_API_KEY = "123456"
        private const val MINUTES_PER_DAY = 24 * 60
    }

    private fun defaultPairBaseUrl(): String {
        val isDebuggable = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (isDebuggable) DEBUG_PAIR_BASE_URL else DEFAULT_PAIR_BASE_URL
    }

    private fun defaultPairApiKey(): String {
        val isDebuggable = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return if (isDebuggable) DEBUG_PAIR_API_KEY else DEFAULT_PAIR_API_KEY
    }
}
