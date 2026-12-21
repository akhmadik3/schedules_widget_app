package com.example.schedulewidget.ui

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.schedulewidget.R
import com.example.schedulewidget.data.LessonEntry
import com.example.schedulewidget.data.ScheduleRepository
import com.example.schedulewidget.domain.ScheduleResolver
import com.example.schedulewidget.domain.TimeRangeParser
import com.example.schedulewidget.domain.WeekCalculator
import com.example.schedulewidget.domain.WidgetDisplayMode
import com.example.schedulewidget.widget.ScheduleWidgetProvider
import com.example.schedulewidget.widget.WidgetAlarmScheduler
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

class MainActivity : AppCompatActivity() {

    private data class EditableRow(
        var time: String,
        var room: String,
        var title: String
    )

    private lateinit var repo: ScheduleRepository
    private lateinit var anchorMonday: LocalDate
    private var selectedDay: DayOfWeek = LocalDate.now().dayOfWeek

    private val draftByDay = mutableMapOf<DayOfWeek, MutableList<EditableRow>>()
    private val renderedRows = mutableListOf<Triple<EditText, EditText, EditText>>()

    private lateinit var btnWeek1: TextView
    private lateinit var btnWeek2: TextView
    private lateinit var exactAlarmBanner: LinearLayout
    private lateinit var btnGrantExactAlarm: TextView
    private lateinit var dayTabsContainer: LinearLayout
    private lateinit var tvSelectedDayInfo: TextView
    private lateinit var rowsContainer: LinearLayout
    private lateinit var tvEmptyDay: TextView
    private lateinit var tableScroll: ScrollView
    private lateinit var btnAddRow: TextView
    private lateinit var btnSave: TextView

    private var wasExactAlarmMissing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()
        setContentView(R.layout.activity_main)

        repo = ScheduleRepository(this)
        anchorMonday = repo.getAnchorMonday()
        loadDraftFromRepository()

        bindViews()
        applyWindowInsets()
        setupListeners()

        updateWeekToggleUi()
        renderDayTabs()
        renderRowsForSelectedDay()
        updateExactAlarmBanner()
    }

    override fun onResume() {
        super.onResume()
        val hadMissing = wasExactAlarmMissing
        updateExactAlarmBanner()
        if (hadMissing && WidgetAlarmScheduler.canScheduleExactAlarms(this)) {
            WidgetAlarmScheduler.scheduleNextAlarm(this)
            ScheduleWidgetProvider.updateAllWidgets(this)
        }
        renderRowsForSelectedDay(preserveDraft = true)
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val nightModeFlags = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isLight = nightModeFlags != Configuration.UI_MODE_NIGHT_YES
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = isLight
        controller.isAppearanceLightNavigationBars = isLight
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun bindViews() {
        btnWeek1 = findViewById(R.id.btn_week_1)
        btnWeek2 = findViewById(R.id.btn_week_2)
        exactAlarmBanner = findViewById(R.id.exact_alarm_banner)
        btnGrantExactAlarm = findViewById(R.id.btn_grant_exact_alarm)
        dayTabsContainer = findViewById(R.id.day_tabs_container)
        tvSelectedDayInfo = findViewById(R.id.tv_selected_day_info)
        rowsContainer = findViewById(R.id.rows_container)
        tvEmptyDay = findViewById(R.id.tv_empty_day)
        tableScroll = findViewById(R.id.table_scroll)
        btnAddRow = findViewById(R.id.btn_add_row)
        btnSave = findViewById(R.id.btn_save)
    }

    private fun applyWindowInsets() {
        val root = findViewById<View>(R.id.root_container)
        val basePaddingStart = root.paddingStart
        val basePaddingEnd = root.paddingEnd
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPaddingRelative(
                basePaddingStart + systemBars.left,
                systemBars.top,
                basePaddingEnd + systemBars.right,
                maxOf(systemBars.bottom, ime.bottom)
            )
            windowInsets
        }
    }

    private fun setupListeners() {
        btnWeek1.setOnClickListener { setCurrentWeek(1) }
        btnWeek2.setOnClickListener { setCurrentWeek(2) }

        btnGrantExactAlarm.setOnClickListener {
            openExactAlarmSettings()
        }

        btnAddRow.setOnClickListener {
            captureCurrentDayInputs()
            val list = draftByDay.getOrPut(selectedDay) { mutableListOf() }
            list.add(EditableRow("", "", ""))
            renderRowsForSelectedDay(preserveDraft = false)
            tableScroll.post {
                tableScroll.fullScroll(View.FOCUS_DOWN)
                renderedRows.lastOrNull()?.first?.requestFocus()
            }
        }

        btnSave.setOnClickListener {
            saveSchedule()
        }
    }

    private fun loadDraftFromRepository() {
        val stored = repo.getSchedule()
        draftByDay.clear()
        for (day in DayOfWeek.entries) {
            val rows = stored[day].orEmpty().map {
                EditableRow(it.timeRange, it.room, it.title)
            }.toMutableList()
            draftByDay[day] = rows
        }
    }

    private fun setCurrentWeek(week: Int) {
        anchorMonday = WeekCalculator.anchorForCurrentWeek(week)
        repo.saveAnchorMonday(anchorMonday)
        updateWeekToggleUi()
        renderRowsForSelectedDay(preserveDraft = true)
        ScheduleWidgetProvider.updateAllWidgets(this)
        WidgetAlarmScheduler.scheduleNextAlarm(this)
    }

    private fun updateWeekToggleUi() {
        val currentWeek = WeekCalculator.getWeekForDate(anchorMonday, LocalDate.now())
        val activeColor = ContextCompat.getColor(this, android.R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        if (currentWeek == 1) {
            btnWeek1.setBackgroundResource(R.drawable.bg_segment_active)
            btnWeek1.setTextColor(activeColor)
            btnWeek2.background = null
            btnWeek2.setTextColor(inactiveColor)
        } else {
            btnWeek2.setBackgroundResource(R.drawable.bg_segment_active)
            btnWeek2.setTextColor(activeColor)
            btnWeek1.background = null
            btnWeek1.setTextColor(inactiveColor)
        }
    }

    private fun updateExactAlarmBanner() {
        val allowed = WidgetAlarmScheduler.canScheduleExactAlarms(this)
        wasExactAlarmMissing = !allowed
        exactAlarmBanner.visibility = if (allowed) View.GONE else View.VISIBLE
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val intent = Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
                return
            } catch (_: Exception) {
                // fallback below
            }
        }
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        startActivity(fallback)
    }

    private fun renderDayTabs() {
        dayTabsContainer.removeAllViews()
        val todayDay = LocalDate.now().dayOfWeek
        val marginPx = dpToPx(2)
        val heightPx = dpToPx(36)

        for (day in DayOfWeek.entries) {
            val tab = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, heightPx, 1f).apply {
                    marginStart = marginPx
                    marginEnd = marginPx
                }
                gravity = Gravity.CENTER
                text = ScheduleResolver.russianShortDayName(day)
                textSize = 13f
                isSingleLine = true

                when {
                    day == selectedDay -> {
                        setBackgroundResource(R.drawable.bg_day_chip_selected)
                        setTextColor(ContextCompat.getColor(context, android.R.color.white))
                    }
                    day == todayDay -> {
                        setBackgroundResource(R.drawable.bg_day_chip_today)
                        setTextColor(ContextCompat.getColor(context, R.color.accent_text))
                    }
                    else -> {
                        setBackgroundResource(R.drawable.bg_day_chip_normal)
                        setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                    }
                }

                setOnClickListener {
                    if (selectedDay != day) {
                        captureCurrentDayInputs()
                        selectedDay = day
                        renderDayTabs()
                        renderRowsForSelectedDay(preserveDraft = false)
                    }
                }
            }
            dayTabsContainer.addView(tab)
        }
    }

    private fun captureCurrentDayInputs() {
        if (renderedRows.isEmpty()) return
        val list = draftByDay.getOrPut(selectedDay) { mutableListOf() }
        if (list.size != renderedRows.size) return
        renderedRows.forEachIndexed { index, (etTime, etRoom, etTitle) ->
            list[index].time = etTime.text.toString()
            list[index].room = etRoom.text.toString()
            list[index].title = etTitle.text.toString()
        }
    }

    private fun renderRowsForSelectedDay(preserveDraft: Boolean = false) {
        if (preserveDraft) {
            captureCurrentDayInputs()
        }

        val today = LocalDate.now()
        val targetDate = if (selectedDay == today.dayOfWeek) {
            today
        } else {
            today.with(TemporalAdjusters.next(selectedDay))
        }
        val dayWeek = WeekCalculator.getWeekForDate(anchorMonday, targetDate)
        val dateText = targetDate.format(DATE_FORMATTER)

        tvSelectedDayInfo.text = if (selectedDay == today.dayOfWeek) {
            "Сегодня (${ScheduleResolver.russianDayName(selectedDay)}, $dateText) · Неделя $dayWeek"
        } else {
            "${ScheduleResolver.russianDayName(selectedDay)} ($dateText) · Неделя $dayWeek"
        }

        val rows = draftByDay.getOrPut(selectedDay) { mutableListOf() }
        rowsContainer.removeAllViews()
        renderedRows.clear()

        if (rows.isEmpty()) {
            tvEmptyDay.visibility = View.VISIBLE
            return
        }
        tvEmptyDay.visibility = View.GONE

        val (activeIndex, nextIndex, skippedIndices) = computeHighlightsForSelectedDay(
            rows = rows,
            targetDate = targetDate,
            dayWeek = dayWeek
        )

        val inflater = LayoutInflater.from(this)
        rows.forEachIndexed { index, row ->
            val itemView = inflater.inflate(R.layout.item_schedule_row, rowsContainer, false)
            val rowRoot = itemView.findViewById<LinearLayout>(R.id.row_root)
            val tvBadge = itemView.findViewById<TextView>(R.id.tv_row_badge)
            val etTime = itemView.findViewById<EditText>(R.id.et_time)
            val etRoom = itemView.findViewById<EditText>(R.id.et_room)
            val etTitle = itemView.findViewById<EditText>(R.id.et_title)
            val btnDelete = itemView.findViewById<ImageButton>(R.id.btn_delete_row)

            etTime.setText(row.time)
            etRoom.setText(row.room)
            etTitle.setText(row.title)

            when {
                index == activeIndex -> {
                    rowRoot.setBackgroundResource(R.drawable.bg_row_active)
                    tvBadge.text = "ИДЁТ СЕЙЧАС (Н$dayWeek)"
                    tvBadge.setTextColor(ContextCompat.getColor(this, R.color.active_stroke))
                    tvBadge.visibility = View.VISIBLE
                }
                index == nextIndex -> {
                    rowRoot.setBackgroundResource(R.drawable.bg_row_next)
                    tvBadge.text = "СЛЕДУЮЩАЯ (Н$dayWeek)"
                    tvBadge.setTextColor(ContextCompat.getColor(this, R.color.next_stroke))
                    tvBadge.visibility = View.VISIBLE
                }
                skippedIndices.contains(index) -> {
                    rowRoot.setBackgroundResource(R.drawable.bg_row_normal)
                    tvBadge.text = "Нет на Неделе $dayWeek"
                    tvBadge.setTextColor(ContextCompat.getColor(this, R.color.text_hint))
                    tvBadge.visibility = View.VISIBLE
                }
                else -> {
                    rowRoot.setBackgroundResource(R.drawable.bg_row_normal)
                    tvBadge.visibility = View.GONE
                }
            }

            btnDelete.setOnClickListener {
                captureCurrentDayInputs()
                val list = draftByDay[selectedDay] ?: return@setOnClickListener
                if (index in list.indices) {
                    list.removeAt(index)
                    renderRowsForSelectedDay(preserveDraft = false)
                }
            }

            renderedRows.add(Triple(etTime, etRoom, etTitle))
            rowsContainer.addView(itemView)
        }
    }

    private fun computeHighlightsForSelectedDay(
        rows: List<EditableRow>,
        targetDate: LocalDate,
        dayWeek: Int
    ): Triple<Int, Int, Set<Int>> {
        val skipped = mutableSetOf<Int>()
        data class IndexedTime(val index: Int, val start: LocalTime, val end: LocalTime)

        val activeCandidates = mutableListOf<IndexedTime>()
        rows.forEachIndexed { index, row ->
            val parsed = TimeRangeParser.parse(row.time)
            if (parsed is TimeRangeParser.ParseResult.Success && row.title.isNotBlank()) {
                val resolvedTitle = ScheduleResolver.resolveFieldForWeek(row.title, dayWeek)
                if (ScheduleResolver.isSkippedTitle(resolvedTitle)) {
                    skipped.add(index)
                } else {
                    activeCandidates.add(IndexedTime(index, parsed.range.start, parsed.range.end))
                }
            }
        }

        val sorted = activeCandidates.sortedBy { it.start }
        val now = ZonedDateTime.now()
        val today = now.toLocalDate()
        val nowTime = now.toLocalTime()

        if (targetDate == today) {
            val active = sorted.firstOrNull { !nowTime.isBefore(it.start) && nowTime.isBefore(it.end) }
            if (active != null) {
                return Triple(active.index, -1, skipped)
            }
            val next = sorted.firstOrNull { nowTime.isBefore(it.start) }
            if (next != null) {
                return Triple(-1, next.index, skipped)
            }
            return Triple(-1, -1, skipped)
        }

        // Если на сегодня пары закончились/их нет, подсвечиваем первую пару следующего учебного дня
        val savedSchedule = repo.getSchedule()
        val snapshot = ScheduleResolver.buildWidgetSnapshot(savedSchedule, anchorMonday, now)
        if (snapshot.mode == WidgetDisplayMode.NEXT_DAY &&
            snapshot.displayDate == targetDate &&
            sorted.isNotEmpty()
        ) {
            return Triple(-1, sorted.first().index, skipped)
        }

        return Triple(-1, -1, skipped)
    }

    private fun saveSchedule() {
        captureCurrentDayInputs()

        val validatedSchedule = mutableMapOf<DayOfWeek, List<LessonEntry>>()

        for (day in DayOfWeek.entries) {
            val rows = draftByDay[day].orEmpty()
            val validForDay = mutableListOf<Pair<LocalTime, LessonEntry>>()

            rows.forEachIndexed { index, row ->
                val timeText = row.time.trim()
                val roomText = row.room.trim()
                val titleText = row.title.trim()

                if (timeText.isEmpty() && roomText.isEmpty() && titleText.isEmpty()) {
                    return@forEachIndexed
                }

                when (val parsed = TimeRangeParser.parse(timeText)) {
                    is TimeRangeParser.ParseResult.Error -> {
                        focusValidationError(day, index, isTimeError = true, message = parsed.message)
                        return
                    }
                    is TimeRangeParser.ParseResult.Success -> {
                        if (titleText.isEmpty()) {
                            focusValidationError(
                                day,
                                index,
                                isTimeError = false,
                                message = "Введите наименование пары"
                            )
                            return
                        }
                        val normalizedTime = parsed.range.formattedForEditor()
                        validForDay.add(
                            parsed.range.start to LessonEntry(
                                timeRange = normalizedTime,
                                room = roomText,
                                title = titleText
                            )
                        )
                    }
                }
            }

            validatedSchedule[day] = validForDay
                .sortedBy { it.first }
                .map { it.second }
        }

        repo.saveSchedule(validatedSchedule)
        loadDraftFromRepository()
        renderDayTabs()
        renderRowsForSelectedDay(preserveDraft = false)

        ScheduleWidgetProvider.updateAllWidgets(this)
        WidgetAlarmScheduler.scheduleNextAlarm(this)

        Toast.makeText(this, "Расписание сохранено", Toast.LENGTH_SHORT).show()
    }

    private fun focusValidationError(
        day: DayOfWeek,
        rowIndex: Int,
        isTimeError: Boolean,
        message: String
    ) {
        if (selectedDay != day) {
            selectedDay = day
            renderDayTabs()
            renderRowsForSelectedDay(preserveDraft = false)
        }
        val rowViews = renderedRows.getOrNull(rowIndex)
        if (rowViews != null) {
            val targetField = if (isTimeError) rowViews.first else rowViews.third
            targetField.error = message
            targetField.requestFocus()
        }
        val dayName = ScheduleResolver.russianDayName(day)
        Toast.makeText(this, "$dayName: $message", Toast.LENGTH_LONG).show()
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    companion object {
        private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM")
    }
}
