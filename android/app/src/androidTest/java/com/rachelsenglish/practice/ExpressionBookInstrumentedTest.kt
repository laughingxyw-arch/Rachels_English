package com.rachelsenglish.practice

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ExpressionBookInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun lessonExpressionsCardExpandsAndSelectsTargetSentence() {
        var picked = -1
        val items = listOf(
            0 to Expression("drove me fucking insane", "drive sb. insane", "把某人逼疯"),
            5 to Expression("in all seriousness", "in all seriousness", "一本正经地")
        )
        rule.runOnUiThread {
            rule.activity.setContent {
                val palette = practicePalette(false, false)
                CompositionLocalProvider(
                    LocalPracticePalette provides palette,
                    LocalContentColor provides palette.ink,
                    LocalReduced provides true
                ) {
                    MaterialTheme(colorScheme = practiceColorScheme(palette)) {
                        Box(Modifier.fillMaxSize().background(palette.background).padding(20.dp)) {
                            LessonExpressionsCard(
                                courseId = "TIKRAMEN01",
                                items = items,
                                activeSentenceId = 0,
                                onSelectSentence = { picked = it }
                            )
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("lesson-expressions-toggle").assertIsDisplayed()
        rule.onNodeWithTag("lesson-expressions-list").assertDoesNotExist()
        rule.onNodeWithTag("lesson-expressions-toggle").performClick()
        rule.onNodeWithTag("lesson-expressions-list").assertIsDisplayed()
        rule.onNodeWithTag("lesson-expression-item-1").performClick()
        rule.runOnIdle { assertEquals(5, picked) }
    }

    @Test fun homeExpressionBookEntryOpensAndSupportsSelfTestMask() {
        val model = (rule.activity.application as PracticeApplication).model
        rule.waitUntil(60000) { !model.syncing && model.courses.isNotEmpty() }
        if (totalExpressionCount(model.courses) == 0) return

        rule.onNodeWithTag("quick-expressions").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("expression-book").assertIsDisplayed()
        rule.onNodeWithTag("expression-mask-bar").assertIsDisplayed()

        // Switch to HIDE_EN self-test mode: English phrases should be masked with recall prompt.
        rule.onNodeWithTag("expression-mask-HIDE_EN").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("试着脱口而出 · 点此揭晓并听原声").onFirst().assertIsDisplayed()

        // Switch to HIDE_ZH self-test mode.
        rule.onNodeWithTag("expression-mask-HIDE_ZH").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("点此显示中文并听原声").onFirst().assertIsDisplayed()

        // Return to ALL and navigate back cleanly.
        rule.onNodeWithTag("expression-mask-ALL").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("expression-book-back").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("library").assertIsDisplayed()
    }
}
