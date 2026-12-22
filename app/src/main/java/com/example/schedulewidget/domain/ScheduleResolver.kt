package com.example.schedulewidget.domain

import com.example.schedulewidget.data.LessonEntry
import com.example.schedulewidget.data.ResolvedLesson
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

enum class WidgetDisplayMode {
    IN_PROGRESS,
    UPCOMING_TODAY,
    NEXT_DAY,
    EMPTY
}

data class WidgetListItem(
    val title: String,
    val meta: String
)

data class WidgetSnapshot(
    val mode: WidgetDisplayMode,
    val displayWeek: Int,
    val displayDate: LocalDate,
    val mainLesson: ResolvedLesson?,
    val isBreak: Boolean,
    val breakStartTime: LocalTime?,
    val dayLessonsCount: Int,
    val activeLessonIndex: Int,
    val listHeader: String,
    val rightItems: List<WidgetListItem>,
    val extraRightCount: Int
)

object ScheduleResolver {

    private const val MAX_RIGHT_ITEMS = 4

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
            .sortedWith(compareBy<ResolvedLesson> { it.startTime }.thenBy { it.endTime })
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
            val remainingToday = todayLessons.drop(activeIndex + 1)
            val (header, rightLessons) = resolveRightColumn(
                remainingToday = remainingToday,
                schedule = schedule,
                anchorMonday = anchorMonday,
                today = today
            )
            return WidgetSnapshot(
                mode = WidgetDisplayMode.IN_PROGRESS,
                displayWeek = todayWeek,
                displayDate = today,
                mainLesson = current,
                isBreak = false,
                breakStartTime = null,
                dayLessonsCount = todayLessons.size,
                activeLessonIndex = activeIndex,
                listHeader = header,
                rightItems = rightLessons.take(MAX_RIGHT_ITEMS).map { toWidgetListItem(it) },
                extraRightCount = (rightLessons.size - MAX_RIGHT_ITEMS).coerceAtLeast(0)
            )
        }

        val upcomingIndex = todayLessons.indexOfFirst { nowTime.isBefore(it.startTime) }
        if (upcomingIndex >= 0) {
            val upcoming = todayLessons.drop(upcomingIndex)
            val isBreak = upcomingIndex > 0
            val breakStartTime = if (isBreak) {
                todayLessons.take(upcomingIndex).maxOf { it.endTime }
            } else {
                null
            }
            val remainingToday = upcoming.drop(1)
            val (header, rightLessons) = resolveRightColumn(
                remainingToday = remainingToday,
                schedule = schedule,
                anchorMonday = anchorMonday,
                today = today
            )
            return WidgetSnapshot(
                mode = WidgetDisplayMode.UPCOMING_TODAY,
                displayWeek = todayWeek,
                displayDate = today,
                mainLesson = upcoming.first(),
                isBreak = isBreak,
                breakStartTime = breakStartTime,
                dayLessonsCount = todayLessons.size,
                activeLessonIndex = upcomingIndex,
                listHeader = header,
                rightItems = rightLessons.take(MAX_RIGHT_ITEMS).map { toWidgetListItem(it) },
                extraRightCount = (rightLessons.size - MAX_RIGHT_ITEMS).coerceAtLeast(0)
            )
        }

        val nextDay = findNextDayWithLessons(schedule, anchorMonday, today)
        if (nextDay != null) {
            val (offset, candidateDate, candidateWeek, candidateLessons) = nextDay
            val header = if (offset == 1L) "Завтра" else russianDayName(candidateDate.dayOfWeek)
            val remaining = candidateLessons.drop(1)
            return WidgetSnapshot(
                mode = WidgetDisplayMode.NEXT_DAY,
                displayWeek = candidateWeek,
                displayDate = candidateDate,
                mainLesson = candidateLessons.first(),
                isBreak = false,
                breakStartTime = null,
                dayLessonsCount = candidateLessons.size,
                activeLessonIndex = 0,
                listHeader = header,
                rightItems = remaining.take(MAX_RIGHT_ITEMS).map { toWidgetListItem(it) },
                extraRightCount = (remaining.size - MAX_RIGHT_ITEMS).coerceAtLeast(0)
            )
        }

        return WidgetSnapshot(
            mode = WidgetDisplayMode.EMPTY,
            displayWeek = todayWeek,
            displayDate = today,
            mainLesson = null,
            isBreak = false,
            breakStartTime = null,
            dayLessonsCount = 0,
            activeLessonIndex = -1,
            listHeader = "Дальше",
            rightItems = emptyList(),
            extraRightCount = 0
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

    private data class NextDayResult(
        val offset: Long,
        val date: LocalDate,
        val week: Int,
        val lessons: List<ResolvedLesson>
    )

    private fun findNextDayWithLessons(
        schedule: Map<DayOfWeek, List<LessonEntry>>,
        anchorMonday: LocalDate,
        today: LocalDate
    ): NextDayResult? {
        for (offset in 1L..14L) {
            val candidateDate = today.plusDays(offset)
            val (candidateWeek, candidateLessons) = resolveLessonsForDate(
                schedule = schedule,
                anchorMonday = anchorMonday,
                targetDate = candidateDate
            )
            if (candidateLessons.isNotEmpty()) {
                return NextDayResult(offset, candidateDate, candidateWeek, candidateLessons)
            }
        }
        return null
    }

    private fun resolveRightColumn(
        remainingToday: List<ResolvedLesson>,
        schedule: Map<DayOfWeek, List<LessonEntry>>,
        anchorMonday: LocalDate,
        today: LocalDate
    ): Pair<String, List<ResolvedLesson>> {
        if (remainingToday.isNotEmpty()) {
            return "Дальше" to remainingToday
        }
        val nextDay = findNextDayWithLessons(schedule, anchorMonday, today)
        if (nextDay != null) {
            val header = if (nextDay.offset == 1L) {
                "Завтра"
            } else {
                russianDayName(nextDay.date.dayOfWeek)
            }
            return header to nextDay.lessons
        }
        return "Дальше" to emptyList()
    }

    private fun toWidgetListItem(lesson: ResolvedLesson): WidgetListItem {
        return WidgetListItem(
            title = lesson.title,
            meta = formatMeta(lesson)
        )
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
