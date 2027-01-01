package com.rachelsenglish.practice

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

data class CourseExpressionGroup(val course: Course, val items: List<CourseExpression>)

internal fun collectCourseExpressions(courses: List<Course>): List<CourseExpressionGroup> =
    courses.mapNotNull { course ->
        course.expressions.takeIf { it.isNotEmpty() }?.let { CourseExpressionGroup(course, it) }
    }

internal fun totalExpressionCount(courses: List<Course>): Int =
    courses.sumOf { it.expressions.size }

enum class ExpressionMaskMode(val label: String) {
    ALL("全部显示"),
    HIDE_EN("遮英文"),
    HIDE_ZH("遮中文")
}

internal fun expressionHighlightSwatch(dark: Boolean): Color =
    if (dark) Color(0xFFF5B942) else Color(0xFFD4891C)

internal fun shortExpressionGloss(zh: String): String =
    zh.substringBefore('；').substringBefore(';').trim().ifEmpty { zh.trim() }

/** Compact warm-amber expression gloss shown inside the active sentence card. */
@Composable internal fun InlineSentenceExpressions(
    expressions: List<Expression>,
    sentenceId: Int,
    modifier: Modifier = Modifier
) {
    val palette = LocalPracticePalette.current
    val swatch = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    Column(
        modifier = modifier.testTag("expressions-$sentenceId"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        expressions.forEach { expr ->
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(swatch)
                )
                Text(
                    text = "${expr.phrase} · ${shortExpressionGloss(expr.zh)}",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = palette.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Quiet editorial footnote for spoken reduction & connected-speech cues.
 * Uses a recessed muted left hairline and soft neutral inks so even when expanded,
 * the primary English sentence & live blue voice trace stay the undisputed visual anchor.
 */
@Composable internal fun PronunciationFootnote(
    spoken: String,
    cues: List<String>,
    sentenceId: Int,
    modifier: Modifier = Modifier
) {
    if (spoken.isEmpty() && cues.isEmpty()) return
    val palette = LocalPracticePalette.current
    val contrast = LocalMaterialStyle.current.highContrast
    val barColor = remember(palette, contrast) {
        if (contrast) palette.muted.copy(alpha = 0.65f) else palette.track
    }
    val spokenColor = remember(palette, contrast) {
        if (contrast) palette.ink else palette.ink.copy(alpha = 0.72f)
    }
    val labelColor = remember(palette, contrast) {
        if (contrast) palette.muted else palette.muted.copy(alpha = 0.76f)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val barW = 2.dp.toPx()
                drawRoundRect(
                    color = barColor,
                    topLeft = androidx.compose.ui.geometry.Offset(0f, 2.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(barW, (size.height - 4.dp.toPx()).coerceAtLeast(0f)),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
                )
            }
            .padding(start = 11.dp, top = 1.dp, bottom = 1.dp)
            .testTag("pronunciation-footnote-$sentenceId"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (spoken.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "实听连读",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = labelColor
                )
                Text(
                    text = spoken,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = spokenColor,
                    modifier = Modifier.testTag("spoken-$sentenceId")
                )
            }
        }
        if (cues.isNotEmpty()) {
            Text(
                text = cues.joinToString(" · "),
                fontSize = 11.5.sp,
                lineHeight = 18.sp,
                color = palette.muted,
                modifier = Modifier.testTag("cues-$sentenceId")
            )
        }
    }
}

/** Collapsible per-lesson expression card pinned right below the lesson header. */
@Composable internal fun LessonExpressionsCard(
    courseId: String,
    items: List<Pair<Int, Expression>>,
    activeSentenceId: Int,
    onSelectSentence: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val swatch = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    var expanded by rememberSaveable(courseId) { mutableStateOf(false) }
    val chevronRotation = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = if (reduced) snap() else spring(1f, 600f),
        label = "lesson-expressions-chevron"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surface)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = { expanded = !expanded }
                )
                .testTag("lesson-expressions-toggle")
                .semantics {
                    stateDescription = if (expanded) "已展开 · ${items.size} 个核心表达" else "已收起 · ${items.size} 个核心表达"
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(swatch)
            )
            Text(
                "本课核心表达",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = palette.ink
            )
            Text(
                "${items.size} 个",
                fontSize = 12.sp,
                color = palette.muted,
                modifier = Modifier.weight(1f)
            )
            Text(
                "›",
                fontSize = 16.sp,
                color = palette.muted,
                modifier = Modifier.graphicsLayer { rotationZ = chevronRotation.value }
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (reduced) EnterTransition.None else expandVertically(spring(1f, 520f)) + fadeIn(tween(150)),
            exit = if (reduced) ExitTransition.None else shrinkVertically(tween(160)) + fadeOut(tween(100))
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                    .testTag("lesson-expressions-list"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items.forEachIndexed { index, (sentenceId, expr) ->
                    val focused = sentenceId == activeSentenceId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (focused) palette.selected else Color.Transparent)
                            .clickable(
                                role = Role.Button,
                                onClick = { onSelectSentence(sentenceId) }
                            )
                            .testTag("lesson-expression-item-$index")
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                expr.phrase,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (focused) palette.accent else palette.ink
                            )
                            Text(
                                expr.zh,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = palette.muted,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        Text(
                            "%02d".format(sentenceId + 1),
                            fontSize = 11.sp,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = if (focused) palette.accent else palette.muted
                        )
                    }
                }
            }
        }
    }
}

/** Cross-course expression book: review all imported idiomatic expressions with one-tap audio, shuffle & self-test mask. */
@Composable internal fun ExpressionBookScreen(
    model: PracticeModel,
    back: () -> Unit,
    openCourse: (Course) -> Unit,
    onStartQuiz: (() -> Unit)? = null,
    paneWidthDp: Int = LocalConfiguration.current.screenWidthDp,
    showBack: Boolean = true
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val swatch = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    val groups = remember(model.courses) { collectCourseExpressions(model.courses) }
    val flatAll = remember(model.courses) { flattenExpressions(model.courses) }
    val totalCount = remember(groups) { groups.sumOf { it.items.size } }
    var maskMode by rememberSaveable { mutableStateOf(ExpressionMaskMode.ALL) }
    var shuffled by rememberSaveable { mutableStateOf(false) }
    var shuffleSeed by rememberSaveable { mutableIntStateOf(1) }
    var revealedKeys by remember { mutableStateOf(emptySet<String>()) }
    val shuffledItems = remember(flatAll, shuffleSeed, shuffled) {
        if (shuffled) flatAll.shuffled(kotlin.random.Random(shuffleSeed)) else emptyList()
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = rememberCoroutineScope()

    val openedCourseId = model.opened?.course?.id
    val playbackUi = model.playbackUi
    val isPlaying = playbackUi.running && !playbackUi.paused
    val loadingId = model.loadingId
    val sidePad = readingColumnPadding(paneWidthDp)
    val bottomPad = if (model.hasPlaybackTask) 188.dp else 32.dp

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("expression-book"),
        contentPadding = PaddingValues(start = sidePad, top = 12.dp, end = sidePad, bottom = bottomPad),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "expr-header") {
            Column(Modifier.padding(bottom = 8.dp)) {
                if (showBack) {
                    val backColor = palette.ink
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = back
                            )
                            .testTag("expression-book-back")
                            .semantics { contentDescription = "返回课程" },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(12.dp, 21.dp)
                                .drawWithCache {
                                    val stroke = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    val path = Path().apply {
                                        moveTo(size.width * .72f, size.height * .25f)
                                        lineTo(size.width * .12f, size.height * .5f)
                                        lineTo(size.width * .72f, size.height * .75f)
                                    }
                                    onDrawBehind { drawPath(path, backColor, style = stroke) }
                                }
                        )
                        Text("课程", fontSize = 13.sp, color = palette.muted, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = if (showBack) 2.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(swatch)
                    )
                    Text(
                        "表达本",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.ink,
                        modifier = Modifier.weight(1f)
                    )
                    if (totalCount > 1) {
                        if (shuffled) {
                            Text(
                                "洗牌",
                                fontSize = 12.sp,
                                color = palette.accent,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Button,
                                        onClick = {
                                            shuffleSeed++
                                            revealedKeys = emptySet()
                                            scope.launch { listState.scrollToItem(0) }
                                        }
                                    )
                                    .testTag("expression-reshuffle")
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        Text(
                            if (shuffled) "按课程" else "随机",
                            fontSize = 12.sp,
                            color = if (shuffled) palette.muted else palette.accent,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Button,
                                    onClick = {
                                        shuffled = !shuffled
                                        if (shuffled) shuffleSeed++
                                        revealedKeys = emptySet()
                                        scope.launch { listState.scrollToItem(0) }
                                    }
                                )
                                .testTag("expression-shuffle-toggle")
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
                Text(
                    if (totalCount > 0) "$totalCount 个核心表达 · 来自 ${groups.size} 门课程 · 点词组直听原声"
                    else "新导入课程的核心表达会自动汇总在这里",
                    fontSize = 12.sp,
                    color = palette.muted,
                    modifier = Modifier.padding(top = 6.dp)
                )
                if (onStartQuiz != null && totalCount >= 4) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.surface)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = onStartQuiz
                            )
                            .testTag("expression-start-quiz")
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("随手抽查", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = palette.ink)
                            Text("只抽学过的表达 · 刷一个算一个，零压力巩固", fontSize = 11.sp, color = palette.muted, modifier = Modifier.padding(top = 2.dp))
                        }
                        Text("开始 ›", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.accent)
                    }
                }
                if (totalCount > 0) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                            .selectableGroup()
                            .testTag("expression-mask-bar"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExpressionMaskMode.entries.forEach { mode ->
                            val chosen = maskMode == mode
                            Box(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (chosen) palette.selected else palette.surface)
                                    .selectable(
                                        selected = chosen,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.RadioButton,
                                        onClick = {
                                            maskMode = mode
                                            revealedKeys = emptySet()
                                        }
                                    )
                                    .testTag("expression-mask-${mode.name}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    mode.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (chosen) FontWeight.Medium else FontWeight.Normal,
                                    color = if (chosen) palette.accent else palette.muted
                                )
                            }
                        }
                    }
                }
            }
        }

        if (groups.isEmpty()) {
            item(key = "expr-empty") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.surface)
                        .padding(24.dp)
                ) {
                    Text(
                        "下拉更新课程后，带核心表达标注的课程会自动收录到这里，点任意词组即可直接播放原句原声。",
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                        color = palette.muted
                    )
                }
            }
        } else if (shuffled) {
            items(
                items = shuffledItems,
                key = { flat -> "shuf-$shuffleSeed-${flat.key}" }
            ) { flat ->
                val item = flat.expression
                val itemKey = flat.key
                val isActive = openedCourseId == flat.course.id && playbackUi.selected == item.group && model.hasPlaybackTask
                val isLoading = loadingId == flat.course.id
                val revealed = itemKey in revealedKeys || isActive
                val hideEn = maskMode == ExpressionMaskMode.HIDE_EN && !revealed
                val hideZh = maskMode == ExpressionMaskMode.HIDE_ZH && !revealed
                val cardBg = key(palette) {
                    animateColorAsState(
                        targetValue = if (isActive) palette.selected else palette.surface,
                        animationSpec = if (reduced) snap() else tween(200),
                        label = "expr-shuf-bg"
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .drawBehind { drawRect(cardBg.value) }
                        .clickable(
                            role = Role.Button,
                            onClick = {
                                if (maskMode != ExpressionMaskMode.ALL) {
                                    revealedKeys = revealedKeys + itemKey
                                }
                                model.playCourseSentence(flat.course, item.group)
                            }
                        )
                        .testTag("expression-shuffled-card")
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        if (hideEn) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(palette.selected)
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text("试着脱口而出 · 点此揭晓并听原声", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.accent)
                            }
                        } else {
                            Text(item.phrase, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = if (isActive) palette.accent else palette.ink)
                        }
                        if (hideZh) {
                            Text("点此显示中文并听原声", fontSize = 12.sp, color = palette.accent, modifier = Modifier.padding(top = 6.dp))
                        } else {
                            Text(item.zh, fontSize = 13.sp, lineHeight = 20.sp, color = palette.muted, modifier = Modifier.padding(top = 5.dp))
                        }
                        if (!hideEn && !item.text.equals(item.phrase, ignoreCase = true)) {
                            Text("原句：${item.text}", fontSize = 11.sp, color = palette.muted.copy(alpha = 0.78f), modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isLoading) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = palette.accent, strokeWidth = 1.8.dp)
                        } else {
                            val iconColor = if (isActive) palette.accent else palette.muted.copy(alpha = 0.6f)
                            Box(
                                Modifier.size(14.dp).drawWithCache {
                                    val path = Path().apply {
                                        moveTo(size.width * .24f, size.height * .15f)
                                        lineTo(size.width * .88f, size.height * .5f)
                                        lineTo(size.width * .24f, size.height * .85f)
                                        close()
                                    }
                                    onDrawBehind { drawPath(path, iconColor) }
                                }
                            )
                        }
                        Text(
                            "${quizShortCourseTitle(flat.course.title)} · %02d".format(item.group + 1),
                            fontSize = 10.sp,
                            color = if (isActive) palette.accent else palette.muted,
                            maxLines = 1
                        )
                        val fam = fsrsFamiliarity(model.quizMemory[flat.key])
                        if (fam != FsrsFamiliarity.UNSEEN) {
                            FamiliarityLabel(fam)
                        }
                    }
                }
            }
        } else {
            groups.forEach { group ->
                item(key = "course-hdr-${group.course.id}") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 2.dp, start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                group.course.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${group.course.label} · ${group.items.size} 个表达",
                                fontSize = 11.sp,
                                color = palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            "打开课程 ›",
                            fontSize = 12.sp,
                            color = palette.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Button,
                                    onClick = { openCourse(group.course) }
                                )
                                .testTag("expression-open-course-${group.course.id}")
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                    }
                }
                items(
                    items = group.items.mapIndexed { idx, item -> idx to item },
                    key = { (idx, item) -> "${group.course.id}-${item.group}-$idx" }
                ) { (idx, item) ->
                    val itemKey = "${group.course.id}-${item.group}-$idx"
                    val isActive = openedCourseId == group.course.id && playbackUi.selected == item.group && model.hasPlaybackTask
                    val isLoading = loadingId == group.course.id
                    val revealed = itemKey in revealedKeys || isActive
                    val hideEn = maskMode == ExpressionMaskMode.HIDE_EN && !revealed
                    val hideZh = maskMode == ExpressionMaskMode.HIDE_ZH && !revealed
                    val cardBg = key(palette) {
                        animateColorAsState(
                            targetValue = if (isActive) palette.selected else palette.surface,
                            animationSpec = if (reduced) snap() else tween(200),
                            label = "expr-card-bg"
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .drawBehind { drawRect(cardBg.value) }
                            .clickable(
                                role = Role.Button,
                                onClick = {
                                    if (maskMode != ExpressionMaskMode.ALL) {
                                        revealedKeys = revealedKeys + itemKey
                                    }
                                    model.playCourseSentence(group.course, item.group)
                                }
                            )
                            .testTag("expression-card-${group.course.id}-$idx")
                            .semantics {
                                stateDescription = when {
                                    isActive && isPlaying -> "正在播放原句"
                                    isActive -> "已选中"
                                    hideEn -> "英文已遮住，点按揭晓并听原声"
                                    hideZh -> "中文已遮住，点按揭晓并听原声"
                                    else -> "点按听原句原声"
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            if (hideEn) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.selected)
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        "试着脱口而出 · 点此揭晓并听原声",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.accent
                                    )
                                }
                            } else {
                                Text(
                                    item.phrase,
                                    fontSize = 17.sp,
                                    lineHeight = 24.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isActive) palette.accent else palette.ink
                                )
                            }
                            if (hideZh) {
                                Text(
                                    "点此显示中文并听原声",
                                    fontSize = 12.sp,
                                    color = palette.accent,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            } else {
                                Text(
                                    item.zh,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    color = palette.muted,
                                    modifier = Modifier.padding(top = 5.dp)
                                )
                            }
                            if (!hideEn && !item.text.equals(item.phrase, ignoreCase = true)) {
                                Text(
                                    "原句：${item.text}",
                                    fontSize = 11.sp,
                                    color = palette.muted.copy(alpha = 0.78f),
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = palette.accent,
                                    strokeWidth = 1.8.dp
                                )
                            } else {
                                val iconColor = if (isActive) palette.accent else palette.muted.copy(alpha = 0.6f)
                                Box(
                                    Modifier
                                        .size(14.dp)
                                        .drawWithCache {
                                            val path = Path().apply {
                                                moveTo(size.width * .24f, size.height * .15f)
                                                lineTo(size.width * .88f, size.height * .5f)
                                                lineTo(size.width * .24f, size.height * .85f)
                                                close()
                                            }
                                            onDrawBehind { drawPath(path, iconColor) }
                                        }
                                )
                            }
                            Text(
                                "第 %02d 句".format(item.group + 1),
                                fontSize = 10.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                color = if (isActive) palette.accent else palette.muted
                            )
                            val fam = fsrsFamiliarity(model.quizMemory["${group.course.id}:${item.group}:$idx"])
                            if (fam != FsrsFamiliarity.UNSEEN) {
                                FamiliarityLabel(fam)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FamiliarityLabel(familiarity: FsrsFamiliarity) {
    val palette = LocalPracticePalette.current
    val emerald = remember(palette.dark) { if (palette.dark) Color(0xFF52C99E) else Color(0xFF2E9E78) }
    val color = when (familiarity) {
        FsrsFamiliarity.INTUITIVE -> emerald
        FsrsFamiliarity.LEARNING -> palette.accent
        else -> palette.muted.copy(alpha = 0.72f)
    }
    Text(
        text = familiarity.label,
        fontSize = 10.sp,
        fontWeight = if (familiarity == FsrsFamiliarity.INTUITIVE) FontWeight.Medium else FontWeight.Normal,
        color = color
    )
}
