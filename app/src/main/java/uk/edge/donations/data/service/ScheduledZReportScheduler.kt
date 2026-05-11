package uk.edge.donations.data.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import uk.edge.donations.data.local.PreferencesDataSource
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class ScheduledZReportScheduler(
    private val appContext: Context,
    private val preferencesDataSource: PreferencesDataSource,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    suspend fun rescheduleFromPreferences() = withContext(ioDispatcher) {
        val enabled = preferencesDataSource.readScheduledPositiveZEnabled()
        val minutesAfterMidnight = preferencesDataSource.readScheduledPositiveZMinutes()
        if (!enabled) {
            cancel()
            return@withContext
        }
        scheduleNext(minutesAfterMidnight)
    }

    fun scheduleNext(minutesAfterMidnight: Int) {
        val alarm = alarmManager ?: return
        val triggerAt = nextTriggerAtMillis(minutesAfterMidnight)
        val pendingIntent = pendingIntent()
        runCatching {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }.recoverCatching {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }.onSuccess {
            Log.i(TAG, "Scheduled Donations end of day at $triggerAt")
        }.onFailure { error ->
            Log.w(TAG, "Unable to schedule Donations end of day", error)
        }
    }

    fun cancel() {
        val pendingIntent = pendingIntent()
        alarmManager?.cancel(pendingIntent)
        pendingIntent.cancel()
        Log.i(TAG, "Cancelled scheduled Donations end of day")
    }

    private fun nextTriggerAtMillis(minutesAfterMidnight: Int): Long {
        val zoneId = ZoneId.systemDefault()
        val now = LocalDateTime.now(zoneId)
        val minuteOfDay = minutesAfterMidnight.coerceIn(0, MINUTES_PER_DAY - 1)
        val targetTime = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
        var target = LocalDateTime.of(LocalDate.now(zoneId), targetTime)
        if (!target.isAfter(now)) target = target.plusDays(1)
        return target.atZone(zoneId).toInstant().toEpochMilli()
    }

    private fun pendingIntent(): PendingIntent {
        val intent = Intent(appContext, ScheduledZReportReceiver::class.java).apply {
            action = ScheduledZReportReceiver.ACTION_RUN_SCHEDULED_Z_REPORT
        }
        return PendingIntent.getBroadcast(
            appContext,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private companion object {
        private const val TAG = "DonationsSchedZ"
        private const val REQUEST_CODE = 24_031
        private const val MINUTES_PER_DAY = 24 * 60
    }
}
