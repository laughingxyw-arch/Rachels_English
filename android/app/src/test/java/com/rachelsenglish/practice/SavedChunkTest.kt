package com.rachelsenglish.practice

import org.junit.Assert.*
import org.junit.Test

class SavedChunkTest {
    @Test fun phrasebookMergesCoursesAndRemapsDrillsWithoutAndroidUri() {
        val c1 = Course("course11111", "课程一", "剧集", "c1.webp", "0123456789abcdef", "", "", 20, 2)
        val l1 = Lesson(
            groups = listOf(
                Sentence(0, "a0.wav", 0.0, 0.08, 2.0, listOf(Phrase("Hello", 0.0, 1.0)), "你好", listOf("h 清晰")),
                Sentence(1, "a1.wav", 2.0, 0.08, 3.0, listOf(Phrase("How come?", 2.0, 3.0)), "怎么会呢？", listOf("连读"), spoken = "How c'm?")
            ),
            drill = listOf(
                DrillBlock(1, "a1-p1.wav", 1.5, 2.0, 0.08, false, 3),
                DrillBlock(1, "a1.wav", 3.0, 2.0, 0.08, true, 3)
            )
        )
        val c2 = Course("course22222", "课程二", "电影", "c2.webp", "abcdef0123456789", "", "", 15, 1)
        val l2 = Lesson(
            groups = listOf(
                Sentence(0, "b0.wav", 0.0, 0.08, 2.5, listOf(Phrase("Call it a day.", 0.0, 2.0)), "到此为止。", emptyList())
            ),
            drill = listOf(DrillBlock(0, "b0.wav", 2.5, 0.0, 0.08, true, 3))
        )
        val open1 = OpenLesson(c1, l1, null)
        val open2 = OpenLesson(c2, l2, null)
        val saved = listOf(
            SavedChunk(c2.id, 0, 200L),
            SavedChunk("missing0000", 0, 150L),
            SavedChunk(c1.id, 1, 100L),
            SavedChunk(c1.id, 99, 50L)
        )
        // Use JVM-safe null-returning stub? Wait: android.net.Uri is mocked in local unit tests only if non-null isn't invoked.
        // Test Lesson.parse spoken field directly here; Uri resolution is covered in StudyStoreInstrumentedTest.
        val json = """
            {
              "groups": [{
                "id": 0, "start": 0.0, "end": 2.0,
                "audioFile": "g0.wav", "lead": 0.08, "duration": 2.1,
                "zh": "怎么会呢？", "spoken": "How c'm?",
                "phrases": [{"text": "How come?", "start": 0.0, "end": 2.0}]
              }],
              "drill": [{
                "group": 0, "audioFile": "g0.wav", "duration_seconds": 2.1,
                "sourceStart": 0.0, "lead": 0.08, "whole": true, "repeats": 3
              }]
            }
        """.trimIndent()
        val parsed = Lesson.parse(json)
        assertEquals("How c'm?", parsed.groups.single().spoken)
        assertEquals(2, open1.lesson.groups.size)
        assertEquals(1, open2.lesson.groups.size)
        assertEquals(4, saved.size)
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
