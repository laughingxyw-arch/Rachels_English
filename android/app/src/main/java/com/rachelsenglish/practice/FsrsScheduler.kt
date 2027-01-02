package com.rachelsenglish.practice

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/** Implicit FSRS review grades derived from accuracy & response latency — zero manual rating buttons. */
enum class FsrsGrade(val value: Int) {
    AGAIN(1),
    HARD(2),
    GOOD(3),
    EASY(4)
}

enum class FsrsFamiliarity(val label: String) {
    UNSEEN(""),
    NEW("初识"),
    LEARNING("渐熟"),
    INTUITIVE("直觉")
}

private const val MS_PER_DAY = 86_400_000.0
private const val PASSIVE_BOOST_COOLDOWN_MS = 12L * 3_600_000L

/**
 * Lightweight FSRS (DSR: Difficulty, Stability, Retrievability) scheduler tailored for
 * zero-pressure spoken phrase practice:
 * - Mean-reverting difficulty eliminates SM-2's "Ease Hell"
 * - Continuous power-function forgetting curve handles any missed days gracefully with zero "overdue debt"
 * - Implicit latency grading keeps foreground UX effortless (no 4-button rating friction).
 */
internal fun fsrsImplicitGrade(missed: Boolean, responseMs: Long, usedHint: Boolean = false): FsrsGrade = when {
    missed -> FsrsGrade.AGAIN
    usedHint -> FsrsGrade.HARD
    responseMs in 1L..2_500L -> FsrsGrade.EASY
    responseMs > 6_500L -> FsrsGrade.HARD
    else -> FsrsGrade.GOOD
}

/** Current probability [0, 1] of recalling an expression given stability (days) and elapsed time. */
internal fun fsrsRetrievability(entry: QuizMemoryEntry?, nowMs: Long): Double {
    if (entry == null || entry.stability <= 0.0 || entry.lastAt <= 0L) return 1.0
    val elapsedDays = max(0.0, (nowMs - entry.lastAt).toDouble() / MS_PER_DAY)
    return (1.0 + elapsedDays / (9.0 * entry.stability)).pow(-1.0).coerceIn(0.0, 1.0)
}

/** Computes next DSR state after an active quiz interaction. */
internal fun fsrsReview(entry: QuizMemoryEntry?, grade: FsrsGrade, nowMs: Long): QuizMemoryEntry {
    val prev = entry ?: QuizMemoryEntry()
    val isMiss = grade == FsrsGrade.AGAIN
    val nextSeen = prev.seen + 1
    val nextMissed = if (isMiss) prev.missed + 1 else (prev.missed - 1).coerceAtLeast(0)

    if (prev.stability <= 0.0) {
        val (initS, initD) = when (grade) {
            FsrsGrade.AGAIN -> 0.4 to 7.0
            FsrsGrade.HARD -> 1.0 to 5.8
            FsrsGrade.GOOD -> 2.4 to 4.9
            FsrsGrade.EASY -> 5.8 to 3.6
        }
        return QuizMemoryEntry(
            seen = nextSeen,
            missed = nextMissed,
            lastAt = nowMs,
            stability = initS,
            difficulty = initD
        )
    }

    val r = fsrsRetrievability(prev, nowMs)
    // Mean-reverting difficulty (10% pull toward neutral 5.0 prevents permanent "Ease Hell").
    val rawD = prev.difficulty - 0.65 * (grade.value - 3)
    val nextD = (0.9 * rawD + 0.1 * 5.0).coerceIn(1.0, 10.0)

    val nextS = if (isMiss) {
        max(0.35, 0.32 * prev.stability.pow(0.45) * (11.0 - nextD).pow(0.15))
    } else {
        val gradeMult = when (grade) {
            FsrsGrade.HARD -> 0.72
            FsrsGrade.GOOD -> 1.0
            FsrsGrade.EASY -> 1.38
            FsrsGrade.AGAIN -> 0.35
        }
        val spacingBonus = (exp(0.95 * (1.0 - r)) - 1.0).coerceAtLeast(0.18)
        val growth = 1.0 + 1.85 * (11.0 - nextD) * prev.stability.pow(-0.18) * spacingBonus * gradeMult
        (prev.stability * growth).coerceIn(0.4, 365.0)
    }

    return QuizMemoryEntry(
        seen = nextSeen,
        missed = nextMissed,
        lastAt = nowMs,
        stability = nextS,
        difficulty = nextD
    )
}

/**
 * Passive soft-boost when the learner listens to a sentence containing this expression
 * during normal lesson or phrasebook playback (throttled to once per 12h per expression).
 */
internal fun fsrsPassiveBoost(entry: QuizMemoryEntry?, nowMs: Long): QuizMemoryEntry? {
    if (entry != null && entry.lastAt > 0L && nowMs - entry.lastAt < PASSIVE_BOOST_COOLDOWN_MS) {
        return null
    }
    if (entry == null || entry.stability <= 0.0) {
        return QuizMemoryEntry(
            seen = entry?.seen ?: 0,
            missed = entry?.missed ?: 0,
            lastAt = nowMs,
            stability = 1.0,
            difficulty = 5.0
        )
    }
    return entry.copy(
        lastAt = nowMs,
        stability = (entry.stability * 1.08).coerceIn(0.4, 365.0)
    )
}

/** Quiet 3-tier familiarity classification for subtle mastery feedback. */
internal fun fsrsFamiliarity(entry: QuizMemoryEntry?): FsrsFamiliarity = when {
    entry == null || (entry.seen == 0 && entry.stability <= 0.0) -> FsrsFamiliarity.UNSEEN
    entry.stability >= 10.0 -> FsrsFamiliarity.INTUITIVE
    entry.stability >= 2.0 -> FsrsFamiliarity.LEARNING
    else -> FsrsFamiliarity.NEW
}

/**
 * Whether a CHOICE card should upgrade from easy random options (Lv1) to
 * semantically/structurally confusable distractors (Lv2 易混辨析).
 */
internal fun fsrsHardChoice(entry: QuizMemoryEntry?): Boolean =
    entry != null && entry.seen >= 1 && (entry.stability >= 1.0 || entry.missed == 0)

/**
 * Whether a RECALL card should hide the English sentence skeleton and prompt with
 * pure highlighted Chinese only (Lv3 纯中直觉), relying on native audio for hint/reveal.
 */
internal fun fsrsPureZhRecall(entry: QuizMemoryEntry?): Boolean =
    entry != null && entry.missed == 0 && (entry.stability >= 5.0 || (entry.seen >= 3 && entry.stability >= 3.5))

/**
 * Progressive retrieval stage (100% real native audio throughout):
 * - Lv1 New / weak (seen == 0 or missed > 0 or S < 1.5d): fast 4-choice recognition
 * - Lv2 First consolidation (seen == 1 & clean): confusable 4-choice discrimination (易混辨析)
 * - Lv3 Consolidating (seen >= 2 & S in 2d..10d): active recall (English cloze -> pure Chinese)
 * - Lv4 Mature (S >= 10d): alternates between blind audio (LISTEN) and pure-Chinese recall
 */
internal fun fsrsTargetMode(
    entry: QuizMemoryEntry?,
    canChoice: Boolean,
    muted: Boolean,
    turnIndex: Int
): QuizCardMode {
    val s = entry?.stability ?: 0.0
    val seen = entry?.seen ?: 0
    val missed = entry?.missed ?: 0
    if (s >= 10.0 && missed == 0) {
        return if (muted) QuizCardMode.RECALL else if (turnIndex % 2 == 0) QuizCardMode.LISTEN else QuizCardMode.RECALL
    }
    if (seen == 1 && missed == 0 && canChoice) {
        return QuizCardMode.CHOICE
    }
    if (s >= 2.0 && missed == 0) {
        if (canChoice && s < 6.0 && turnIndex > 0 && turnIndex % 5 == 4) return QuizCardMode.CHOICE
        return QuizCardMode.RECALL
    }
    if (!canChoice) return QuizCardMode.RECALL
    // Even for brand-new phrases, sprinkle 1 in 4 active-recall cards after the opener for variety.
    return if (turnIndex > 0 && turnIndex % 4 == 3 && seen > 0) QuizCardMode.RECALL else QuizCardMode.CHOICE
}

/**
 * Zero-debt priority score (higher = show sooner):
 * 1) Weak / slipping below 92% retrievability (lowest R saved first — max ROI per 10 seconds!)
 * 2) Freshly learned expressions never quizzed yet (bookmarked boosted)
 * 3) Mature items ordered by lowest retrievability so every minute strengthens the weakest link.
 */
internal fun fsrsPriorityScore(
    entry: QuizMemoryEntry?,
    bookmarked: Boolean,
    nowMs: Long
): Double {
    val bookmarkBonus = if (bookmarked) 0.15 else 0.0
    if (entry == null || entry.seen == 0) {
        // Newly learned but not yet quizzed: high priority, right behind genuinely forgetting items.
        return 1.35 + bookmarkBonus
    }
    val r = fsrsRetrievability(entry, nowMs)
    val missBoost = if (entry.missed > 0) 0.65 + minOf(entry.missed, 4) * 0.15 else 0.0
    val forgettingUrgency = (1.0 - r) * 2.4
    val dueBoost = if (r < 0.92) 0.85 else 0.0
    return dueBoost + forgettingUrgency + missBoost + bookmarkBonus
}
