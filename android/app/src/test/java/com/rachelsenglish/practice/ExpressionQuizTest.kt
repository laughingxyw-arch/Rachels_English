package com.rachelsenglish.practice

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ExpressionQuizTest {
    private fun sampleCourses(): List<Course> {
        val exprsA = (0 until 10).map { i ->
            CourseExpression(i, "sample text a$i", "phrase a$i", "中文释义 A$i")
        }
        val exprsB = (0 until 10).map { i ->
            CourseExpression(i, "sample text b$i", "phrase b$i", "中文释义 B$i")
        }
        val exprsLong = listOf(
            CourseExpression(3, "early text", "early phrase", "前面学过的表达"),
            CourseExpression(24, "mid text", "mid phrase", "刚听到的表达"),
            CourseExpression(74, "late text", "late phrase", "还没听到的后半段表达")
        )
        return listOf(
            Course("COURSE_A", "纽约街采 · 测试", "街采", "a.webp", "1", "s", "b", 30, 10, expressions = exprsA, category = "street"),
            Course("COURSE_B", "科比 · 经典访谈", "访谈", "b.webp", "1", "s", "b", 30, 10, expressions = exprsB, category = "interview"),
            Course("HIMYM_LONG", "寻妈记 · 初次约会", "S01E01", "c.webp", "1", "s", "b", 211, 80, expressions = exprsLong, category = "screen")
        )
    }

    @Test fun learnedPoolExcludesUnlearnedCoursesAndUnreachedLongEpisodeSentences() {
        val courses = sampleCourses()
        val learned = collectLearnedExpressions(
            courses = courses,
            practicedMsByCourse = mapOf("COURSE_A" to 60_000L, "HIMYM_LONG" to 90_000L),
            seenCourseIds = setOf("COURSE_A", "HIMYM_LONG"),
            lastCourseId = "HIMYM_LONG",
            savedKeys = emptySet(),
            maxPositionFor = { if (it == "HIMYM_LONG") 25 else 0 }
        )
        val keys = learned.map { it.key }.toSet()
        assertTrue("Practiced short course must be included", "COURSE_A:0:0" in keys)
        assertFalse("Never-opened course COURSE_B must NOT be quizzed", keys.any { it.startsWith("COURSE_B:") })
        assertTrue("Reached early sentence in long episode must be included", "HIMYM_LONG:3:0" in keys)
        assertTrue("Reached mid sentence in long episode must be included", "HIMYM_LONG:24:1" in keys)
        assertFalse("Unreached sentence 74 while at sentence 25 must NOT be quizzed", "HIMYM_LONG:74:2" in keys)
    }

    @Test fun pickNextCardPrioritizesWeakAndMixesModesCleanly() {
        val courses = sampleCourses()
        val all = flattenExpressions(courses)
        val learned = all.filter { it.course.id == "COURSE_A" }
        val memory = mapOf("COURSE_A:0:0" to QuizMemoryEntry(seen = 2, missed = 3, lastAt = 1000L))
        val first = pickNextQuizCard(learned, all, memory, emptySet(), emptyList(), turnIndex = 0, random = Random(42))
        assertNotNull(first)
        assertEquals(QuizCardMode.CHOICE, first!!.mode)
        assertEquals(4, first.options.size)
        assertTrue(first.expression.phrase in first.options)

        val third = pickNextQuizCard(learned, all, memory, emptySet(), listOf(first.key), turnIndex = 2, random = Random(42))
        assertNotNull(third)
        assertEquals(QuizCardMode.RECALL, third!!.mode)
    }

    @Test fun milestoneTitlesCelebrateCrossedThresholdsAndPerfectBatches() {
        assertTrue(quizMilestoneTitle(50, 49, false).contains("50"))
        assertTrue(quizMilestoneTitle(5, 4, true).contains("5"))
        assertTrue(quizMilestoneTitle(10, 9, false).contains("5"))
    }

    @Test fun memoryAndDailyStatsRoundTripCleanly() {
        val mem = mapOf("A:0:0" to QuizMemoryEntry(seen = 4, missed = 1, lastAt = 123456L))
        assertEquals(mem, parseQuizMemory(serializeQuizMemory(mem)))
        val daily = mapOf("2027-01-01" to QuizDailyStat(cards = 15, rounds = 1))
        assertEquals(daily, parseQuizDaily(serializeQuizDaily(daily)))
    }
}
