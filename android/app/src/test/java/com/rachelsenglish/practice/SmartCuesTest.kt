package com.rachelsenglish.practice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartCuesTest {
    @Test fun staysCollapsedOnNormalFirstPlayAndExpandsAtSlowSpeed() {
        val tracker = SmartCuesTracker()
        tracker.onManualStart(sentenceId = 3, nowMs = 1_000L)
        assertFalse(tracker.shouldExpand(3, cuesEnabled = true, speed = 1.0f))
        assertFalse(tracker.shouldExpand(3, cuesEnabled = true, speed = 0.8f))
        assertTrue(tracker.shouldExpand(3, cuesEnabled = true, speed = 0.65f))
        assertFalse(tracker.shouldExpand(3, cuesEnabled = false, speed = 0.65f))
    }

    @Test fun manualReplayWithinTwelveSecondsAutoExpands() {
        val tracker = SmartCuesTracker()
        tracker.onManualStart(sentenceId = 5, nowMs = 10_000L)
        assertFalse(tracker.shouldExpand(5, cuesEnabled = true, speed = 1.0f))

        // Replay 13s later -> outside 12s window, stays collapsed
        tracker.onManualStart(sentenceId = 5, nowMs = 23_000L)
        assertFalse(tracker.shouldExpand(5, cuesEnabled = true, speed = 1.0f))

        // Replay 4s later -> within 12s window, auto-expands!
        tracker.onManualStart(sentenceId = 5, nowMs = 27_000L)
        assertTrue(tracker.shouldExpand(5, cuesEnabled = true, speed = 1.0f))
    }

    @Test fun replayingCurrentAutoAdvancedSentenceWithinWindowAutoExpands() {
        val tracker = SmartCuesTracker()
        tracker.onAutoAdvance(fromSentenceId = 4, toSentenceId = 5, loopMode = PracticeLoop.OFF, drill = false, nowMs = 10_000L)
        assertFalse(tracker.shouldExpand(5, cuesEnabled = true, speed = 1.0f))

        // User taps sentence 5 3 seconds later because they missed a fast chunk
        tracker.onManualStart(sentenceId = 5, nowMs = 13_000L)
        assertTrue(tracker.shouldExpand(5, cuesEnabled = true, speed = 1.0f))
    }

    @Test fun backtrackingWithinFiveSecondsAutoExpandsPreviousSentence() {
        val tracker = SmartCuesTracker()
        tracker.onAutoAdvance(fromSentenceId = 4, toSentenceId = 5, loopMode = PracticeLoop.OFF, drill = false, nowMs = 20_000L)
        assertFalse(tracker.shouldExpand(5, cuesEnabled = true, speed = 1.0f))

        // User hits Previous 3s after advancing -> immediately expands sentence 4
        tracker.onManualStart(sentenceId = 4, nowMs = 23_000L)
        assertTrue(tracker.shouldExpand(4, cuesEnabled = true, speed = 1.0f))

        // Backtracking after > 5s stays collapsed
        tracker.onAutoAdvance(fromSentenceId = 6, toSentenceId = 7, loopMode = PracticeLoop.OFF, drill = false, nowMs = 30_000L)
        tracker.onManualStart(sentenceId = 6, nowMs = 36_000L)
        assertFalse(tracker.shouldExpand(6, cuesEnabled = true, speed = 1.0f))
    }

    @Test fun singleSentenceLoopAutoExpandsOnSecondPassButDrillRepeatsStayCalm() {
        val tracker = SmartCuesTracker()
        // Drill automatic repeats on sentence 2 must NOT auto-expand
        tracker.onManualStart(sentenceId = 2, nowMs = 1_000L)
        tracker.onAutoAdvance(fromSentenceId = 2, toSentenceId = 2, loopMode = PracticeLoop.OFF, drill = true, nowMs = 3_000L)
        assertFalse(tracker.shouldExpand(2, cuesEnabled = true, speed = 1.0f))

        // Single-sentence loop pass #2 (non-drill) auto-expands
        tracker.onAutoAdvance(fromSentenceId = 2, toSentenceId = 2, loopMode = PracticeLoop.SENTENCE, drill = false, nowMs = 5_000L)
        assertTrue(tracker.shouldExpand(2, cuesEnabled = true, speed = 1.0f))
    }

    @Test fun manualCollapseOverridesAutoRulesUntilAdvancingToNextSentence() {
        val tracker = SmartCuesTracker()
        tracker.onManualStart(sentenceId = 1, nowMs = 1_000L)
        assertTrue(tracker.shouldExpand(1, cuesEnabled = true, speed = 0.65f))

        // User manually collapses on sentence 1 -> stays shut even at 0.65x or replay
        tracker.onManualToggle(sentenceId = 1, currentlyExpanded = true)
        assertFalse(tracker.shouldExpand(1, cuesEnabled = true, speed = 0.65f))
        tracker.onManualStart(sentenceId = 1, nowMs = 4_000L)
        assertFalse(tracker.shouldExpand(1, cuesEnabled = true, speed = 1.0f))

        // Advancing to sentence 2 clears the manual collapse override
        tracker.onAutoAdvance(fromSentenceId = 1, toSentenceId = 2, loopMode = PracticeLoop.OFF, drill = false, nowMs = 8_000L)
        assertTrue(tracker.shouldExpand(2, cuesEnabled = true, speed = 0.65f))
        assertFalse(tracker.shouldExpand(2, cuesEnabled = true, speed = 1.0f))
    }

    @Test fun shortExpressionGlossExtractsPrimaryConciseMeaning() {
        assertEquals("一本正经地", shortExpressionGloss("一本正经地；极其认真地"))
        assertEquals("一上来就", shortExpressionGloss("一上来就; 开门见山"))
        assertEquals("把某人逼疯", shortExpressionGloss("把某人逼疯"))
    }
}
