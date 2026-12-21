package com.example.schedulewidget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.example.schedulewidget.R
import com.example.schedulewidget.data.ScheduleRepository
import com.example.schedulewidget.domain.ScheduleResolver
import com.example.schedulewidget.domain.WidgetDisplayMode
import com.example.schedulewidget.ui.MainActivity
import java.time.Duration
import java.time.ZonedDateTime

class ScheduleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        updateWidgets(context, appWidgetManager, appWidgetIds)
        WidgetAlarmScheduler.scheduleNextAlarm(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetAlarmScheduler.scheduleNextAlarm(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    companion object {

        fun updateAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ScheduleWidgetProvider::class.java)
            val ids = appWidgetManager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                updateWidgets(context, appWidgetManager, ids)
            }
        }

        private fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val repo = ScheduleRepository(context)
            val schedule = repo.getSchedule()
            val anchorMonday = repo.getAnchorMonday()
            val now = ZonedDateTime.now()
            val snapshot = ScheduleResolver.buildWidgetSnapshot(schedule, anchorMonday, now)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (appWidgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_schedule)
                views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)
                views.setPendingIntentTemplate(R.id.widget_list, openAppPendingIntent)

                views.setTextViewText(R.id.widget_week_badge, "Н${snapshot.displayWeek}")

                val main = snapshot.mainLesson
                if (main == null || snapshot.mode == WidgetDisplayMode.EMPTY) {
                    views.setViewVisibility(R.id.widget_room_badge, View.GONE)
                    views.setTextViewText(R.id.widget_main_title, "Расписание пусто")
                    views.setChronometer(
                        R.id.widget_chronometer,
                        SystemClock.elapsedRealtime(),
                        null,
                        false
                    )
                    views.setViewVisibility(R.id.widget_chronometer, View.GONE)
                    views.setTextViewText(R.id.widget_status_text, "Нажмите, чтобы добавить пары")
                    views.setViewVisibility(R.id.widget_status_text, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_time_range, View.GONE)
                    views.setViewVisibility(R.id.widget_progress, View.GONE)
                } else {
                    if (main.room.isNotBlank()) {
                        views.setTextViewText(R.id.widget_room_text, main.room)
                        views.setViewVisibility(R.id.widget_room_badge, View.VISIBLE)
                    } else {
                        views.setViewVisibility(R.id.widget_room_badge, View.GONE)
                    }

                    views.setTextViewText(R.id.widget_main_title, main.title)
                    views.setTextViewText(R.id.widget_time_range, main.formattedInterval())
                    views.setViewVisibility(R.id.widget_time_range, View.VISIBLE)

                    when (snapshot.mode) {
                        WidgetDisplayMode.IN_PROGRESS -> {
                            val today = now.toLocalDate()
                            val startZdt = today.atTime(main.startTime).atZone(now.zone)
                            val endZdt = today.atTime(main.endTime).atZone(now.zone)
                            val totalMillis = Duration.between(startZdt, endZdt).toMillis().coerceAtLeast(1L)
                            val elapsedMillis = Duration.between(startZdt, now).toMillis().coerceIn(0L, totalMillis)
                            val remainingMillis = (totalMillis - elapsedMillis).coerceAtLeast(0L)
                            val progress = ((elapsedMillis * 1000L) / totalMillis).toInt().coerceIn(0, 1000)

                            views.setChronometerCountDown(R.id.widget_chronometer, true)
                            views.setChronometer(
                                R.id.widget_chronometer,
                                SystemClock.elapsedRealtime() + remainingMillis,
                                "Осталось %s",
                                true
                            )
                            views.setViewVisibility(R.id.widget_chronometer, View.VISIBLE)
                            views.setViewVisibility(R.id.widget_status_text, View.GONE)
                            views.setProgressBar(R.id.widget_progress, 1000, progress, false)
                            views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                        }

                        WidgetDisplayMode.UPCOMING_TODAY -> {
                            views.setChronometer(
                                R.id.widget_chronometer,
                                SystemClock.elapsedRealtime(),
                                null,
                                false
                            )
                            views.setViewVisibility(R.id.widget_chronometer, View.GONE)
                            views.setTextViewText(
                                R.id.widget_status_text,
                                "Сегодня · в ${main.formattedStart()}"
                            )
                            views.setViewVisibility(R.id.widget_status_text, View.VISIBLE)
                            views.setViewVisibility(R.id.widget_progress, View.GONE)
                        }

                        WidgetDisplayMode.NEXT_DAY -> {
                            views.setChronometer(
                                R.id.widget_chronometer,
                                SystemClock.elapsedRealtime(),
                                null,
                                false
                            )
                            views.setViewVisibility(R.id.widget_chronometer, View.GONE)
                            val today = now.toLocalDate()
                            val dayLabel = if (snapshot.displayDate == today.plusDays(1)) {
                                "Завтра"
                            } else {
                                ScheduleResolver.russianDayName(snapshot.displayDate.dayOfWeek)
                            }
                            views.setTextViewText(
                                R.id.widget_status_text,
                                "$dayLabel · в ${main.formattedStart()}"
                            )
                            views.setViewVisibility(R.id.widget_status_text, View.VISIBLE)
                            views.setViewVisibility(R.id.widget_progress, View.GONE)
                        }

                        WidgetDisplayMode.EMPTY -> Unit
                    }
                }

                views.setTextViewText(R.id.widget_list_header, snapshot.listHeader)
                val emptyText = if (snapshot.mode == WidgetDisplayMode.IN_PROGRESS) {
                    "На сегодня всё"
                } else {
                    "Больше пар нет"
                }
                views.setTextViewText(R.id.widget_list_empty, emptyText)
                views.setEmptyView(R.id.widget_list, R.id.widget_list_empty)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val builder = RemoteViews.RemoteCollectionItems.Builder()
                        .setHasStableIds(true)
                        .setViewTypeCount(1)
                    snapshot.rightItems.forEachIndexed { index, item ->
                        builder.addItem(
                            index.toLong(),
                            WidgetListService.buildItemRemoteViews(context, item)
                        )
                    }
                    views.setRemoteAdapter(R.id.widget_list, builder.build())
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                } else {
                    val serviceIntent = Intent(context, WidgetListService::class.java).apply {
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                        data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                    }
                    @Suppress("DEPRECATION")
                    views.setRemoteAdapter(R.id.widget_list, serviceIntent)
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                    @Suppress("DEPRECATION")
                    appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list)
                }
            }
        }
    }
}
