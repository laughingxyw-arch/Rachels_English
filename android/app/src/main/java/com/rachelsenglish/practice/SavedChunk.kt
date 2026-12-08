package com.rachelsenglish.practice

import android.net.Uri

data class SavedChunk(val courseId: String, val sentenceId: Int, val savedAt: Long, val deletedAt: Long = 0L) {
    val active: Boolean get() = savedAt > deletedAt
}

/** Last-write-wins merge across devices using monotonic savedAt / deletedAt timestamps. */
fun mergeSavedChunks(local: List<SavedChunk>, remote: List<SavedChunk>): List<SavedChunk> {
    val merged = linkedMapOf<Pair<String, Int>, SavedChunk>()
    fun ingest(item: SavedChunk) {
        val key = item.courseId to item.sentenceId
        val prev = merged[key]
        merged[key] = if (prev == null) item else SavedChunk(
            courseId = item.courseId,
            sentenceId = item.sentenceId,
            savedAt = maxOf(prev.savedAt, item.savedAt),
            deletedAt = maxOf(prev.deletedAt, item.deletedAt)
        )
    }
    remote.forEach(::ingest)
    local.forEach(::ingest)
    return merged.values.sortedByDescending { it.savedAt }
}

fun buildPhrasebookLesson(
    saved: List<SavedChunk>,
    loaded: Map<String, OpenLesson>,
    resolveAudio: (OpenLesson, String) -> Uri
): OpenLesson? {
    val activeSaved = saved.filter { it.active }
    if (activeSaved.isEmpty()) return null
    val sentences = mutableListOf<Sentence>()
    val drillBlocks = mutableListOf<DrillBlock>()
    val audioUris = mutableMapOf<String, Uri>()
    var totalSeconds = 0.0

    for (chunk in activeSaved) {
        val open = loaded[chunk.courseId] ?: continue
        val original = open.lesson.groups.getOrNull(chunk.sentenceId) ?: continue
        val newId = sentences.size
        val sentenceKey = "${chunk.courseId}/${original.audioFile}"
        audioUris[sentenceKey] = resolveAudio(open, original.audioFile)

        sentences.add(
            original.copy(
                id = newId,
                audioFile = sentenceKey,
                originCourseId = chunk.courseId,
                originSentenceId = original.id,
                originCourseTitle = open.course.title
            )
        )
        totalSeconds += original.duration

        val matchingDrills = open.lesson.drill.filter { it.group == original.id }
        if (matchingDrills.isNotEmpty()) {
            for (block in matchingDrills) {
                val blockKey = "${chunk.courseId}/${block.audioFile}"
                audioUris[blockKey] = resolveAudio(open, block.audioFile)
                drillBlocks.add(block.copy(group = newId, audioFile = blockKey))
            }
        } else {
            drillBlocks.add(
                DrillBlock(
                    group = newId,
                    audioFile = sentenceKey,
                    duration = original.duration,
                    sourceStart = original.start,
                    lead = original.lead,
                    whole = true,
                    repeats = 3
                )
            )
        }
    }

    if (sentences.isEmpty()) return null
    val virtualCourse = Course(
        id = PHRASEBOOK_COURSE_ID,
        title = "直觉句库",
        label = "我的收藏 · ${sentences.size} 句",
        cover = "",
        version = "",
        sha256 = "",
        bundle = "",
        seconds = totalSeconds.toInt().coerceAtLeast(1),
        count = sentences.size,
        sourceUrl = ""
    )
    return OpenLesson(
        course = virtualCourse,
        lesson = Lesson(sentences, drillBlocks, continuous = null),
        directory = null,
        offlineFallback = false,
        audioUris = audioUris
    )
}
