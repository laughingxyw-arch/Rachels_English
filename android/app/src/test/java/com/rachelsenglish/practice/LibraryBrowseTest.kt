package com.rachelsenglish.practice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBrowseTest {
    private fun sampleCourse(
        id: String,
        title: String,
        label: String,
        category: String = "",
        series: String = "",
        seriesTitle: String = ""
    ) = Course(
        id = id,
        title = title,
        label = label,
        cover = "covers/$id-scene.webp",
        version = "0123456789abcdef",
        sha256 = "0".repeat(64),
        bundle = "packages/$id.zip",
        seconds = 35,
        count = 8,
        category = category,
        series = series,
        seriesTitle = seriesTitle
    )

    @Test fun resolvesExplicitAndFallbackCategories() {
        assertEquals(LibraryCategory.STREET, resolveCourseCategory(sampleCourse("CALEB950NY", "纽约街采", "纽约街采 · 真实对话", category = "street")))
        assertEquals(LibraryCategory.INTERVIEW, resolveCourseCategory(sampleCourse("KOBE2009G2", "科比", "NBA 访谈", category = "interview")))
        assertEquals(LibraryCategory.SCREEN, resolveCourseCategory(sampleCourse("HIMYM010601", "寻妈记", "S01E06 · 剧集对白", category = "screen")))
        // Fallback when category is omitted in legacy catalogs
        assertEquals(LibraryCategory.STREET, resolveCourseCategory(sampleCourse("TIKRAMEN01", "拉面", "日常吐槽 · 原声短课")))
        assertEquals(LibraryCategory.INTERVIEW, resolveCourseCategory(sampleCourse("JOBS1997UX", "乔布斯", "经典演讲 · 原声短课")))
        assertEquals(LibraryCategory.SCREEN, resolveCourseCategory(sampleCourse("epfQlb_Tgco", "Tower Bridge", "电影对白")))
    }

    @Test fun resolvesSeriesAndFoldsInAllButExpandsFlatInScreen() {
        val courses = listOf(
            sampleCourse("CALEB950NY", "纽约街采", "纽约街采", category = "street"),
            sampleCourse("HIMYM010601", "寻妈记 · 万圣节的秘密", "S01E06 · 剧集对白", category = "screen", series = "HIMYM_S01", seriesTitle = "寻妈记 S01"),
            sampleCourse("HIMYM010501", "寻妈记 · 成长与派对", "S01E05 · 剧集对白", category = "screen", series = "HIMYM_S01", seriesTitle = "寻妈记 S01"),
            sampleCourse("HIMYM010301", "寻妈记 · 机场即兴计划", "S01E03 · 剧集对白", category = "screen", series = "HIMYM_S01", seriesTitle = "寻妈记 S01"),
            sampleCourse("epfQlb_Tgco", "Tower Bridge", "电影对白", category = "screen")
        )
        assertEquals("HIMYM_S01" to "寻妈记 S01", resolveCourseSeries(courses[1]))
        assertNull(resolveCourseSeries(courses[0]))

        val collapsedAll = buildLibraryEntries(courses, LibraryCategory.ALL, emptySet(), lastCourseId = "HIMYM010501") { it.id != "HIMYM010501" }
        assertEquals(3, collapsedAll.size)
        val shelf = collapsedAll[1] as LibraryEntry.SeriesShelf
        assertEquals("HIMYM_S01", shelf.id)
        assertEquals(3, shelf.courses.size)
        assertEquals("HIMYM010501", shelf.leadCourse.id)
        assertEquals(2, shelf.unseenCount)
        assertFalse(shelf.expanded)

        val expandedAll = buildLibraryEntries(courses, LibraryCategory.ALL, setOf("HIMYM_S01"), lastCourseId = "HIMYM010501") { false }
        assertEquals(6, expandedAll.size)
        assertTrue((expandedAll[1] as LibraryEntry.SeriesShelf).expanded)
        assertTrue((expandedAll[2] as LibraryEntry.CourseItem).inSeries)
        assertFalse((expandedAll[5] as LibraryEntry.CourseItem).inSeries)

        val screenFlat = buildLibraryEntries(courses, LibraryCategory.SCREEN, emptySet(), lastCourseId = null) { false }
        assertEquals(4, screenFlat.size)
        assertTrue(screenFlat.all { it is LibraryEntry.CourseItem && !it.inSeries })
    }

    @Test fun elasticIndicatorStretchesMidSwipeAndSettlesSymmetrically() {
        val (s0, e0) = elasticIndicatorSpan(0f, 4, restingHalfFraction = 0.14f)
        assertEquals(0.36f, s0, 0.001f)
        assertEquals(0.64f, e0, 0.001f)

        val (sm, em) = elasticIndicatorSpan(0.5f, 4, restingHalfFraction = 0.14f)
        val restingWidth = e0 - s0
        val midWidth = em - sm
        assertTrue("Indicator must stretch elastically during swipe ($midWidth > $restingWidth)", midWidth > restingWidth + 0.25f)

        val (s3, e3) = elasticIndicatorSpan(3f, 4, restingHalfFraction = 0.14f)
        assertEquals(3.36f, s3, 0.001f)
        assertEquals(3.64f, e3, 0.001f)

        val (s4, e4) = elasticIndicatorSpan(4f, 5, restingHalfFraction = 0.14f)
        assertEquals(4.36f, s4, 0.001f)
        assertEquals(4.64f, e4, 0.001f)
    }
}
