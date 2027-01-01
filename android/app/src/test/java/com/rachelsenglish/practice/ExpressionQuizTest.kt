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
        return listOf(
            Course("COURSE_A", "纽约街采 · 测试", "街采", "a.webp", "1", "s", "b", 30, 10, expressions = exprsA, category = "street"),
            Course("COURSE_B", "科比 · 经典访谈", "访谈", "b.webp", "1", "s", "b", 30, 10, expressions = exprsB, category = "interview")
        )
    }

    @Test fun deckBuilds15CardsPrioritizingWeakAndUnseenWithMixedModes() {
        val courses = sampleCourses()
        val memory = mapOf(
            "COURSE_A:0:0" to QuizMemoryEntry(seen = 3, missed = 2, lastAt = 1000L),
            "COURSE_B:1:1" to QuizMemoryEntry(seen = 2, missed = 1, lastAt = 2000L),
            "COURSE_A:2:2" to QuizMemoryEntry(seen = 5, missed = 0, lastAt = 999999L)
        )
        val deck = buildQuizDeck(courses, memory, count = 15, random = Random(42))
        assertEquals(15, deck.size)
        val keys = deck.map { it.key }.toSet()
        assertTrue("Missed expression should be prioritized", "COURSE_A:0:0" in keys)
        assertTrue("Second missed expression should be prioritized", "COURSE_B:1:1" in keys)
        val choiceCards = deck.filter { it.mode == QuizCardMode.CHOICE }
        val recallCards = deck.filter { it.mode == QuizCardMode.RECALL }
        assertTrue("Deck should mix choice and recall cards", choiceCards.size >= 8 && recallCards.size >= 4)
        assertEquals("First card should be CHOICE for immediate momentum", QuizCardMode.CHOICE, deck.first().mode)
        choiceCards.forEach { c ->
            assertEquals(4, c.options.size)
            assertEquals(4, c.options.distinct().size)
            assertTrue(c.expression.phrase in c.options)
        }
    }

    @Test fun requeueInsertsRetryCardSeveralCardsAhead() {
        val deck = buildQuizDeck(sampleCourses(), emptyMap(), count = 8, random = Random(7))
        val target = deck[1]
        val next = requeueQuizCard(deck, currentIndex = 1, card = target)
        assertEquals(deck.size + 1, next.size)
        assertEquals(target.key, next[5].key)
        assertTrue(next[5].isRetry)
    }

    @Test fun milestoneTitlesCelebrateCrossedThresholdsAndPerfectRounds() {
        assertTrue(quizMilestoneTitle(3, 55, 40, false, 4, 15).contains("50"))
        assertTrue(quizMilestoneTitle(1, 15, 0, true, 15, 15).contains("第 1 轮"))
        assertTrue(quizMilestoneTitle(2, 30, 15, true, 15, 15).contains("零卡壳"))
        assertTrue(quizMilestoneTitle(4, 65, 50, false, 9, 15).contains("9 连击"))
    }

    @Test fun memoryAndDailyStatsRoundTripJsonCleanly() {
        val mem = mapOf("A:0:0" to QuizMemoryEntry(seen = 4, missed = 1, lastAt = 123456L))
        assertEquals(mem, parseQuizMemory(serializeQuizMemory(mem)))
        val daily = mapOf("2027-01-01" to QuizDailyStat(cards = 15, rounds = 1))
        assertEquals(daily, parseQuizDaily(serializeQuizDaily(daily)))
    }
}
