package uk.edge.donations.domain.service

import uk.edge.donations.domain.model.PaymentResult

interface PaymentService {
    suspend fun takeDonation(amountMinor: Long, reference: String? = null): PaymentResult
}
