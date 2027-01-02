package com.rachelsenglish.practice

import java.time.LocalDate
import java.time.YearMonth

const val DAILY_STUDY_THRESHOLD_MS = 60_000L
const val DEFAULT_DAILY_GOAL_MINUTES = 5
val DAILY_GOAL_PRESETS = listOf(3, 5, 10, 15, 20)

data class MonthCalendarCell(
    val date: LocalDate?,
    val inFuture: Boolean
)

data class MonthCalendarGrid(
    val month: YearMonth,
    val leadingBlanks: Int,
    val rows: Int,
    val cells: List<MonthCalendarCell>,
    val practicedDays: Int,
    val reachedDays: Int,
    val totalMs: Long
)

fun computeMonthCalendar(
    month: YearMonth,
    today: LocalDate,
    totals: Map<LocalDate, Long>,
    goalMinutes: Int = DEFAULT_DAILY_GOAL_MINUTES
): MonthCalendarGrid {
    val first = month.atDay(1)
    val leadingBlanks = first.dayOfWeek.value - 1
    val daysInMonth = month.lengthOfMonth()
    val rows = (leadingBlanks + daysInMonth + 6) / 7
    val goalMs = goalMinutes.coerceIn(1, 120) * 60_000L
    var practiced = 0
    var reached = 0
    var totalMs = 0L
    val cells = List(rows * 7) { idx ->
        val dayNum = idx - leadingBlanks + 1
        if (dayNum !in 1..daysInMonth) {
            MonthCalendarCell(date = null, inFuture = false)
        } else {
            val date = month.atDay(dayNum)
            val future = date > today
            if (!future) {
                val ms = (totals[date] ?: 0L).coerceAtLeast(0L)
                if (ms > 0L) {
                    practiced++
                    totalMs += ms
                }
                if (ms >= goalMs) reached++
            }
            MonthCalendarCell(date = date, inFuture = future)
        }
    }
    return MonthCalendarGrid(
        month = month,
        leadingBlanks = leadingBlanks,
        rows = rows,
        cells = cells,
        practicedDays = practiced,
        reachedDays = reached,
        totalMs = totalMs
    )
}

data class RhythmDay(
    val date: LocalDate,
    val effectiveMs: Long,
    val goalFraction: Float,
    val goalReached: Boolean
)

data class RhythmWindow(
    val days: List<RhythmDay>,
    val goalMinutes: Int,
    val yMaxMinutes: Int,
    val yTicks: List<Int>,
    val reachedCount: Int,
    val previous7DailyAvgMs: Long
)

fun computeRhythmWindow(
    totals: Map<LocalDate, Long>,
    today: LocalDate,
    goalMinutes: Int = DEFAULT_DAILY_GOAL_MINUTES
): RhythmWindow {
    val safeGoal = goalMinutes.coerceIn(1, 120)
    val goalMs = safeGoal * 60_000L
    val days = (6 downTo 0).map { offset ->
        val date = today.minusDays(offset.toLong())
        val ms = (totals[date] ?: 0L).coerceAtLeast(0L)
        RhythmDay(
            date = date,
            effectiveMs = ms,
            goalFraction = (ms.toFloat() / goalMs.toFloat()).coerceIn(0f, 1f),
            goalReached = ms >= goalMs
        )
    }
    val previous7TotalMs = (13 downTo 7).sumOf { offset ->
        (totals[today.minusDays(offset.toLong())] ?: 0L).coerceAtLeast(0L)
    }
    val maxMs = days.maxOfOrNull { it.effectiveMs } ?: 0L
    val maxDayMin = kotlin.math.ceil(maxMs / 60_000.0).toInt()
    val yTicks = when {
        maxDayMin <= safeGoal * 2 -> listOf(0, safeGoal, safeGoal * 2)
        maxDayMin <= safeGoal * 3 -> listOf(0, safeGoal, safeGoal * 2, safeGoal * 3)
        else -> {
            val niceSteps = listOf(5, 10, 15, 20, 30, 45, 60, 90, 120)
            val step = niceSteps.firstOrNull { it * 3 >= maxDayMin } ?: ((maxDayMin + 2) / 3)
            listOf(0, step, step * 2, step * 3)
        }
    }
    return RhythmWindow(
        days = days,
        goalMinutes = safeGoal,
        yMaxMinutes = yTicks.last(),
        yTicks = yTicks,
        reachedCount = days.count { it.goalReached },
        previous7DailyAvgMs = previous7TotalMs / 7L
    )
}

fun studyAverageDuration(milliseconds: Long): String {
    if (milliseconds <= 0L) return "0 分钟"
    if (milliseconds < 60_000L) return "不足 1 分钟"
    val minutes = (milliseconds + 30_000L) / 60_000L
    val hours = minutes / 60
    val remainder = minutes % 60
    return if (hours == 0L) "$minutes 分钟" else if (remainder == 0L) "$hours 小时" else "$hours 小时 $remainder 分钟"
}

/** Aggregate eligible daily records before rounding; count each calendar day once. */
data class StudyTotals(val audioMs: Long=0,val shadowMs: Long=0,val days: Int=0) {
    val effectiveMs: Long get()=audioMs+shadowMs
}
data class StudyOverview(
    val byDay: Map<LocalDate,StudyTotals>,
    val week: StudyTotals,
    val lifetime: StudyTotals,
    val rowsByDay: Map<LocalDate, List<StudyDay>> = emptyMap(),
    val byCourse: Map<String, Long> = emptyMap(),
    val pendingTodayAudioMs: Long = 0L
)
fun studyOverview(rows: List<StudyDay>,today: LocalDate): StudyOverview {
    val grouped = rows.filter { it.course != EXPRESSION_QUIZ_COURSE_ID && (it.audioMs > 0 || it.shadowMs > 0) }
        .groupBy { LocalDate.parse(it.day) }
        .filterKeys { it <= today }
    val qualified = grouped.filterValues { records -> records.sumOf { it.audioMs } >= DAILY_STUDY_THRESHOLD_MS }
    val byDay = qualified.mapValues { (_, records) ->
        StudyTotals(records.sumOf { it.audioMs }, records.sumOf { it.shadowMs }, 1)
    }
    val byCourse = mutableMapOf<String, Long>()
    qualified.values.forEach { records ->
        records.forEach { r -> byCourse[r.course] = (byCourse[r.course] ?: 0L) + r.audioMs + r.shadowMs }
    }
    val todayRawAudio = grouped[today]?.sumOf { it.audioMs } ?: 0L
    val pendingToday = if (todayRawAudio in 1 until DAILY_STUDY_THRESHOLD_MS) todayRawAudio else 0L
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    fun total(values: Collection<StudyTotals>) = StudyTotals(values.sumOf { it.audioMs }, values.sumOf { it.shadowMs }, values.sumOf { it.days })
    return StudyOverview(
        byDay = byDay,
        week = total(byDay.filterKeys { it >= monday }.values),
        lifetime = total(byDay.values),
        rowsByDay = qualified,
        byCourse = byCourse,
        pendingTodayAudioMs = pendingToday
    )
}
fun studyDuration(milliseconds: Long): String {
    if(milliseconds<=0)return "0 分钟"
    val minutes=milliseconds/60_000
    if(minutes==0L)return "不足 1 分钟"
    val hours=minutes/60;val remainder=minutes%60
    return if(hours==0L)"$minutes 分钟" else if(remainder==0L)"$hours 小时" else "$hours 小时 $remainder 分钟"
}
