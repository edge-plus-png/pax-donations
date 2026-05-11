package uk.edge.donations.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uk.edge.donations.core.time.TimeProvider
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.data.service.ScheduledZReportScheduler
import uk.edge.donations.data.service.ZReportRequestRunner
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSummary
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.model.ZReportMarker
import uk.edge.donations.domain.repository.DonationRepository
import uk.edge.donations.domain.service.ReceiptPrinter

data class AdminReportUiState(
    val isLaunchingZReport: Boolean = false,
    val isPrintingTotals: Boolean = false,
    val scheduledZEnabled: Boolean = false,
    val scheduledZTimeInput: String = "03:00",
    val scheduledZControlsAvailable: Boolean = true,
    val lateNightCloseEnabled: Boolean = false,
    val pendingSyncCount: Int = 0,
    val recentZReportMarkers: List<ZReportMarker> = emptyList(),
    val feedbackMessage: String? = null,
    val isError: Boolean = false,
)

class AdminReportViewModel(
    private val donationRepository: DonationRepository,
    private val preferencesDataSource: PreferencesDataSource,
    private val receiptPrinter: ReceiptPrinter,
    private val zReportRequestRunner: ZReportRequestRunner,
    private val scheduledZReportScheduler: ScheduledZReportScheduler,
    private val timeProvider: TimeProvider,
) : ViewModel() {
    private val mutableActionState = MutableStateFlow(AdminReportActionState())
    private val mutableScheduleState = MutableStateFlow(AdminScheduleState())

    private data class AdminReportData(
        val zMarkers: List<ZReportMarker>,
        val pendingSyncCount: Int,
    )

    val uiState = combine(
        combine(
            donationRepository.observeRecentZReportMarkers(limit = 10),
            donationRepository.observePendingSyncCount(),
        ) { zMarkers, pendingSyncCount ->
            Pair(zMarkers, pendingSyncCount)
        },
        mutableActionState,
        mutableScheduleState,
    ) { data, actionState, scheduleState ->
        val reportData = AdminReportData(
            zMarkers = data.first,
            pendingSyncCount = data.second,
        )
        AdminReportUiState(
            pendingSyncCount = reportData.pendingSyncCount,
            recentZReportMarkers = reportData.zMarkers,
            isLaunchingZReport = actionState.isLaunchingZReport,
            isPrintingTotals = actionState.isPrintingTotals,
            scheduledZEnabled = scheduleState.enabled,
            scheduledZTimeInput = scheduleState.timeInput,
            scheduledZControlsAvailable = true,
            feedbackMessage = actionState.feedbackMessage,
            isError = actionState.isError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AdminReportUiState(),
    )

    init {
        viewModelScope.launch {
            val enabled = preferencesDataSource.readScheduledPositiveZEnabled()
            val minutes = preferencesDataSource.readScheduledPositiveZMinutes()
            mutableScheduleState.value = AdminScheduleState(
                enabled = enabled,
                timeInput = formatMinutes(minutes),
            )
        }
    }

    fun requestPositiveEndOfDay() {
        val snapshot = uiState.value
        if (snapshot.isLaunchingZReport || snapshot.isPrintingTotals) return
        mutableActionState.value = mutableActionState.value.copy(
            isLaunchingZReport = true,
            feedbackMessage = null,
            isError = false,
        )
        viewModelScope.launch {
            val result = runCatching { zReportRequestRunner.requestPositiveEndOfDay() }
            mutableActionState.value = mutableActionState.value.copy(
                isLaunchingZReport = false,
                feedbackMessage = result.getOrNull()?.message
                    ?: result.exceptionOrNull()?.message
                    ?: "POSitive end of day could not be requested.",
                isError = result.getOrNull()?.isError ?: true,
            )
        }
    }

    fun printTotalsSoFar() {
        val snapshot = uiState.value
        if (snapshot.isLaunchingZReport || snapshot.isPrintingTotals) return
        mutableActionState.value = mutableActionState.value.copy(
            isPrintingTotals = true,
            feedbackMessage = null,
            isError = false,
        )
        viewModelScope.launch {
            val printed = printSinceLastZTotals("Donation totals since last Z")
            mutableActionState.value = mutableActionState.value.copy(
                isPrintingTotals = false,
                feedbackMessage = if (printed) "Totals since last Z printed." else "Could not print totals since last Z.",
                isError = !printed,
            )
        }
    }

    fun reprintLatestZMarker() {
        val snapshot = uiState.value
        if (snapshot.isLaunchingZReport || snapshot.isPrintingTotals) return
        val marker = snapshot.recentZReportMarkers.firstOrNull() ?: return
        mutableActionState.value = mutableActionState.value.copy(
            isPrintingTotals = true,
            feedbackMessage = null,
            isError = false,
        )
        viewModelScope.launch {
            val printed = printStoredZTotals(marker)
            mutableActionState.value = mutableActionState.value.copy(
                isPrintingTotals = false,
                feedbackMessage = if (printed) "Last Z totals reprinted." else "Could not reprint last Z totals.",
                isError = !printed,
            )
        }
    }

    fun updateScheduledZEnabled(enabled: Boolean) {
        mutableScheduleState.value = mutableScheduleState.value.copy(enabled = enabled)
        saveScheduledZ(showFeedback = true)
    }

    fun updateScheduledZTimeInput(value: String) {
        mutableScheduleState.value = mutableScheduleState.value.copy(timeInput = value)
    }

    fun saveScheduledZ(showFeedback: Boolean = false) {
        val state = mutableScheduleState.value
        val minutes = parseMinutes(state.timeInput)
        if (minutes == null) {
            if (showFeedback) {
                mutableActionState.value = mutableActionState.value.copy(
                    feedbackMessage = "Enter a valid Z time, for example 03:00.",
                    isError = true,
                )
            }
            return
        }
        viewModelScope.launch {
            preferencesDataSource.updateScheduledPositiveZ(state.enabled, minutes)
            scheduledZReportScheduler.rescheduleFromPreferences()
            if (showFeedback) {
                mutableActionState.value = mutableActionState.value.copy(
                    feedbackMessage = if (state.enabled) {
                        "Scheduled POSitive end of day set for ${formatMinutes(minutes)}."
                    } else {
                        "Scheduled POSitive end of day turned off."
                    },
                    isError = false,
                )
            }
        }
    }

    fun onScreenResumed() = Unit

    fun clearFeedback() {
        mutableActionState.value = mutableActionState.value.copy(feedbackMessage = null, isError = false)
    }

    private suspend fun printSinceLastZTotals(reportTitle: String): Boolean {
        val config = preferencesDataSource.readConfig()
        val summary = donationRepository.getSummaryForPeriod(
            startExclusiveMillis = preferencesDataSource.readLastPositiveZAt(),
            endInclusiveMillis = timeProvider.now(),
        )
        return receiptPrinter.printTotalsReport(
            reportTitle = reportTitle,
            merchantName = config.merchantName.ifBlank { "Edge Donations" },
            tradingDayLabel = buildSinceLastZLabel(),
            printedAt = timeProvider.now(),
            summary = summary,
            pendingSyncCount = uiState.value.pendingSyncCount,
        )
    }

    private suspend fun printStoredZTotals(marker: ZReportMarker): Boolean {
        val config = preferencesDataSource.readConfig()
        return receiptPrinter.printTotalsReport(
            reportTitle = marker.reportTitle,
            merchantName = config.merchantName.ifBlank { "Edge Donations" },
            tradingDayLabel = marker.tradingLabel,
            printedAt = timeProvider.now(),
            summary = DonationSummary(
                todayApprovedCount = marker.donationCount,
                todayApprovedTotalMinor = marker.totalMinor,
            ),
            pendingSyncCount = 0,
        )
    }

    private suspend fun buildSinceLastZLabel(): String {
        val lastZAt = preferencesDataSource.readLastPositiveZAt()
        return lastZAt?.let {
            "Since ${DATE_TIME_FORMATTER.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))}"
        } ?: "Since last Z"
    }

    private data class AdminReportActionState(
        val isLaunchingZReport: Boolean = false,
        val isPrintingTotals: Boolean = false,
        val feedbackMessage: String? = null,
        val isError: Boolean = false,
    )

    private data class AdminScheduleState(
        val enabled: Boolean = false,
        val timeInput: String = "03:00",
    )

    companion object {
        private val DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.UK)

        private fun parseMinutes(value: String): Int? {
            val parts = value.trim().split(":")
            if (parts.size != 2) return null
            val hour = parts[0].toIntOrNull() ?: return null
            val minute = parts[1].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour * 60 + minute
        }

        private fun formatMinutes(minutesAfterMidnight: Int): String {
            val minutes = minutesAfterMidnight.coerceIn(0, 24 * 60 - 1)
            return "%02d:%02d".format(minutes / 60, minutes % 60)
        }
    }
}
