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
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.example.schedulewidget.R
import com.example.schedulewidget.data.ScheduleRepository
import com.example.schedulewidget.domain.ScheduleResolver
import com.example.schedulewidget.domain.WidgetDisplayMode
import com.example.schedulewidget.domain.WidgetSnapshot
import com.example.schedulewidget.ui.MainActivity
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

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

        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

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
                bindMainColumn(context, views, snapshot, now)
                bindRightColumn(views, snapshot)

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

        private fun bindMainColumn(
            context: Context,
            views: RemoteViews,
            snapshot: WidgetSnapshot,
            now: ZonedDateTime
        ) {
            val main = snapshot.mainLesson
            if (main == null || snapshot.mode == WidgetDisplayMode.EMPTY) {
                views.setTextViewText(R.id.widget_status_badge, "РАСПИСАНИЕ")
                views.setViewVisibility(R.id.widget_room_badge, View.GONE)
                val emptyTitle = "Расписание пусто"
                views.setTextViewText(R.id.widget_main_title, emptyTitle)
                views.setTextViewTextSize(
                    R.id.widget_main_title,
                    TypedValue.COMPLEX_UNIT_SP,
                    resolveTitleTextSizeSp(emptyTitle)
                )
                stopChronometer(views)
                views.setTextViewText(R.id.widget_status_text, "Нажмите, чтобы добавить пары")
                views.setViewVisibility(R.id.widget_status_text, View.VISIBLE)
                views.setViewVisibility(R.id.widget_time_range, View.GONE)
                views.setViewVisibility(R.id.widget_progress, View.GONE)
                bindDayDots(context, views, 0, -1)
                return
            }

            val statusLabel = when {
                snapshot.mode == WidgetDisplayMode.IN_PROGRESS -> "ИДЁТ ПАРА"
                snapshot.isBreak -> "ПЕРЕМЕНА"
                else -> "СЛЕДУЮЩАЯ ПАРА"
            }
            views.setTextViewText(R.id.widget_status_badge, statusLabel)

            if (main.room.isNotBlank()) {
                views.setTextViewText(R.id.widget_room_text, main.room)
                views.setViewVisibility(R.id.widget_room_badge, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_room_badge, View.GONE)
            }

            views.setTextViewText(R.id.widget_main_title, main.title)
            views.setTextViewTextSize(
                R.id.widget_main_title,
                TypedValue.COMPLEX_UNIT_SP,
                resolveTitleTextSizeSp(main.title)
            )

            val formattedRange = "${main.startTime.format(TIME_FORMATTER)} – ${main.endTime.format(TIME_FORMATTER)}"
            views.setTextViewText(R.id.widget_time_range, formattedRange)
            views.setViewVisibility(R.id.widget_time_range, View.VISIBLE)

            when (snapshot.mode) {
                WidgetDisplayMode.IN_PROGRESS -> {
                    bindCountdownAndProgress(
                        views = views,
                        now = now,
                        startTime = main.startTime,
                        endTime = main.endTime,
                        format = "Осталось %s"
                    )
                }

                WidgetDisplayMode.UPCOMING_TODAY -> {
                    val breakStart = snapshot.breakStartTime
                    if (snapshot.isBreak && breakStart != null) {
                        bindCountdownAndProgress(
                            views = views,
                            now = now,
                            startTime = breakStart,
                            endTime = main.startTime,
                            format = "До пары %s"
                        )
                    } else {
                        stopChronometer(views)
                        views.setTextViewText(
                            R.id.widget_status_text,
                            "Сегодня · в ${main.formattedStart()}"
                        )
                        views.setViewVisibility(R.id.widget_status_text, View.VISIBLE)
                        views.setViewVisibility(R.id.widget_progress, View.GONE)
                    }
                }

                WidgetDisplayMode.NEXT_DAY -> {
                    stopChronometer(views)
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

            bindDayDots(
                context = context,
                views = views,
                totalCount = snapshot.dayLessonsCount,
                activeIndex = snapshot.activeLessonIndex
            )
        }

        private fun bindCountdownAndProgress(
            views: RemoteViews,
            now: ZonedDateTime,
            startTime: LocalTime,
            endTime: LocalTime,
            format: String
        ) {
            val today = now.toLocalDate()
            val startZdt = today.atTime(startTime).atZone(now.zone)
            val endZdt = today.atTime(endTime).atZone(now.zone)
            val totalMillis = Duration.between(startZdt, endZdt).toMillis().coerceAtLeast(1L)
            val elapsedMillis = Duration.between(startZdt, now).toMillis().coerceIn(0L, totalMillis)
            val remainingMillis = (totalMillis - elapsedMillis).coerceAtLeast(0L)
            val progress = ((elapsedMillis * 1000L) / totalMillis).toInt().coerceIn(0, 1000)

            views.setChronometerCountDown(R.id.widget_chronometer, true)
            views.setChronometer(
                R.id.widget_chronometer,
                SystemClock.elapsedRealtime() + remainingMillis,
                format,
                true
            )
            views.setViewVisibility(R.id.widget_chronometer, View.VISIBLE)
            views.setViewVisibility(R.id.widget_status_text, View.GONE)
            views.setProgressBar(R.id.widget_progress, 1000, progress, false)
            views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
        }

        private fun stopChronometer(views: RemoteViews) {
            views.setChronometer(
                R.id.widget_chronometer,
                SystemClock.elapsedRealtime(),
                null,
                false
            )
            views.setViewVisibility(R.id.widget_chronometer, View.GONE)
        }

        private fun bindDayDots(
            context: Context,
            views: RemoteViews,
            totalCount: Int,
            activeIndex: Int
        ) {
            views.removeAllViews(R.id.widget_dots_container)
            if (totalCount <= 0) {
                views.setViewVisibility(R.id.widget_dots_container, View.GONE)
                return
            }
            views.setViewVisibility(R.id.widget_dots_container, View.VISIBLE)
            for (index in 0 until totalCount) {
                val dotView = RemoteViews(context.packageName, R.layout.item_widget_dot)
                val drawableRes = if (index == activeIndex) {
                    R.drawable.dot_indicator_active
                } else {
                    R.drawable.dot_indicator_inactive
                }
                dotView.setImageViewResource(R.id.widget_dot_image, drawableRes)
                views.addView(R.id.widget_dots_container, dotView)
            }
        }

        private fun bindRightColumn(
            views: RemoteViews,
            snapshot: WidgetSnapshot
        ) {
            views.setTextViewText(R.id.widget_list_header, snapshot.listHeader)
            views.setTextViewText(R.id.widget_list_empty, "Больше пар нет")
            views.setEmptyView(R.id.widget_list, R.id.widget_list_empty)

            if (snapshot.extraRightCount > 0) {
                views.setTextViewText(R.id.widget_list_more, "+ ещё ${snapshot.extraRightCount}")
                views.setViewVisibility(R.id.widget_list_more, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_list_more, View.GONE)
            }
        }

        private fun resolveTitleTextSizeSp(title: String): Float {
            return when (title.trim().length) {
                in 0..8 -> 24f
                in 9..18 -> 21f
                else -> 17f
            }
        }
    }
}
