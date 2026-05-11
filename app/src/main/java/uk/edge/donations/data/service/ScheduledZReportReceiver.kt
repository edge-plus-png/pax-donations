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
import uk.edge.donations.ui.main.MainActivity

class ScheduledZReportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RUN_SCHEDULED_Z_REPORT) return
        val app = context.applicationContext as? EdgeDonationsApplication ?: return
        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                app.appContainer.scheduledZReportScheduler.rescheduleFromPreferences()
                if (!app.appContainer.preferencesDataSource.readScheduledPositiveZEnabled()) return@launch
                launchScheduledZFlow(context)
                Log.i(TAG, "Scheduled Donations end of day handed to foreground app")
            } catch (error: Throwable) {
                Log.w(TAG, "Scheduled Donations end of day launch failed", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun launchScheduledZFlow(context: Context) {
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_START_SCHEDULED_Z_REPORT
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        context.startActivity(launchIntent)
    }

    companion object {
        const val ACTION_RUN_SCHEDULED_Z_REPORT = "uk.edge.donations.action.RUN_SCHEDULED_Z_REPORT"
        const val ACTION_START_SCHEDULED_Z_REPORT = "uk.edge.donations.action.START_SCHEDULED_Z_REPORT"
        private const val TAG = "ScheduledZReport"
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
