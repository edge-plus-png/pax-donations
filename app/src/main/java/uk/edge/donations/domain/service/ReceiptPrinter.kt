package uk.edge.donations.domain.service

import uk.edge.donations.domain.model.DonationSummary
import uk.edge.donations.domain.model.DonationRecord

interface ReceiptPrinter {
    suspend fun printDonationReceipt(record: DonationRecord): Boolean
    suspend fun printRefundReceipt(
        merchantName: String,
        terminalLabel: String?,
        amountMinor: Long,
        providerTransactionId: String,
        createdAt: Long,
        message: String,
    ): Boolean
    suspend fun printTotalsReport(
        reportTitle: String,
        merchantName: String,
        tradingDayLabel: String,
        printedAt: Long,
        summary: DonationSummary,
        pendingSyncCount: Int,
    ): Boolean
    suspend fun printSupportMessageReport(
        reportTitle: String,
        merchantName: String,
        printedAt: Long,
        lines: List<String>,
    ): Boolean
}
