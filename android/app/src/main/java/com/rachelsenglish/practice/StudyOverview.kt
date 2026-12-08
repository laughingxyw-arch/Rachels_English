package com.rachelsenglish.practice

import java.time.LocalDate

const val DAILY_STUDY_THRESHOLD_MS = 60_000L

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
    val grouped = rows.filter { it.audioMs > 0 || it.shadowMs > 0 }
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
