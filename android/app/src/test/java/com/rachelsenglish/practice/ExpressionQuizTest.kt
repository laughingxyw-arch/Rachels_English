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

    @Test fun learnedPoolRequiresRealListeningOrBookmarkAndNeverAmbushesPeekedCourses() {
        val courses = sampleCourses()
        val learned = collectLearnedExpressions(
            courses = courses,
            // COURSE_A (30s): threshold = 120s -> 150s qualifies!
            // COURSE_B (30s): only peeked (seenCourseIds + lastCourseId + 30s) -> must NOT qualify!
            // HIMYM_LONG (211s): threshold = 600s -> 90s does NOT qualify as a whole course,
            //   so ONLY sentence 3 (listened 3 times) and sentence 24 (bookmarked) qualify!
            practicedMsByCourse = mapOf("COURSE_A" to 150_000L, "COURSE_B" to 30_000L, "HIMYM_LONG" to 90_000L),
            seenCourseIds = setOf("COURSE_A", "COURSE_B", "HIMYM_LONG"),
            lastCourseId = "COURSE_B",
            savedKeys = setOf("HIMYM_LONG" to 24),
            maxPositionFor = { if (it == "HIMYM_LONG") 25 else 5 },
            sentenceListens = mapOf("HIMYM_LONG:3" to 3, "COURSE_B:0" to 2)
        )
        val keys = learned.map { it.key }.toSet()
        assertTrue("Deeply practiced short course (>= 2 min) must be included", "COURSE_A:0:0" in keys)
        assertFalse("Peeked course COURSE_B with only 2 listens must NOT be quizzed", keys.any { it.startsWith("COURSE_B:") })
        assertTrue("Sentence listened 3 times must unlock its expression", "HIMYM_LONG:3:0" in keys)
        assertTrue("Bookmarked sentence must immediately unlock its expression", "HIMYM_LONG:24:1" in keys)
        assertFalse("Unreached sentence 74 must NOT be quizzed", "HIMYM_LONG:74:2" in keys)

        // Sentence listen counter serialization round-trips cleanly.
        val listens = mapOf("COURSE_A:2" to 4, "HIMYM_LONG:3" to 3)
        assertEquals(listens, parseSentenceListens(serializeSentenceListens(listens)))
        assertEquals(120_000L, courseQuizMasteryThresholdMs(30))
        assertEquals(270_000L, courseQuizMasteryThresholdMs(90))
        assertEquals(600_000L, courseQuizMasteryThresholdMs(350))
    }

    @Test fun pickNextCardUsesFsrsPriorityAndProgressiveModes() {
        val courses = sampleCourses()
        val all = flattenExpressions(courses)
        val learned = all.filter { it.course.id == "COURSE_A" }
        val now = 20L * 86_400_000L
        val memory = mapOf(
            "COURSE_A:0:0" to QuizMemoryEntry(seen = 2, missed = 3, lastAt = now - 86_400_000L, stability = 0.5, difficulty = 7.0),
            "COURSE_A:1:1" to QuizMemoryEntry(seen = 3, missed = 0, lastAt = now - 8 * 86_400_000L, stability = 4.0, difficulty = 4.5),
            "COURSE_A:2:2" to QuizMemoryEntry(seen = 5, missed = 0, lastAt = now - 25 * 86_400_000L, stability = 14.0, difficulty = 3.8)
        )
        // Weak card (S < 2d) should get CHOICE with 4 verbatim spoken options containing the answer.
        val weakOnly = learned.filter { it.key == "COURSE_A:0:0" }
        val first = pickNextQuizCard(weakOnly, all, memory, emptySet(), emptyList(), turnIndex = 0, muted = false, nowMs = now, random = Random(42))
        assertNotNull(first)
        assertEquals(QuizCardMode.CHOICE, first!!.mode)
        assertEquals(4, first.options.size)
        assertTrue(quizOptionText(first.expression) in first.options)

        // Consolidating card (2d <= S < 10d) should upgrade to active RECALL.
        val midOnly = learned.filter { it.key == "COURSE_A:1:1" }
        val second = pickNextQuizCard(midOnly, all, memory, emptySet(), emptyList(), turnIndex = 0, muted = false, nowMs = now, random = Random(42))
        assertNotNull(second)
        assertEquals(QuizCardMode.RECALL, second!!.mode)
        assertTrue(second.rescueHint)

        // Mature card (S >= 10d) should upgrade to audio-first LISTEN when unmuted, and fall back to RECALL when muted.
        val matureOnly = learned.filter { it.key == "COURSE_A:2:2" }
        val listenCard = pickNextQuizCard(matureOnly, all, memory, emptySet(), emptyList(), turnIndex = 0, muted = false, nowMs = now, random = Random(42))
        assertNotNull(listenCard)
        assertEquals(QuizCardMode.LISTEN, listenCard!!.mode)
        val mutedCard = pickNextQuizCard(matureOnly, all, memory, emptySet(), emptyList(), turnIndex = 0, muted = true, nowMs = now, random = Random(42))
        assertNotNull(mutedCard)
        assertEquals(QuizCardMode.RECALL, mutedCard!!.mode)
    }

    @Test fun milestoneTitlesCelebrateCrossedThresholdsAndPerfectBatches() {
        assertTrue(quizMilestoneTitle(50, 49, false).contains("50"))
        assertTrue(quizMilestoneTitle(5, 4, true).contains("5"))
        assertTrue(quizMilestoneTitle(10, 9, false).contains("5"))
    }

    @Test fun memoryAndDailyStatsRoundTripCleanly() {
        val mem = mapOf("A:0:0" to QuizMemoryEntry(seen = 4, missed = 1, lastAt = 123456L, stability = 3.25, difficulty = 4.8))
        assertEquals(mem, parseQuizMemory(serializeQuizMemory(mem)))
        // Legacy 4-column records migrate cleanly into FSRS entries.
        val migrated = parseQuizMemory("B:1:0|2|0|999999")
        assertEquals(2, migrated["B:1:0"]?.seen)
        assertTrue((migrated["B:1:0"]?.stability ?: 0.0) > 1.0)
        val daily = mapOf(
            "2027-01-01" to QuizDailyStat(cards = 15, rounds = 1),
            "2027-01-02" to QuizDailyStat(
                cards = 8,
                rounds = 1,
                exprKeys = listOf("A:0:0", "B:2:1"),
                missedKeys = setOf("B:2:1")
            )
        )
        assertEquals(daily, parseQuizDaily(serializeQuizDaily(daily)))
        // Legacy 3-column daily stats parse cleanly with empty phrase lists.
        val legacyDaily = parseQuizDaily("2026-12-31|12|2")
        assertEquals(QuizDailyStat(cards = 12, rounds = 2), legacyDaily["2026-12-31"])
    }

    @Test fun verbatimClozeAndPatternFootnotePreferSpokenIntuition() {
        val expr = CourseExpression(
            group = 5,
            text = "have got to",
            phrase = "have got to do sth.",
            zh = "必须做某事；非得……不可",
            sentence = "Joey, I have got to tell you something.",
            sentenceZh = "乔伊，我必须告诉你一件事。"
        )
        assertEquals("have got to", quizOptionText(expr))
        val parts = quizClozeParts(expr.sentence, quizOptionText(expr))
        assertNotNull(parts)
        assertEquals("Joey, I ", parts!!.before)
        assertEquals("have got to", parts.target)
        assertEquals(" tell you something.", parts.after)
        assertEquals("通用表达 · have got to do sth. · 必须做某事", quizPatternFootnote(expr))

        val exactExpr = CourseExpression(0, "in all seriousness", "in all seriousness", "一本正经地；说真的")
        assertEquals("一本正经地", quizPatternFootnote(exactExpr))

        // Parenthetical English translator notes in Chinese subtitles must be stripped so prompts never leak answers.
        assertEquals(
            "罗宾！哇，这也太巧了吧？",
            sanitizeQuizPromptZh("罗宾！哇，这也太巧了吧？（what are the odds 常用来感叹巧合，不一定是在问概率。）")
        )
        assertEquals(
            "所以，你就是像个小怂包一样临阵退缩了。",
            sanitizeQuizPromptZh("所以，你就是像个小怂包一样临阵退缩了。（chicken out 指因害怕而临阵退缩。）")
        )
        assertEquals(
            "B，吃素随便；C，鬼才在乎呢。",
            sanitizeQuizPromptZh("B（Be），吃素随便；C（See），鬼才在乎呢。")
        )

        // Exact in-sentence Chinese target highlight locks attention onto the tested clause.
        val zhSpanParts = quizZhHighlightParts(
            sentenceZh = "哦，不知道呢，大概跟迈克一起过吧，就是我最近在约会的那个男生。",
            zhSpan = "就是我最近在约会的那个男生",
            fallbackZh = "正在和某人约会/交往"
        )
        assertNotNull(zhSpanParts)
        assertEquals("哦，不知道呢，大概跟迈克一起过吧，", zhSpanParts!!.before)
        assertEquals("就是我最近在约会的那个男生", zhSpanParts.target)
        assertEquals("。", zhSpanParts.after)

        // Falls back cleanly to matching gloss when explicit zhSpan is absent.
        val fallbackParts = quizZhHighlightParts(
            sentenceZh = "她们竟然一本正经地问我，辣鸡肉拉面是不是素食。",
            zhSpan = "",
            fallbackZh = "一本正经地；极其认真地"
        )
        assertNotNull(fallbackParts)
        assertEquals("一本正经地", fallbackParts!!.target)
    }
}
