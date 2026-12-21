package com.example.schedulewidget.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.example.schedulewidget.R
import com.example.schedulewidget.data.ScheduleRepository
import com.example.schedulewidget.domain.ScheduleResolver
import com.example.schedulewidget.domain.WidgetListItem

class WidgetListService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return LessonRemoteViewsFactory(applicationContext)
    }

    private class LessonRemoteViewsFactory(
        private val context: Context
    ) : RemoteViewsFactory {

        private var items: List<WidgetListItem> = emptyList()

        override fun onCreate() {
            loadData()
        }

        override fun onDataSetChanged() {
            loadData()
        }

        override fun onDestroy() {
            items = emptyList()
        }

        override fun getCount(): Int = items.size

        override fun getViewAt(position: Int): RemoteViews {
            val item = items.getOrNull(position)
                ?: return RemoteViews(context.packageName, R.layout.item_widget_lesson)
            return buildItemRemoteViews(context, item)
        }

        override fun getLoadingView(): RemoteViews? = null

        override fun getViewTypeCount(): Int = 1

        override fun getItemId(position: Int): Long = position.toLong()

        override fun hasStableIds(): Boolean = true

        private fun loadData() {
            val repo = ScheduleRepository(context)
            val snapshot = ScheduleResolver.buildWidgetSnapshot(
                schedule = repo.getSchedule(),
                anchorMonday = repo.getAnchorMonday()
            )
            items = snapshot.rightItems
        }
    }

    companion object {
        fun buildItemRemoteViews(context: Context, item: WidgetListItem): RemoteViews {
            return RemoteViews(context.packageName, R.layout.item_widget_lesson).apply {
                setTextViewText(R.id.widget_item_title, item.title)
                setTextViewText(R.id.widget_item_meta, item.meta)
                setViewVisibility(
                    R.id.widget_item_dot,
                    if (item.isHighlighted) View.VISIBLE else View.GONE
                )
                setOnClickFillInIntent(R.id.widget_item_root, Intent())
            }
        }
    }
}
