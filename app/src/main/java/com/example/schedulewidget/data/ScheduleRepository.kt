package com.example.schedulewidget.data

import android.content.Context
import android.content.SharedPreferences
import com.example.schedulewidget.domain.WeekCalculator
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

class ScheduleRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        ensureInitialized()
    }

    fun getAnchorMonday(): LocalDate {
        val saved = prefs.getString(KEY_ANCHOR_MONDAY, null)
        if (!saved.isNullOrBlank()) {
            try {
                return LocalDate.parse(saved)
            } catch (_: Exception) {
                // fallback below
            }
        }
        val defaultAnchor = WeekCalculator.currentMonday()
        saveAnchorMonday(defaultAnchor)
        return defaultAnchor
    }

    fun saveAnchorMonday(anchorMonday: LocalDate) {
        prefs.edit().putString(KEY_ANCHOR_MONDAY, anchorMonday.toString()).apply()
    }

    fun getSchedule(): Map<DayOfWeek, List<LessonEntry>> {
        val result = DayOfWeek.entries.associateWith { mutableListOf<LessonEntry>() }
        val rawJson = prefs.getString(KEY_SCHEDULE_JSON, null) ?: return result

        return try {
            val root = JSONObject(rawJson)
            for (day in DayOfWeek.entries) {
                val arr = root.optJSONArray(day.name) ?: continue
                val list = result.getValue(day)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val time = obj.optString("time", "").trim()
                    val room = obj.optString("room", "").trim()
                    val title = obj.optString("title", "").trim()
                    if (time.isNotEmpty() || title.isNotEmpty()) {
                        list.add(LessonEntry(timeRange = time, room = room, title = title))
                    }
                }
            }
            result
        } catch (_: Exception) {
            result
        }
    }

    fun saveSchedule(schedule: Map<DayOfWeek, List<LessonEntry>>) {
        val root = JSONObject()
        for (day in DayOfWeek.entries) {
            val arr = JSONArray()
            val list = schedule[day].orEmpty()
            for (entry in list) {
                val obj = JSONObject()
                    .put("time", entry.timeRange.trim())
                    .put("room", entry.room.trim())
                    .put("title", entry.title.trim())
                arr.put(obj)
            }
            root.put(day.name, arr)
        }
        prefs.edit()
            .putString(KEY_SCHEDULE_JSON, root.toString())
            .putBoolean(KEY_INITIALIZED, true)
            .apply()
    }

    private fun ensureInitialized() {
        if (prefs.getBoolean(KEY_INITIALIZED, false)) {
            return
        }
        val defaultAnchor = WeekCalculator.currentMonday()
        saveAnchorMonday(defaultAnchor)
        saveSchedule(sampleSchedule())
    }

    private fun sampleSchedule(): Map<DayOfWeek, List<LessonEntry>> {
        return mapOf(
            DayOfWeek.MONDAY to listOf(
                LessonEntry("09:00 - 10:20", "305", "Математический анализ"),
                LessonEntry("10:30 - 11:50", "412", "Алгоритмы и структуры данных")
            ),
            DayOfWeek.TUESDAY to listOf(
                LessonEntry("10:30 - 11:50", "204 / 310", "Физика / Программирование"),
                LessonEntry("13:00 - 14:20", "118", "Иностранный язык / -")
            ),
            DayOfWeek.FRIDAY to listOf(
                LessonEntry("13:30 - 14:50", "402", "Базы данных / Операционные системы"),
                LessonEntry("15:00 - 16:20", "501", "- / Проектный практикум")
            )
        )
    }

    companion object {
        private const val PREFS_NAME = "schedule_prefs"
        private const val KEY_ANCHOR_MONDAY = "anchor_monday"
        private const val KEY_SCHEDULE_JSON = "schedule_json"
        private const val KEY_INITIALIZED = "initialized"
    }
}
