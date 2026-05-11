package uk.edge.donations.data.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uk.edge.donations.EdgeDonationsApplication

class ScheduledZReportRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? EdgeDonationsApplication ?: return
        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                app.appContainer.scheduledZReportScheduler.rescheduleFromPreferences()
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
