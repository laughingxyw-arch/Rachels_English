package com.rachelsenglish.practice

/**
 * Pure discrete-event state machine deciding when a sentence's pronunciation details
 * (spoken + cues) should unfold automatically without distracting normal playback.
 *
 * Trigger rules:
 * 1. Slow microscope speed (<= 0.65x) -> auto-expand active sentence.
 * 2. Manual replay of the same sentence within 12s -> auto-expand that sentence.
 * 3. Backtracking to the previous sentence within 5s after auto-advance -> auto-expand.
 * 4. Single-sentence loop (SENTENCE, non-drill) entering pass #2+ -> auto-expand.
 *
 * Anti-noise guards:
 * - Drill mode's automatic 3x repeats never auto-expand on their own.
 * - Explicit manual collapse always overrides auto triggers for the current sentence stay.
 * - Advancing to a new sentence resets manual/auto overrides so the next card stays clean.
 */
internal class SmartCuesTracker(
    private val replayWindowMs: Long = REPLAY_WINDOW_MS,
    private val backtrackWindowMs: Long = BACKTRACK_WINDOW_MS
) {
    companion object {
        const val REPLAY_WINDOW_MS = 12_000L
        const val BACKTRACK_WINDOW_MS = 5_000L
        const val SLOW_SPEED_THRESHOLD = 0.66f
    }

    private var currentSentenceId: Int = -1
    private var autoExpandedSentenceId: Int? = null
    private var manualOverride: Pair<Int, Boolean>? = null
    private var lastHeardSentenceId: Int? = null
    private var lastHeardAtMs: Long = -1L
    private var lastAutoAdvancedFromId: Int? = null
    private var lastAutoAdvancedAtMs: Long = -1L

    fun reset(sentenceId: Int = -1) {
        currentSentenceId = sentenceId
        autoExpandedSentenceId = null
        manualOverride = null
        lastHeardSentenceId = null
        lastHeardAtMs = -1L
        lastAutoAdvancedFromId = null
        lastAutoAdvancedAtMs = -1L
    }

    fun onManualStart(sentenceId: Int, nowMs: Long) {
        if (sentenceId != currentSentenceId) {
            manualOverride = null
            autoExpandedSentenceId = null
        }
        val replayedWithinWindow = lastHeardSentenceId == sentenceId &&
            lastHeardAtMs >= 0L && (nowMs - lastHeardAtMs) in 0L..replayWindowMs
        val backtrackedWithinWindow = lastAutoAdvancedFromId == sentenceId &&
            lastAutoAdvancedAtMs >= 0L && (nowMs - lastAutoAdvancedAtMs) in 0L..backtrackWindowMs

        if (replayedWithinWindow || backtrackedWithinWindow) {
            autoExpandedSentenceId = sentenceId
        }
        currentSentenceId = sentenceId
        lastHeardSentenceId = sentenceId
        lastHeardAtMs = nowMs
        if (lastAutoAdvancedFromId != null && lastAutoAdvancedFromId != sentenceId) {
            lastAutoAdvancedFromId = null
            lastAutoAdvancedAtMs = -1L
        }
    }

    fun onAutoAdvance(
        fromSentenceId: Int,
        toSentenceId: Int,
        loopMode: PracticeLoop,
        drill: Boolean,
        nowMs: Long
    ) {
        if (toSentenceId == fromSentenceId) {
            // Single-sentence loop pass #2+ unfolds cues; Drill mode's automatic repeats stay calm.
            if (loopMode == PracticeLoop.SENTENCE && !drill) {
                autoExpandedSentenceId = toSentenceId
            }
            currentSentenceId = toSentenceId
            return
        }
        lastAutoAdvancedFromId = fromSentenceId
        lastAutoAdvancedAtMs = nowMs
        currentSentenceId = toSentenceId
        autoExpandedSentenceId = null
        manualOverride = null
        lastHeardSentenceId = toSentenceId
        lastHeardAtMs = nowMs
    }

    fun onManualToggle(sentenceId: Int, currentlyExpanded: Boolean) {
        val next = !currentlyExpanded
        manualOverride = sentenceId to next
        if (!next && autoExpandedSentenceId == sentenceId) {
            autoExpandedSentenceId = null
        }
        currentSentenceId = sentenceId
    }

    fun shouldExpand(sentenceId: Int, cuesEnabled: Boolean, speed: Float): Boolean {
        if (!cuesEnabled) return false
        manualOverride?.takeIf { it.first == sentenceId }?.let { return it.second }
        if (speed <= SLOW_SPEED_THRESHOLD) return true
        return autoExpandedSentenceId == sentenceId
    }
}
