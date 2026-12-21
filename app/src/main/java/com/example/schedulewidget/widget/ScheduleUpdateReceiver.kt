package com.example.schedulewidget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ScheduleUpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        ScheduleWidgetProvider.updateAllWidgets(context)
        WidgetAlarmScheduler.scheduleNextAlarm(context)
    }
}
