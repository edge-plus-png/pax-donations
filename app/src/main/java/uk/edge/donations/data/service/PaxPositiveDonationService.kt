package uk.edge.donations.data.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uk.edge.donations.domain.model.PaymentResult
import uk.edge.donations.domain.model.PaymentStatus
import uk.edge.donations.domain.service.PaymentService
import uk.edge.donations.ui.payment.PaymentBridgeActivity

class PaxPositiveDonationService(
    private val appContext: Context,
    private val ioDispatcher: CoroutineDispatcher,
    private val positivePaymentCoordinator: PositivePaymentCoordinator,
    private val currentActivityProvider: () -> Activity?,
) : PaymentService {

    override suspend fun takeDonation(amountMinor: Long, reference: String?): PaymentResult = withContext(ioDispatcher) {
        val effectiveReference = reference?.trim().orEmpty().ifBlank { null }
        val requestToken = java.util.UUID.randomUUID().toString()
        val bridgeIntent = PaymentBridgeActivity.createIntent(
            context = appContext,
            amountMinor = amountMinor,
            reference = effectiveReference,
            requestToken = requestToken,
        ).apply {
            if (currentActivityProvider() == null) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        Log.i(
            TAG,
            "takeDonation bridge amountMinor=$amountMinor requestToken=${requestToken.shortToken()} " +
                "referencePresent=${!effectiveReference.isNullOrBlank()} activity=${currentActivityProvider()?.javaClass?.simpleName ?: "none"}",
        )

        val launchSucceeded = runCatching {
            withContext(Dispatchers.Main.immediate) {
                (currentActivityProvider() ?: appContext).startActivity(bridgeIntent)
            }
            true
        }.getOrElse { error ->
            Log.e(TAG, "POSitive bridge activity launch failed requestToken=${requestToken.shortToken()}", error)
            false
        }

        if (!launchSucceeded) {
            return@withContext PaymentResult(
                status = PaymentStatus.ERROR,
                providerTransactionId = "PAX-BRIDGE-LAUNCH-FAILED",
                message = "Payment app could not be launched.",
            )
        }

        withTimeoutOrNull(BRIDGE_TIMEOUT_MS) {
            positivePaymentCoordinator.completedRequests
                .filter { it.requestToken == requestToken }
                .first()
                .result
        }?.also {
            Log.i(
                TAG,
                "Bridge completed status=${it.status} provider=${it.providerTransactionId.orEmpty()} " +
                    "requestToken=${requestToken.shortToken()}",
            )
        } ?: PaymentResult(
            status = PaymentStatus.CANCELLED,
            providerTransactionId = "PAX-BRIDGE-TIMEOUT",
            message = "Payment timed out on the terminal before completion. No payment was taken.",
        ).also {
            Log.w(TAG, "Bridge timed out requestToken=${requestToken.shortToken()}")
        }
    }

    private fun String.shortToken(): String = takeLast(8)

    companion object {
        private const val TAG = "DonationsPositive"
        private const val BRIDGE_TIMEOUT_MS = 10 * 60 * 1000L + 5_000L
    }
}
