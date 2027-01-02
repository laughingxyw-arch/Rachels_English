package com.rachelsenglish.practice

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class StudyOverviewTest {
 @Test fun mondayWeekCrossesYearAndCountsDistinctEligibleDays(){
  val rows=listOf(
   StudyDay("2025-12-28","a",60000,120000),
   StudyDay("2025-12-29","a",30000,30000),
   StudyDay("2025-12-29","b",30000,30000),
   StudyDay("2025-12-30","short1",25000,10000),
   StudyDay("2025-12-30","short2",25000,10000),
   StudyDay("2026-01-01","a",60000,0),
   StudyDay("2026-01-01","short",30000,60000),
   StudyDay("2026-01-02","future",60000,0))
  val result=studyOverview(rows,LocalDate.of(2026,1,1))
  // 2025-12-29 combines two 30s courses to hit 60s; 2025-12-30 only reaches 50s and stays excluded;
  // 2026-01-01 reaches 90s so both courses count.
  assertEquals(StudyTotals(150000,120000,2),result.week)
  assertEquals(StudyTotals(210000,240000,3),result.lifetime)
  assertEquals(StudyTotals(60000,60000,1),result.byDay[LocalDate.of(2025,12,29)])
  assertFalse(result.byDay.containsKey(LocalDate.of(2025,12,30)))
  assertFalse(result.byDay.containsKey(LocalDate.of(2026,1,2)))
  assertEquals(300000L,result.byCourse["a"])
  assertEquals(90000L,result.byCourse["short"])
  // Monday starts a new week without dropping lifetime history.
  val next=studyOverview(rows.dropLast(1),LocalDate.of(2026,1,5))
  assertEquals(StudyTotals(),next.week);assertEquals(result.lifetime,next.lifetime)
 }
 @Test fun pendingTodayAudioReportsSubMinuteProgress(){
  val today=LocalDate.of(2026,11,17)
  val rows=listOf(StudyDay(today.toString(),"a",20000,5000),StudyDay(today.toString(),"b",25000,0))
  val result=studyOverview(rows,today)
  assertEquals(0L,result.week.effectiveMs)
  assertEquals(45000L,result.pendingTodayAudioMs)
  val reached=studyOverview(rows+StudyDay(today.toString(),"c",15000,0),today)
  assertEquals(65000L,reached.week.effectiveMs)
  assertEquals(0L,reached.pendingTodayAudioMs)
 }
 @Test fun secondsAreAggregatedBeforeRoundingAndEmptyRecordsStayEmpty(){
  val rows=listOf(StudyDay("2026-11-17","a",89999,1),StudyDay("2026-11-17","b",60001,30000))
  val result=studyOverview(rows,LocalDate.of(2026,11,17))
  assertEquals(180001L,result.week.effectiveMs)
  assertEquals("3 分钟",studyDuration(result.week.effectiveMs));assertEquals(1,result.week.days)
  val empty=studyOverview(emptyList(),LocalDate.of(2026,11,17))
  assertEquals(StudyTotals(),empty.lifetime);assertTrue(empty.byDay.isEmpty())
 }
 @Test fun durationsRemainReadableWithoutTurningShortFollowTimeIntoZero(){
  assertEquals("0 分钟",studyDuration(0));assertEquals("不足 1 分钟",studyDuration(59999))
  assertEquals("1 分钟",studyDuration(60000));assertEquals("59 分钟",studyDuration(3599999))
  assertEquals("1 小时",studyDuration(3600000));assertEquals("12 小时 35 分钟",studyDuration(45300000))
 }
 @Test fun rollingRhythmTracksGoalProgressAndPreviousWeekDailyAverage(){
  val today=LocalDate.of(2027,1,2)
  val totals=mapOf(
   // Previous 7 days (2026-12-20 .. 2026-12-26): 42 min total -> 6 min/day average
   LocalDate.of(2026,12,21) to 18*60_000L,
   LocalDate.of(2026,12,24) to 24*60_000L,
   // Rolling 7 days (2026-12-27 .. 2027-01-02)
   LocalDate.of(2026,12,28) to 3*60_000L,
   LocalDate.of(2026,12,29) to 5*60_000L,
   LocalDate.of(2026,12,30) to 9*60_000L,
   LocalDate.of(2027,1,2) to 2*60_000L
  )
  val window=computeRhythmWindow(totals,today,5)
  assertEquals(7,window.days.size)
  assertEquals(LocalDate.of(2026,12,27),window.days.first().date)
  assertEquals(today,window.days.last().date)
  assertEquals(2,window.reachedCount)
  assertFalse(window.days[1].goalReached)
  assertEquals(0.6f,window.days[1].goalFraction,0.001f)
  assertTrue(window.days[2].goalReached)
  assertEquals(1f,window.days[3].goalFraction,0.001f)
  assertEquals(listOf(0,5,10),window.yTicks)
  assertEquals(10,window.yMaxMinutes)
  assertEquals(6*60_000L,window.previous7DailyAvgMs)
  assertEquals("6 分钟",studyAverageDuration(window.previous7DailyAvgMs))
 }
 @Test fun rhythmScaleAdaptsCleanlyToTallerDaysAndAverageRoundsToNearestMinute(){
  val today=LocalDate.of(2027,1,2)
  val tall=computeRhythmWindow(mapOf(today to 12*60_000L),today,5)
  assertEquals(listOf(0,5,10,15),tall.yTicks)
  val veryTall=computeRhythmWindow(mapOf(today to 24*60_000L),today,5)
  assertEquals(listOf(0,10,20,30),veryTall.yTicks)
  assertEquals("0 分钟",studyAverageDuration(0))
  assertEquals("不足 1 分钟",studyAverageDuration(30_000L))
  assertEquals("6 分钟",studyAverageDuration(5*60_000L+35_000L))
  assertEquals("1 小时 5 分钟",studyAverageDuration(65*60_000L))
 }
 @Test fun monthCalendarComputesAlignedWeeksFutureFlagsAndGoalCounts(){
  val today=LocalDate.of(2027,1,2)
  val totals=mapOf(
   LocalDate.of(2027,1,1) to 6*60_000L,
   LocalDate.of(2027,1,2) to 3*60_000L,
   LocalDate.of(2027,1,5) to 10*60_000L
  )
  // Jan 1, 2027 is Friday (dayOfWeek = 5 -> 4 leading blanks, 31 days -> 35 slots = 5 rows)
  val jan=computeMonthCalendar(java.time.YearMonth.of(2027,1),today,totals,5)
  assertEquals(4,jan.leadingBlanks)
  assertEquals(5,jan.rows)
  assertEquals(35,jan.cells.size)
  assertNull(jan.cells[3].date)
  assertEquals(LocalDate.of(2027,1,1),jan.cells[4].date)
  assertFalse(jan.cells[4].inFuture)
  assertFalse(jan.cells[5].inFuture)
  assertTrue(jan.cells[6].inFuture)
  assertEquals(2,jan.practicedDays)
  assertEquals(1,jan.reachedDays)
  assertEquals(9*60_000L,jan.totalMs)
  // Nov 1, 2026 is Sunday (6 leading blanks + 30 days = 36 -> 6 rows)
  val nov=computeMonthCalendar(java.time.YearMonth.of(2026,11),today,emptyMap(),5)
  assertEquals(6,nov.leadingBlanks)
  assertEquals(6,nov.rows)
  assertEquals(42,nov.cells.size)
  assertEquals(0,nov.practicedDays)
 }
 @Test fun studyOverviewExcludesSyntheticQuizRowsFromListeningDurations(){
  val today=LocalDate.of(2027,1,2)
  val rows=listOf(
   StudyDay("2027-01-02",EXPRESSION_QUIZ_COURSE_ID,120_000L,120_000L),
   StudyDay("2027-01-02","real-course",180_000L,60_000L)
  )
  val result=studyOverview(rows,today)
  assertEquals(240_000L,result.week.effectiveMs)
  assertEquals(1,result.rowsByDay[today]?.size)
  assertEquals("real-course",result.rowsByDay[today]?.first()?.course)
 }
}
