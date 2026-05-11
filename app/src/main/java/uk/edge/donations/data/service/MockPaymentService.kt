package uk.edge.donations.data.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import uk.edge.donations.domain.model.PaymentResult
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.service.PaymentService

class MockPaymentService(
    private val ioDispatcher: CoroutineDispatcher,
) : PaymentService {
    override suspend fun takeDonation(amountMinor: Long, reference: String?): PaymentResult = withContext(ioDispatcher) {
        try {
            repeat(4) {
                delay(350)
                ensureActive()
            }
        } catch (_: CancellationException) {
            return@withContext PaymentResult(
                status = PaymentStatus.CANCELLED,
                providerTransactionId = buildProviderId("CXL"),
                message = "Donation cancelled.",
            )
        }

        when {
            amountMinor <= 0L -> PaymentResult(
                status = PaymentStatus.ERROR,
                providerTransactionId = buildProviderId("ERR"),
                message = "Donation amount is invalid.",
            )
            amountMinor % 100L == 1L -> PaymentResult(
                status = PaymentStatus.DECLINED,
                providerTransactionId = buildProviderId("DEC"),
                message = "Card declined.",
            )
            amountMinor % 100L == 13L -> PaymentResult(
                status = PaymentStatus.ERROR,
                providerTransactionId = buildProviderId("ERR"),
                message = "Card reader unavailable.",
            )
            else -> PaymentResult(
                status = PaymentStatus.APPROVED,
                providerTransactionId = buildProviderId("DON"),
                message = "Donation approved.",
            )
        }
    }

    private fun buildProviderId(prefix: String): String = "$prefix-${System.currentTimeMillis()}"
}
