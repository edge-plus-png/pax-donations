package uk.edge.donations.data.service

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uk.edge.donations.core.format.CurrencyFormatter
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSummary
import uk.edge.donations.domain.service.ReceiptPrinter

class MockReceiptPrinter(
    private val ioDispatcher: CoroutineDispatcher,
) : ReceiptPrinter {
    override suspend fun printDonationReceipt(record: DonationRecord): Boolean = withContext(ioDispatcher) {
        delay(500)
        Log.i(
            "EdgeDonationsReceipt",
            buildString {
                appendLine("Edge Donations")
                appendLine(record.merchantLabel)
                appendLine("Donation ${CurrencyFormatter.formatMinor(record.amountMinor)}")
                appendLine("Reference ${record.providerTransactionId}")
                appendLine(record.message)
            },
        )
        true
    }

    override suspend fun printRefundReceipt(
        merchantName: String,
        terminalLabel: String?,
        amountMinor: Long,
        providerTransactionId: String,
        createdAt: Long,
        message: String,
    ): Boolean = withContext(ioDispatcher) {
        delay(500)
        Log.i(
            "EdgeDonationsReceipt",
            buildString {
                appendLine("Refund receipt")
                appendLine(merchantName)
                terminalLabel?.takeIf { it.isNotBlank() }?.let(::appendLine)
                appendLine("Refund ${CurrencyFormatter.formatMinor(amountMinor)}")
                appendLine("Reference $providerTransactionId")
                appendLine(message)
                appendLine("At $createdAt")
            },
        )
        true
    }

    override suspend fun printTotalsReport(
        reportTitle: String,
        merchantName: String,
        tradingDayLabel: String,
        printedAt: Long,
        summary: DonationSummary,
        pendingSyncCount: Int,
    ): Boolean = withContext(ioDispatcher) {
        delay(500)
        Log.i(
            "EdgeDonationsReceipt",
            buildString {
                appendLine(reportTitle)
                appendLine(merchantName)
                appendLine(tradingDayLabel)
                appendLine("Total ${CurrencyFormatter.formatMinor(summary.todayApprovedTotalMinor)}")
                appendLine("Count ${summary.todayApprovedCount}")
                appendLine("Pending sync $pendingSyncCount")
            },
        )
        true
    }

    override suspend fun printSupportMessageReport(
        reportTitle: String,
        merchantName: String,
        printedAt: Long,
        lines: List<String>,
    ): Boolean = withContext(ioDispatcher) {
        Log.i("EdgeDonationsReceipt", "Pretending to print support report title=$reportTitle merchant=$merchantName lines=${lines.size}")
        true
    }
}
