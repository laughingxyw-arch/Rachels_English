package com.rachelsenglish.practice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressionBookTest {
    @Test fun findExpressionRangesMatchesCaseInsensitiveAndNonOverlapping() {
        val sentence = "I'm taking their order, and right off the bat they hit me with the fact that two of them are vegetarian."
        val expressions = listOf(
            Expression("hit me with", "hit sb. with sth.", "突然抛给某人"),
            Expression("Right Off The Bat", "right off the bat", "一上来就")
        )
        val ranges = findExpressionRanges(sentence, expressions)
        assertEquals(2, ranges.size)
        assertEquals("right off the bat", sentence.substring(ranges[0]))
        assertEquals("hit me with", sentence.substring(ranges[1]))
    }

    @Test fun findExpressionRangesIgnoresMissingAndOverlappingExpressions() {
        val sentence = "Three fucking bitches tonight that actually drove me fucking insane."
        val expressions = listOf(
            Expression("drove me fucking insane", "drive sb. insane", "把某人逼疯"),
            Expression("fucking insane", "insane", "疯了"),
            Expression("not present", "missing", "不存在")
        )
        val ranges = findExpressionRanges(sentence, expressions)
        assertEquals(1, ranges.size)
        assertEquals("drove me fucking insane", sentence.substring(ranges[0]))
    }

    @Test fun lessonParseReadsOptionalExpressionsAndKeepsBackwardCompatibility() {
        val raw = """
            {
              "groups": [
                {
                  "id": 0,
                  "start": 0.0,
                  "end": 2.0,
                  "zh": "一上来就问我。",
                  "phrases": [{"text": "Right off the bat.", "start": 0.0, "end": 2.0}],
                  "audioFile": "audio/sample/g01.m4a",
                  "lead": 0.08,
                  "duration": 2.1,
                  "expressions": [
                    {"text": "Right off the bat", "phrase": "right off the bat", "zh": "一上来就"}
                  ]
                },
                {
                  "id": 1,
                  "start": 2.0,
                  "end": 3.5,
                  "zh": "没问题。",
                  "phrases": [{"text": "That's fine.", "start": 2.0, "end": 3.5}],
                  "audioFile": "audio/sample/g02.m4a",
                  "lead": 0.08,
                  "duration": 1.6
                }
              ],
              "drill": [
                {"group": 0, "whole": true, "audioFile": "audio/sample/g01.m4a", "duration_seconds": 2.1, "sourceStart": 0.0, "lead": 0.08, "repeats": 3}
              ]
            }
        """.trimIndent()
        val lesson = Lesson.parse(raw)
        assertEquals(1, lesson.groups[0].expressions.size)
        assertEquals("right off the bat", lesson.groups[0].expressions[0].phrase)
        assertTrue(lesson.groups[1].expressions.isEmpty())
    }

    @Test fun parseCatalogSupportsExpressionsAndNoSourceFlag() {
        val sha = "a".repeat(64)
        val ver = "a".repeat(16)
        val raw = """
            {
              "schemaVersion": 1,
              "courses": [
                {
                  "id": "TIKRAMEN01",
                  "title": "辣鸡肉拉面是素食？",
                  "label": "日常吐槽",
                  "cover": "covers/TIKRAMEN01-scene.webp",
                  "version": "$ver",
                  "sha256": "$sha",
                  "bundle": "packages/TIKRAMEN01-$ver.zip",
                  "sourceSeconds": 25.25,
                  "groupCount": 7,
                  "noSource": true,
                  "expressions": [
                    {"group": 5, "text": "in all seriousness", "phrase": "in all seriousness", "zh": "一本正经地"}
                  ]
                },
                {
                  "id": "epfQlb_Tgco",
                  "title": "Tower Bridge",
                  "label": "电影对白",
                  "cover": "covers/epfQlb_Tgco-scene.webp",
                  "version": "$ver",
                  "sha256": "$sha",
                  "bundle": "packages/epfQlb_Tgco-$ver.zip",
                  "sourceSeconds": 18.0,
                  "groupCount": 11
                }
              ]
            }
        """.trimIndent()
        val courses = CourseRepository.parseCatalog(raw)
        assertEquals("", courses[0].sourceUrl)
        assertEquals("https://www.youtube.com/watch?v=epfQlb_Tgco", courses[1].sourceUrl)
        assertEquals(1, courses[0].expressions.size)
        assertEquals(5, courses[0].expressions[0].group)
        assertEquals(1, totalExpressionCount(courses))
        val groups = collectCourseExpressions(courses)
        assertEquals(1, groups.size)
        assertEquals("TIKRAMEN01", groups[0].course.id)
    }
}
