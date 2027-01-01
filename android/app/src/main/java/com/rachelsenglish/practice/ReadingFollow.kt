package com.rachelsenglish.practice

/** Delay after the user stops touching/scrolling before auto-center smoothly resumes while playing. */
internal const val READING_FOLLOW_IDLE_RESUME_MS = 6_000L

/** All coordinates are relative to the list viewport, excluding its floating controls. */
internal fun readingFollowDelta(top: Float,height: Float,viewport: Float,focusTop: Float=0f,focusBottom: Float=height): Float {
    if(viewport<=0f||height<=0f)return 0f
    val upper=viewport*.28f;val lower=viewport*.72f
    val start=if(height<=lower-upper)top else top+focusTop
    val end=if(height<=lower-upper)top+height else top+focusBottom
    return if(start<upper||end>lower)(start+end)/2f-viewport*.5f else 0f
}

/** Smoothly brings the active sentence back to the vertical middle of the reading viewport. */
internal fun readingCenterDelta(top: Float,height: Float,viewport: Float,focusTop: Float=0f,focusBottom: Float=height): Float {
    if(viewport<=0f||height<=0f)return 0f
    val band=viewport*.44f
    val start=if(height<=band)top else top+focusTop
    val end=if(height<=band)top+height else top+focusBottom
    val delta=(start+end)/2f-viewport*.5f
    return if(kotlin.math.abs(delta)>6f)delta else 0f
}

internal data class ReadingFollowRequest(
    val selected: Int,
    val playing: Boolean,
    val task: Int,
    val dragging: Boolean,
    val focus: Pair<Int,Int>?,
    val resumeTick: Int = 0
)
