package uk.edge.donations.data.service

import android.content.Context
import android.util.Log
import com.pax.dal.entity.EFontTypeAscii
import com.pax.dal.entity.EFontTypeExtCode
import com.pax.neptunelite.api.NeptuneLiteUser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import uk.edge.donations.core.format.CurrencyFormatter
import uk.edge.donations.data.local.PreferencesDataSource
import uk.edge.donations.domain.model.DonationRecord
import uk.edge.donations.domain.model.DonationSummary
import uk.edge.donations.domain.service.ReceiptPrinter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PaxReceiptPrinter(
    private val appContext: Context,
    private val ioDispatcher: CoroutineDispatcher,
    private val preferencesDataSource: PreferencesDataSource,
) : ReceiptPrinter {
    override suspend fun printDonationReceipt(record: DonationRecord): Boolean = withContext(ioDispatcher) {
        val config = preferencesDataSource.readConfig()
        val receiptText = buildReceiptText(
            receiptTitle = "DONATION RECEIPT",
            merchantName = config.merchantName.ifBlank { record.merchantLabel },
            terminalLabel = null,
            amountMinor = record.amountMinor,
            providerTransactionId = record.providerTransactionId,
            createdAt = record.createdAt,
            message = record.message,
        )

        printText(receiptText, "Donation receipt")
    }

    override suspend fun printRefundReceipt(
        merchantName: String,
        terminalLabel: String?,
        amountMinor: Long,
        providerTransactionId: String,
        createdAt: Long,
        message: String,
    ): Boolean = withContext(ioDispatcher) {
        val receiptText = buildReceiptText(
            receiptTitle = "REFUND RECEIPT",
            merchantName = merchantName,
            terminalLabel = terminalLabel,
            amountMinor = amountMinor,
            providerTransactionId = providerTransactionId,
            createdAt = createdAt,
            message = message,
        )

        printText(receiptText, "Refund receipt")
    }

    override suspend fun printTotalsReport(
        reportTitle: String,
        merchantName: String,
        tradingDayLabel: String,
        printedAt: Long,
        summary: DonationSummary,
        pendingSyncCount: Int,
    ): Boolean = withContext(ioDispatcher) {
        val reportText = buildTotalsText(
            reportTitle = reportTitle,
            merchantName = merchantName,
            tradingDayLabel = tradingDayLabel,
            printedAt = printedAt,
            summary = summary,
            pendingSyncCount = pendingSyncCount,
        )

        printText(reportText, "Totals report")
    }

    override suspend fun printSupportMessageReport(
        reportTitle: String,
        merchantName: String,
        printedAt: Long,
        lines: List<String>,
    ): Boolean = withContext(ioDispatcher) {
        val reportText = buildString {
            appendCenteredLine("Edge Donations")
            appendCenteredLine(merchantName)
            appendLine()
            appendCenteredLine(reportTitle.uppercase(Locale.UK))
            appendSeparator()
            appendLine(formatRow("Printed", receiptDateFormat.format(Date(printedAt))))
            appendSeparator()
            lines.forEach { appendLine(it) }
            appendLine()
            appendLine()
        }
        printText(reportText, "Support report")
    }

    private fun buildReceiptText(
        receiptTitle: String,
        merchantName: String,
        terminalLabel: String?,
        amountMinor: Long,
        providerTransactionId: String,
        createdAt: Long,
        message: String,
    ): String = buildString {
        appendCenteredLine("Edge Donations")
        appendCenteredLine(merchantName)
        terminalLabel?.trim()?.takeIf { it.isNotBlank() }?.let { appendCenteredLine(it) }
        appendLine()
        appendCenteredLine(receiptTitle)
        appendSeparator()
        appendLine(formatRow("Amount", CurrencyFormatter.formatMinor(amountMinor)))
        appendLine(formatRow("Time", receiptDateFormat.format(Date(createdAt))))
        appendLine(formatRow("Reference", providerTransactionId))
        appendSeparator()
        appendLine()
        appendCenteredLine(message.ifBlank { "Thank you for your support." })
        appendLine()
        appendLine()
    }

    private fun buildTotalsText(
        reportTitle: String,
        merchantName: String,
        tradingDayLabel: String,
        printedAt: Long,
        summary: DonationSummary,
        pendingSyncCount: Int,
    ): String = buildString {
        appendCenteredLine("Edge Donations")
        appendCenteredLine(merchantName)
        appendLine()
        appendCenteredLine(reportTitle.uppercase(Locale.UK))
        appendSeparator()
        appendLine(formatRow("Trading day", tradingDayLabel))
        appendLine(formatRow("Printed", receiptDateFormat.format(Date(printedAt))))
        appendSeparator()
        appendLine(formatRow("Approved total", CurrencyFormatter.formatMinor(summary.todayApprovedTotalMinor)))
        appendLine(formatRow("Donation count", summary.todayApprovedCount.toString()))
        appendLine(formatRow("Pending sync", pendingSyncCount.toString()))
        appendSeparator()
        appendLine()
        appendCenteredLine("End of day totals")
        appendLine()
        appendLine()
    }

    private fun StringBuilder.appendSeparator() {
        appendLine("--------------------------------")
    }

    private fun StringBuilder.appendCenteredLine(value: String) {
        val clean = value.trim()
        if (clean.isBlank()) {
            appendLine()
            return
        }
        if (clean.length >= RECEIPT_WIDTH) {
            appendLine(clean)
            return
        }
        val leadingSpaces = ((RECEIPT_WIDTH - clean.length) / 2).coerceAtLeast(0)
        appendLine(" ".repeat(leadingSpaces) + clean)
    }

    private fun formatRow(label: String, value: String): String {
        val cleanLabel = label.trim()
        val cleanValue = value.trim()
        return if ((cleanLabel.length + 1 + cleanValue.length) <= RECEIPT_WIDTH) {
            cleanLabel.padEnd(RECEIPT_WIDTH - cleanValue.length) + cleanValue
        } else {
            "$cleanLabel\n$cleanValue"
        }
    }

    private fun printText(text: String, label: String): Boolean =
        runCatching {
            val printer = NeptuneLiteUser.getInstance().getDalWithProcessSafe(appContext).printer
            printer.init()
            printer.setGray(4)
            printer.leftIndent(0)
            printer.fontSet(EFontTypeAscii.FONT_12_24, EFontTypeExtCode.FONT_24_24)
            printer.printStr(text, null)
            printer.step(80)
            val result = printer.start()
            if (result == 0) {
                true
            } else {
                Log.w(TAG, "$label printer returned status=$result")
                false
            }
        }.getOrElse { error ->
            Log.e(TAG, "$label print failed", error)
            false
        }

    companion object {
        private const val TAG = "DonationsReceipt"
        private const val RECEIPT_WIDTH = 32
        private val receiptDateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.UK)
    }
}
