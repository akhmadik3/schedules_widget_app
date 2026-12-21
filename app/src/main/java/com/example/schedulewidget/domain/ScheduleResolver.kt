package com.example.schedulewidget.domain

import com.example.schedulewidget.data.LessonEntry
import com.example.schedulewidget.data.ResolvedLesson
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

enum class WidgetDisplayMode {
    IN_PROGRESS,
    UPCOMING_TODAY,
    NEXT_DAY,
    EMPTY
}

data class WidgetListItem(
    val title: String,
    val meta: String,
    val isHighlighted: Boolean
)

data class WidgetSnapshot(
    val mode: WidgetDisplayMode,
    val displayWeek: Int,
    val displayDate: LocalDate,
    val mainLesson: ResolvedLesson?,
    val listHeader: String,
    val rightItems: List<WidgetListItem>
)

object ScheduleResolver {

    fun resolveFieldForWeek(raw: String, week: Int): String {
        val trimmed = raw.trim()
        if (!trimmed.contains("/")) {
            return trimmed
        }
        val parts = trimmed.split("/", limit = 2)
        return if (week == 1) {
            parts[0].trim()
        } else {
            parts.getOrElse(1) { "" }.trim()
        }
    }

    fun isSkippedTitle(resolvedTitle: String): Boolean {
        return resolvedTitle.isEmpty() || resolvedTitle == "-" || resolvedTitle == "—"
    }

    fun resolveEntry(entry: LessonEntry, week: Int): ResolvedLesson? {
        val parsed = TimeRangeParser.parse(entry.timeRange)
        if (parsed !is TimeRangeParser.ParseResult.Success) {
            return null
        }
        val title = resolveFieldForWeek(entry.title, week)
        if (isSkippedTitle(title)) {
            return null
        }
        val rawRoom = resolveFieldForWeek(entry.room, week)
        val room = if (rawRoom == "-" || rawRoom == "—") "" else rawRoom
        return ResolvedLesson(
            startTime = parsed.range.start,
            endTime = parsed.range.end,
            room = room,
            title = title
        )
    }

    fun resolveLessonsForDate(
        schedule: Map<DayOfWeek, List<LessonEntry>>,
        anchorMonday: LocalDate,
        targetDate: LocalDate
    ): Pair<Int, List<ResolvedLesson>> {
        val week = WeekCalculator.getWeekForDate(anchorMonday, targetDate)
        val rawEntries = schedule[targetDate.dayOfWeek].orEmpty()
        val resolved = rawEntries.mapNotNull { resolveEntry(it, week) }
            .sortedBy { it.startTime }
        return week to resolved
    }

    fun buildWidgetSnapshot(
        schedule: Map<DayOfWeek, List<LessonEntry>>,
        anchorMonday: LocalDate,
        now: ZonedDateTime = ZonedDateTime.now()
    ): WidgetSnapshot {
        val today = now.toLocalDate()
        val nowTime = now.toLocalTime()
        val (todayWeek, todayLessons) = resolveLessonsForDate(schedule, anchorMonday, today)

        val activeIndex = todayLessons.indexOfFirst {
            !nowTime.isBefore(it.startTime) && nowTime.isBefore(it.endTime)
        }
        if (activeIndex >= 0) {
            val current = todayLessons[activeIndex]
            val remaining = todayLessons.drop(activeIndex + 1)
            return WidgetSnapshot(
                mode = WidgetDisplayMode.IN_PROGRESS,
                displayWeek = todayWeek,
                displayDate = today,
                mainLesson = current,
                listHeader = "Далее сегодня",
                rightItems = remaining.map {
                    WidgetListItem(
                        title = it.title,
                        meta = formatMeta(it),
                        isHighlighted = false
                    )
                }
            )
        }

        val upcomingIndex = todayLessons.indexOfFirst { nowTime.isBefore(it.startTime) }
        if (upcomingIndex >= 0) {
            val upcoming = todayLessons.drop(upcomingIndex)
            return WidgetSnapshot(
                mode = WidgetDisplayMode.UPCOMING_TODAY,
                displayWeek = todayWeek,
                displayDate = today,
                mainLesson = upcoming.first(),
                listHeader = "Сегодня",
                rightItems = upcoming.mapIndexed { idx, lesson ->
                    WidgetListItem(
                        title = lesson.title,
                        meta = formatMeta(lesson),
                        isHighlighted = (idx == 0)
                    )
                }
            )
        }

        for (offset in 1L..14L) {
            val candidateDate = today.plusDays(offset)
            val (candidateWeek, candidateLessons) = resolveLessonsForDate(schedule, anchorMonday, candidateDate)
            if (candidateLessons.isNotEmpty()) {
                val header = if (offset == 1L) "Завтра" else russianDayName(candidateDate.dayOfWeek)
                return WidgetSnapshot(
                    mode = WidgetDisplayMode.NEXT_DAY,
                    displayWeek = candidateWeek,
                    displayDate = candidateDate,
                    mainLesson = candidateLessons.first(),
                    listHeader = header,
                    rightItems = candidateLessons.mapIndexed { idx, lesson ->
                        WidgetListItem(
                            title = lesson.title,
                            meta = formatMeta(lesson),
                            isHighlighted = (idx == 0)
                        )
                    }
                )
            }
        }

        return WidgetSnapshot(
            mode = WidgetDisplayMode.EMPTY,
            displayWeek = todayWeek,
            displayDate = today,
            mainLesson = null,
            listHeader = "Расписание",
            rightItems = emptyList()
        )
    }

    fun nextTransitionInstant(
        schedule: Map<DayOfWeek, List<LessonEntry>>,
        anchorMonday: LocalDate,
        now: ZonedDateTime = ZonedDateTime.now()
    ): ZonedDateTime {
        val today = now.toLocalDate()
        val zone = now.zone
        val (_, todayLessons) = resolveLessonsForDate(schedule, anchorMonday, today)

        val candidates = mutableListOf<ZonedDateTime>()
        for (lesson in todayLessons) {
            val startZdt = today.atTime(lesson.startTime).atZone(zone)
            if (startZdt.isAfter(now)) {
                candidates.add(startZdt)
            }
            val endZdt = today.atTime(lesson.endTime).atZone(zone)
            if (endZdt.isAfter(now)) {
                candidates.add(endZdt)
            }
        }
        // 2 секунды после полуночи для надёжной смены даты и номера недели
        val midnight = today.plusDays(1).atTime(0, 0, 2).atZone(zone)
        candidates.add(midnight)

        return candidates.min()
    }

    fun russianDayName(dayOfWeek: DayOfWeek): String {
        return when (dayOfWeek) {
            DayOfWeek.MONDAY -> "Понедельник"
            DayOfWeek.TUESDAY -> "Вторник"
            DayOfWeek.WEDNESDAY -> "Среда"
            DayOfWeek.THURSDAY -> "Четверг"
            DayOfWeek.FRIDAY -> "Пятница"
            DayOfWeek.SATURDAY -> "Суббота"
            DayOfWeek.SUNDAY -> "Воскресенье"
        }
    }

    fun russianShortDayName(dayOfWeek: DayOfWeek): String {
        return when (dayOfWeek) {
            DayOfWeek.MONDAY -> "Пн"
            DayOfWeek.TUESDAY -> "Вт"
            DayOfWeek.WEDNESDAY -> "Ср"
            DayOfWeek.THURSDAY -> "Чт"
            DayOfWeek.FRIDAY -> "Пт"
            DayOfWeek.SATURDAY -> "Сб"
            DayOfWeek.SUNDAY -> "Вс"
        }
    }

    private fun formatMeta(lesson: ResolvedLesson): String {
        val interval = lesson.formattedInterval()
        return if (lesson.room.isNotBlank()) {
            "$interval · ${lesson.room}"
        } else {
            interval
        }
    }
}
