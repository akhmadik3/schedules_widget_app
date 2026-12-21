package com.example.schedulewidget.domain

import java.time.LocalTime
import java.time.format.DateTimeFormatter

object TimeRangeParser {

    data class TimeRange(
        val start: LocalTime,
        val end: LocalTime
    ) {
        fun formattedForEditor(): String {
            return "${start.format(FORMATTER)} - ${end.format(FORMATTER)}"
        }
    }

    sealed class ParseResult {
        data class Success(val range: TimeRange) : ParseResult()
        data class Error(val message: String) : ParseResult()
    }

    private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val REGEX = Regex("""^\s*(\d{1,2}):(\d{2})\s*[-–—]\s*(\d{1,2}):(\d{2})\s*$""")

    fun parse(raw: String): ParseResult {
        val match = REGEX.matchEntire(raw)
            ?: return ParseResult.Error("Формат: 13:00 - 14:20")

        val startHour = match.groupValues[1].toIntOrNull()
        val startMin = match.groupValues[2].toIntOrNull()
        val endHour = match.groupValues[3].toIntOrNull()
        val endMin = match.groupValues[4].toIntOrNull()

        if (startHour == null || startMin == null || endHour == null || endMin == null ||
            startHour !in 0..23 || startMin !in 0..59 || endHour !in 0..23 || endMin !in 0..59
        ) {
            return ParseResult.Error("Некорректное время")
        }

        val start = LocalTime.of(startHour, startMin)
        val end = LocalTime.of(endHour, endMin)
        if (!end.isAfter(start)) {
            return ParseResult.Error("Конец должен быть позже начала")
        }

        return ParseResult.Success(TimeRange(start, end))
    }
}
