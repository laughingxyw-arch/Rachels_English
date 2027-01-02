package com.rachelsenglish.practice

import org.junit.Assert.*
import org.junit.Test

class FsrsSchedulerTest {
    private val dayMs = 86_400_000L

    @Test fun implicitGradingMapsLatencyAndMissWithoutManualButtons() {
        assertEquals(FsrsGrade.AGAIN, fsrsImplicitGrade(missed = true, responseMs = 900L))
        assertEquals(FsrsGrade.HARD, fsrsImplicitGrade(missed = false, responseMs = 1_200L, usedHint = true))
        assertEquals(FsrsGrade.EASY, fsrsImplicitGrade(missed = false, responseMs = 1_500L))
        assertEquals(FsrsGrade.GOOD, fsrsImplicitGrade(missed = false, responseMs = 4_000L))
        assertEquals(FsrsGrade.HARD, fsrsImplicitGrade(missed = false, responseMs = 8_000L))
    }

    @Test fun retrievabilityDropsToNinetyPercentAtStabilityDays() {
        val t0 = 1_700_000_000_000L
        val entry = QuizMemoryEntry(seen = 2, missed = 0, lastAt = t0, stability = 5.0, difficulty = 5.0)
        assertEquals(1.0, fsrsRetrievability(entry, t0), 0.001)
        assertEquals(0.90, fsrsRetrievability(entry, t0 + 5L * dayMs), 0.005)
        assertTrue(fsrsRetrievability(entry, t0 + 20L * dayMs) < 0.72)
    }

    @Test fun difficultyMeanReversionPreventsEaseHell() {
        var entry: QuizMemoryEntry? = null
        var now = 1_700_000_000_000L
        // Struggle twice, then recover consistently
        repeat(2) {
            entry = fsrsReview(entry, FsrsGrade.AGAIN, now)
            now += dayMs
        }
        val hardD = entry!!.difficulty
        assertTrue("Repeated misses raise difficulty", hardD > 6.5)

        repeat(4) {
            entry = fsrsReview(entry, FsrsGrade.EASY, now)
            now += 3L * dayMs
        }
        assertTrue("Consistent easy recalls pull difficulty back down", entry!!.difficulty < hardD - 1.5)
        assertTrue("Stability grows strongly after recovery", entry!!.stability > 8.0)
    }

    @Test fun progressiveModesAdvanceFromChoiceToConfusableToPureZhRecallToBlindListen() {
        val newEntry = QuizMemoryEntry(seen = 0, stability = 0.0)
        assertEquals(QuizCardMode.CHOICE, fsrsTargetMode(newEntry, canChoice = true, muted = false, turnIndex = 0))
        assertFalse(fsrsHardChoice(newEntry))
        assertFalse(fsrsPureZhRecall(newEntry))

        // First consolidation (seen == 1, clean) serves confusable 4-choice discrimination (Lv2)
        val firstReview = QuizMemoryEntry(seen = 1, missed = 0, stability = 2.4)
        assertEquals(QuizCardMode.CHOICE, fsrsTargetMode(firstReview, canChoice = true, muted = false, turnIndex = 0))
        assertTrue(fsrsHardChoice(firstReview))

        // Early RECALL (seen == 2, S = 4.5) keeps English cloze bridge
        val midEntry = QuizMemoryEntry(seen = 2, missed = 0, stability = 4.5)
        assertEquals(QuizCardMode.RECALL, fsrsTargetMode(midEntry, canChoice = true, muted = false, turnIndex = 0))
        assertFalse(fsrsPureZhRecall(midEntry))
        assertEquals(FsrsFamiliarity.LEARNING, fsrsFamiliarity(midEntry))

        // Stronger RECALL (S >= 5.0 or seen >= 3 & S >= 3.5) unlocks pure-Chinese recall (Lv3)
        val pureZhEntry = QuizMemoryEntry(seen = 2, missed = 0, stability = 5.5)
        assertEquals(QuizCardMode.RECALL, fsrsTargetMode(pureZhEntry, canChoice = true, muted = false, turnIndex = 0))
        assertTrue(fsrsPureZhRecall(pureZhEntry))

        // Mature (S >= 10d) alternates between blind audio (even turn) and pure-Chinese recall (odd turn)
        val matureEntry = QuizMemoryEntry(seen = 5, missed = 0, stability = 14.0)
        assertEquals(QuizCardMode.LISTEN, fsrsTargetMode(matureEntry, canChoice = true, muted = false, turnIndex = 0))
        assertEquals(QuizCardMode.RECALL, fsrsTargetMode(matureEntry, canChoice = true, muted = false, turnIndex = 1))
        assertTrue(fsrsPureZhRecall(matureEntry))
        assertEquals("Muted commute gracefully falls back from blind listen to flip-card",
            QuizCardMode.RECALL, fsrsTargetMode(matureEntry, canChoice = true, muted = true, turnIndex = 0))
        assertEquals(FsrsFamiliarity.INTUITIVE, fsrsFamiliarity(matureEntry))
    }

    @Test fun passiveBoostRespectsTwelveHourCooldown() {
        val t0 = 1_700_000_000_000L
        val first = fsrsPassiveBoost(null, t0)
        assertNotNull(first)
        assertEquals(1.0, first!!.stability, 0.001)
        // Within 12h cooldown, repeated plays do not inflate stability
        assertNull(fsrsPassiveBoost(first, t0 + 3_600_000L))
        // After 12h, gentle soft boost applies
        val second = fsrsPassiveBoost(first, t0 + 13L * 3_600_000L)
        assertNotNull(second)
        assertTrue(second!!.stability > first.stability)
    }

    @Test fun priorityScoreRescuesForgettingItemsBeforeFreshItems() {
        val now = 1_700_000_000_000L
        val slipping = QuizMemoryEntry(seen = 2, missed = 0, lastAt = now - 6L * dayMs, stability = 3.0)
        val fresh = QuizMemoryEntry(seen = 0, missed = 0, lastAt = 0L, stability = 0.0)
        val strong = QuizMemoryEntry(seen = 4, missed = 0, lastAt = now - dayMs, stability = 30.0)

        val pSlipping = fsrsPriorityScore(slipping, bookmarked = false, nowMs = now)
        val pFresh = fsrsPriorityScore(fresh, bookmarked = false, nowMs = now)
        val pStrong = fsrsPriorityScore(strong, bookmarked = false, nowMs = now)

        assertTrue("Forgetting item ($pSlipping) must outrank strong mature item ($pStrong)", pSlipping > pStrong)
        assertTrue("Freshly learned item ($pFresh) must outrank strong mature item ($pStrong)", pFresh > pStrong)
    }
}
