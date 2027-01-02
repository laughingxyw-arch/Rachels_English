package com.rachelsenglish.practice
import androidx.compose.ui.test.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import kotlinx.coroutines.launch
class NativePracticeTest {
 private fun showCourse(id: String) {
  val clippedOrMissing=runCatching {
   val card=rule.onNodeWithTag("course-$id",useUnmergedTree=true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
   val lib=rule.onNodeWithTag("library",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
   card.top<lib.top+1f||card.bottom>lib.bottom-1f
  }.getOrDefault(true)
  if(clippedOrMissing) {
   // Scrolling is fixture setup, before the measured interaction. Frozen
   // animation-clock tests still need a layout pass to reveal a lazy item.
   val automatic=rule.mainClock.autoAdvance
   try {
    rule.mainClock.autoAdvance=true
    if(runCatching {rule.onNodeWithTag("library").performScrollToKey("course-$id")}.isFailure) {
     rule.onNodeWithTag("library").performScrollToNode(hasTestTag("course-$id"))
    }
    rule.waitForIdle()
    val card=rule.onNodeWithTag("course-$id",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
    val lib=rule.onNodeWithTag("library",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
    if(card.bottom>lib.bottom-1f) {
     rule.onNodeWithTag("library").performTouchInput {swipeUp()}
     rule.waitForIdle()
    }
   } finally {rule.mainClock.autoAdvance=automatic}
  }
 }

 private fun screenshot(name: String){
  rule.waitForIdle()
  // Allow the platform window surface to present the settled Compose frame.
  Thread.sleep(200)
  val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
  val bitmap=instrumentation.uiAutomation.takeScreenshot()
  saveImage(name,bitmap)
 }
 private fun saveImage(name: String,bitmap: android.graphics.Bitmap){
  val context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
  if(android.os.Build.VERSION.SDK_INT>=29){
   val values=android.content.ContentValues().apply {
    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,"$name.png")
    put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"image/png")
    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Download/RachelsPractice")
   }
   val uri=context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)!!
   context.contentResolver.openOutputStream(uri)!!.use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
  }
  bitmap.recycle()
 }

 @org.junit.Before fun resetSession(){
  val model=(rule.activity.application as PracticeApplication).model
  // Orchestrator starts with an empty cache. Let the initial catalog update finish
  // before scrolling: replacing the bundled two-course list otherwise moves the
  // fixture's target while it is being clicked or used for shared bounds checks.
  rule.waitUntil(120000){!model.syncing}
  rule.runOnUiThread {model.apply {back();consumeMessage()}}
  rule.waitForIdle()
 }
 @org.junit.After fun closeSession(){rule.runOnUiThread {(rule.activity.application as PracticeApplication).model.back()}}
 @get:Rule val rule=createAndroidComposeRule<MainActivity>()
 @Test fun homeRetainsEveryLoopModeAndReadingAloneKeepsScreenAwake(){
  val model=(rule.activity.application as PracticeApplication).model
  assertFalse(rule.activity.window.decorView.keepScreenOn)
  for(mode in listOf(PracticeLoop.OFF,PracticeLoop.SENTENCE,PracticeLoop.LESSON)){
   showCourse("4dXbgvm4_7g");rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   rule.waitUntil(15000){model.readingLesson!=null};rule.waitForIdle()
   // LocalView is Compose's AndroidComposeView, inside the decor hierarchy.
   fun screenOn(view: android.view.View): Boolean=view.keepScreenOn||(view is android.view.ViewGroup&&(0 until view.childCount).any {screenOn(view.getChildAt(it))})
   assertTrue(screenOn(rule.activity.window.decorView))
   rule.runOnUiThread {model.updateLoopMode(mode);model.start(2,playWhenReady=false)}
   val task=model.mediaTaskId
   rule.runOnUiThread {model.leaveReading()};rule.waitForIdle()
   assertFalse(screenOn(rule.activity.window.decorView))
   rule.onNodeWithTag("home-player-course").assertIsDisplayed()
   rule.runOnIdle {assertTrue(model.playback.paused);assertEquals(task,model.mediaTaskId);assertEquals(mode,model.loopMode)}
   val translation=model.translation
   rule.onNodeWithTag("translation-quick").performClick()
   rule.runOnIdle {assertEquals(!translation,model.translation)}
   rule.onNodeWithTag("loop-setting").performClick()
   rule.onNodeWithTag("loop-"+mode.name).performClick()
   rule.mainClock.autoAdvance=false
   rule.onNodeWithContentDescription("播放").performClick();rule.mainClock.advanceTimeBy(32)
   rule.waitUntil(10000){model.playback.running&&!model.playback.paused&&model.playback.progress>.03f}
   rule.onNodeWithContentDescription("暂停").performClick();rule.mainClock.advanceTimeBy(32)
   rule.mainClock.autoAdvance=true
   rule.onNodeWithTag("home-player-course").performClick()
   rule.waitUntil(10000){model.readingLesson!=null};rule.waitForIdle()
   assertTrue(screenOn(rule.activity.window.decorView))
   rule.runOnIdle {assertEquals(task,model.mediaTaskId);assertTrue(model.playback.paused)}
   rule.runOnUiThread {model.back();model.updateTranslation(false);model.updateLoopMode(PracticeLoop.OFF)}
   rule.waitForIdle()
  }
 }
 @Test fun readingFollowLeavesContextAndPausingOrDraggingStopsAutomaticMotion(){
  val model=(rule.activity.application as PracticeApplication).model
  showCourse("4dXbgvm4_7g");rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
  rule.waitUntil(15000){model.readingLesson!=null};rule.waitForIdle()
  rule.runOnUiThread {model.updateLoopMode(PracticeLoop.SENTENCE);model.updateCues(false);model.updateTranslation(false)}
  rule.mainClock.autoAdvance=false
  try {
   rule.runOnUiThread {model.start(6)}
   repeat(90){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(5)}
   val list=rule.onNodeWithTag("dialogue-list")
   val viewport=list.fetchSemanticsNode().boundsInRoot
   val card=rule.onNodeWithTag("sentence-6").fetchSemanticsNode().boundsInRoot
   val usable=viewport.height-156*rule.activity.resources.displayMetrics.density
   assertTrue("Current sentence must leave room above",card.top>=viewport.top+usable*.2f-3)
   assertTrue("Current sentence must leave room for the next one",card.bottom<=viewport.top+usable*.8f+3)
   rule.runOnUiThread {model.pause()}
   val position=list.fetchSemanticsNode().config[ReadingFirstOffsetKey]
   repeat(30){rule.mainClock.advanceTimeByFrame();rule.waitForIdle()}
   assertEquals(position,list.fetchSemanticsNode().config[ReadingFirstOffsetKey])
   list.performTouchInput {swipeUp()}
   repeat(60){rule.mainClock.advanceTimeByFrame();rule.waitForIdle()}
   val manualIndex=list.fetchSemanticsNode().config[ReadingFirstItemKey]
   val manualOffset=list.fetchSemanticsNode().config[ReadingFirstOffsetKey]
   repeat(30){rule.mainClock.advanceTimeByFrame();rule.waitForIdle()}
   assertEquals(manualIndex,list.fetchSemanticsNode().config[ReadingFirstItemKey])
   assertEquals(manualOffset,list.fetchSemanticsNode().config[ReadingFirstOffsetKey])
   screenshot("reading-context-follow")
   // When audio is playing and the user drags away, auto-follow yields immediately
   // and smoothly recenters the playing sentence after the 6-second idle grace period.
   rule.runOnUiThread {model.start(6)}
   repeat(40){rule.mainClock.advanceTimeByFrame();rule.waitForIdle()}
   list.performTouchInput {swipeDown()}
   repeat(40){rule.mainClock.advanceTimeByFrame();rule.waitForIdle()}
   val awayOffset=list.fetchSemanticsNode().config[ReadingFirstOffsetKey]
   val awayIndex=list.fetchSemanticsNode().config[ReadingFirstItemKey]
   repeat(20){rule.mainClock.advanceTimeByFrame();rule.waitForIdle()}
   assertEquals("Must not fight the user right after manual scroll",awayIndex,list.fetchSemanticsNode().config[ReadingFirstItemKey])
   assertEquals("Must not fight the user right after manual scroll",awayOffset,list.fetchSemanticsNode().config[ReadingFirstOffsetKey])
   rule.mainClock.autoAdvance=true
   rule.waitUntil(12000){
    val node=rule.onAllNodesWithTag("sentence-6").fetchSemanticsNodes().firstOrNull()?:return@waitUntil false
    val b=node.boundsInRoot
    b.top>=viewport.top+usable*.2f-3&&b.bottom<=viewport.top+usable*.8f+3
   }
   val recenteredCard=rule.onNodeWithTag("sentence-6").fetchSemanticsNode().boundsInRoot
   assertTrue("Recentered sentence must leave room above",recenteredCard.top>=viewport.top+usable*.2f-3)
   assertTrue("Recentered sentence must leave room below",recenteredCard.bottom<=viewport.top+usable*.8f+3)
  } finally {rule.mainClock.autoAdvance=true;rule.runOnUiThread {model.back();model.updateLoopMode(PracticeLoop.OFF)}}
 }
 @Test fun homePlayerRetainsTaskAndReturnsToTheSameSentence(){
  val model=(rule.activity.application as PracticeApplication).model
  try {
   showCourse("epfQlb_Tgco");rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
   rule.waitUntil(15000){model.readingLesson?.course?.id=="epfQlb_Tgco"}
   rule.runOnUiThread {model.updateLoopMode(PracticeLoop.ALL_COURSES);model.updateDrill(true);model.start(3,playWhenReady=false);model.leaveReading()}
   rule.waitForIdle()
   rule.onNodeWithTag("home-player-course").assertIsDisplayed()
   rule.onNodeWithContentDescription("播放").assertIsDisplayed()
   rule.runOnIdle {assertTrue(model.playback.paused);assertNull(model.readingLesson);assertEquals(3,model.playback.selected)}
   rule.onNodeWithContentDescription("下一句").performClick()
   rule.runOnIdle {assertEquals(4,model.playback.selected);assertTrue(model.playback.paused)}
   screenshot("home-player")
   rule.onNodeWithTag("home-player-course").performClick()
   rule.waitUntil(10000){model.readingLesson!=null}
   rule.runOnIdle {assertEquals(4,model.playback.selected);assertTrue(model.playback.paused);assertTrue(model.drill)}
   rule.onNodeWithTag("home-player-course").assertDoesNotExist()
  }finally{rule.runOnUiThread {model.back();model.updateLoopMode(PracticeLoop.OFF)}}
 }
 @Test fun inlineLoopChoicesKeepTransportAnchoredAndBackClosesOnlyChoices(){
  val model=(rule.activity.application as PracticeApplication).model
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun scale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(15)}
  fun player()=rule.onNodeWithTag("player-surface").fetchSemanticsNode().boundsInRoot
  try {
   scale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("4dXbgvm4_7g");rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   rule.waitUntil(15000){model.readingLesson!=null}
   rule.runOnUiThread {model.start(0,playWhenReady=false)}
   rule.waitForIdle()
   val initial=player()
   rule.mainClock.autoAdvance=false
   rule.onNodeWithTag("loop-setting").performClick()
   repeat(8){frame();assertEquals(initial.top,player().top,.5f)}
   // Reverse while the spring is still settling, then reopen and select.
   rule.onNodeWithTag("loop-setting").performClick()
   repeat(8){frame();assertEquals(initial.top,player().top,.5f)}
   rule.onNodeWithTag("loop-setting").performClick();repeat(80){frame()}
   val options=PracticeLoop.entries.map {rule.onNodeWithTag("loop-${it.name}").fetchSemanticsNode().boundsInRoot}
   options.zipWithNext().forEach {(left,right)->assertEquals(left.top,right.top,.5f);assertTrue(left.right<=right.left+.5f)}
   screenshot("dock-inline-loop-choices")
   rule.onNodeWithTag("loop-ALL_COURSES").performClick();repeat(80){frame()}
   rule.onNodeWithTag("loop-choices").assertDoesNotExist()
   rule.runOnIdle {assertEquals(PracticeLoop.ALL_COURSES,model.loopMode);assertTrue(model.playback.paused)}
   assertEquals(initial.top,player().top,.5f)
   rule.mainClock.autoAdvance=true
   rule.onNodeWithTag("loop-setting").performClick();rule.waitForIdle()
   rule.runOnUiThread {rule.activity.onBackPressedDispatcher.onBackPressed()};rule.waitForIdle()
   rule.onNodeWithTag("loop-choices").assertDoesNotExist()
   rule.runOnIdle {assertNotNull(model.readingLesson)}
   rule.runOnUiThread {model.leaveReading()};rule.waitForIdle()
   val home=player()
   assertEquals(initial.top,home.top,.5f);assertEquals(initial.height,home.height,.5f)
   rule.onNodeWithTag("home-player-course").assertIsDisplayed()
   screenshot("dock-home-compact")
  }finally{rule.mainClock.autoAdvance=true;rule.runOnUiThread {model.back();model.updateLoopMode(PracticeLoop.OFF)};scale("0")}
 }
 @Test fun longPressChangesCourseWithoutMovingTheTransportOrStartingPausedAudio(){
  val model=(rule.activity.application as PracticeApplication).model
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun scale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  try {
   scale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("epfQlb_Tgco");rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
   rule.waitUntil(15000){model.opened?.course?.id=="epfQlb_Tgco"}
   rule.runOnUiThread {model.updateLoopMode(PracticeLoop.ALL_COURSES);model.updateDrill(true);model.updateRepeatCount(2);model.start(model.opened!!.lesson.groups.lastIndex,playWhenReady=false)}
   rule.waitForIdle()
   val player=rule.onNodeWithTag("player-surface").fetchSemanticsNode().boundsInRoot
   rule.onNodeWithContentDescription("下一句").performTouchInput {down(center);advanceEventTime(600);up()}
   rule.waitUntil(45000){model.opened?.course?.id=="4dXbgvm4_7g"&&!model.courseChanging}
   rule.waitForIdle()
   rule.runOnIdle {assertEquals(0,model.playback.selected);assertTrue(model.playback.paused);assertTrue(model.drill);assertEquals(2,model.repeatCount);assertNotNull(model.readingLesson)}
   val after=rule.onNodeWithTag("player-surface").fetchSemanticsNode().boundsInRoot
   assertEquals(player.top,after.top,.5f);assertEquals(player.height,after.height,.5f)
   val list=rule.onNodeWithTag("dialogue-list").fetchSemanticsNode().config
   assertEquals(0,list[ReadingFirstItemKey])
   screenshot("playlist-course-handoff")
   rule.onNodeWithTag("loop-setting").performClick()
   rule.onNodeWithTag("loop-ALL_COURSES").assertExists()
   screenshot("playlist-loop-options")
  }finally{rule.runOnUiThread {model.back();model.updateLoopMode(PracticeLoop.OFF);model.updateRepeatCount(3)};scale("0")}
 }
 @Test fun bundledLessonPlaysAndSettingsRemainNative(){
  val icon=rule.activity.packageManager.getApplicationIcon(rule.activity.applicationInfo)
  val bitmap=android.graphics.Bitmap.createBitmap(384,384,android.graphics.Bitmap.Config.ARGB_8888)
  icon.setBounds(0,0,384,384);icon.draw(android.graphics.Canvas(bitmap));saveImage("launcher-icon",bitmap)
  showCourse("4dXbgvm4_7g")
  rule.waitUntil(10000){rule.onAllNodesWithTag("cover-ready-4dXbgvm4_7g",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
  screenshot("home")
  showCourse("4dXbgvm4_7g")
  rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
  rule.waitUntil(10000){rule.onAllNodesWithTag("lesson").fetchSemanticsNodes().isNotEmpty()}
  // Audio uses real time; freeze Compose's test clock to avoid waiting until
  // all continuously updated playback frames settle (which means clip end).
  rule.mainClock.autoAdvance=false
  rule.onNodeWithTag("sentence-0").performClick()
  rule.mainClock.advanceTimeBy(32)
  val model=(rule.activity.application as PracticeApplication).model
  rule.waitUntil(10000){model.playback.running&&model.playback.progress>.05f&&model.playback.progress<.8f}
  rule.mainClock.advanceTimeBy(32)
  rule.onNodeWithContentDescription("暂停").performClick()
  rule.mainClock.advanceTimeBy(32)
  rule.mainClock.autoAdvance=true
  rule.runOnIdle {assertTrue(model.playback.paused);assertFalse(model.translation)}
  rule.onNodeWithContentDescription("上一句").performClick()
  rule.runOnIdle {assertEquals(0,model.playback.selected)}
  val target=rule.onNodeWithContentDescription("播放").fetchSemanticsNode().boundsInRoot
  val density=rule.activity.resources.displayMetrics.density
  assertTrue(target.width/density>=47.9f);assertTrue(target.height/density>=47.9f)
  screenshot("lesson")
  rule.onNodeWithTag("mode-toggle").performClick()
  rule.runOnIdle {assertTrue(model.drill);assertTrue(model.playback.paused)}
  rule.mainClock.autoAdvance=false
  rule.runOnUiThread {model.toggle()}
  rule.waitUntil(10000){model.playback.progress>.1f&&model.playback.progress<.8f}
  rule.runOnUiThread {model.pause()}
  rule.mainClock.advanceTimeBy(32);rule.mainClock.autoAdvance=true
  val retainedProgress=model.playback.progress
  rule.onNodeWithContentDescription("练习设置").performClick()
  rule.onNodeWithTag("more-settings").assertExists()
  rule.onNodeWithTag("repeat-setting").performClick()
  rule.onNodeWithTag("repeat-2").performClick()
  rule.runOnIdle {assertEquals(2,model.repeatCount);assertEquals(2,model.playback.total);assertTrue(model.playback.paused);assertEquals(retainedProgress,model.playback.progress,.0001f)}
  rule.onNodeWithTag("repeat-setting").performClick()
  rule.onNodeWithTag("repeat-5").performClick()
  rule.runOnIdle {assertEquals(5,model.repeatCount);assertEquals(5,model.playback.total);assertTrue(model.playback.paused);assertEquals(retainedProgress,model.playback.progress,.0001f);model.updateRepeatCount(3)}
  rule.onNodeWithTag("more-settings").performScrollTo().performClick()
  rule.onNodeWithTag("inline-preferences").assertExists()
  rule.onNodeWithTag("appearance-setting").performScrollTo().performClick()
  rule.onNodeWithText("减少透明效果").performScrollTo().performClick()
  rule.runOnIdle {assertTrue(model.reduceTransparency)}
  rule.onNodeWithText("增强对比度").performScrollTo().performClick()
  rule.runOnIdle {assertTrue(model.enhanceContrast)}
  rule.onNodeWithText("增强对比度").performScrollTo().performClick()
  rule.onNodeWithText("减少透明效果").performScrollTo().performClick()
  rule.runOnIdle {assertFalse(model.reduceTransparency);assertFalse(model.enhanceContrast)}
  rule.onNodeWithTag("appearance-setting").performScrollTo().performClick()
  screenshot("settings")
  rule.onNodeWithText("中文翻译").assertDoesNotExist()
  rule.onNodeWithContentDescription("关闭设置").performClick()
  rule.onNodeWithTag("translation-quick").performClick()
  rule.runOnIdle {assertTrue(model.translation);model.updateTranslation(false)}
  rule.waitForIdle()
  rule.runOnIdle {model.notify("媒体音量已静音")}
  rule.onNodeWithTag("notice").assertExists()
  screenshot("notice")
  rule.runOnIdle {model.consumeMessage()}
  rule.runOnUiThread {
   val back=rule.activity.onBackPressedDispatcher
   back.dispatchOnBackStarted(androidx.activity.BackEventCompat(0f,200f,0f,androidx.activity.BackEventCompat.EDGE_LEFT))
   back.dispatchOnBackProgressed(androidx.activity.BackEventCompat(60f,200f,.4f,androidx.activity.BackEventCompat.EDGE_LEFT))
   back.dispatchOnBackCancelled()
  }
  rule.waitForIdle()
  rule.runOnIdle {assertNotNull(model.opened)}
  rule.onNodeWithTag("dialogue-list").performScrollToIndex(0)
  rule.onNodeWithContentDescription("返回课程").performClick()
  rule.waitUntil(5000){rule.onAllNodesWithTag("library").fetchSemanticsNodes().isNotEmpty()}
 }
 @Test fun recordsSwipeAndPredictiveBackFollowTheGestureWithoutExtraControls(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun scale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(12)}
  try {
   scale("1");rule.activityRule.scenario.recreate();rule.mainClock.autoAdvance=false
   rule.onNodeWithContentDescription("更新课程").assertDoesNotExist()
   rule.onNodeWithContentDescription("学习记录").performClick()
   val positions=mutableListOf<Float>()
   repeat(85){frame();positions.add(rule.onNodeWithTag("records-space",useUnmergedTree=true).fetchSemanticsNode().config[RecordsProgressKey]);if(it==5)screenshot("study-enter-mid")}
   assertTrue(positions.any {it>.05f&&it<.95f});assertEquals(1f,positions.last(),.001f)
   listOf("上个月","下个月","前一天","后一天").forEach {rule.onNodeWithContentDescription(it).assertDoesNotExist()}
   rule.onNodeWithText("少").assertDoesNotExist();rule.onNodeWithText("多").assertDoesNotExist()
   val today=java.time.LocalDate.now()
   fun reveal(tag: String){rule.mainClock.autoAdvance=true;rule.onNodeWithTag(tag).performScrollTo();rule.waitForIdle();rule.mainClock.autoAdvance=false}
   reveal("study-days")
   rule.onNodeWithTag("study-days").performTouchInput {swipeRight(durationMillis=450)};repeat(85){frame()}
   assertEquals(today.minusDays(1).toString(),rule.onNodeWithTag("study-days").fetchSemanticsNode().config[StudySelectedDayKey])
   reveal("study-window")
   rule.onNodeWithTag("study-window").performTouchInput {swipeRight(durationMillis=450)};repeat(100){frame()}
   assertEquals(java.time.YearMonth.from(today).minusMonths(1).toString(),rule.onNodeWithTag("study-window").fetchSemanticsNode().config[StudyWindowKey])
   rule.onNodeWithTag("study-window").performTouchInput {swipeLeft(durationMillis=450)};repeat(100){frame()}
   assertEquals(java.time.YearMonth.from(today).toString(),rule.onNodeWithTag("study-window").fetchSemanticsNode().config[StudyWindowKey])
   rule.onNodeWithTag("study-window").performTouchInput {swipeRight(durationMillis=300)};repeat(8){frame()}
   rule.onNodeWithTag("study-window").performTouchInput {swipeLeft(durationMillis=300)};repeat(100){frame()}
   assertEquals(java.time.YearMonth.from(today).toString(),rule.onNodeWithTag("study-window").fetchSemanticsNode().config[StudyWindowKey])
   val currentMonth=java.time.YearMonth.from(today)
   val firstDate=currentMonth.atDay(1)
   val firstCol=firstDate.dayOfWeek.value-1
   val monthRows=(firstCol+currentMonth.lengthOfMonth()+6)/7
   reveal("study-heatmap")
   val heatBounds=rule.onNodeWithTag("study-heatmap").fetchSemanticsNode().boundsInRoot
   rule.onNodeWithTag("study-heatmap").performTouchInput {click(androidx.compose.ui.geometry.Offset(heatBounds.width/7f*(firstCol+.5f),heatBounds.height/monthRows*.5f))};repeat(100){frame()}
   assertEquals(firstDate.toString(),rule.onNodeWithTag("study-days").fetchSemanticsNode().config[StudySelectedDayKey])
   reveal("study-days")
   rule.onNodeWithTag("study-days").performTouchInput {swipeRight(durationMillis=450)};repeat(100){frame()}
   assertEquals(firstDate.minusDays(1).toString(),rule.onNodeWithTag("study-days").fetchSemanticsNode().config[StudySelectedDayKey])
   assertEquals(currentMonth.minusMonths(1).toString(),rule.onNodeWithTag("study-window").fetchSemanticsNode().config[StudyWindowKey])
   rule.onNodeWithTag("study-days").performTouchInput {swipeLeft(durationMillis=450)};repeat(100){frame()}
   assertEquals(firstDate.toString(),rule.onNodeWithTag("study-days").fetchSemanticsNode().config[StudySelectedDayKey])
   assertEquals(currentMonth.toString(),rule.onNodeWithTag("study-window").fetchSemanticsNode().config[StudyWindowKey])
   val back=rule.activity.onBackPressedDispatcher
   rule.runOnUiThread {back.dispatchOnBackStarted(androidx.activity.BackEventCompat(0f,200f,0f,androidx.activity.BackEventCompat.EDGE_LEFT));back.dispatchOnBackProgressed(androidx.activity.BackEventCompat(60f,200f,.45f,androidx.activity.BackEventCompat.EDGE_LEFT))}
   repeat(5){frame()}
   val dragged=rule.onNodeWithTag("records-space",useUnmergedTree=true).fetchSemanticsNode().config[RecordsProgressKey]
   assertTrue(dragged>.4f&&dragged<.7f)
   rule.runOnUiThread {back.dispatchOnBackCancelled()};repeat(85){frame()}
   assertEquals(1f,rule.onNodeWithTag("records-space",useUnmergedTree=true).fetchSemanticsNode().config[RecordsProgressKey],.001f)
   screenshot("study-records-minimal")
   rule.onNodeWithContentDescription("返回课程").performClick()
   var landed=false
   repeat(100){if(!landed){frame();landed=rule.onAllNodesWithTag("utility-records").fetchSemanticsNodes().isEmpty()}}
   assertTrue(landed)
   showCourse("4dXbgvm4_7g")
   rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   repeat(100){frame()}
   rule.onNodeWithTag("lesson").assertExists()
  } finally {rule.mainClock.autoAdvance=true;scale("0")}
 }
 @Test fun pullRefreshRequiresReleasePastTheThreshold(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.waitUntil(20000){!model.syncing}
  rule.mainClock.autoAdvance=false
  val root=rule.onNodeWithTag("library-refresh")
  val density=rule.activity.resources.displayMetrics.density
  var sawSync=false
  lateinit var watch: kotlinx.coroutines.Job
  rule.runOnUiThread {watch=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {androidx.compose.runtime.snapshotFlow {model.syncing}.collect {if(it)sawSync=true}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(12)}
  try {
   root.performTouchInput {down(androidx.compose.ui.geometry.Offset(center.x,20*density));moveTo(androidx.compose.ui.geometry.Offset(center.x,50*density),delayMillis=64)}
   repeat(5){frame()}
   assertFalse(model.syncing);assertTrue(root.fetchSemanticsNode().config[LibraryPullKey]<1f)
   root.performTouchInput {up()};repeat(8){frame()}
   val rebound=root.fetchSemanticsNode().config[LibraryPullKey]
   root.performTouchInput {down(androidx.compose.ui.geometry.Offset(center.x,20*density));moveTo(androidx.compose.ui.geometry.Offset(center.x,50*density),delayMillis=64)}
   repeat(3){frame()}
   assertTrue("A new drag interrupts rebound from its current position",root.fetchSemanticsNode().config[LibraryPullKey]>rebound)
   root.performTouchInput {up()};repeat(60){frame()};assertFalse(sawSync)
   root.performTouchInput {down(androidx.compose.ui.geometry.Offset(center.x,20*density));moveTo(androidx.compose.ui.geometry.Offset(center.x,340*density),delayMillis=200)}
   repeat(5){frame()}
   assertTrue(root.fetchSemanticsNode().config[LibraryPullKey]>=1f);assertFalse(model.syncing)
   root.performTouchInput {up()}
   rule.waitUntil(5000){sawSync}
   rule.waitUntil(20000){!model.syncing}
   assertEquals("已是最新",model.message)
   var settled=false
   for(i in 0 until 120){frame();if(root.fetchSemanticsNode().config[LibraryPullKey]<.01f){settled=true;break}}
   assertTrue("Refresh completes its check and spring return; fraction=${root.fetchSemanticsNode().config[LibraryPullKey]}",settled)
  } finally {rule.runOnUiThread {watch.cancel()};rule.mainClock.autoAdvance=true}
 }
 @Test fun effectiveStudyAccumulatesInBackgroundAndPersistsAcrossDatabaseReads(){
  val model=(rule.activity.application as PracticeApplication).model
  val context=rule.activity.applicationContext
  val main=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
  val audio=context.getSystemService(android.media.AudioManager::class.java)
  audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,5,0)
  showCourse("4dXbgvm4_7g")
  rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
  rule.waitUntil(10000){rule.onAllNodesWithTag("lesson").fetchSemanticsNodes().isNotEmpty()}
  rule.mainClock.autoAdvance=false
  val course=model.opened!!.course.id
  var baseline=0L
  rule.runOnUiThread {baseline=model.studySnapshot().filter {it.course==course}.sumOf {it.audioMs};model.updateLoopMode(PracticeLoop.SENTENCE);model.updateShadow(false);model.start(0)}
  rule.waitUntil(10000){model.playback.progress>.05f}
  val store=StudyStore(context)
  try {
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
   var measured=baseline
   var nextSample=0L
   try {rule.waitUntil(100000){
    val now=android.os.SystemClock.elapsedRealtime()
    if(now>=nextSample){nextSample=now+500
     main.runOnMainSync {measured=model.studySnapshot().filter {it.course==course}.sumOf {it.audioMs}}
    }
    measured>=baseline+61000
   }
   } catch(error: androidx.compose.ui.test.ComposeTimeoutException) {throw AssertionError("Audible delta=${measured-baseline} ms; running=${model.playback.running}; paused=${model.playback.paused}; waiting=${model.playback.waiting}; progress=${model.playback.progress}",error)}
   var captured=emptyList<StudyDay>()
   main.runOnMainSync {model.pause();captured=model.studySnapshot().filter {it.course==course};assertTrue(captured.any {it.effectiveMs>=60000})}
   rule.waitUntil(5000){store.read().filter {it.course==course}==captured}
  } finally {
   store.close();rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
   rule.runOnUiThread {model.updateLoopMode(PracticeLoop.OFF);model.back()}
   rule.mainClock.advanceTimeBy(32);rule.mainClock.autoAdvance=true
  }
  // Returning preserves the course's scrolled library position. Reveal the
  // header explicitly before opening records, as a user would scroll to it.
  rule.onNodeWithTag("library").performScrollToIndex(0)
  rule.onNodeWithContentDescription("学习记录").performClick()
  rule.onNodeWithText("Jaafar Jackson").assertExists()
  screenshot("study-records-effective")
  rule.onNodeWithContentDescription("返回课程").performClick()
 }
 @Test fun wholeLessonLoopAndLearningRecordsUseActualAudioOnly(){
  val model=(rule.activity.application as PracticeApplication).model
  val context=rule.activity
  val audio=context.getSystemService(android.media.AudioManager::class.java)
  audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,5,0)
  rule.runOnUiThread {model.updateLoopMode(PracticeLoop.OFF);model.updateShadow(false)}
  rule.onNodeWithContentDescription("学习记录").performClick()
  rule.onNodeWithTag("utility-records").assertExists()
  rule.onNodeWithTag("study-heatmap").assertExists()
  rule.onAllNodesWithTag("course-4dXbgvm4_7g").assertCountEquals(0)
  rule.onNodeWithTag("utility-records").performTouchInput {click(androidx.compose.ui.geometry.Offset(center.x,100f))}
  rule.runOnIdle {assertNull(model.opened)}
  screenshot("study-records")
  rule.onNodeWithContentDescription("学习设置").performClick()
  rule.onNodeWithTag("inline-preferences").assertExists()
  rule.onNodeWithText("有效学习").assertDoesNotExist()
  rule.onNodeWithContentDescription("关闭设置").performClick()
  rule.onNodeWithTag("utility-records").assertExists()
  rule.onNodeWithContentDescription("返回课程").performClick()
  rule.waitUntil(5000){rule.onAllNodesWithTag("utility-records").fetchSemanticsNodes().isEmpty()}
  showCourse("epfQlb_Tgco")
  rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
  rule.waitUntil(10000){rule.onAllNodesWithTag("lesson").fetchSemanticsNodes().isNotEmpty()}
  rule.mainClock.autoAdvance=false
  val course=model.opened!!.course.id
  var before=0L
  rule.runOnUiThread {before=model.studySnapshot().filter {it.course==course}.sumOf {it.audioMs};model.start(model.opened!!.lesson.groups.lastIndex)}
  rule.waitUntil(10000){model.playback.progress>.1f}
  rule.runOnUiThread {model.updateLoopMode(PracticeLoop.LESSON)}
  rule.waitUntil(10000){model.playback.selected==0&&model.playback.running}
  var heard=0L
  rule.runOnUiThread {model.pause();heard=model.studySnapshot().filter {it.course==course}.sumOf {it.audioMs};assertTrue(heard>before);assertTrue(heard-before<10000)}
  Thread.sleep(1000)
  rule.runOnUiThread {
   assertEquals(heard,model.studySnapshot().filter {it.course==course}.sumOf {it.audioMs})
   model.seekMedia(model.mediaDurationMs/2)
   assertEquals(heard,model.studySnapshot().filter {it.course==course}.sumOf {it.audioMs})
   model.updateLoopMode(PracticeLoop.OFF);model.updateDrill(true);model.updateRepeatCount(2);model.updateLoopMode(PracticeLoop.LESSON);model.start(model.opened!!.lesson.groups.lastIndex)
  }
  rule.waitUntil(15000){model.playback.selected==0&&model.playback.running}
  rule.runOnUiThread {model.stop();model.updateLoopMode(PracticeLoop.OFF);model.updateRepeatCount(3)}
  rule.mainClock.advanceTimeBy(32);rule.mainClock.autoAdvance=true
 }
 @Test fun continuousOriginalCrossesBoundariesWithoutReloadingOrChangingCardHeight(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.runOnIdle {model.updateLoopMode(PracticeLoop.OFF);model.updateShadow(false);model.updateCues(true);model.updateTranslation(false)}
  rule.waitUntil(20000){!model.syncing}
  // Updated dialogue is downloaded as a course, rather than inflating the APK.
  showCourse("epfQlb_Tgco")
  rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
  rule.waitUntil(20000){model.opened!=null}
  rule.mainClock.autoAdvance=false
  try {
   rule.runOnUiThread {model.start(0)}
   rule.waitUntil(10000){model.playback.progress>.05f}
   rule.runOnUiThread {model.pause()}
   repeat(25){rule.mainClock.advanceTimeByFrame()}
   assertTrue(model.usesContinuousAudio)
   val load=model.audioLoadCount
   val lesson=model.opened!!.lesson
   val duration=lesson.continuous!!.duration
   assertEquals((duration*1000).toLong(),model.mediaDurationMs)
   val firstHeight=rule.onNodeWithTag("sentence-0").fetchSemanticsNode().boundsInRoot.height
   val secondHeight=rule.onNodeWithTag("sentence-1").fetchSemanticsNode().boundsInRoot.height
   val boundary=((lesson.groups[1].start-lesson.continuous!!.sourceStart)*1000).toLong()
   rule.runOnUiThread {model.seekMedia(boundary-120);model.toggle()}
   rule.waitUntil(5000){model.playback.selected==1}
   rule.runOnUiThread {model.pause()}
   repeat(30){rule.mainClock.advanceTimeByFrame()}
   assertFalse(model.playback.waiting)
   assertEquals("Crossing a sentence must not prepare a new audio file",load,model.audioLoadCount)
   if(lesson.groups[0].cues.isNotEmpty()){
    assertTrue("Inactive sentence must collapse cues without leaving blank height",rule.onNodeWithTag("sentence-0").fetchSemanticsNode().boundsInRoot.height<firstHeight-.5f)
   }
   val target=model.mediaDurationMs/2
   rule.runOnUiThread {model.seekMedia(target)}
   rule.waitUntil(5000){model.playback.paused&&kotlin.math.abs(model.mediaPositionMs-target)<50}
   assertEquals(load,model.audioLoadCount)
   rule.runOnUiThread {model.updateShadow(true)}
   assertFalse(model.usesContinuousAudio);assertTrue(model.playback.paused)
   rule.runOnUiThread {model.updateShadow(false)}
   assertTrue(model.usesContinuousAudio);assertTrue(model.playback.paused)
   val last=lesson.groups.lastIndex
   rule.runOnUiThread {model.updateLoopMode(PracticeLoop.LESSON);model.start(last)}
   rule.waitUntil(5000){model.playback.selected==last&&model.playback.progress>.05f}
   val cycleLoad=model.audioLoadCount
   rule.waitUntil(5000){model.playback.selected==0&&model.playback.running}
   assertEquals("A continuous episode loop reuses its prepared stream",cycleLoad,model.audioLoadCount)
   assertFalse(model.playback.waiting)
   rule.runOnUiThread {model.pause()}
  }finally {
   rule.runOnUiThread {model.stop();model.updateLoopMode(PracticeLoop.OFF);model.updateShadow(false)}
   rule.mainClock.autoAdvance=true
  }
 }
 @Test fun originalLoopsCurrentSentenceThenContinuesToTheEnd(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.runOnIdle {model.updateShadow(false);model.updateLoop(true)}
  showCourse("epfQlb_Tgco")
  rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
  rule.waitUntil(10000){rule.onAllNodesWithTag("lesson").fetchSemanticsNodes().isNotEmpty()}
  rule.mainClock.autoAdvance=false
  rule.runOnUiThread {model.start(0)}
  // The first original clip is short: observe the wait and restart of group 0.
  rule.waitUntil(10000){model.playback.waiting}
  rule.waitUntil(5000){model.playback.running&&!model.playback.waiting&&model.playback.progress>.05f}
  assertEquals(0,model.playback.selected)
  rule.runOnUiThread {model.updateLoop(false)}
  rule.waitUntil(10000){model.playback.selected==1}
  // Starting at the penultimate sentence must reach the last and finish.
  val last=model.opened!!.lesson.groups.lastIndex
  rule.runOnUiThread {model.start(last-1)}
  rule.waitUntil(15000){model.playback.selected==last}
  rule.waitUntil(15000){!model.playback.running&&model.playback.progress==1f}
  rule.mainClock.advanceTimeBy(1000);rule.mainClock.autoAdvance=true
  screenshot("lesson-last")
  rule.runOnUiThread {rule.activity.onBackPressedDispatcher.onBackPressed()}
  rule.waitUntil(5000){rule.onAllNodesWithTag("library").fetchSemanticsNodes().isNotEmpty()}
 }
 @Test fun towerTitleKeepsItsLayoutAndDurationFollowsTheCover(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun scale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(15)}
  fun titleLines()=rule.onAllNodesWithTag("course-title-epfQlb_Tgco",useUnmergedTree=true).fetchSemanticsNodes().map {it.config[CourseTitleLineCountKey]}
  fun badgeValues()=rule.onAllNodesWithTag("cover-duration-epfQlb_Tgco",useUnmergedTree=true).fetchSemanticsNodes().map {it.config[CoverBadgeOpacityKey]}
  try {
   rule.activity.getSharedPreferences("practice-native",0).edit().putInt("position.epfQlb_Tgco",0).commit()
   scale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("epfQlb_Tgco")
   rule.waitUntil(10000){rule.onAllNodesWithTag("cover-ready-epfQlb_Tgco",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
   val model=(rule.activity.application as PracticeApplication).model
   assertTrue(titleLines().all {it==1})
   assertTrue(badgeValues().all {it==1f})
   rule.mainClock.autoAdvance=false
   showCourse("epfQlb_Tgco")
   rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
   rule.waitUntil(10000){model.opened?.course?.id=="epfQlb_Tgco"}
   var enteringIntermediate=false
   repeat(60){
    frame()
    assertTrue("Tower Bridge must not reflow or reveal one word first",titleLines().all {it==1})
    if(badgeValues().any {it>.05f&&it<.95f})enteringIntermediate=true
   }
   assertTrue("Duration must fade with the entering cover",enteringIntermediate)
   assertTrue(badgeValues().all {it==0f})
   rule.runOnUiThread {rule.activity.onBackPressedDispatcher.onBackPressed()}
   var returningIntermediate=false
   repeat(60){
    frame()
    assertTrue("Returning title must retain its line layout",titleLines().all {it==1})
    if(badgeValues().any {it>.05f&&it<.95f})returningIntermediate=true
   }
   assertTrue("Duration must emerge before the return handoff",returningIntermediate)
   assertTrue(badgeValues().all {it==1f})
   screenshot("tower-return-settled")
  } finally {rule.mainClock.autoAdvance=true;scale("0")}
 }
 @Test fun transportShowsTaskProgressAndHidesSingleSentenceAndLoopProgress(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.runOnUiThread {model.updateLoop(false);model.updateShadow(false)}
  showCourse("epfQlb_Tgco")
  rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
  rule.waitUntil(10000){model.opened!=null}
  rule.mainClock.autoAdvance=false
  rule.runOnUiThread {model.start(0)}
  rule.waitUntil(10000){model.playback.progress>.1f&&model.playback.progress<.8f}
  assertNotNull(model.playback.taskProgress)
  assertTrue(model.playback.taskProgress!!<model.playback.progress)
  rule.waitUntil(10000){model.playback.selected==1}
  assertTrue("Task progress must survive the audio clip boundary",model.playback.taskProgress!!>.02f)
  rule.runOnUiThread {model.pause()}
  rule.mainClock.advanceTimeBy(1000)
  val surface=rule.onNodeWithTag("player-surface",useUnmergedTree=true)
  surface.assert(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
  rule.runOnUiThread {model.start(0,false);model.pause()}
  rule.mainClock.advanceTimeBy(1000)
  assertNull(model.playback.taskProgress)
  surface.assert(SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
  rule.runOnUiThread {model.start(0);model.updateLoop(true);model.pause()}
  rule.mainClock.advanceTimeBy(1000)
  assertNull(model.playback.taskProgress)
  surface.assert(SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
  rule.runOnUiThread {model.updateLoop(false);model.back()}
  rule.mainClock.advanceTimeBy(1000);rule.mainClock.autoAdvance=true
 }
 @Test fun courseContainerExpandsAndInterruptedBackRestoresIt(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun animationScale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frames(ms: Long){repeat((ms/16).toInt()){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(20)}}
  try {
   animationScale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("4dXbgvm4_7g")
   rule.waitUntil(10000){rule.onAllNodesWithTag("cover-ready-4dXbgvm4_7g",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
   val course=rule.onNodeWithTag("course-4dXbgvm4_7g").fetchSemanticsNode().boundsInRoot
   rule.mainClock.autoAdvance=false
   showCourse("4dXbgvm4_7g")
   rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   val model=(rule.activity.application as PracticeApplication).model
   rule.waitUntil(10000){model.opened!=null}
   rule.waitForIdle();rule.mainClock.advanceTimeByFrame();rule.waitForIdle()
   frames(160)
   screenshot("course-expand-mid")
   val middle=rule.onNodeWithTag("lesson").fetchSemanticsNode().boundsInRoot
   assertTrue("The course surface must expand beyond the source row",middle.height>course.height)
   frames(1000)
   val expanded=rule.onNodeWithTag("lesson").fetchSemanticsNode().boundsInRoot
   assertTrue("The container must keep growing through the transition",expanded.height>=middle.height)
   rule.runOnUiThread {
    val back=rule.activity.onBackPressedDispatcher
    back.dispatchOnBackStarted(androidx.activity.BackEventCompat(0f,200f,0f,androidx.activity.BackEventCompat.EDGE_LEFT))
    back.dispatchOnBackProgressed(androidx.activity.BackEventCompat(100f,200f,.55f,androidx.activity.BackEventCompat.EDGE_LEFT))
   }
   frames(160)
   screenshot("course-gesture-mid")
   val gestureBounds=rule.onNodeWithTag("lesson").fetchSemanticsNode().boundsInRoot
   assertTrue("The gesture must move the course surface before release",gestureBounds.height<expanded.height)
   val expected=expanded.height+(course.height-expanded.height)*.55f
   assertEquals("Gesture progress must directly control the container geometry",expected,gestureBounds.height,20f)
   rule.runOnUiThread {rule.activity.onBackPressedDispatcher.dispatchOnBackCancelled()}
   frames(32)
   rule.runOnUiThread {
    val back=rule.activity.onBackPressedDispatcher
    back.dispatchOnBackStarted(androidx.activity.BackEventCompat(0f,200f,0f,androidx.activity.BackEventCompat.EDGE_LEFT))
    back.dispatchOnBackProgressed(androidx.activity.BackEventCompat(80f,200f,.25f,androidx.activity.BackEventCompat.EDGE_LEFT))
   }
   frames(80)
   screenshot("course-gesture-regrab")
   rule.runOnUiThread {rule.activity.onBackPressedDispatcher.dispatchOnBackCancelled()}
   frames(1000)
   assertNotNull(model.opened)
   val restored=rule.onNodeWithTag("lesson").fetchSemanticsNode().boundsInRoot
   assertEquals("Cancelled gestures must restore the full reading surface",expanded.height,restored.height,2f)
   rule.runOnUiThread {rule.activity.onBackPressedDispatcher.onBackPressed()}
   rule.waitForIdle();rule.mainClock.advanceTimeByFrame();rule.waitForIdle();frames(160)
   showCourse("epfQlb_Tgco")
   rule.waitUntil(10000){rule.onAllNodesWithTag("cover-ready-epfQlb_Tgco",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
   screenshot("course-return-mid")
   frames(1000)
   rule.onNodeWithTag("library").assertExists()
  } finally {rule.mainClock.autoAdvance=true;animationScale("0")}
 }
 @Test fun releasedBackGestureLandsWithoutATerminalHeightJump(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun animationScale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(10)}
  try {
   animationScale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("4dXbgvm4_7g")
   rule.waitUntil(10000){rule.onAllNodesWithTag("cover-ready-4dXbgvm4_7g",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
   val target=rule.onNodeWithTag("course-4dXbgvm4_7g",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
   showCourse("4dXbgvm4_7g")
   rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   rule.waitUntil(10000){rule.onAllNodesWithTag("lesson").fetchSemanticsNodes().isNotEmpty()}
   rule.waitForIdle();rule.mainClock.autoAdvance=false
   val model=(rule.activity.application as PracticeApplication).model
   rule.runOnUiThread {
    val back=rule.activity.onBackPressedDispatcher
    back.dispatchOnBackStarted(androidx.activity.BackEventCompat(0f,200f,0f,androidx.activity.BackEventCompat.EDGE_LEFT))
    back.dispatchOnBackProgressed(androidx.activity.BackEventCompat(160f,200f,.94f,androidx.activity.BackEventCompat.EDGE_LEFT))
   }
   repeat(12){frame()}
   var lastHeight=rule.onNodeWithTag("lesson").fetchSemanticsNode().boundsInRoot.height
   rule.runOnUiThread {rule.activity.onBackPressedDispatcher.onBackPressed()}
   var landingHeight: Float?=null
   val samples=mutableListOf(lastHeight)
   for(i in 0..120){
    frame()
    // AnimatedContent may retain an invisible outgoing layout after geometry finishes.
    // Choose the actual scene, not the audio model or that old hidden layout's size.
    if(!rule.onNodeWithTag("reading-space",useUnmergedTree=true).fetchSemanticsNode().config[ReadingSceneActiveKey]){
     landingHeight=rule.onNodeWithTag("course-4dXbgvm4_7g",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.height
     break
    }
    lastHeight=rule.onNodeWithTag("lesson").fetchSemanticsNode().boundsInRoot.height
    samples.add(lastHeight)
   }
   assertNotNull("A released back gesture must finish",landingHeight)
   val landed=landingHeight!!
   screenshot("course-gesture-landed")
   assertEquals("The final animation frame must land on the same height as the static card; tail=$samples",lastHeight,landed,1f)
   assertEquals("The resting card must retain its original height",target.height,landed,1f)
   repeat(12){frame()}
   assertNull("The completed visual return must close the old lesson",model.opened)
   assertEquals("No layout correction may resize the card after handoff",landed,rule.onNodeWithTag("course-4dXbgvm4_7g",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.height,1f)
  } finally {rule.mainClock.autoAdvance=true;animationScale("0")}
 }
 @Test fun homeAcceptsRealTouchAtTheFirstReturnHandoffFrame(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun scale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(10)}
  try {
   rule.activity.getSharedPreferences("practice-native",0).edit().putInt("position.epfQlb_Tgco",0).commit()
   scale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("4dXbgvm4_7g")
   showCourse("epfQlb_Tgco")
   rule.waitUntil(10000){rule.onAllNodesWithTag("cover-ready-epfQlb_Tgco",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
   val model=(rule.activity.application as PracticeApplication).model
   for(gesture in listOf(false,true))for(target in listOf("epfQlb_Tgco","4dXbgvm4_7g")){
    rule.mainClock.autoAdvance=true
    showCourse(target)
    val restingTarget=rule.onNodeWithTag("course-$target",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
    showCourse("epfQlb_Tgco")
    rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
    rule.waitUntil(10000){model.opened?.course?.id=="epfQlb_Tgco"}
    rule.waitForIdle()
    val origin=model.opened!!
    rule.mainClock.autoAdvance=false
    rule.runOnUiThread {
     val back=rule.activity.onBackPressedDispatcher
     if(gesture){
      back.dispatchOnBackStarted(androidx.activity.BackEventCompat(0f,200f,0f,androidx.activity.BackEventCompat.EDGE_LEFT))
      back.dispatchOnBackProgressed(androidx.activity.BackEventCompat(160f,200f,.94f,androidx.activity.BackEventCompat.EDGE_LEFT))
     }else model.back()
    }
    if(gesture){repeat(3){frame()};rule.runOnUiThread {rule.activity.onBackPressedDispatcher.onBackPressed()}}
    var touched=false
    for(i in 0..120){
     frame()
     val course=rule.onAllNodesWithTag("course-$target",useUnmergedTree=true).fetchSemanticsNodes().firstOrNull()?:continue
     val reading=rule.onNodeWithTag("reading-space",useUnmergedTree=true).fetchSemanticsNode().config[ReadingSceneActiveKey]
     val departing=rule.onAllNodesWithTag("lesson",useUnmergedTree=true).fetchSemanticsNodes().firstOrNull()
     if(!reading||departing!=null&&departing.boundsInRoot.height<=restingTarget.height+1f){
      // Inject an actual coordinate tap. Semantics performClick would bypass occlusion.
      val point=restingTarget.center
      val root=rule.onNodeWithTag("reading-space",useUnmergedTree=true)
      val rootBounds=root.fetchSemanticsNode().boundsInRoot
      root.performTouchInput {click(point-rootBounds.topLeft)}
      touched=true;break
     }
    }
    assertTrue("The return must reach its visual handoff",touched)
    try {rule.waitUntil(3000){model.loadingId==target||model.opened?.course?.id==target&&model.opened!==origin}}
    catch(e: androidx.compose.ui.test.ComposeTimeoutException){
     screenshot("home-touch-failed-${gesture}-${target}")
     throw AssertionError("gesture=$gesture target=$target current=${model.opened?.course?.id} loading=${model.loadingId} reading=${model.readingLesson?.course?.id} bounds=$restingTarget",e)
    }
    repeat(90){frame()}
    assertEquals("A tap at handoff must reopen the requested course",target,model.opened?.course?.id)
    assertNotSame("The old return must not retain or close the new session",origin,model.opened)
    rule.runOnUiThread {model.back()};repeat(90){frame()}
   }
  } finally {rule.mainClock.autoAdvance=true;scale("0")}
 }
 @Test fun finishingOldReturnPreservesPendingAndSameCourseReopen(){
  val model=(rule.activity.application as PracticeApplication).model
  showCourse("epfQlb_Tgco")
  rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
  rule.waitUntil(10000){model.opened?.course?.id=="epfQlb_Tgco"}
  val origin=model.opened!!
  rule.runOnUiThread {
   model.open(origin.course)
   model.finishBack(origin)
   assertEquals("Old return must preserve the pending request",origin.course.id,model.loadingId)
  }
  rule.waitUntil(10000){model.opened!=null&&model.opened!==origin}
  val reopened=model.opened!!
  rule.runOnIdle {
   model.finishBack(origin)
   assertSame("Equal course data must not make the new session count as the old one",reopened,model.opened)
   model.open(reopened.course)
  }
  rule.waitUntil(10000){model.opened!=null&&model.opened!==reopened}
  val newest=model.opened!!
  rule.runOnIdle {
   assertEquals("The regression must cover structurally equal course sessions",reopened,newest)
   model.finishBack(reopened)
   assertSame("Already-completed reopen must also survive old return cleanup",newest,model.opened)
   model.back()
  }
 }
 @Test fun restoredSentenceIsPresentFromFirstLayoutWithoutAnEntryScroll(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun scale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(10)}
  try {
   rule.activity.getSharedPreferences("practice-native",0).edit().putInt("position.4dXbgvm4_7g",2).commit()
   scale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("4dXbgvm4_7g")
   rule.waitUntil(10000){rule.onAllNodesWithTag("cover-ready-4dXbgvm4_7g",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
   rule.mainClock.autoAdvance=false
   showCourse("4dXbgvm4_7g")
   rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   val model=(rule.activity.application as PracticeApplication).model
   rule.waitUntil(10000){model.opened?.course?.id=="4dXbgvm4_7g"}
   var samples=0
   repeat(100){
    frame()
    val node=rule.onAllNodesWithTag("dialogue-list",useUnmergedTree=true).fetchSemanticsNodes().firstOrNull()
    if(node!=null){
     samples++
     assertEquals("The restored sentence must be first from the initial layout, not after entry",3,node.config[ReadingFirstItemKey])
     assertEquals("Entry must not animate a second scroll",0,node.config[ReadingFirstOffsetKey])
    }
   }
   assertTrue("The regression must sample entry and the settled reading page",samples>60)
   val last=model.opened!!.lesson.groups.lastIndex
   rule.runOnUiThread {model.start(last);model.pause()}
   repeat(100){frame()}
   rule.onNodeWithTag("sentence-$last").assertIsDisplayed()
   val followed=rule.onNodeWithTag("dialogue-list",useUnmergedTree=true).fetchSemanticsNode().config[ReadingFirstItemKey]
   assertTrue("Subsequent playback changes must still follow the new sentence",followed>3)
   rule.runOnUiThread {model.back()};repeat(90){frame()}
  } finally {rule.mainClock.autoAdvance=true;scale("0")}
 }
 @Test fun playerModeRollsDownAndSettingsPressDoesNotPaintAGrayRow(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun scale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(15)}
  try {
   scale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("4dXbgvm4_7g")
   rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   rule.waitUntil(10000){rule.onAllNodesWithTag("lesson").fetchSemanticsNodes().isNotEmpty()}
   rule.waitForIdle();rule.mainClock.autoAdvance=false
   val model=(rule.activity.application as PracticeApplication).model
   val mode=rule.onNodeWithTag("mode-toggle",useUnmergedTree=true)
   val bounds=mode.fetchSemanticsNode().boundsInRoot
   assertTrue(bounds.height/rule.activity.resources.displayMetrics.density>=47.9f)
   rule.onAllNodesWithTag("mode-original").assertCountEquals(0)
   mode.performClick();repeat(4){frame()}
   val middle=mode.fetchSemanticsNode().config[ModeRollPositionKey]
   assertTrue(model.drill);assertTrue("The roller must pass through intermediate positions",middle>0f&&middle<1f)
   screenshot("player-mode-mid")
   mode.performClick()
   var previous=middle
   repeat(80){frame();val position=mode.fetchSemanticsNode().config[ModeRollPositionKey];assertTrue("Repeated taps must keep rolling down without a reset",position>=previous-.002f);previous=position}
   assertFalse(model.drill);assertEquals(2f,previous,.002f)
   screenshot("player-mode-original")
   val row=rule.onNodeWithTag("loop-setting",useUnmergedTree=true)
   val before=row.captureToImage().toPixelMap()
   row.performTouchInput {down(androidx.compose.ui.geometry.Offset(10f,center.y))};repeat(15){frame()}
   val during=row.captureToImage().toPixelMap()
   for(x in listOf(4,10,20)){
    val y=4
    val a=before[x,y];val b=during[x,y]
    assertEquals("A held row must not paint a ripple background",a.red,b.red,.015f)
    assertEquals(a.green,b.green,.015f);assertEquals(a.blue,b.blue,.015f)
   }
   screenshot("settings-row-held")
   val wasChecked=model.loop
   row.performTouchInput {up()};repeat(30){frame()}
   assertEquals(wasChecked,model.loop)
   rule.onNodeWithTag("loop-"+if(wasChecked)"OFF" else "SENTENCE").performClick();repeat(30){frame()}
   assertEquals(!wasChecked,model.loop)
   rule.runOnUiThread {model.back()};repeat(90){frame()}
  } finally {rule.mainClock.autoAdvance=true;scale("0")}
 }
 @Test fun settingsBackgroundTracksOpeningClosingAndDragReversal(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun animationScale(value: String){automation.executeShellCommand("settings put global animator_duration_scale $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun frame(){rule.mainClock.advanceTimeByFrame();rule.waitForIdle();Thread.sleep(15)}
  fun width()=rule.onNodeWithTag("reading-space",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot.width
  try {
   animationScale("1");rule.activityRule.scenario.recreate();rule.waitForIdle()
   showCourse("4dXbgvm4_7g")
   rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   rule.waitUntil(15000){rule.onAllNodesWithTag("lesson").fetchSemanticsNodes().isNotEmpty()}
   rule.onNodeWithTag("lesson").assertExists()
   rule.waitForIdle()
   val full=width()
   rule.mainClock.autoAdvance=false
   rule.onNodeWithContentDescription("练习设置").performClick()
   val opening=mutableListOf<Float>()
   repeat(50){frame();opening.add(width());if(it==5)screenshot("settings-opening")}
   val contracted=width()
   assertTrue("The scene must retain the subtle retreat",contracted<full*.995f)
   assertTrue("Opening must contain intermediate scales, not one jump",opening.any {it>contracted+.1f&&it<full-.1f})
   assertTrue("Opening should smoothly retreat",opening.zipWithNext().all {(before,after)->after<=before+.25f})
   val heading=rule.onNodeWithText("练习设置")
   heading.performTouchInput {down(center);moveBy(androidx.compose.ui.geometry.Offset(0f,100f),delayMillis=32)}
   repeat(3){frame()}
   val dragged=width()
   assertTrue("Dragging the sheet down must restore part of the scene",dragged>contracted+.1f)
   heading.performTouchInput {moveBy(androidx.compose.ui.geometry.Offset(0f,-70f),delayMillis=32)}
   repeat(3){frame()}
   assertTrue("Reversing the drag must reverse scene depth",width()<dragged-.1f)
   heading.performTouchInput {up()}
   repeat(50){frame()}
   rule.onNodeWithContentDescription("关闭设置").performClick()
   val closing=mutableListOf<Float>();var restoredWhileVisible=false
   repeat(50){frame();val current=width();closing.add(current)
    if(current>contracted+.1f&&current<full-.1f&&rule.onAllNodesWithTag("settings-sheet",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty())restoredWhileVisible=true
    if(it==5)screenshot("settings-closing")
   }
   assertTrue("The scene must restore while the panel is still closing",restoredWhileVisible)
   assertTrue("Closing must contain intermediate scales",closing.any {it>contracted+.1f&&it<full-.1f})
   assertEquals("A closed panel must restore the full scene",full,width(),.1f)
   rule.onAllNodesWithTag("settings-sheet",useUnmergedTree=true).assertCountEquals(0)
  } finally {rule.mainClock.autoAdvance=true;animationScale("0")}
 }
 @Test fun backdropSamplesContentAndContrastRemovesTransparency(){
  val enhanced=androidx.compose.runtime.mutableStateOf(false)
  rule.runOnUiThread {rule.activity.setContent {
   val source=rememberBackdropSource()
   androidx.compose.runtime.CompositionLocalProvider(LocalBackdropSource provides source,LocalMaterialStyle provides MaterialStyle(frosted=!enhanced.value,highContrast=enhanced.value)) {
    Box(Modifier.fillMaxSize()) {
     androidx.compose.foundation.Canvas(Modifier.fillMaxSize().captureBackdrop(source)) {
      drawRect(androidx.compose.ui.graphics.Color(0xffdd624c),size=androidx.compose.ui.geometry.Size(size.width/2,size.height))
      drawRect(androidx.compose.ui.graphics.Color(0xff3869dc),topLeft=androidx.compose.ui.geometry.Offset(size.width/2,0f),size=androidx.compose.ui.geometry.Size(size.width/2,size.height))
     }
     FrostedSurface(Modifier.align(androidx.compose.ui.Alignment.Center).width(280.dp).height(96.dp).testTag("sample-surface")) {
      androidx.compose.material3.Text("Clear controls",modifier=Modifier.align(androidx.compose.ui.Alignment.Center),color=androidx.compose.ui.graphics.Color.Black)
     }
    }
   }
  }}
  rule.waitForIdle();Thread.sleep(200)
  val surface=rule.onNodeWithTag("sample-surface",useUnmergedTree=true)
  assertTrue(surface.fetchSemanticsNode().config[FrostedMaterialKey])
  val pixels=surface.captureToImage().toPixelMap()
  val left=pixels[pixels.width/4,pixels.height*3/4];val right=pixels[pixels.width*3/4,pixels.height*3/4]
  assertTrue("Real background must influence the floating material",left.red-right.red>.025f&&right.blue-left.blue>.025f)
  val nearLeft=pixels[pixels.width/2-6,pixels.height*3/4];val nearRight=pixels[pixels.width/2+6,pixels.height*3/4]
  assertTrue("The background seam must be blurred rather than only tinted",left.red-nearLeft.red>.005f&&nearRight.red-right.red>.005f)
  screenshot("material-sample")
  rule.runOnIdle {enhanced.value=true}
  rule.waitForIdle();Thread.sleep(200)
  assertFalse(surface.fetchSemanticsNode().config[FrostedMaterialKey])
  val solid=surface.captureToImage().toPixelMap()
  val first=solid[solid.width/4,solid.height*3/4];val second=solid[solid.width*3/4,solid.height*3/4]
  assertTrue("High contrast must remove background transparency",kotlin.math.abs(first.red-second.red)<.01f&&kotlin.math.abs(first.blue-second.blue)<.01f)
  screenshot("material-contrast")
 }

 @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
 @Test fun backgroundPlaybackContinuesAndMediaControlsOperateTheSameQueue(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.runOnUiThread {model.open(model.courses.first {it.id=="4dXbgvm4_7g"})}
  rule.waitUntil(10000){model.opened!=null}
  rule.mainClock.autoAdvance=false
  rule.runOnUiThread {model.updateLoop(false);model.updateShadow(false);model.start(0)}
  rule.waitUntil(10000){model.playback.progress>.05f}
  val context=rule.activity.applicationContext
  lateinit var future: com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.MediaController>
  rule.runOnUiThread {
   future=androidx.media3.session.MediaController.Builder(context,
    androidx.media3.session.SessionToken(context,android.content.ComponentName(context,PracticePlaybackService::class.java))).buildAsync()
  }
  val controller=future.get(10,java.util.concurrent.TimeUnit.SECONDS)
  try {
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
   rule.waitUntil(20000){model.playback.selected>0}
   assertTrue(model.playback.running);assertFalse(model.playback.paused)
   val notifications=context.getSystemService(android.app.NotificationManager::class.java).activeNotifications
   assertTrue(notifications.any {it.notification.flags and android.app.Notification.FLAG_FOREGROUND_SERVICE!=0})
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {controller.pause()}
   rule.waitUntil(5000){model.playback.paused}
   val selected=model.playback.selected
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {controller.seekToNextMediaItem()}
   rule.waitUntil(5000){model.playback.selected==selected+1&&model.playback.paused}
   assertTrue(model.playback.paused)
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {controller.play()}
   rule.waitUntil(10000){!model.playback.paused&&model.playback.progress>.05f}
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
   val retained=model.playback.selected
   rule.activityRule.scenario.recreate()
   assertSame(model,(rule.activity.application as PracticeApplication).model)
   assertTrue(model.playback.running);assertEquals(retained,model.playback.selected)
  } finally {
   androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {controller.release();model.back()}
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
   rule.mainClock.autoAdvance=true
  }
 }
 @Test fun screenOffDrillContinuesThroughTheSilentRepeatGap(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.runOnUiThread {model.open(model.courses.first {it.id=="4dXbgvm4_7g"})}
  rule.waitUntil(10000){model.opened!=null}
  rule.mainClock.autoAdvance=false
  rule.runOnUiThread {model.updateLoop(false);model.updateShadow(true);model.updateGap(1f);model.updateDrill(true);model.start(0)}
  rule.waitUntil(10000){model.playback.progress>.05f}
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  try {
   automation.executeShellCommand("input keyevent KEYCODE_SLEEP").close()
   rule.waitUntil(20000){model.playback.waiting}
   assertTrue(model.playback.running);assertFalse(model.playback.paused)
   rule.waitUntil(20000){model.playback.repeat>=2&&!model.playback.waiting&&model.playback.progress>.05f}
   assertTrue(model.playback.running);assertFalse(model.playback.paused)
  } finally {
   automation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
   automation.executeShellCommand("wm dismiss-keyguard").close()
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
   rule.runOnUiThread {model.back();model.updateShadow(false);model.updateGap(1.5f)}
   rule.mainClock.autoAdvance=true
  }
 }

 @Test fun systemThemeChangesInPlaceAndKeepsTheListeningSessionAndSheet(){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  fun night(value: String){automation.executeShellCommand("cmd uimode night $value").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
  fun dark()=rule.onNodeWithTag("app-root",useUnmergedTree=true).fetchSemanticsNode().config[DarkThemeKey]
  fun waitTheme(expected: Boolean){rule.waitUntil(10000){
   if(!rule.mainClock.autoAdvance)rule.mainClock.advanceTimeByFrame()
   dark()==expected
  };rule.runOnUiThread {
   val bars=androidx.core.view.WindowInsetsControllerCompat(rule.activity.window,rule.activity.window.decorView)
   assertEquals("Status icons must follow system theme",!expected,bars.isAppearanceLightStatusBars)
   assertEquals("Navigation handle must remain visible after live theme changes",!expected,bars.isAppearanceLightNavigationBars)
  }}
  val model=(rule.activity.application as PracticeApplication).model
  try {
   night("yes");waitTheme(true)
   val home=rule.onNodeWithTag("app-root",useUnmergedTree=true).captureToImage().toPixelMap()
   assertTrue(home[3,3].red<.15f)
   showCourse("4dXbgvm4_7g")
   val card=rule.onNodeWithTag("course-4dXbgvm4_7g").captureToImage().toPixelMap()
   assertTrue(card[card.width-8,card.height/2].red<.2f)
   screenshot("dark-home")
   showCourse("4dXbgvm4_7g")
   rule.onNodeWithTag("course-4dXbgvm4_7g").performClick()
   rule.waitUntil(10000){model.opened!=null}
   rule.mainClock.autoAdvance=false
   rule.runOnUiThread {model.updateLoop(true);model.updateShadow(false);model.updateDrill(false);model.start(0)}
   rule.waitUntil(10000){model.playback.progress>.05f}
   val activity=rule.activity;val lesson=model.opened
   night("no");waitTheme(false)
   assertSame(activity,rule.activity);assertSame(lesson,model.opened)
   assertTrue(model.playback.running);assertFalse(model.playback.paused)
   night("yes");waitTheme(true)
   rule.runOnUiThread {model.pause()};rule.mainClock.advanceTimeBy(1000);rule.mainClock.autoAdvance=true
   screenshot("dark-lesson")
   rule.onNodeWithContentDescription("练习设置").performClick()
   rule.onNodeWithTag("settings-sheet").assertExists()
   night("no");waitTheme(false);rule.onNodeWithTag("settings-sheet").assertExists()
   night("yes");waitTheme(true);rule.onNodeWithTag("settings-sheet").assertExists()
   assertSame(activity,rule.activity);assertSame(lesson,model.opened);assertTrue(model.playback.paused)
   screenshot("dark-settings")
   rule.runOnIdle {model.updateEnhanceContrast(true)}
   rule.onNodeWithTag("player-surface",useUnmergedTree=true).assert(SemanticsMatcher.expectValue(FrostedMaterialKey,false))
   screenshot("dark-high-contrast")
   rule.onNodeWithContentDescription("关闭设置").performClick()
   rule.runOnIdle {model.updateEnhanceContrast(false);model.updateReduceTransparency(true)}
   rule.onNodeWithTag("player-surface",useUnmergedTree=true).assert(SemanticsMatcher.expectValue(FrostedMaterialKey,false))
   rule.runOnIdle {model.updateReduceTransparency(false)}
  } finally {
   rule.mainClock.autoAdvance=true;night("no")
   rule.runOnUiThread {model.back();model.updateEnhanceContrast(false);model.updateReduceTransparency(false);model.updateLoop(false)}
  }
 }

 @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
 @Test fun systemMediaReceivesRealArtworkAndTheSeekableWholeDrillTimeline(){
  val model=(rule.activity.application as PracticeApplication).model
  rule.runOnUiThread {model.open(model.courses.first {it.id=="4dXbgvm4_7g"})}
  rule.waitUntil(10000){model.opened!=null&&model.mediaArtwork!=null}
  rule.mainClock.autoAdvance=false
  rule.runOnUiThread {model.updateLoop(false);model.updateShadow(false);model.updateRepeatCount(3);model.updateDrill(true);model.start(0)}
  rule.waitUntil(10000){model.playback.progress>.05f}
  val context=rule.activity.applicationContext
  lateinit var future: com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.MediaController>
  rule.runOnUiThread {future=androidx.media3.session.MediaController.Builder(context,
   androidx.media3.session.SessionToken(context,android.content.ComponentName(context,PracticePlaybackService::class.java))).buildAsync()}
  val controller=future.get(10,java.util.concurrent.TimeUnit.SECONDS)
  val notification=context.getSystemService(android.app.NotificationManager::class.java).activeNotifications.first {
   it.notification.extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION)}
  val token=notification.notification.extras.getParcelable(android.app.Notification.EXTRA_MEDIA_SESSION,android.media.session.MediaSession.Token::class.java)!!
  val platform=android.media.session.MediaController(context,token)
  val queue=practiceQueue(model.opened!!.lesson,0,true,true,3)
  val timeline=TaskTimeline(queue,true,false,1.5f)
  val duration=(timeline.totalSeconds*1000).toLong()
  val main=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
  try {
   rule.waitUntil(10000){platform.metadata?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)!=null}
   assertEquals(duration,platform.metadata!!.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION))
   assertTrue(platform.playbackState!!.actions and android.media.session.PlaybackState.ACTION_SEEK_TO!=0L)
   val cover=platform.metadata!!.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)!!
   assertTrue(cover.width>32&&cover.height>32)
   var taskId="";main.runOnMainSync {taskId=controller.currentMediaItem!!.mediaId;assertEquals(duration,controller.duration)}
   rule.waitUntil(20000){model.playback.repeat>=2&&!model.playback.waiting}
   assertTrue(model.mediaPositionMs>(queue[0].duration*1000).toLong())
   main.runOnMainSync {assertEquals(taskId,controller.currentMediaItem!!.mediaId);assertEquals(duration,controller.duration);controller.pause()}
   rule.waitUntil(5000){model.playback.paused}
   val waitPosition=(queue[0].duration*1000).toLong()+200
   main.runOnMainSync {controller.seekTo(waitPosition)}
   rule.waitUntil(5000){model.playback.waiting&&model.playback.paused&&kotlin.math.abs(model.mediaPositionMs-waitPosition)<100}
   Thread.sleep(350);assertTrue(model.playback.paused);assertTrue(kotlin.math.abs(model.mediaPositionMs-waitPosition)<20)
   val target=(timeline.elapsedSeconds(1,queue[1].duration*.2)*1000).toLong()
   main.runOnMainSync {controller.seekTo(target)}
   rule.waitUntil(5000){model.playback.repeat==2&&!model.playback.waiting&&model.playback.paused&&kotlin.math.abs(model.mediaPositionMs-target)<100}
   main.runOnMainSync {controller.play()}
   rule.waitUntil(10000){!model.playback.paused&&model.mediaPositionMs>target+100}
   assertEquals(duration,platform.metadata!!.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION))
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
   rule.waitUntil(10000){(platform.playbackState?.position?:0)>0}
   assertNotNull(platform.metadata!!.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART))
   main.runOnMainSync {controller.pause()}
   rule.waitUntil(5000){model.playback.paused}
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
   rule.mainClock.advanceTimeBy(1000);rule.mainClock.autoAdvance=true
   automationNotificationScreenshot("system-media-artwork-progress")
   main.runOnMainSync {controller.seekTo(duration)}
   rule.waitUntil(5000){!model.playback.running&&model.mediaEnded}
   main.runOnMainSync {model.updateLoop(true);controller.seekTo(0)}
   rule.waitUntil(5000){model.playback.running&&model.playback.paused&&model.mediaPositionMs<50}
   assertEquals(model.opened!!.lesson.groups.lastIndex,model.playback.selected)
   main.runOnMainSync {model.updateLoop(false)}
  } finally {
   main.runOnMainSync {controller.release();model.back()}
   rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);rule.mainClock.autoAdvance=true
  }
 }
 private fun automationNotificationScreenshot(name: String){
  val automation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
  val metrics=rule.activity.resources.displayMetrics
  // Open the actual system shade with a user gesture; cmd statusbar can return
  // before SystemUI has presented it on hosted emulators.
  automation.executeShellCommand("input swipe ${metrics.widthPixels/2} 1 ${metrics.widthPixels/2} ${metrics.heightPixels*3/4} 400").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}
  Thread.sleep(1000)
  try {saveImage(name,automation.takeScreenshot())}finally {automation.executeShellCommand("cmd statusbar collapse").use {fd->java.io.FileInputStream(fd.fileDescriptor).use {it.readBytes()}}}
 }
 @Test fun speedModesBookmarksAndQuickContinueWorkEndToEnd(){
  val model=(rule.activity.application as PracticeApplication).model
  try {
   rule.waitUntil(60000){!model.syncing&&model.courses.isNotEmpty()}
   if(totalExpressionCount(model.courses)>0)rule.onNodeWithTag("quick-quiz").assertIsDisplayed()
   // Empty phrasebook stays hidden until the user saves a sentence.
   rule.onAllNodesWithTag("quick-phrasebook").assertCountEquals(0)
   showCourse("epfQlb_Tgco");rule.onNodeWithTag("course-epfQlb_Tgco").performClick()
   rule.waitUntil(15000){model.readingLesson?.course?.id=="epfQlb_Tgco"}
   rule.waitForIdle()
   // Verify Transport controls span symmetrically under the header and reflex quick toggle sits in header.
   val dock=rule.onNodeWithTag("player-surface",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
   val prev=rule.onNodeWithContentDescription("上一句").fetchSemanticsNode().boundsInRoot
   val more=rule.onNodeWithContentDescription("练习设置").fetchSemanticsNode().boundsInRoot
   assertEquals("Control row must stay horizontally symmetric inside dock",prev.left-dock.left,dock.right-more.right,4f)
   rule.onNodeWithTag("reflex-quick").assertIsDisplayed()
   rule.onAllNodesWithTag("voice-echo").assertCountEquals(0)
   rule.onAllNodesWithTag("reading-mode-bar").assertCountEquals(0)
   // Test flat one-tap speed adjustment and indicator cycling.
   rule.onNodeWithContentDescription("练习设置").performClick()
   rule.onNodeWithTag("speed-0.65").assertIsDisplayed().performClick()
   rule.runOnIdle {assertEquals(.65f,model.speed,.01f)}
   rule.onNodeWithContentDescription("关闭设置").performClick()
   rule.onNodeWithTag("speed-indicator").assertIsDisplayed().performClick()
   rule.runOnIdle {assertEquals(.8f,model.speed,.01f)}
   rule.onNodeWithTag("speed-indicator").performClick()
   rule.runOnIdle {assertEquals(1f,model.speed,.01f)}
   rule.onAllNodesWithTag("speed-indicator").assertCountEquals(0)
   // Test Reflex quick toggle, manual peek, and automatic answer reveal when audio starts.
   rule.onNodeWithTag("reflex-quick").performClick()
   rule.runOnIdle {assertTrue(model.reflex)}
   rule.onAllNodesWithTag("translation-quick").assertCountEquals(0)
   rule.onAllNodesWithTag("reflex-answer-0",useUnmergedTree=true).assertCountEquals(0)
   rule.onNodeWithTag("peek-0").assertIsDisplayed().performClick()
   rule.onNodeWithTag("reflex-answer-0",useUnmergedTree=true).assertIsDisplayed()
   rule.onNodeWithTag("peek-0").performClick()
   rule.onAllNodesWithTag("reflex-answer-0",useUnmergedTree=true).assertCountEquals(0)
   rule.mainClock.autoAdvance=false
   rule.runOnUiThread {model.start(0)}
   rule.waitUntil(3000){model.playback.running&&model.playback.prompting&&model.playback.waiting}
   rule.mainClock.advanceTimeBy(32)
   rule.onAllNodesWithTag("reflex-answer-0",useUnmergedTree=true).assertCountEquals(0)
   rule.waitUntil(8000){model.playback.running&&!model.playback.prompting&&model.playback.progress>.05f}
   rule.runOnUiThread {model.pause()}
   rule.mainClock.advanceTimeBy(300);rule.mainClock.autoAdvance=true
   rule.waitForIdle()
   rule.onNodeWithTag("reflex-answer-0",useUnmergedTree=true).assertIsDisplayed()
   screenshot("lesson-reflex-mode")
   rule.onNodeWithTag("reflex-quick").performClick()
   rule.runOnIdle {assertFalse(model.reflex)}
   rule.onNodeWithTag("translation-quick").assertIsDisplayed()
   // Bookmark active sentence 0, return home, verify phrasebook appears and plays.
   rule.onNodeWithTag("save-0").performClick()
   rule.runOnIdle {assertTrue(model.isSaved("epfQlb_Tgco",0))}
   rule.onNodeWithTag("dialogue-list").performScrollToIndex(0)
   rule.onNodeWithContentDescription("返回课程").performClick()
   rule.waitUntil(5000){model.readingLesson==null}
   rule.onNodeWithTag("library").performScrollToIndex(0)
   rule.onNodeWithTag("quick-phrasebook").assertTextContains("1 句").performClick()
   rule.waitUntil(15000){model.readingLesson?.course?.id==PHRASEBOOK_COURSE_ID}
   rule.waitUntil(10000){rule.onAllNodesWithTag("sentence-0").fetchSemanticsNodes().isNotEmpty()}
   rule.waitForIdle()
   rule.mainClock.autoAdvance=false
   rule.onNodeWithTag("sentence-0").performClick()
   rule.mainClock.advanceTimeBy(32)
   rule.waitUntil(10000){model.playback.running&&model.playback.progress>.05f}
   rule.runOnUiThread {model.pause()}
   rule.mainClock.advanceTimeBy(32);rule.mainClock.autoAdvance=true
   screenshot("phrasebook-lesson")
   // Return home and verify quick-quiz opens standalone Quiz cleanly.
   rule.runOnUiThread {model.back()}
   rule.waitUntil(5000){model.readingLesson==null}
   rule.onNodeWithTag("library").performScrollToIndex(0)
   rule.onNodeWithTag("quick-quiz").assertIsDisplayed()
  } finally {
   rule.mainClock.autoAdvance=true
   rule.runOnUiThread {
    model.updateSpeed(1f);model.updateReadingMode(ReadingMode.TEXT)
    if(model.isSaved("epfQlb_Tgco",0))model.toggleSave("epfQlb_Tgco",0)
    model.back()
   }
  }
 }

}
