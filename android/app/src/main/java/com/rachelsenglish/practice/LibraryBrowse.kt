package com.rachelsenglish.practice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.pow

enum class LibraryCategory(val id: String, val label: String) {
    ALL("all", "全部"),
    STREET("street", "街采"),
    INTERVIEW("interview", "访谈"),
    SCREEN("screen", "影视")
}

internal val SIDEBAR_CATEGORIES: List<LibraryCategory> = LibraryCategory.entries

private const val SERIES_FOLD_MIN_COUNT = 3

fun resolveCourseCategory(course: Course): LibraryCategory {
    when (course.category.lowercase()) {
        "street" -> return LibraryCategory.STREET
        "interview" -> return LibraryCategory.INTERVIEW
        "screen" -> return LibraryCategory.SCREEN
    }
    val label = course.label
    return when {
        label.contains("街采") || label.contains("街头") || label.contains("吐槽") -> LibraryCategory.STREET
        label.contains("访谈") || label.contains("演讲") || label.contains("脱口秀") || label.contains("评测") -> LibraryCategory.INTERVIEW
        else -> LibraryCategory.SCREEN
    }
}

fun resolveCourseSeries(course: Course): Pair<String, String>? {
    if (course.series.isNotBlank()) {
        return course.series to course.seriesTitle.ifBlank { course.series }
    }
    if (course.id.startsWith("HIMYM01", ignoreCase = true)) {
        return "HIMYM_S01" to "寻妈记 S01"
    }
    return null
}

sealed interface LibraryEntry {
    val stableKey: String

    data class CourseItem(
        val course: Course,
        val inSeries: Boolean = false,
        val unseen: Boolean = false
    ) : LibraryEntry {
        override val stableKey: String get() = "course-${course.id}"
    }

    data class SeriesShelf(
        val id: String,
        val title: String,
        val courses: List<Course>,
        val leadCourse: Course,
        val expanded: Boolean,
        val unseenCount: Int
    ) : LibraryEntry {
        override val stableKey: String get() = "series-$id"
    }
}

fun buildLibraryEntries(
    courses: List<Course>,
    category: LibraryCategory,
    expandedSeries: Set<String>,
    lastCourseId: String?,
    isUnseen: (Course) -> Boolean
): List<LibraryEntry> {
    val filtered = if (category == LibraryCategory.ALL) {
        courses
    } else {
        courses.filter { resolveCourseCategory(it) == category }
    }
    if (category != LibraryCategory.ALL) {
        return filtered.map { LibraryEntry.CourseItem(it, inSeries = false, unseen = isUnseen(it)) }
    }

    val buckets = linkedMapOf<String, Pair<String, MutableList<Course>>>()
    for (c in filtered) {
        val series = resolveCourseSeries(c) ?: continue
        val bucket = buckets.getOrPut(series.first) { series.second to mutableListOf() }
        bucket.second.add(c)
    }

    val emitted = hashSetOf<String>()
    val result = ArrayList<LibraryEntry>(filtered.size)
    for (c in filtered) {
        val series = resolveCourseSeries(c)
        val bucket = series?.let { buckets[it.first] }
        if (bucket != null && bucket.second.size >= SERIES_FOLD_MIN_COUNT) {
            val sid = series.first
            if (!emitted.add(sid)) continue
            val eps = bucket.second
            val lead = eps.firstOrNull { it.id == lastCourseId }
                ?: eps.firstOrNull { !isUnseen(it) }
                ?: eps.first()
            val expanded = sid in expandedSeries
            val unseenCount = eps.count { isUnseen(it) }
            result.add(LibraryEntry.SeriesShelf(sid, bucket.first, eps, lead, expanded, unseenCount))
            if (expanded) {
                for (ep in eps) {
                    result.add(LibraryEntry.CourseItem(ep, inSeries = true, unseen = isUnseen(ep)))
                }
            }
        } else {
            result.add(LibraryEntry.CourseItem(c, inSeries = false, unseen = isUnseen(c)))
        }
    }
    return result
}

/**
 * Pure elastic worm span in normalized tab-index coordinates `[0, count]`.
 * During swipe from tab `i` to `i + 1`, the leading edge races ahead (`easeOut`)
 * while the trailing edge catches up (`easeIn`), giving a fluid one-take glide.
 */
fun elasticIndicatorSpan(progress: Float, count: Int, restingHalfFraction: Float = 0.14f): Pair<Float, Float> {
    if (count <= 0) return 0f to 0f
    val clamped = progress.coerceIn(0f, (count - 1).toFloat())
    val base = clamped.toInt().coerceIn(0, count - 1)
    val next = (base + 1).coerceAtMost(count - 1)
    val f = clamped - base
    val lead = 1f - (1f - f).pow(2.1f)
    val trail = f.pow(2.1f)
    val aCenter = base + 0.5f
    val bCenter = next + 0.5f
    val start = (aCenter - restingHalfFraction) + ((bCenter - restingHalfFraction) - (aCenter - restingHalfFraction)) * trail
    val end = (aCenter + restingHalfFraction) + ((bCenter + restingHalfFraction) - (aCenter + restingHalfFraction)) * lead
    return start to end
}

/**
 * Calm 4-tab bar whose elastic underline and label emphasis read pager scroll
 * fraction strictly in draw/layer phases — zero per-frame recomposition at 120Hz.
 */
@Composable
internal fun LibraryCategoryTabs(
    pagerState: PagerState,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    categories: List<LibraryCategory> = LibraryCategory.entries,
    badgeCategory: LibraryCategory? = null,
    pageOffset: Int = 0
) {
    val palette = LocalPracticePalette.current
    val height = if (compact) 36.dp else 38.dp
    val fontSize = if (compact) 13.sp else 14.sp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                val trackHeight = 1.dp.toPx()
                drawRect(
                    color = palette.track,
                    topLeft = Offset(0f, size.height - trackHeight),
                    size = Size(size.width, trackHeight)
                )
                val tabWidth = size.width / categories.size
                val progress = (pagerState.currentPage + pagerState.currentPageOffsetFraction - pageOffset)
                    .coerceIn(0f, (categories.size - 1).toFloat())
                val restingHalfFrac = (11.dp.toPx() / tabWidth).coerceIn(0.08f, 0.36f)
                val (startUnits, endUnits) = elasticIndicatorSpan(progress, categories.size, restingHalfFrac)
                val leftPx = startUnits * tabWidth
                val widthPx = ((endUnits - startUnits) * tabWidth).coerceAtLeast(22.dp.toPx())
                val pillHeight = 2.5.dp.toPx()
                drawRoundRect(
                    color = palette.accent,
                    topLeft = Offset(leftPx, size.height - pillHeight),
                    size = Size(widthPx, pillHeight),
                    cornerRadius = CornerRadius(pillHeight / 2f, pillHeight / 2f)
                )
            }
            .testTag("category-tabs"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        categories.forEachIndexed { idx, cat ->
            val isSelected = (pagerState.settledPage - pageOffset) == idx
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(idx) }
                    )
                    .testTag("category-tab-${cat.id}")
                    .semantics { selected = isSelected },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.graphicsLayer {
                        val progress = (pagerState.currentPage + pagerState.currentPageOffsetFraction - pageOffset)
                            .coerceIn(0f, (categories.size - 1).toFloat())
                        val dist = abs(progress - idx).coerceIn(0f, 1f)
                        alpha = 1f - 0.48f * dist
                    }
                ) {
                    Text(
                        text = cat.label,
                        fontSize = fontSize,
                        fontWeight = FontWeight.Medium,
                        color = palette.ink,
                        maxLines = 1
                    )
                    if (badgeCategory == cat) {
                        UnseenDot(Modifier.size(4.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun UnseenDot(modifier: Modifier = Modifier) {
    val palette = LocalPracticePalette.current
    val swatch = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    Box(
        modifier
            .size(5.dp)
            .clip(CircleShape)
            .background(swatch)
    )
}

@Composable
internal fun SeriesChevron(expanded: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val reduced = LocalReduced.current
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.88f, stiffness = 500f),
        label = "series-chevron"
    )
    Box(
        modifier
            .size(16.dp)
            .graphicsLayer { rotationZ = rotation }
            .drawBehind {
                val path = Path().apply {
                    moveTo(size.width * 0.22f, size.height * 0.38f)
                    lineTo(size.width * 0.50f, size.height * 0.66f)
                    lineTo(size.width * 0.78f, size.height * 0.38f)
                }
                drawPath(
                    path = path,
                    color = tint,
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
    )
}

@Composable
internal fun SeriesStackedCover(
    leadCourse: Course,
    episodeCount: Int,
    repo: CourseRepository,
    width: Dp,
    height: Dp,
    badgeFontSize: Int = 10
) {
    val palette = LocalPracticePalette.current
    val lipColor = remember(palette.dark) {
        if (palette.dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    }
    val bitmap by produceState<android.graphics.Bitmap?>(repo.cachedCover(leadCourse), leadCourse.id, leadCourse.version) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) { repo.cover(leadCourse) }
    }
    val imageBitmap = remember(bitmap) { bitmap?.asImageBitmap() }
    Box(
        Modifier
            .padding(top = 4.dp)
            .size(width, height)
            .drawBehind {
                val inset = 7.dp.toPx()
                val lipH = 8.dp.toPx()
                drawRoundRect(
                    color = lipColor,
                    topLeft = Offset(inset, -4.dp.toPx()),
                    size = Size(size.width - inset * 2, lipH),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(if (width >= 100.dp) 12.dp else 10.dp)).background(palette.selected)) {
            imageBitmap?.let {
                androidx.compose.foundation.Image(
                    it,
                    null,
                    Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                )
            }
            Text(
                "$episodeCount 节",
                fontSize = badgeFontSize.sp,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(if (width >= 100.dp) 5.dp else 4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(5.dp, 2.dp)
            )
        }
    }
}

internal fun seriesShortSubtitle(leadCourse: Course): String {
    val clean = leadCourse.title.replace(Regex("^寻妈记\\s*·\\s*"), "")
    return "合集 · $clean"
}
