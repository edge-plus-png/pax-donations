package uk.edge.donations.data.service

import android.app.Activity
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.eft.libpositive.PosIntegrate
import com.eft.libpositive.wrappers.PositiveError
import com.eft.libpositive.wrappers.PositiveTransResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.PaymentResult
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.repository.DonationRepository
import uk.edge.donations.domain.service.BackOfficeSyncService
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class PositivePaymentCoordinator(
    private val appContext: Context,
    private val ioDispatcher: CoroutineDispatcher,
    private val preferencesDataSource: PreferencesDataSource,
    private val donationRepository: DonationRepository,
    private val backOfficeSyncService: BackOfficeSyncService,
    private val timeProvider: TimeProvider,
    private val currentActivityProvider: () -> Activity?,
) {
    data class ReportLaunchResult(
        val launched: Boolean,
        val message: String,
    )

    data class CompletedRequest(
        val requestToken: String,
        val result: PaymentResult,
        val returnToHostOnCompletion: Boolean,
    )

    private enum class RequestKind {
        SALE,
        REFUND,
        REPORT,
    }

    private data class PendingRequest(
        val requestToken: String,
        val kind: RequestKind,
        val deferred: CompletableDeferred<PaymentResult>,
        val returnToHostOnCompletion: Boolean,
        val saleContext: SaleCommitContext? = null,
        val launchedAt: Long = System.currentTimeMillis(),
        var observedPositiveProcessId: Int? = null,
        var statusFallbackResult: PaymentResult? = null,
        var statusFallbackRecordedAt: Long? = null,
        var appLeftForegroundAt: Long? = null,
        var hostVisibleAgainAt: Long? = null,
        var lastPositiveCallbackAt: Long? = null,
    )

    private data class TimedFallback(
        val result: PaymentResult,
        val recordedAt: Long,
    )

    private data class SaleCommitContext(
        val amountMinor: Long,
        val reference: String?,
    )

    private data class ForegroundRecoveryState(
        val launchedAt: Long,
        val appLeftForeground: Boolean,
        val appLeftForegroundAt: Long?,
        val hostVisibleAgainAt: Long?,
        val lastPositiveCallbackAt: Long?,
    )

    private data class AlarmRecoveryState(
        val launchedAt: Long,
        val lastPositiveCallbackAt: Long?,
        val fallbackResult: PaymentResult,
    )

    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
    private val pendingMutex = Mutex()
    private var pendingRequest: PendingRequest? = null
    private var foregroundRecoveryJob: Job? = null
    private var hostRecoveryJob: Job? = null
    private val mutableCompletedRequests = MutableSharedFlow<CompletedRequest>(replay = 1, extraBufferCapacity = 8)

    val completedRequests: SharedFlow<CompletedRequest> = mutableCompletedRequests.asSharedFlow()

    suspend fun launchSaleOnly(
        amountMinor: Long,
        reference: String?,
        requestToken: String?,
        returnToHostOnCompletion: Boolean,
        assumeAppLeftForeground: Boolean = true,
    ): Boolean {
        val args = HashMap<PosIntegrate.CONFIG_TYPE, String>().apply {
            put(PosIntegrate.CONFIG_TYPE.CT_AMOUNT, amountMinor.toString())
            put(PosIntegrate.CONFIG_TYPE.CT_LANGUAGE, "en_GB")
        }
        val deferred = CompletableDeferred<PaymentResult>()
        val effectiveRequestToken = requestToken?.trim().orEmpty().ifBlank { java.util.UUID.randomUUID().toString() }

        pendingMutex.withLock {
            if (pendingRequest?.deferred?.isActive == true) {
                mutableCompletedRequests.tryEmit(
                    CompletedRequest(
                        requestToken = effectiveRequestToken,
                        result = PaymentResult(
                            status = PaymentStatus.ERROR,
                            providerTransactionId = "PAX-BUSY",
                            message = "A donation is already in progress on this terminal.",
                        ),
                        returnToHostOnCompletion = returnToHostOnCompletion,
                    ),
                )
                return false
            }
            pendingRequest = PendingRequest(
                requestToken = effectiveRequestToken,
                kind = RequestKind.SALE,
                deferred = deferred,
                returnToHostOnCompletion = returnToHostOnCompletion,
                saleContext = SaleCommitContext(
                    amountMinor = amountMinor,
                    reference = reference,
                ),
                observedPositiveProcessId = currentPositiveProcessId(),
            )
        }

        val launchContext = currentActivityProvider() ?: appContext
        Log.i(
            TAG,
            "Launching sale requestToken=${effectiveRequestToken.shortToken()} amountMinor=$amountMinor " +
                "referencePresent=${!reference.isNullOrBlank()} returnToHost=$returnToHostOnCompletion " +
                "hostPackage=${appContext.packageName} launchContext=${launchContext.javaClass.simpleName} " +
                "currentActivity=${currentActivityProvider()?.javaClass?.simpleName ?: "none"} " +
                "observedPositivePid=${currentPositiveProcessId()?.toString() ?: "none"}",
        )
        val immediateError = runCatching {
            withContext(Dispatchers.Main.immediate) {
                PosIntegrate.executeTransaction(
                    launchContext,
                    PosIntegrate.TRANSACTION_TYPE.TRANSACTION_TYPE_SALE,
                    args,
                )
            }
        }.getOrElse { error ->
            Log.e(TAG, "POSitive launch threw requestToken=${effectiveRequestToken.shortToken()}", error)
            clearPending(deferred)
            mutableCompletedRequests.tryEmit(
                CompletedRequest(
                    requestToken = effectiveRequestToken,
                    result = PaymentResult(
                        status = PaymentStatus.ERROR,
                        providerTransactionId = "PAX-LAUNCH-ERROR",
                        message = error.message ?: "Donation app could not be launched.",
                    ),
                    returnToHostOnCompletion = returnToHostOnCompletion,
                ),
            )
            return false
        }

        if (immediateError != PositiveError.NO_ERROR) {
            Log.w(TAG, "POSitive launch rejected requestToken=${effectiveRequestToken.shortToken()} error=$immediateError")
            clearPending(deferred)
            mutableCompletedRequests.tryEmit(
                CompletedRequest(
                    requestToken = effectiveRequestToken,
                    result = PaymentResult(
                        status = PaymentStatus.ERROR,
                        providerTransactionId = "PAX-$immediateError",
                        message = mapImmediateError(immediateError),
                    ),
                    returnToHostOnCompletion = returnToHostOnCompletion,
                ),
            )
            return false
        }

        Log.i(TAG, "POSitive launch accepted requestToken=${effectiveRequestToken.shortToken()}")
        scheduleRecoveryAlarm(effectiveRequestToken)
        startForegroundRecoveryWatch(
            target = deferred,
            kind = RequestKind.SALE,
            assumeAppLeftForeground = assumeAppLeftForeground,
        )

        coordinatorScope.launch {
            val timedOut = withTimeoutOrNull(PAYMENT_RESULT_TIMEOUT_MS) { deferred.await() } == null
            if (!timedOut) return@launch
            Log.w(TAG, "POSitive sale timed out requestToken=${effectiveRequestToken.shortToken()}")
            clearPending(deferred)
            mutableCompletedRequests.tryEmit(
                CompletedRequest(
                    requestToken = effectiveRequestToken,
                    result = PaymentResult(
                        status = PaymentStatus.CANCELLED,
                        providerTransactionId = "PAX-TIMEOUT",
                        message = "Payment timed out on the terminal before completion. No payment was taken.",
                    ),
                    returnToHostOnCompletion = returnToHostOnCompletion,
                ),
            )
            if (returnToHostOnCompletion) {
                requestHostRecovery()
            }
        }
        return true
    }

    suspend fun startRefund(
        amountMinor: Long,
        originalTransactionId: String?,
    ): PaymentResult {
        if (amountMinor <= 0L) {
            return PaymentResult(
                status = PaymentStatus.ERROR,
                providerTransactionId = "PAX-INVALID-REFUND-AMOUNT",
                message = "Refund amount is invalid.",
            )
        }

        val args = HashMap<PosIntegrate.CONFIG_TYPE, String>().apply {
            put(PosIntegrate.CONFIG_TYPE.CT_AMOUNT, amountMinor.toString())
            put(PosIntegrate.CONFIG_TYPE.CT_LANGUAGE, "en_GB")
        }
        return executeRequest(
            kind = RequestKind.REFUND,
            returnToHostOnCompletion = true,
            assumeAppLeftForeground = true,
        ) { launchContext ->
            originalTransactionId?.trim()?.takeIf { it.isNotBlank() }?.let {
                Log.i(TAG, "Starting refund for original transaction $it")
            }
            PosIntegrate.executeTransaction(
                launchContext,
                PosIntegrate.TRANSACTION_TYPE.TRANSACTION_TYPE_REFUND,
                args,
            )
        }
    }

    suspend fun startZReport(): ReportLaunchResult {
        val args = HashMap<PosIntegrate.CONFIG_TYPE, String>().apply {
            put(PosIntegrate.CONFIG_TYPE.CT_ZREPORT, "true")
            put(PosIntegrate.CONFIG_TYPE.CT_LANGUAGE, "en_GB")
        }
        val launchContext = currentActivityProvider() ?: appContext
        val immediateError = runCatching {
            withContext(Dispatchers.Main.immediate) {
                PosIntegrate.executeReport(
                    launchContext,
                    PosIntegrate.TRANSACTION_TYPE.TRANSACTION_TYPE_RECONCILIATION,
                    args,
                )
            }
        }.getOrElse { error ->
            Log.e(TAG, "POSitive Z report launch failed", error)
            return ReportLaunchResult(
                launched = false,
                message = error.message ?: "Z report could not be launched.",
            )
        }

        return if (immediateError == PositiveError.NO_ERROR) {
            Log.i(TAG, "POSitive Z report launched")
            ReportLaunchResult(
                launched = true,
                message = "POSitive Z report started.",
            )
        } else {
            Log.w(TAG, "POSitive Z report immediateError=$immediateError")
            ReportLaunchResult(
                launched = false,
                message = mapImmediateError(immediateError),
            )
        }
    }

    suspend fun startZReportAndAwaitResult(): PaymentResult {
        val args = HashMap<PosIntegrate.CONFIG_TYPE, String>().apply {
            put(PosIntegrate.CONFIG_TYPE.CT_ZREPORT, "true")
            put(PosIntegrate.CONFIG_TYPE.CT_LANGUAGE, "en_GB")
        }
        return executeRequest(
            kind = RequestKind.REPORT,
            returnToHostOnCompletion = false,
            assumeAppLeftForeground = false,
        ) { launchContext ->
            PosIntegrate.executeReport(
                launchContext,
                PosIntegrate.TRANSACTION_TYPE.TRANSACTION_TYPE_RECONCILIATION,
                args,
            )
        }
    }

    suspend fun openPositiveApp(): ReportLaunchResult {
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage("com.eft.positive")
            ?: return ReportLaunchResult(
                launched = false,
                message = "POSitive is not installed on this terminal.",
            )

        return runCatching {
            withContext(Dispatchers.Main.immediate) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                (currentActivityProvider() ?: appContext).startActivity(launchIntent)
            }
            Log.i(TAG, "POSitive app launched for manual report flow")
            ReportLaunchResult(
                launched = true,
                message = "POSitive opened. Run the Z report there, then return to Donations.",
            )
        }.getOrElse { error ->
            Log.e(TAG, "POSitive app launch failed", error)
            ReportLaunchResult(
                launched = false,
                message = error.message ?: "POSitive could not be opened.",
            )
        }
    }

    suspend fun handleIntent(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_TRANSACTION_ACK -> {
                Log.i(TAG, "POSitive ack received")
                markPositiveCallbackObserved()
            }

            ACTION_TRANSACTION_STATUS -> {
                markPositiveCallbackObserved()
                val status = intent.getStringExtra("StatusEvent").orEmpty()
                val providerId = extractProviderId(intent)
                Log.i(
                    TAG,
                    "POSitive status requestToken=${pendingRequestToken().orEmpty().ifBlank { "none" }} " +
                        "status=$status UTI=${providerId.orEmpty()}",
                )
                rememberStatusFallback(mapStatusEvent(status = status, providerId = providerId))
            }

            ACTION_TRANSACTION_RESULT -> {
                markPositiveCallbackObserved()
                val requestKind = currentPendingKind()
                val reportResult = intent.isReportResult()
                if (reportResult && intent.awaitingFinalReportReceipt()) {
                    Log.i(
                        TAG,
                        "POSitive Z interim callback received; waiting for final report receipt before closing request",
                    )
                    return
                }
                val effectiveRequestKind = if (reportResult) RequestKind.REPORT else requestKind
                val mappedResult = runCatching {
                    PosIntegrate.unpackResult(context, intent)
                }.getOrElse { error ->
                    Log.e(TAG, "Failed to unpack POSitive result", error)
                    null
                }?.let { mapTransactionResult(it, intent, effectiveRequestKind) } ?: fallbackResult(intent, effectiveRequestKind)
                val finalizedResult = merchantSafeFinalResult(mappedResult, effectiveRequestKind)
                Log.i(
                    TAG,
                    "POSitive result requestToken=${pendingRequestToken().orEmpty().ifBlank { "none" }} " +
                        "status=${finalizedResult.status} providerId=${finalizedResult.providerTransactionId}",
                )

                if (reportResult) {
                    Log.w(
                        TAG,
                        "POSitive Z final result received status=${finalizedResult.status} " +
                            "terminalBatchClosed=${finalizedResult.terminalBatchClosed} " +
                            "savedNotSubmitted=${finalizedResult.reportSavedNotSubmitted}",
                    )
                }
                val completedRequest = completePending(finalizedResult)
                if (completedRequest?.returnToHostOnCompletion == true) {
                    requestHostRecovery()
                }
            }
        }
    }

    private suspend fun executeRequest(
        kind: RequestKind,
        returnToHostOnCompletion: Boolean,
        assumeAppLeftForeground: Boolean,
        starter: (Context) -> PositiveError,
    ): PaymentResult {
        val deferred = CompletableDeferred<PaymentResult>()
        val requestToken = java.util.UUID.randomUUID().toString()

        pendingMutex.withLock {
            if (pendingRequest?.deferred?.isActive == true) {
                return PaymentResult(
                    status = PaymentStatus.ERROR,
                    providerTransactionId = "PAX-BUSY",
                    message = "Another terminal action is already in progress.",
                )
            }
            pendingRequest = PendingRequest(
                requestToken = requestToken,
                kind = kind,
                deferred = deferred,
                returnToHostOnCompletion = returnToHostOnCompletion,
                observedPositiveProcessId = currentPositiveProcessId(),
            )
        }

        val launchContext = currentActivityProvider() ?: appContext
        Log.i(
            TAG,
            "Launching ${kind.name.lowercase(Locale.UK)} requestToken=${requestToken.shortToken()} " +
                "hostPackage=${appContext.packageName} launchContext=${launchContext.javaClass.simpleName}",
        )

        val immediateError = runCatching {
            withContext(Dispatchers.Main.immediate) {
                starter(launchContext)
            }
        }.getOrElse { error ->
            Log.e(TAG, "POSitive ${kind.name.lowercase(Locale.UK)} launch threw requestToken=${requestToken.shortToken()}", error)
            clearPending(deferred)
            return PaymentResult(
                status = PaymentStatus.ERROR,
                providerTransactionId = "PAX-${kind.name}-LAUNCH-ERROR",
                message = error.message ?: when (kind) {
                    RequestKind.REFUND -> "Refund could not be launched."
                    RequestKind.REPORT -> "Terminal Z report could not be launched."
                    RequestKind.SALE -> "Donation app could not be launched."
                },
            )
        }

        if (immediateError != PositiveError.NO_ERROR) {
            Log.w(TAG, "POSitive ${kind.name.lowercase(Locale.UK)} launch rejected requestToken=${requestToken.shortToken()} error=$immediateError")
            clearPending(deferred)
            return PaymentResult(
                status = PaymentStatus.ERROR,
                providerTransactionId = "PAX-$immediateError",
                message = mapImmediateError(immediateError),
            )
        }

        if (kind == RequestKind.REPORT) {
            scheduleRecoveryAlarm(requestToken)
            startForegroundRecoveryWatch(
                target = deferred,
                kind = kind,
                assumeAppLeftForeground = assumeAppLeftForeground,
            )
        } else {
            Log.i(TAG, "${kind.name.lowercase(Locale.UK)} request will wait for POSitive result; foreground recovery disabled")
        }

        return withContext(ioDispatcher) {
            withTimeoutOrNull(
                when (kind) {
                    RequestKind.REPORT -> REPORT_RESULT_TIMEOUT_MS
                    RequestKind.REFUND -> REFUND_RESULT_TIMEOUT_MS
                    RequestKind.SALE -> PAYMENT_RESULT_TIMEOUT_MS
                },
            ) {
                deferred.await()
            } ?: run {
                Log.w(TAG, "POSitive ${kind.name.lowercase(Locale.UK)} timed out requestToken=${requestToken.shortToken()}")
                clearPending(deferred)
                if (returnToHostOnCompletion && !isPositiveProcessAlive()) {
                    requestHostRecovery()
                }
                timeoutResult(kind)
            }
        }
    }

    suspend fun handleRecoveryAlarm(intent: Intent) {
        val requestToken = intent.getStringExtra(EXTRA_REQUEST_TOKEN).orEmpty()
        if (requestToken.isBlank()) return

        val recoveryState = pendingMutex.withLock {
            val request = pendingRequest ?: return@withLock null
            if (request.requestToken != requestToken) return@withLock null
            AlarmRecoveryState(
                launchedAt = request.launchedAt,
                lastPositiveCallbackAt = request.lastPositiveCallbackAt,
                fallbackResult = recoveryResultForState(
                    kind = request.kind,
                    fallback = request.statusFallbackResult,
                ),
            )
        } ?: return

        val hostHasFocus = currentActivityProvider()?.hasWindowFocus() == true
        val now = System.currentTimeMillis()
        val positiveAlive = isPositiveProcessAlive()
        val callbackAgeMs = recoveryState.lastPositiveCallbackAt?.let { now - it }
        if (
            now - recoveryState.launchedAt < RECOVERY_ALARM_GRACE_MS ||
            positiveAlive ||
            (hostHasFocus && callbackAgeMs != null && callbackAgeMs < CALLBACK_SETTLE_MS)
        ) {
            Log.i(
                TAG,
                "Recovery alarm skipped requestToken=${requestToken.shortToken()} " +
                    "hostHasFocus=$hostHasFocus positiveAlive=$positiveAlive callbackAgeMs=${callbackAgeMs ?: -1}",
            )
            return
        }

        Log.w(
            TAG,
            "Recovery alarm completing requestToken=${requestToken.shortToken()} status=${recoveryState.fallbackResult.status}",
        )
        completePendingFromAlarm(
            requestToken = requestToken,
            result = recoveryState.fallbackResult,
        )
        requestHostRecovery()
    }

    private suspend fun completePending(result: PaymentResult): PendingRequest? {
        pendingMutex.withLock {
            val request = pendingRequest ?: return null
            foregroundRecoveryJob?.cancel()
            foregroundRecoveryJob = null
            cancelRecoveryAlarm(request.requestToken)
            val committedResult = commitDonationIfPossible(request, result)
            request.deferred.complete(committedResult)
            mutableCompletedRequests.tryEmit(
                CompletedRequest(
                    requestToken = request.requestToken,
                    result = committedResult,
                    returnToHostOnCompletion = request.returnToHostOnCompletion,
                ),
            )
            Log.i(
                TAG,
                "Completed requestToken=${request.requestToken.shortToken()} status=${committedResult.status} " +
                    "providerId=${committedResult.providerTransactionId}",
            )
            pendingRequest = null
            return request
        }
    }

    private suspend fun commitDonationIfPossible(
        request: PendingRequest,
        result: PaymentResult,
    ): PaymentResult {
        if (request.kind != RequestKind.SALE) return result
        if (result.committedRecord != null) return result
        if (result.status == PaymentStatus.UNKNOWN) return result
        val context = request.saleContext ?: return result

        val config = preferencesDataSource.readConfig()
        val record = DonationRecord(
            id = request.requestToken,
            merchantId = config.merchantCode,
            merchantLabel = config.merchantName,
            terminalId = config.terminalAssignmentId,
            amountMinor = context.amountMinor,
            status = result.status,
            createdAt = timeProvider.now(),
            providerTransactionId = result.providerTransactionId,
            message = result.message,
            thankYouMessage = config.thankYouMessage,
            syncStatus = DonationSyncStatus.PENDING,
            syncAttemptCount = 0,
            syncedAt = null,
        )
        donationRepository.saveDonation(record)
        backOfficeSyncService.requestSync()
        Log.i(
            TAG,
            "Donation committed from POSitive callback requestToken=${request.requestToken.shortToken()} " +
                "status=${record.status} providerId=${record.providerTransactionId}",
        )
        return result.copy(committedRecord = record)
    }

    private suspend fun merchantSafeFinalResult(
        result: PaymentResult,
        requestKind: RequestKind,
    ): PaymentResult {
        if (result.status != PaymentStatus.UNKNOWN) return result

        val fallback = currentStatusFallback()
        if (fallback != null && fallback.status != PaymentStatus.UNKNOWN) {
            Log.i(
                TAG,
                "Resolved unknown final callback from fallback status=${fallback.status} " +
                    "providerId=${fallback.providerTransactionId}",
            )
            return result.copy(
                status = fallback.status,
                providerTransactionId = fallback.providerTransactionId.ifBlank { result.providerTransactionId },
                message = fallback.message.ifBlank {
                    when (fallback.status) {
                        PaymentStatus.APPROVED -> "Donation approved."
                        PaymentStatus.CANCELLED -> "Donation cancelled."
                        PaymentStatus.DECLINED -> "Card declined."
                        PaymentStatus.ERROR,
                        PaymentStatus.UNKNOWN,
                        -> "Donation could not be completed."
                    }
                },
            )
        }

        return when (requestKind) {
            RequestKind.REFUND -> result.copy(
                status = PaymentStatus.UNKNOWN,
                message = "Refund result was not confirmed. Check POSitive before trying again.",
            )
            RequestKind.REPORT -> result.copy(
                status = PaymentStatus.ERROR,
                message = "Terminal Z report did not complete on POSitive.",
            )
            RequestKind.SALE -> result.copy(
                status = PaymentStatus.DECLINED,
                message = "Donation not approved. Please try again.",
            )
        }
    }

    private suspend fun clearPending(target: CompletableDeferred<PaymentResult>) {
        pendingMutex.withLock {
            if (pendingRequest?.deferred === target) {
                foregroundRecoveryJob?.cancel()
                foregroundRecoveryJob = null
                pendingRequest?.requestToken?.let(::cancelRecoveryAlarm)
                pendingRequest = null
            }
        }
    }

    private fun startForegroundRecoveryWatch(
        target: CompletableDeferred<PaymentResult>,
        kind: RequestKind,
        assumeAppLeftForeground: Boolean,
    ) {
        foregroundRecoveryJob?.cancel()
        foregroundRecoveryJob = coordinatorScope.launch {
            if (assumeAppLeftForeground) {
                markAppForegroundState(target = target, hostAppVisible = false)
            }
            while (isActive) {
                delay(FOREGROUND_WATCH_POLL_MS)
                val now = System.currentTimeMillis()
                val timedFallback = pendingStatusFallback()
                if (timedFallback != null && now - timedFallback.recordedAt >= STATUS_FALLBACK_SETTLE_MS) {
                    if (timedFallback.result.status == PaymentStatus.APPROVED) {
                        completePendingIfMatching(
                            target = target,
                            result = timedFallback.result,
                            forceHostRecovery = false,
                        )
                        break
                    }
                }

                val hostAppVisible = currentActivityProvider()?.hasWindowFocus() == true
                val recoveryState = markAppForegroundState(target = target, hostAppVisible = hostAppVisible)
                    ?: break
                if (!hostAppVisible) {
                    val callbackAgeMs = recoveryState.lastPositiveCallbackAt?.let { now - it }
                    val positiveAlive = isPositiveProcessAlive()
                    val backgroundAgeMs = recoveryState.appLeftForegroundAt?.let { now - it } ?: 0L
                    if (
                        !positiveAlive &&
                            backgroundAgeMs >= POSITIVE_PROCESS_GRACE_MS &&
                            now - recoveryState.launchedAt >= POSITIVE_PROCESS_GRACE_MS &&
                            (callbackAgeMs == null || callbackAgeMs >= CALLBACK_SETTLE_MS)
                    ) {
                        delay(HOST_RETURN_DELAY_MS)
                        completePendingIfMatching(
                            target = target,
                            result = recoveryResultForState(kind = kind, fallback = pendingStatusFallback()?.result),
                            forceHostRecovery = true,
                        )
                        break
                    }
                    continue
                }

                if (!recoveryState.appLeftForeground) continue
                if (now - recoveryState.launchedAt < HOST_VISIBLE_RECOVERY_GRACE_MS) continue
                val callbackAgeMs = recoveryState.lastPositiveCallbackAt?.let { now - it }
                if (callbackAgeMs != null && callbackAgeMs < CALLBACK_SETTLE_MS) continue
                if (isPositiveProcessAlive()) continue
                val hostVisibleAgainAt = recoveryState.hostVisibleAgainAt ?: continue
                if (now - hostVisibleAgainAt < HOST_VISIBLE_CONFIRM_MS) continue

                completePendingIfMatching(
                    target = target,
                    result = recoveryResultForState(kind = kind, fallback = pendingStatusFallback()?.result),
                )
                break
            }
        }
    }

    private suspend fun completePendingIfMatching(
        target: CompletableDeferred<PaymentResult>,
        result: PaymentResult,
        forceHostRecovery: Boolean = false,
    ) {
        var completedRequest: PendingRequest? = null
        pendingMutex.withLock {
            if (pendingRequest?.deferred !== target) return
            foregroundRecoveryJob?.cancel()
            foregroundRecoveryJob = null
            val request = pendingRequest ?: return
            cancelRecoveryAlarm(request.requestToken)
            val committedResult = commitDonationIfPossible(request, result)
            request.deferred.complete(committedResult)
            mutableCompletedRequests.tryEmit(
                CompletedRequest(
                    requestToken = request.requestToken,
                    result = committedResult,
                    returnToHostOnCompletion = request.returnToHostOnCompletion,
                ),
            )
            completedRequest = request
            pendingRequest = null
        }
        if (forceHostRecovery || completedRequest?.returnToHostOnCompletion == true) {
            Log.i(
                TAG,
                "Recovered requestToken=${completedRequest?.requestToken?.shortToken() ?: "none"} " +
                    "status=${result.status} forceHostRecovery=$forceHostRecovery",
            )
            requestHostRecovery()
        }
    }

    private fun requestHostRecovery() {
        hostRecoveryJob?.cancel()
        hostRecoveryJob = coordinatorScope.launch {
            val startedAt = System.currentTimeMillis()
            while (isActive) {
                delay(HOST_RETURN_DELAY_MS)
                val hostHasFocus = currentActivityProvider()?.hasWindowFocus() == true
                if (hostHasFocus) {
                    Log.i(TAG, "Host already has focus; skipping recovery bring-to-front")
                    return@launch
                }
                if (isPositiveProcessAlive()) {
                    if (System.currentTimeMillis() - startedAt >= HOST_RETURN_MAX_WAIT_MS) {
                        Log.w(TAG, "POSitive still alive after recovery wait; leaving receipt or report UI in foreground")
                        return@launch
                    }
                    Log.i(TAG, "Deferring host recovery while POSitive is still in foreground")
                    continue
                }
                Log.i(TAG, "Returning donations app to foreground")
                bringAppToFront()
                return@launch
            }
        }
    }

    private suspend fun completePendingFromAlarm(requestToken: String, result: PaymentResult) {
        pendingMutex.withLock {
            val request = pendingRequest ?: return
            if (request.requestToken != requestToken) return
            foregroundRecoveryJob?.cancel()
            foregroundRecoveryJob = null
            cancelRecoveryAlarm(request.requestToken)
            val committedResult = commitDonationIfPossible(request, result)
            request.deferred.complete(committedResult)
            mutableCompletedRequests.tryEmit(
                CompletedRequest(
                    requestToken = request.requestToken,
                    result = committedResult,
                    returnToHostOnCompletion = request.returnToHostOnCompletion,
                ),
            )
            pendingRequest = null
        }
    }

    private fun scheduleRecoveryAlarm(requestToken: String) {
        val alarm = alarmManager ?: return
        val pendingIntent = recoveryPendingIntent(requestToken) ?: return
        val triggerAt = System.currentTimeMillis() + RECOVERY_ALARM_DELAY_MS
        alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
    }

    private fun cancelRecoveryAlarm(requestToken: String) {
        val alarm = alarmManager ?: return
        val pendingIntent = recoveryPendingIntent(requestToken) ?: return
        alarm.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun recoveryPendingIntent(requestToken: String): PendingIntent? {
        val intent = Intent(appContext, PaymentRecoveryReceiver::class.java).apply {
            putExtra(EXTRA_REQUEST_TOKEN, requestToken)
        }
        return PendingIntent.getBroadcast(
            appContext,
            requestToken.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private suspend fun rememberStatusFallback(result: PaymentResult?) {
        if (result == null) return
        pendingMutex.withLock {
            val request = pendingRequest ?: return
            request.statusFallbackResult = result
            request.statusFallbackRecordedAt = System.currentTimeMillis()
            Log.i(
                TAG,
                "Stored fallback requestToken=${request.requestToken.shortToken()} status=${result.status} " +
                    "providerId=${result.providerTransactionId}",
            )
        }
    }

    private fun timeoutResult(kind: RequestKind): PaymentResult = when (kind) {
        RequestKind.REFUND -> PaymentResult(
            status = PaymentStatus.UNKNOWN,
            providerTransactionId = "PAX-REFUND-TIMEOUT",
            message = "Refund result was not confirmed. Check POSitive before trying again.",
        )
        RequestKind.REPORT -> PaymentResult(
            status = PaymentStatus.ERROR,
            providerTransactionId = "PAX-REPORT-TIMEOUT",
            message = "Terminal Z report timed out before POSitive confirmed the result.",
        )
        RequestKind.SALE -> PaymentResult(
            status = PaymentStatus.CANCELLED,
            providerTransactionId = "PAX-TIMEOUT",
            message = "Payment timed out on the terminal before completion. No payment was taken.",
        )
    }

    private fun recoveryResultForState(kind: RequestKind, fallback: PaymentResult?): PaymentResult {
        if (fallback == null) return defaultUnknownRecoveryResult(kind)
        if (fallback.status == PaymentStatus.UNKNOWN) {
            return timeoutResult(kind).copy(
                providerTransactionId = fallback.providerTransactionId,
            )
        }
        return fallback
    }

    private fun defaultUnknownRecoveryResult(kind: RequestKind): PaymentResult = when (kind) {
        RequestKind.REFUND -> PaymentResult(
            status = PaymentStatus.UNKNOWN,
            providerTransactionId = "PAX-REFUND-INTERRUPTED",
            message = "Refund app closed before the result was confirmed. Check POSitive before retrying.",
        )
        RequestKind.REPORT -> PaymentResult(
            status = PaymentStatus.UNKNOWN,
            providerTransactionId = "PAX-REPORT-INTERRUPTED",
            message = "Terminal Z report closed before the result was confirmed. Check POSitive before retrying.",
        )
        RequestKind.SALE -> PaymentResult(
            status = PaymentStatus.UNKNOWN,
            providerTransactionId = "PAX-SALE-INTERRUPTED",
            message = "Donation result could not be confirmed. Please check the terminal before retrying.",
        )
    }

    private suspend fun pendingStatusFallback(): TimedFallback? {
        return pendingMutex.withLock {
            val request = pendingRequest ?: return@withLock null
            val result = request.statusFallbackResult ?: return@withLock null
            val recordedAt = request.statusFallbackRecordedAt ?: return@withLock null
            TimedFallback(result = result, recordedAt = recordedAt)
        }
    }

    private suspend fun markPositiveCallbackObserved() {
        pendingMutex.withLock {
            val request = pendingRequest ?: return
            request.lastPositiveCallbackAt = System.currentTimeMillis()
        }
    }

    private suspend fun pendingRequestToken(): String? = pendingMutex.withLock { pendingRequest?.requestToken }
    private suspend fun currentPendingKind(): RequestKind = pendingMutex.withLock { pendingRequest?.kind ?: RequestKind.SALE }
    private suspend fun currentStatusFallback(): PaymentResult? = pendingMutex.withLock { pendingRequest?.statusFallbackResult }

    private suspend fun markAppForegroundState(
        target: CompletableDeferred<PaymentResult>,
        hostAppVisible: Boolean,
    ): ForegroundRecoveryState? {
        val now = System.currentTimeMillis()
        return pendingMutex.withLock {
            val request = pendingRequest ?: return@withLock null
            if (request.deferred !== target) return@withLock null
            if (hostAppVisible) {
                if (request.appLeftForegroundAt != null && request.hostVisibleAgainAt == null) {
                    request.hostVisibleAgainAt = now
                }
            } else {
                request.appLeftForegroundAt = request.appLeftForegroundAt ?: now
                request.hostVisibleAgainAt = null
            }
            ForegroundRecoveryState(
                launchedAt = request.launchedAt,
                appLeftForeground = request.appLeftForegroundAt != null,
                appLeftForegroundAt = request.appLeftForegroundAt,
                hostVisibleAgainAt = request.hostVisibleAgainAt,
                lastPositiveCallbackAt = request.lastPositiveCallbackAt,
            )
        }
    }

    private fun mapTransactionResult(
        result: PositiveTransResult,
        intent: Intent,
        requestKind: RequestKind,
    ): PaymentResult {
        val approved = runCatching { result.isTransApproved() }.getOrDefault(false)
        val cancelled = runCatching { result.isTransCancelled() }.getOrDefault(false)
        val errorText = runCatching { result.getErrorText() }.getOrNull().orEmpty().trim()
        val responseCode = runCatching { result.getResponseCode() }.getOrNull().orEmpty()
        val merchantReceiptLines = result.optionalReceiptLines("getMerchantReceipt")
        val cardholderReceiptLines = result.optionalReceiptLines("getCardholderReceipt")
        val reportReceiptLines = receiptLinesFromIntent(intent, "ReportReceipt")
        val reportEvidenceLines = merchantReceiptLines + cardholderReceiptLines + reportReceiptLines
        val providerId = listOf(
            runCatching { result.getUTI() }.getOrNull(),
            runCatching { result.getRetrievalReferenceNumber() }.getOrNull(),
            runCatching { result.getReceiptNumber().toString() }.getOrNull(),
        ).firstOrNull { !it.isNullOrBlank() } ?: "PAX-${System.currentTimeMillis()}"

        val reportNotSubmitted = requestKind == RequestKind.REPORT &&
            isReportSavedButNotSubmitted(
                errorText = errorText + "\n" + intent.getStringExtra("ZReportSendStatusError").orEmpty(),
                receiptLines = reportEvidenceLines,
            )
        val reportApproved = requestKind == RequestKind.REPORT &&
            !reportNotSubmitted &&
            (responseCode == "00" || isReportComplete(reportEvidenceLines))
        val terminalBatchClosed = reportApproved || reportNotSubmitted
        val status = when {
            reportNotSubmitted -> PaymentStatus.ERROR
            approved || reportApproved -> PaymentStatus.APPROVED
            cancelled -> PaymentStatus.CANCELLED
            responseCode.isNotBlank() && responseCode != "00" -> PaymentStatus.DECLINED
            errorText.contains("unable to authorise", ignoreCase = true) ||
                errorText.contains("unable to authorize", ignoreCase = true) ||
                errorText.contains("no response", ignoreCase = true) -> PaymentStatus.DECLINED
            errorText.isNotBlank() -> PaymentStatus.ERROR
            else -> PaymentStatus.UNKNOWN
        }

        val message = when (status) {
            PaymentStatus.APPROVED -> if (requestKind == RequestKind.REPORT) {
                "End of day completed on terminal."
            } else {
                "Donation approved."
            }
            PaymentStatus.CANCELLED -> if (requestKind == RequestKind.REPORT) {
                "Terminal Z report was cancelled."
            } else {
                "Donation cancelled."
            }
            PaymentStatus.DECLINED -> if (requestKind == RequestKind.REPORT) {
                errorText.ifBlank { "End of day failed on terminal." }
            } else {
                when {
                    errorText.contains("unable to authorise", ignoreCase = true) ||
                        errorText.contains("unable to authorize", ignoreCase = true) ||
                        errorText.contains("no response", ignoreCase = true) -> "Unable to authorise. No payment taken."
                    else -> errorText.ifBlank { "Card declined." }
                }
            }
            PaymentStatus.ERROR -> if (requestKind == RequestKind.REPORT) {
                if (reportNotSubmitted) {
                    REPORT_SAVED_NOT_SUBMITTED_MESSAGE
                } else {
                    errorText.ifBlank { "End of day could not be completed." }
                }
            } else {
                errorText.ifBlank { "Donation could not be completed." }
            }
            PaymentStatus.UNKNOWN -> if (requestKind == RequestKind.REPORT) {
                "End of day result could not be confirmed."
            } else {
                "Donation result could not be confirmed."
            }
        }

        return PaymentResult(
            status = status,
            providerTransactionId = providerId,
            message = message,
            responseCode = responseCode.ifBlank { null },
            terminalBatchClosed = terminalBatchClosed,
            reportSavedNotSubmitted = reportNotSubmitted,
        )
    }

    private fun fallbackResult(
        intent: Intent,
        requestKind: RequestKind,
    ): PaymentResult {
        val approved = intent.getBooleanExtra("Approved", false)
        val cancelled = intent.getBooleanExtra("Cancelled", false)
        val errorText = intent.getStringExtra("ErrorText").orEmpty()
        val responseCode = intent.getStringExtra("ResponseCode").orEmpty()
        val providerId = extractProviderId(intent).orEmpty().ifBlank { "PAX-${System.currentTimeMillis()}" }
        val merchantReceiptLines = receiptLinesFromIntent(intent, "MerchantReceipt")
        val cardholderReceiptLines = receiptLinesFromIntent(intent, "CardholderReceipt")
        val reportReceiptLines = receiptLinesFromIntent(intent, "ReportReceipt")
        val reportEvidenceLines = merchantReceiptLines + cardholderReceiptLines + reportReceiptLines
        val reportNotSubmitted = requestKind == RequestKind.REPORT &&
            isReportSavedButNotSubmitted(
                errorText = errorText + "\n" + intent.getStringExtra("ZReportSendStatusError").orEmpty(),
                receiptLines = reportEvidenceLines,
            )
        val reportApproved = requestKind == RequestKind.REPORT &&
            !reportNotSubmitted &&
            (responseCode == "00" || isReportComplete(reportEvidenceLines))
        val terminalBatchClosed = reportApproved || reportNotSubmitted
        val status = when {
            reportNotSubmitted -> PaymentStatus.ERROR
            approved || reportApproved -> PaymentStatus.APPROVED
            cancelled -> PaymentStatus.CANCELLED
            responseCode.isNotBlank() && responseCode != "00" -> PaymentStatus.DECLINED
            errorText.contains("unable to authorise", ignoreCase = true) ||
                errorText.contains("unable to authorize", ignoreCase = true) ||
                errorText.contains("no response", ignoreCase = true) -> PaymentStatus.DECLINED
            errorText.isNotBlank() -> PaymentStatus.ERROR
            else -> PaymentStatus.UNKNOWN
        }
        return PaymentResult(
            status = status,
            providerTransactionId = providerId,
            message = when (status) {
                PaymentStatus.APPROVED -> if (requestKind == RequestKind.REPORT) {
                    "End of day completed on terminal."
                } else {
                    "Donation approved."
                }
                PaymentStatus.CANCELLED -> if (requestKind == RequestKind.REPORT) {
                    "Terminal Z report was cancelled."
                } else {
                    "Donation cancelled."
                }
                PaymentStatus.ERROR -> if (requestKind == RequestKind.REPORT) {
                    if (reportNotSubmitted) {
                        REPORT_SAVED_NOT_SUBMITTED_MESSAGE
                    } else {
                        errorText.ifBlank { "End of day could not be completed." }
                    }
                } else {
                    errorText.ifBlank { "Donation could not be completed." }
                }
                PaymentStatus.DECLINED -> if (requestKind == RequestKind.REPORT) {
                    errorText.ifBlank { "End of day failed on terminal." }
                } else {
                    when {
                        errorText.contains("unable to authorise", ignoreCase = true) ||
                            errorText.contains("unable to authorize", ignoreCase = true) ||
                            errorText.contains("no response", ignoreCase = true) -> "Unable to authorise. No payment taken."
                        else -> "Card declined."
                    }
                }
                PaymentStatus.UNKNOWN -> if (requestKind == RequestKind.REPORT) {
                    "End of day result could not be confirmed."
                } else {
                    "Donation result could not be confirmed."
                }
            },
            responseCode = responseCode.ifBlank { null },
            terminalBatchClosed = terminalBatchClosed,
            reportSavedNotSubmitted = reportNotSubmitted,
        )
    }

    private fun Intent.isReportResult(): Boolean {
        return hasExtra("ReportReceipt") ||
            hasExtra("ReportType") ||
            (hasExtra("SaleAmount") && hasExtra("SaleCount") && !hasExtra("Amount"))
    }

    private fun Intent.awaitingFinalReportReceipt(): Boolean {
        return !hasExtra("ReportReceipt") &&
            !hasExtra("ZReportSendStatusError") &&
            !hasExtra("ResponseCode") &&
            !getBooleanExtra("Approved", false)
    }

    private fun Intent.reportCompletedAtMillis(): Long? {
        fun valueAsLong(key: String): Long? {
            val value = extras?.get(key) ?: return null
            return when (value) {
                is Number -> value.toLong()
                is String -> value.trim().toLongOrNull()
                else -> null
            }?.takeIf { it > 0L }
        }

        return valueAsLong("TransDateTimeEpoch")?.let { epoch ->
            if (epoch < 10_000_000_000L) epoch * 1_000L else epoch
        }
    }

    private fun receiptLinesFromIntent(intent: Intent, key: String): List<String> {
        val raw = intent.extras?.get(key)
        return when (raw) {
            is Array<*> -> raw.filterIsInstance<String>().map(String::trim).filter(String::isNotBlank)
            is List<*> -> raw.filterIsInstance<String>().map(String::trim).filter(String::isNotBlank)
            is String -> listOf(raw.trim()).filter(String::isNotBlank)
            else -> emptyList()
        }
    }

    private fun isReportSavedButNotSubmitted(errorText: String, receiptLines: List<String>): Boolean {
        val evidence = (listOf(errorText) + receiptLines)
            .joinToString(separator = "\n")
            .lowercase(Locale.UK)
        return ("saved" in evidence && "not submitted" in evidence) ||
            ("couldn't be submitted" in evidence) ||
            ("could not be submitted" in evidence)
    }

    private fun isReportComplete(receiptLines: List<String>): Boolean {
        val evidence = receiptLines.joinToString(separator = "\n").lowercase(Locale.UK)
        return "report complete" in evidence
    }

    private fun PositiveTransResult.optionalReceiptLines(methodName: String): List<String> {
        val lines = runCatching {
            javaClass.methods.firstOrNull { method ->
                method.name == methodName && method.parameterCount == 0
            }?.invoke(this)
        }.getOrNull()
        return when (lines) {
            is Array<*> -> lines.filterIsInstance<String>().map(String::trim).filter(String::isNotBlank)
            is List<*> -> lines.filterIsInstance<String>().map(String::trim).filter(String::isNotBlank)
            is String -> listOf(lines.trim()).filter(String::isNotBlank)
            else -> emptyList()
        }
    }

    private fun mapStatusEvent(status: String, providerId: String?): PaymentResult? {
        val normalized = status.trim()
        if (normalized.isBlank()) return null
        val transactionId = providerId ?: "PAX-${System.currentTimeMillis()}"
        return when {
            normalized.equals("Transaction Approved", ignoreCase = true) -> PaymentResult(
                status = PaymentStatus.APPROVED,
                providerTransactionId = transactionId,
                message = "Donation approved.",
            )

            normalized.contains("cancel", ignoreCase = true) -> PaymentResult(
                status = PaymentStatus.CANCELLED,
                providerTransactionId = transactionId,
                message = "Donation cancelled.",
            )

            normalized.contains("declined", ignoreCase = true) -> PaymentResult(
                status = PaymentStatus.DECLINED,
                providerTransactionId = transactionId,
                message = "Card declined.",
            )

            normalized.contains("timeout", ignoreCase = true) -> PaymentResult(
                status = PaymentStatus.UNKNOWN,
                providerTransactionId = transactionId,
                message = "Donation timed out. Please check the terminal and try again.",
            )

            normalized.contains("error", ignoreCase = true) ||
                normalized.contains("failed", ignoreCase = true) -> PaymentResult(
                status = PaymentStatus.ERROR,
                providerTransactionId = transactionId,
                message = "Donation could not be completed.",
            )

            else -> null
        }
    }

    private fun bringAppToFront() {
        val currentActivity = currentActivityProvider()
        if (currentActivity != null && currentActivity.packageName == appContext.packageName) return
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)
            ?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        if (launchIntent != null) {
            runCatching { appContext.startActivity(launchIntent) }
                .onFailure { Log.e(TAG, "Unable to return donations app to foreground", it) }
        }
    }

    private fun isPositiveProcessAlive(): Boolean = currentPositiveProcessId() != null

    private fun currentPositiveProcessId(): Int? {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        return activityManager.runningAppProcesses.orEmpty()
            .firstOrNull { process -> process.processName == "com.eft.positive" }
            ?.pid
    }

    private fun extractProviderId(intent: Intent): String? = listOf(
        intent.getStringExtra("UTI"),
        intent.getStringExtra("uti"),
        intent.getStringExtra("TransId"),
        intent.getStringExtra("TransID"),
        intent.getStringExtra("transactionId"),
    ).firstOrNull { !it.isNullOrBlank() }?.trim()

    private fun mapImmediateError(error: PositiveError): String = when (error.toString()) {
        "INVALID_ARG" -> "Donation request was invalid."
        "BUSY" -> "Card terminal is busy finishing another transaction."
        "NOT_ALLOWED" -> "This donation is not allowed on the terminal."
        else -> "POSitive returned $error."
    }

    private fun String.shortToken(): String = takeLast(8)

    companion object {
        private const val TAG = "DonationsPositive"
        const val ACTION_TRANSACTION_ACK = "com.eft.TRANSACTION_ACK"
        const val ACTION_TRANSACTION_RESULT = "com.eft.TRANSACTION_RESULT"
        const val ACTION_TRANSACTION_STATUS = "com.eft.TRANSACTION_STATUS"
        private const val EXTRA_REQUEST_TOKEN = "request_token"
        private const val FOREGROUND_WATCH_POLL_MS = 100L
        private const val STATUS_FALLBACK_SETTLE_MS = 750L
        private const val CALLBACK_SETTLE_MS = 1_500L
        private const val HOST_VISIBLE_CONFIRM_MS = 500L
        private const val HOST_VISIBLE_RECOVERY_GRACE_MS = 150_000L
        private const val POSITIVE_PROCESS_GRACE_MS = 150_000L
        private const val RECOVERY_ALARM_GRACE_MS = 150_000L
        private const val RECOVERY_ALARM_DELAY_MS = 150_000L
        private const val HOST_RETURN_DELAY_MS = 300L
        private const val HOST_RETURN_MAX_WAIT_MS = 120_000L
        private const val REPORT_RESULT_TIMEOUT_MS = 90_000L
        private const val REFUND_RESULT_TIMEOUT_MS = 15 * 60 * 1000L
        private const val PAYMENT_RESULT_TIMEOUT_MS = 10 * 60 * 1000L
        private const val REPORT_SAVED_NOT_SUBMITTED_MESSAGE =
            "End of day closed the terminal batch, but host submission still needs attention."
        private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
