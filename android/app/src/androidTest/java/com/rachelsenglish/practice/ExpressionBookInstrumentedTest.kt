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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ExpressionBookInstrumentedTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun lessonAndCatalogParseOptionalExpressionsAndNoSourceFlag() {
        val rawLesson = """
            {
              "groups": [
                {
                  "id": 0,
                  "start": 0.0,
                  "end": 2.0,
                  "zh": "一上来就问我。",
                  "phrases": [{"text": "Right off the bat.", "start": 0.0, "end": 2.0}],
                  "audioFile": "audio/sample/g01.m4a",
                  "lead": 0.08,
                  "duration": 2.1,
                  "expressions": [
                    {"text": "Right off the bat", "phrase": "right off the bat", "zh": "一上来就"}
                  ]
                },
                {
                  "id": 1,
                  "start": 2.0,
                  "end": 3.5,
                  "zh": "没问题。",
                  "phrases": [{"text": "That's fine.", "start": 2.0, "end": 3.5}],
                  "audioFile": "audio/sample/g02.m4a",
                  "lead": 0.08,
                  "duration": 1.6
                }
              ],
              "drill": [
                {"group": 0, "whole": true, "audioFile": "audio/sample/g01.m4a", "duration_seconds": 2.1, "sourceStart": 0.0, "lead": 0.08, "repeats": 3}
              ]
            }
        """.trimIndent()
        val lesson = Lesson.parse(rawLesson)
        assertEquals(1, lesson.groups[0].expressions.size)
        assertEquals("right off the bat", lesson.groups[0].expressions[0].phrase)
        assertTrue(lesson.groups[1].expressions.isEmpty())

        val sha = "a".repeat(64)
        val ver = "a".repeat(16)
        val rawCatalog = """
            {
              "schemaVersion": 1,
              "courses": [
                {
                  "id": "TIKRAMEN01",
                  "title": "辣鸡肉拉面是素食？",
                  "label": "日常吐槽",
                  "cover": "covers/TIKRAMEN01-scene.webp",
                  "version": "$ver",
                  "sha256": "$sha",
                  "bundle": "packages/TIKRAMEN01-$ver.zip",
                  "sourceSeconds": 25.25,
                  "groupCount": 7,
                  "noSource": true,
                  "expressions": [
                    {"group": 5, "text": "in all seriousness", "phrase": "in all seriousness", "zh": "一本正经地"}
                  ]
                },
                {
                  "id": "epfQlb_Tgco",
                  "title": "Tower Bridge",
                  "label": "电影对白",
                  "cover": "covers/epfQlb_Tgco-scene.webp",
                  "version": "$ver",
                  "sha256": "$sha",
                  "bundle": "packages/epfQlb_Tgco-$ver.zip",
                  "sourceSeconds": 18.0,
                  "groupCount": 11
                }
              ]
            }
        """.trimIndent()
        val courses = CourseRepository.parseCatalog(rawCatalog)
        assertEquals("", courses[0].sourceUrl)
        assertEquals("https://www.youtube.com/watch?v=epfQlb_Tgco", courses[1].sourceUrl)
        assertEquals(1, courses[0].expressions.size)
        assertEquals(5, courses[0].expressions[0].group)
    }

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

        // Switch to shuffled flat view and back to grouped-by-course view.
        rule.onNodeWithTag("expression-shuffle-toggle").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("expression-reshuffle").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag("expression-shuffled-card").onFirst().assertIsDisplayed()
        rule.onNodeWithTag("expression-shuffle-toggle").performClick()
        rule.waitForIdle()

        // Return to ALL and navigate back cleanly.
        rule.onNodeWithTag("expression-mask-ALL").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("expression-book-back").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("library").assertIsDisplayed()
    }

    @Test fun smartPronunciationFootnoteStartsCollapsedAndRespondsToManualToggleAndSlowSpeed() {
        val model = (rule.activity.application as PracticeApplication).model
        rule.waitUntil(60000) { !model.syncing && model.courses.isNotEmpty() }
        val target = model.courses.first { it.id == "epfQlb_Tgco" }
        rule.runOnUiThread {
            model.updateCues(true)
            model.updateSpeed(1.0f)
            model.updateReflex(false)
            model.open(target)
        }
        rule.waitUntil(15000) { model.readingLesson?.course?.id == target.id }
        rule.runOnUiThread { model.start(0, playWhenReady = false) }
        rule.waitForIdle()

        // Calm default: toggle is visible on active sentence 0, footnote is collapsed.
        rule.onNodeWithTag("cue-toggle-0").assertIsDisplayed()
        rule.onNodeWithTag("pronunciation-footnote-0", useUnmergedTree = true).assertDoesNotExist()

        // Manual tap unfolds the recessed editorial footnote.
        rule.onNodeWithTag("cue-toggle-0").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("pronunciation-footnote-0", useUnmergedTree = true).assertIsDisplayed()

        // Manual tap again collapses it cleanly.
        rule.onNodeWithTag("cue-toggle-0").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("pronunciation-footnote-0", useUnmergedTree = true).assertDoesNotExist()

        // Switching to 0.65x slow speed on a fresh sentence auto-expands the footnote.
        rule.runOnUiThread {
            model.start(1, playWhenReady = false)
            model.updateSpeed(0.65f)
        }
        rule.waitForIdle()
        rule.onNodeWithTag("pronunciation-footnote-1", useUnmergedTree = true).assertIsDisplayed()

        rule.runOnUiThread {
            model.updateSpeed(1.0f)
            model.back()
        }
    }
}
