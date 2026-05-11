package uk.edge.donations.ui.payment

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import uk.edge.donations.EdgeDonationsApplication

class PaymentBridgeActivity : ComponentActivity() {
    private var launchStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.setDimAmount(0f)
        window.setWindowAnimations(0)
        overridePendingTransition(0, 0)

        onBackPressedDispatcher.addCallback(this) {
            // Keep the POSitive launch controlled while the handoff is happening.
        }

        if (savedInstanceState == null) {
            launchPayment()
        }
    }

    private fun launchPayment() {
        if (launchStarted) return
        launchStarted = true

        val amountMinor = intent.getLongExtra(EXTRA_AMOUNT_MINOR, 0L)
        val requestToken = intent.getStringExtra(EXTRA_REQUEST_TOKEN)
        val reference = intent.getStringExtra(EXTRA_REFERENCE)?.ifBlank { null }
        val coordinator = (application as EdgeDonationsApplication).appContainer.positivePaymentCoordinator

        lifecycleScope.launch {
            runCatching {
                Log.i(
                    TAG,
                    "Launching POSitive bridge amountMinor=$amountMinor requestToken=${requestToken.shortToken()} " +
                        "referencePresent=${!reference.isNullOrBlank()} packageName=$packageName",
                )
                coordinator.launchSaleOnly(
                    amountMinor = amountMinor,
                    reference = reference,
                    requestToken = requestToken,
                    returnToHostOnCompletion = true,
                )
            }.onSuccess { launched ->
                Log.i(TAG, "Bridge launch finished launched=$launched requestToken=${requestToken.shortToken()}")
            }.onFailure { error ->
                Log.e(TAG, "Bridge launch failed requestToken=${requestToken.shortToken()}", error)
            }
            finish()
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        private const val EXTRA_AMOUNT_MINOR = "extra_amount_minor"
        private const val EXTRA_REFERENCE = "extra_reference"
        private const val EXTRA_REQUEST_TOKEN = "extra_request_token"
        private const val TAG = "DonationsBridge"

        private fun String?.shortToken(): String = this?.takeLast(8) ?: "none"

        fun createIntent(
            context: Context,
            amountMinor: Long,
            reference: String?,
            requestToken: String,
        ): Intent = Intent(context, PaymentBridgeActivity::class.java).apply {
            putExtra(EXTRA_AMOUNT_MINOR, amountMinor)
            putExtra(EXTRA_REFERENCE, reference)
            putExtra(EXTRA_REQUEST_TOKEN, requestToken)
            addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
    }
}
