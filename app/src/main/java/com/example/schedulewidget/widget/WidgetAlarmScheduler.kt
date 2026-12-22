package com.example.schedulewidget.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.schedulewidget.data.ScheduleRepository
import com.example.schedulewidget.domain.ScheduleResolver
import com.example.schedulewidget.domain.WidgetDisplayMode
import java.time.ZonedDateTime

object WidgetAlarmScheduler {

    const val ACTION_ALARM_UPDATE = "com.example.schedulewidget.ACTION_ALARM_UPDATE"
    const val ACTION_PROGRESS_UPDATE = "com.example.schedulewidget.ACTION_PROGRESS_UPDATE"

    private const val REQ_TRANSITION = 1001
    private const val REQ_PROGRESS = 1002
    private const val PROGRESS_INTERVAL_MS = 60_000L

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true
        }
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    fun scheduleNextAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val repo = ScheduleRepository(context)
        val schedule = repo.getSchedule()
        val anchorMonday = repo.getAnchorMonday()
        val now = ZonedDateTime.now()

        val nextTransition = ScheduleResolver.nextTransitionInstant(schedule, anchorMonday, now)
        val triggerAtMillis = nextTransition.toInstant().toEpochMilli()
        val transitionIntent = createPendingIntent(context, ACTION_ALARM_UPDATE, REQ_TRANSITION)

        alarmManager.cancel(transitionIntent)
        if (canScheduleExactAlarms(context)) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    transitionIntent
                )
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    transitionIntent
                )
            }
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                transitionIntent
            )
        }

        // Обновление ProgressBar во время идущей пары или перемены без пробуждения спящего устройства (RTC)
        val snapshot = ScheduleResolver.buildWidgetSnapshot(schedule, anchorMonday, now)
        val progressIntent = createPendingIntent(context, ACTION_PROGRESS_UPDATE, REQ_PROGRESS)
        alarmManager.cancel(progressIntent)
        if (snapshot.mode == WidgetDisplayMode.IN_PROGRESS || snapshot.isBreak) {
            val nextProgressAt = System.currentTimeMillis() + PROGRESS_INTERVAL_MS
            if (nextProgressAt < triggerAtMillis - 5_000L) {
                alarmManager.set(AlarmManager.RTC, nextProgressAt, progressIntent)
            }
        }
    }

    private fun createPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, ScheduleUpdateReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
