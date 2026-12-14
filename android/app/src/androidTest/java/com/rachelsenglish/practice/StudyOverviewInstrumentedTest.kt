package com.rachelsenglish.practice

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class StudyOverviewInstrumentedTest {
 @get:Rule val rule=createAndroidComposeRule<MainActivity>()
 @Test fun overviewDetailsAndHistoricalPagingStayConsistentAcrossThemes(){
  val today=LocalDate.of(2026,11,17)
  val course=Course("sample","示例课程","访谈对白","","1","","",120,2)
  val rows=listOf(StudyDay(today.toString(),course.id,720000,360000),StudyDay("2026-10-03","removed",3600000,900000))
  val dark=mutableStateOf(false)
  var opened: Course?=null
  rule.runOnUiThread {rule.activity.setContent {
   val palette=practicePalette(dark.value,true)
   CompositionLocalProvider(LocalPracticePalette provides palette,LocalContentColor provides palette.ink,LocalReduced provides true) {
    MaterialTheme(colorScheme=practiceColorScheme(palette)) {
     Column(Modifier.fillMaxSize().background(palette.background).verticalScroll(rememberScrollState()).padding(28.dp)) {
      StudyCalendar(rows,listOf(course),{opened=it},today)
     }
    }
   }
  }}
  rule.onNodeWithTag("study-week").assertTextContains("18 分钟").assertTextContains("练习 1 天")
  rule.onNodeWithTag("study-lifetime").assertTextContains("1 小时 33 分钟").assertTextContains("练习 2 天")
  rule.onNodeWithTag("study-breakdown").assertDoesNotExist()
  rule.onNodeWithTag("study-day-summary").performScrollTo().performClick()
  rule.onNodeWithTag("study-breakdown").performScrollTo().assertIsDisplayed()
  rule.onNodeWithText("听音 12 分钟 · 跟读 6 分钟").assertIsDisplayed()
  rule.onNodeWithTag("study-course-duration-sample",useUnmergedTree=true).performScrollTo().assertTextEquals("18 分钟")
  screenshot("study-overview-details")
  rule.runOnIdle {dark.value=true};rule.waitForIdle()
  rule.onNodeWithText("听音 12 分钟 · 跟读 6 分钟").assertExists()
  screenshot("study-overview-dark-details")
  rule.onNodeWithTag("study-day-summary").performScrollTo().performClick()
  rule.onNodeWithTag("study-breakdown").assertDoesNotExist()
  rule.onNodeWithTag("study-window").performScrollTo().performTouchInput {swipeRight()}
  rule.waitForIdle()
  rule.onNodeWithTag("study-week").assertTextContains("18 分钟")
  rule.onNodeWithTag("study-lifetime").assertTextContains("1 小时 33 分钟")
  rule.onNodeWithTag("study-window").performTouchInput {swipeLeft()};rule.waitForIdle()
  // Returning to the current three-month window selects today again.
  rule.onNodeWithTag("study-days").performScrollTo()
  rule.onNodeWithTag("study-course-duration-sample",useUnmergedTree=true).assertExists()
  rule.onNodeWithText("示例课程").performScrollTo().performClick()
  rule.runOnIdle {assertEquals(course,opened)}
 }
 @Test fun wideLandscapeUsesTwoColumnsAndCompactSquareHeatmap(){
  val today=LocalDate.of(2026,11,17)
  val course=Course("sample","示例课程","访谈对白","","1","","",120,2)
  val rows=listOf(StudyDay(today.toString(),course.id,720000,360000))
  rule.runOnUiThread {rule.activity.setContent {
   val palette=practicePalette(false,false)
   CompositionLocalProvider(LocalPracticePalette provides palette,LocalContentColor provides palette.ink,LocalReduced provides true) {
    MaterialTheme(colorScheme=practiceColorScheme(palette)) {
     Box(Modifier.requiredSize(840.dp,520.dp).background(palette.background).padding(24.dp)) {
      StudyCalendar(rows,listOf(course),{},today)
     }
    }
   }
  }}
  rule.waitForIdle()
  rule.onNodeWithTag("study-landscape-columns").assertExists()
  val window=rule.onNodeWithTag("study-window").fetchSemanticsNode().boundsInRoot
  val days=rule.onNodeWithTag("study-days").fetchSemanticsNode().boundsInRoot
  assertTrue("Wide layout must place day details to the right of calendar",days.left>=window.right-2f)
  val firstDate=java.time.YearMonth.from(today).minusMonths(2).atDay(1)
  val monday=firstDate.minusDays((firstDate.dayOfWeek.value-1).toLong())
  val columns=(java.time.temporal.ChronoUnit.DAYS.between(monday,today)/7+1).toInt()
  val heat=rule.onNodeWithTag("study-heatmap").fetchSemanticsNode().boundsInRoot
  val cellW=heat.width/columns
  val cellH=heat.height/7f
  assertEquals("Heatmap cells must remain compact squares on wide screens",cellW,cellH,2.5f)
 }
 @Test fun tabletLandscapeShowsSidebarAndDetailSplitWithRightAnchoredPlayer(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.waitUntil(60000){!model.syncing&&model.courses.size>=2}
  val first=model.courses.first {it.id=="4dXbgvm4_7g"}
  val second=model.courses.first {it.id=="epfQlb_Tgco"}
  rule.runOnUiThread {model.back();model.open(first)}
  rule.waitUntil(15000){model.opened?.course?.id==first.id}
  rule.runOnUiThread {rule.activity.setContent {
   Box(Modifier.requiredSize(1024.dp,640.dp)) {
    PracticeApp(model)
   }
  }}
  rule.waitForIdle()
  rule.onNodeWithTag("tablet-split-root").assertExists()
  val sidebar=rule.onNodeWithTag("tablet-sidebar").fetchSemanticsNode().boundsInRoot
  val detail=rule.onNodeWithTag("tablet-detail-pane").fetchSemanticsNode().boundsInRoot
  assertTrue("Sidebar sits to the left of detail pane",detail.left>=sidebar.right-2f)
  val ratio=sidebar.width/(sidebar.width+detail.width)
  assertTrue("Sidebar should occupy roughly 30% width, got $ratio",ratio in 0.25f..0.36f)
  val player=rule.onNodeWithTag("player-surface",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
  assertTrue("Player must stay inside the right detail pane",player.left>=detail.left-2f&&player.right<=detail.right+2f)
  val playerCenter=(player.left+player.right)/2f
  val detailCenter=(detail.left+detail.right)/2f
  assertEquals("Player must be centered in the right detail pane",detailCenter,playerCenter,6f)
  rule.runOnUiThread {model.open(second)}
  rule.waitUntil(15000){model.opened?.course?.id==second.id}
  rule.waitForIdle()
  rule.onNodeWithTag("dialogue-list").assertExists()
  rule.runOnUiThread {model.back()}
 }
 private fun screenshot(name: String){
  rule.waitForIdle();Thread.sleep(200)
  val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
  val context=instrumentation.targetContext
  val bitmap=instrumentation.uiAutomation.takeScreenshot()
  val values=android.content.ContentValues().apply {
   put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,"$name.png")
   put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"image/png")
   put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Download/RachelsPractice")
  }
  val uri=context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)!!
  context.contentResolver.openOutputStream(uri)!!.use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
  bitmap.recycle()
 }
}
