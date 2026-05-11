package uk.edge.donations.data.service

import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.DonationSyncStatus
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.model.ZReportMarker
import uk.edge.donations.domain.repository.DonationRepository
import uk.edge.donations.domain.service.ReceiptPrinter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.first

data class ZReportRequestResult(
    val totalsPrinted: Boolean,
    val positiveLaunched: Boolean,
    val message: String,
    val isError: Boolean,
)

class ZReportRequestRunner(
    private val positivePaymentCoordinator: PositivePaymentCoordinator,
    private val donationRepository: DonationRepository,
    private val preferencesDataSource: PreferencesDataSource,
    private val receiptPrinter: ReceiptPrinter,
    private val timeProvider: TimeProvider,
) {
    suspend fun requestPositiveEndOfDay(): ZReportRequestResult {
        val snapshot = captureBatchSnapshot()
        val zResult = positivePaymentCoordinator.startZReportAndAwaitResult()
        val finishedAt = timeProvider.now()
        val confirmed = zResult.status == PaymentStatus.APPROVED
        val terminalBatchClosed = zResult.terminalBatchClosed

        var totalsPrinted = false
        if (confirmed || terminalBatchClosed) {
            recordCompletedZMarker(
                snapshot = snapshot,
                completedAtMillis = finishedAt,
                processorCloseStatus = "COMPLETED",
                lastProcessorFailureMessage = null,
            )
            preferencesDataSource.updateLastPositiveZAt(finishedAt)
            totalsPrinted = runCatching {
                receiptPrinter.printTotalsReport(
                    reportTitle = snapshot.reportTitle,
                    merchantName = snapshot.merchantName,
                    tradingDayLabel = snapshot.tradingLabel,
                    printedAt = finishedAt,
                    summary = snapshot.summary,
                    pendingSyncCount = snapshot.pendingSyncCount,
                )
            }.getOrDefault(false)
        }

        return ZReportRequestResult(
            totalsPrinted = totalsPrinted,
            positiveLaunched = confirmed || terminalBatchClosed,
            message = when {
                (confirmed || terminalBatchClosed) && totalsPrinted ->
                    "Z complete. Donation batch snapshot printed."
                confirmed || terminalBatchClosed ->
                    "Z complete. Could not print Donation batch snapshot."
                else ->
                    "Z report did not complete. Donation batch remains open. ${zResult.message}"
            },
            isError = !(confirmed || terminalBatchClosed),
        )
    }

    private suspend fun captureBatchSnapshot(): DonationBatchSnapshot {
        val config = preferencesDataSource.readConfig()
        val capturedAt = timeProvider.now()
        val lastPositiveZAt = preferencesDataSource.readLastPositiveZAt()
        val summary = donationRepository.getSummaryForPeriod(
            startExclusiveMillis = lastPositiveZAt,
            endInclusiveMillis = capturedAt,
        )
        val pendingSyncCount = donationRepository.observePendingSyncCount().first()
        return DonationBatchSnapshot(
            merchantName = config.merchantName.ifBlank { "Edge Donations" },
            capturedAt = capturedAt,
            periodStartExclusiveAt = lastPositiveZAt,
            tradingLabel = lastPositiveZAt?.let {
                "Since ${dateTimeFormatter.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))}"
            } ?: "Since last Z",
            summary = summary,
            pendingSyncCount = pendingSyncCount,
            reportTitle = "Donation batch snapshot",
        )
    }

    private suspend fun recordCompletedZMarker(
        snapshot: DonationBatchSnapshot,
        completedAtMillis: Long,
        processorCloseStatus: String,
        lastProcessorFailureMessage: String?,
    ) {
        val latestMarker = donationRepository.getLatestZReportMarker()
        if (latestMarker != null && abs(latestMarker.completedAt - completedAtMillis) <= Z_MARKER_DUPLICATE_WINDOW_MS) {
            return
        }
        donationRepository.saveZReportMarker(
            ZReportMarker(
                id = "z-$completedAtMillis",
                completedAt = completedAtMillis,
                periodStartExclusiveAt = snapshot.periodStartExclusiveAt,
                totalMinor = snapshot.summary.todayApprovedTotalMinor,
                donationCount = snapshot.summary.todayApprovedCount,
                reportTitle = snapshot.reportTitle,
                tradingLabel = snapshot.tradingLabel,
                processorCloseStatus = processorCloseStatus,
                syncStatus = DonationSyncStatus.PENDING,
                syncAttemptCount = 0,
                syncedAt = null,
                lastProcessorFailureMessage = lastProcessorFailureMessage,
            ),
        )
    }

    private data class DonationBatchSnapshot(
        val merchantName: String,
        val capturedAt: Long,
        val periodStartExclusiveAt: Long?,
        val tradingLabel: String,
        val summary: uk.edge.donations.domain.model.DonationSummary,
        val pendingSyncCount: Int,
        val reportTitle: String,
    )

    private companion object {
        val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.UK)
        private const val Z_MARKER_DUPLICATE_WINDOW_MS = 60_000L
    }
}
