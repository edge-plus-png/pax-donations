package uk.edge.donations.data.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uk.edge.donations.EdgeDonationsApplication

class PaymentRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "Recovery alarm fired")
        val app = context.applicationContext as? EdgeDonationsApplication ?: return
        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                app.appContainer.positivePaymentCoordinator.handleRecoveryAlarm(intent)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "PaymentRecovery"
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
