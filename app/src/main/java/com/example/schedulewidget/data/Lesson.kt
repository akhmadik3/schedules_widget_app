package com.example.schedulewidget.data

import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class LessonEntry(
    val timeRange: String,
    val room: String,
    val title: String
)

data class ResolvedLesson(
    val startTime: LocalTime,
    val endTime: LocalTime,
    val room: String,
    val title: String
) {
    fun formattedInterval(): String {
        return "${startTime.format(TIME_FORMATTER)}–${endTime.format(TIME_FORMATTER)}"
    }

    fun formattedStart(): String {
        return startTime.format(TIME_FORMATTER)
    }

    companion object {
        private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
