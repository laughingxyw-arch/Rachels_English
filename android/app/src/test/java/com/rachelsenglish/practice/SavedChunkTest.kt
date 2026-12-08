package com.rachelsenglish.practice

import org.junit.Assert.*
import org.junit.Test

class SavedChunkTest {
    @Test fun savedChunkActiveStateAndSentenceMetadataRemainConsistent() {
        val active = SavedChunk("course11111", 1, savedAt = 200L, deletedAt = 100L)
        val deleted = SavedChunk("course11111", 2, savedAt = 100L, deletedAt = 200L)
        val tied = SavedChunk("course11111", 3, savedAt = 200L, deletedAt = 200L)
        assertTrue(active.active)
        assertFalse(deleted.active)
        assertFalse(tied.active)
        val sentence = Sentence(
            id = 0,
            audioFile = "a1.wav",
            start = 2.0,
            lead = 0.08,
            duration = 3.0,
            phrases = listOf(Phrase("How come?", 2.0, 3.0)),
            translation = "怎么会呢？",
            cues = listOf("连读"),
            spoken = "How c'm?",
            originCourseId = "HIMYM010402",
            originSentenceId = 74,
            originCourseTitle = "寻妈记 · 重新联系与道歉"
        )
        assertEquals("How c'm?", sentence.spoken)
        assertEquals("HIMYM010402", sentence.originCourseId)
        assertEquals(74, sentence.originSentenceId)
    }

    @Test fun mergeSavedChunksUsesLastWriteWinsTombstones() {
        val local = listOf(
            SavedChunk("HIMYM010102", 4, savedAt = 1000L, deletedAt = 0L),
            SavedChunk("epfQlb_Tgco", 0, savedAt = 500L, deletedAt = 2500L)
        )
        val remote = listOf(
            SavedChunk("HIMYM010102", 4, savedAt = 1000L, deletedAt = 2000L),
            SavedChunk("epfQlb_Tgco", 0, savedAt = 3000L, deletedAt = 0L),
            SavedChunk("4dXbgvm4_7g", 2, savedAt = 1500L, deletedAt = 0L)
        )
        val merged = mergeSavedChunks(local, remote)
        assertEquals(3, merged.size)
        val byKey = merged.associateBy { it.courseId to it.sentenceId }
        assertFalse("Deleted remotely later must stay deleted", byKey["HIMYM010102" to 4]!!.active)
        assertTrue("Re-saved remotely later must become active", byKey["epfQlb_Tgco" to 0]!!.active)
        assertTrue("Remote-only chunk must be preserved", byKey["4dXbgvm4_7g" to 2]!!.active)
    }
}
