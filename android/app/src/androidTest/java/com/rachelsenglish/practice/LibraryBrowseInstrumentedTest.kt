package com.rachelsenglish.practice

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class LibraryBrowseInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun categoryTabsSwipeAndSeriesShelfToggleWorkSmoothly() {
        val model = (rule.activity.application as PracticeApplication).model
        rule.waitUntil(120000) { !model.syncing && model.courses.size > 5 }
        rule.waitUntil(5000) {
            rule.onAllNodesWithTag("category-tabs").fetchSemanticsNodes().isNotEmpty()
        }
        // All 4 category tabs render in one calm row.
        rule.onNodeWithTag("category-tab-all").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithTag("category-tab-street").assertIsDisplayed()
        rule.onNodeWithTag("category-tab-interview").assertIsDisplayed()
        rule.onNodeWithTag("category-tab-screen").assertIsDisplayed()

        // In "全部", HIMYM S01 collapses into a single series shelf card and expands in place on tap.
        rule.onNodeWithTag("library").performScrollToKey("series-HIMYM_S01")
        rule.onNodeWithTag("series-HIMYM_S01").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("library").performScrollToKey("course-HIMYM010601")
        rule.onNodeWithTag("course-HIMYM010601").assertIsDisplayed()
        // Collapse again cleanly.
        rule.onNodeWithTag("library").performScrollToKey("series-HIMYM_S01")
        rule.onNodeWithTag("series-HIMYM_S01").performClick()
        rule.waitForIdle()

        // Horizontal swipe from "全部" to "街采" selects street tab smoothly.
        rule.onNodeWithTag("library-pager").performTouchInput { swipeLeft() }
        rule.waitUntil(3000) {
            runCatching { rule.onNodeWithTag("category-tab-street").assertIsSelected() }.isSuccess
        }
        rule.onNodeWithTag("course-CALEB950NY").assertIsDisplayed()

        // Tapping "影视" glides directly to screen tab with HIMYM expanded flat (no series shelf).
        rule.onNodeWithTag("category-tab-screen").performClick()
        rule.waitUntil(3000) {
            runCatching { rule.onNodeWithTag("category-tab-screen").assertIsSelected() }.isSuccess
        }
        rule.onAllNodesWithTag("series-HIMYM_S01").assertCountEquals(0)
        rule.onNodeWithTag("library").performScrollToKey("course-HIMYM010601")
        rule.onNodeWithTag("course-HIMYM010601").assertIsDisplayed()
    }
}
