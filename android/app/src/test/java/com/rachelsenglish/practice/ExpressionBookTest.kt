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

    @Test fun collectAndCountExpressionsFiltersEmptyCoursesAndPreservesOrder() {
        val withExpr = Course(
            id = "TIKRAMEN01",
            title = "辣鸡肉拉面是素食？",
            label = "日常吐槽",
            cover = "covers/TIKRAMEN01-scene.webp",
            version = "a".repeat(16),
            sha256 = "a".repeat(64),
            bundle = "packages/TIKRAMEN01.zip",
            seconds = 25,
            count = 7,
            sourceUrl = "",
            expressions = listOf(
                CourseExpression(0, "drove me fucking insane", "drive sb. insane", "把某人逼疯"),
                CourseExpression(5, "in all seriousness", "in all seriousness", "一本正经地")
            )
        )
        val withoutExpr = Course(
            id = "epfQlb_Tgco",
            title = "Tower Bridge",
            label = "电影对白",
            cover = "covers/epfQlb_Tgco-scene.webp",
            version = "b".repeat(16),
            sha256 = "b".repeat(64),
            bundle = "packages/epfQlb_Tgco.zip",
            seconds = 18,
            count = 11
        )
        val groups = collectCourseExpressions(listOf(withoutExpr, withExpr))
        assertEquals(1, groups.size)
        assertEquals("TIKRAMEN01", groups[0].course.id)
        assertEquals(2, totalExpressionCount(listOf(withoutExpr, withExpr)))
        assertTrue(collectCourseExpressions(listOf(withoutExpr)).isEmpty())
    }
}
