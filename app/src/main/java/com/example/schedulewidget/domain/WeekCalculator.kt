package com.example.schedulewidget.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

object WeekCalculator {

    fun currentMonday(date: LocalDate = LocalDate.now()): LocalDate {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }

    fun anchorForCurrentWeek(week: Int, today: LocalDate = LocalDate.now()): LocalDate {
        val monday = currentMonday(today)
        return if (week == 1) monday else monday.minusWeeks(1)
    }

    fun getWeekForDate(anchorMonday: LocalDate, targetDate: LocalDate): Int {
        val daysDiff = ChronoUnit.DAYS.between(anchorMonday, targetDate)
        val weeksDiff = Math.floorDiv(daysDiff, 7L)
        val parity = Math.floorMod(weeksDiff, 2L)
        return if (parity == 0L) 1 else 2
    }
}
