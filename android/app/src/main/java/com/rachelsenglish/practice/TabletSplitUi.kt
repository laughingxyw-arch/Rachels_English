package com.rachelsenglish.practice

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Pure responsive breakpoints for tablet landscape master-detail layout. */
internal fun useTabletSplitLayout(widthDp: Int, heightDp: Int): Boolean =
    widthDp >= 840 && heightDp >= 500 && widthDp > heightDp

internal fun tabletSidebarWidth(totalWidth: Dp): Dp =
    (totalWidth * 0.30f).coerceIn(300.dp, 360.dp)

internal fun readingColumnPadding(paneWidthDp: Int): Dp =
    ((paneWidthDp - 680).coerceAtLeast(32) / 2).dp

/**
 * Tablet landscape master-detail workspace (~30% course sidebar + ~70% active reading/records pane).
 * Sidebar stays completely isolated from 32ms audio ticks; frosted blur captures only the right pane.
 */
@Composable internal fun TabletSplitWorkspace(
    model: PracticeModel,
    totalWidth: Dp,
    detailBackdrop: BackdropSource,
    utilityPage: String?,
    onToggleRecords: () -> Unit,
    onToggleExpressions: () -> Unit,
    onToggleQuiz: () -> Unit,
    onCloseUtility: () -> Unit,
    onOpenSettings: () -> Unit,
    sheetScale: () -> Float
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val sidebarWidth = remember(totalWidth) { tabletSidebarWidth(totalWidth) }
    val recordsVisible = utilityPage == "records"
    val expressionsVisible = utilityPage == "expressions"
    val quizVisible = utilityPage == "quiz"

    // Auto-open the last practiced course (or first course) so the right workspace is immediately useful.
    LaunchedEffect(model.courses, model.opened == null, model.loadingId == null) {
        if (model.opened == null && model.loadingId == null && model.courses.isNotEmpty()) {
            val initial = model.courses.firstOrNull { it.id == model.lastCourseId } ?: model.courses.first()
            model.open(initial, autoPlay = false)
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val scale = sheetScale()
                scaleX = scale
                scaleY = scale
            }
            .testTag("tablet-split-root")
    ) {
        TabletCourseSidebar(
            model = model,
            recordsVisible = recordsVisible,
            expressionsVisible = expressionsVisible,
            quizVisible = quizVisible,
            onToggleRecords = onToggleRecords,
            onToggleExpressions = onToggleExpressions,
            onToggleQuiz = onToggleQuiz,
            onSelectCourse = { course ->
                if (utilityPage != null) onCloseUtility()
                if (model.opened?.course?.id != course.id) model.open(course)
            },
            onOpenPhrasebook = {
                if (utilityPage != null) onCloseUtility()
                model.openPhrasebook()
            },
            modifier = Modifier
                .width(sidebarWidth)
                .fillMaxHeight()
                .testTag("tablet-sidebar")
        )
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(palette.track)
        )
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(palette.background)
                .testTag("tablet-detail-pane")
        ) {
            val detailWidthDp = maxWidth.value.toInt()
            val openLesson = model.opened
            val showTransport = (!recordsVisible && !expressionsVisible && !quizVisible && openLesson != null && !model.quizAudioActive) ||
                (expressionsVisible && openLesson != null && model.hasPlaybackTask && !model.quizAudioActive)
            val needsDetailBackdrop = LocalMaterialStyle.current.frosted && (showTransport || model.noticeBanner != null)
            Box(
                Modifier
                    .fillMaxSize()
                    .captureBackdrop(detailBackdrop, enabled = needsDetailBackdrop)
            ) {
                Crossfade(
                    targetState = Triple(utilityPage, openLesson?.course?.id, openLesson),
                    animationSpec = if (reduced) snap() else tween(160),
                    label = "tablet-detail-switch"
                ) { (page, _, targetLesson) ->
                    when {
                        page == "records" -> {
                            UtilityPage(
                                model = model,
                                back = onCloseUtility,
                                preferences = onOpenSettings,
                                open = { course ->
                                    onCloseUtility()
                                    model.open(course)
                                },
                                openAtSentence = { course, sentenceId ->
                                    onCloseUtility()
                                    model.openAtSentence(course, sentenceId, autoPlay = true)
                                }
                            )
                        }
                        page == "expressions" -> {
                            ExpressionBookScreen(
                                model = model,
                                back = onCloseUtility,
                                openCourse = { course ->
                                    onCloseUtility()
                                    if (model.opened?.course?.id != course.id) model.open(course)
                                },
                                onStartQuiz = onToggleQuiz,
                                paneWidthDp = detailWidthDp,
                                showBack = false
                            )
                        }
                        page == "quiz" -> {
                            ExpressionQuizPane(
                                model = model,
                                isActivePage = true,
                                sidePad = readingColumnPadding(detailWidthDp),
                                bottomPad = 32.dp,
                                onClose = { model.stopQuizAudio(); onCloseUtility() },
                                onOpenCourseSentence = { course, sentenceId ->
                                    onCloseUtility()
                                    model.openAtSentence(course, sentenceId, autoPlay = true)
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        targetLesson != null -> {
                            Box(Modifier.fillMaxSize().testTag("lesson")) {
                                LessonDialogueContent(
                                    model = model,
                                    open = targetLesson,
                                    paneWidthDp = detailWidthDp,
                                    showBack = false
                                )
                            }
                        }
                        else -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (model.loadingId != null) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        color = palette.accent,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text("选择左侧课程开始练习", fontSize = 14.sp, color = palette.muted)
                                }
                            }
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showTransport,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                enter = if (reduced) EnterTransition.None else fadeIn(tween(140)),
                exit = if (reduced) ExitTransition.None else fadeOut(tween(100))
            ) {
                CompositionLocalProvider(LocalBackdropSource provides detailBackdrop) {
                    Transport(
                        model = model,
                        settings = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                        interactive = showTransport,
                        home = expressionsVisible || quizVisible
                    )
                }
            }
            NoticePill(
                model = model,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 20.dp)
                    .padding(top = 8.dp)
            )
        }
    }
}

@Composable private fun TabletCourseSidebar(
    model: PracticeModel,
    recordsVisible: Boolean,
    expressionsVisible: Boolean,
    quizVisible: Boolean,
    onToggleRecords: () -> Unit,
    onToggleExpressions: () -> Unit,
    onToggleQuiz: () -> Unit,
    onSelectCourse: (Course) -> Unit,
    onOpenPhrasebook: () -> Unit,
    modifier: Modifier
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val courses = model.courses
    val expressionCount = remember(courses) { totalExpressionCount(courses) }
    val selectedCourseId = model.opened?.course?.id
    val today = model.currentDay
    val overview = remember(model, model.studyRevision, today) { studyOverview(model.studySnapshot(), today) }
    val todayMs = overview.byDay[today]?.effectiveMs ?: 0L
    val pagerState = rememberPagerState(initialPage = 0) { SIDEBAR_CATEGORIES.size }
    val listStates = remember { List(SIDEBAR_CATEGORIES.size) { LazyListState() } }
    var expandedSeries by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val badgeVisible = remember { mutableFloatStateOf(1f) }

    val refreshState = remember { RefreshMotion() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val threshold = with(density) { 72.dp.toPx() }
    var refreshRequested by remember { mutableStateOf(false) }
    var refreshComplete by remember { mutableStateOf(false) }
    var refreshRequestId by remember { mutableIntStateOf(0) }
    val refreshing = refreshRequested && model.syncing
    val haptic = LocalHapticFeedback.current
    val requestRefresh: () -> Unit = {
        if (!model.syncing && !refreshRequested) {
            refreshRequested = true
            refreshComplete = false
            refreshRequestId++
            refreshState.settle(scope, 1f, reduced)
            model.sync()
        }
    }
    val latestRequest by rememberUpdatedState(requestRefresh)
    LaunchedEffect(refreshRequestId) {
        if (refreshRequestId > 0) {
            snapshotFlow { model.syncing }.first { !it }
            refreshComplete = !model.messageIsError
            refreshRequested = false
            val gesture = refreshState.gestureVersion
            delay(if (reduced) 0 else 280)
            if (gesture == refreshState.gestureVersion && !model.syncing) refreshState.settle(scope, 0f, reduced)
        }
    }
    LaunchedEffect(refreshState) {
        snapshotFlow { refreshState.distanceFraction >= 1f }.collect { crossed ->
            if (crossed && !model.syncing && !refreshRequested) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    val connection = remember(refreshState, threshold, reduced) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || model.syncing || refreshRequested || available.y >= 0 || refreshState.distanceFraction <= 0) return Offset.Zero
                refreshComplete = false
                return Offset(0f, refreshState.drag(available.y, threshold))
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || model.syncing || refreshRequested || available.y <= 0) return Offset.Zero
                refreshComplete = false
                return Offset(0f, refreshState.drag(available.y, threshold))
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (refreshState.distanceFraction <= 0 || model.syncing || refreshRequested) return Velocity.Zero
                if (refreshState.distanceFraction >= 1f) {
                    latestRequest()
                    refreshState.settle(scope, 1f, reduced, available.y / threshold / 2f)
                } else {
                    refreshState.settle(scope, 0f, reduced, available.y / threshold / 2f)
                }
                return Velocity(0f, available.y)
            }
        }
    }

    Box(
        modifier
            .background(palette.background)
            .nestedScroll(connection)
            .testTag("library-refresh")
            .semantics {
                this[LibraryPullKey] = refreshState.distanceFraction
                customActions = listOf(CustomAccessibilityAction("更新课程") { latestRequest(); true })
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = 72.dp.toPx() * refreshState.distanceFraction }
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 12.dp)) {
                val todayLabel = when {
                    todayMs > 0L -> "今日 ${studyDuration(todayMs)}"
                    overview.pendingTodayAudioMs > 0L -> "今日 ${overview.pendingTodayAudioMs / 1000} 秒"
                    else -> ""
                }
                val statusLabel = todayLabel.ifEmpty { "学习记录" }
                val statusColor = if (recordsVisible || todayMs > 0L) palette.accent else palette.muted
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "拾句",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.ink,
                        modifier = Modifier.weight(1f)
                    )
                    HomeUpdateChip(model)
                    Row(
                        Modifier
                            .heightIn(min = 38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (recordsVisible) palette.selected else Color.Transparent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = onToggleRecords
                            )
                            .semantics(mergeDescendants = true) { contentDescription = "学习记录" }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            statusLabel,
                            fontSize = 11.sp,
                            fontWeight = if (recordsVisible || todayMs > 0L) FontWeight.Medium else FontWeight.Normal,
                            color = statusColor,
                            modifier = if (todayLabel.isNotEmpty()) Modifier.testTag("home-today-status") else Modifier
                        )
                        Text("›", fontSize = 14.sp, color = statusColor.copy(alpha = 0.65f))
                    }
                }
                val hasSaved = model.savedChunks.isNotEmpty()
                val hasExpressions = expressionCount > 0
                if (hasSaved || hasExpressions) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .height(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surface),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasSaved) {
                            val phrasebookSelected = !recordsVisible && !expressionsVisible && !quizVisible && selectedCourseId == PHRASEBOOK_COURSE_ID
                            Row(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(if (phrasebookSelected) palette.selected else Color.Transparent)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Button,
                                        onClick = onOpenPhrasebook
                                    )
                                    .testTag("quick-phrasebook")
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = if (hasExpressions) Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    if (hasExpressions) "收藏" else "直觉句库",
                                    fontSize = 11.sp,
                                    color = if (phrasebookSelected) palette.accent else palette.muted,
                                    maxLines = 1
                                )
                                Text("·", fontSize = 11.sp, color = palette.muted.copy(alpha = 0.5f))
                                Text(
                                    "${model.savedChunks.size} 句",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (phrasebookSelected) palette.accent else palette.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (hasSaved && hasExpressions) {
                            Box(Modifier.width(1.dp).height(14.dp).background(palette.track))
                        }
                        if (hasExpressions) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(if (expressionsVisible) palette.selected else Color.Transparent)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Button,
                                        onClick = onToggleExpressions
                                    )
                                    .testTag("quick-expressions")
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                            ) {
                                Text(
                                    "表达本",
                                    fontSize = 11.sp,
                                    color = if (expressionsVisible) palette.accent else palette.muted,
                                    maxLines = 1
                                )
                                Text("·", fontSize = 11.sp, color = palette.muted.copy(alpha = 0.5f))
                                Text(
                                    "$expressionCount",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (expressionsVisible) palette.accent else palette.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (expressionCount >= 4) {
                                Box(Modifier.width(1.dp).height(14.dp).background(palette.track))
                                Row(
                                    Modifier
                                        .weight(.78f)
                                        .fillMaxHeight()
                                        .background(if (quizVisible) palette.selected else Color.Transparent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = onToggleQuiz
                                        )
                                        .testTag("quick-quiz")
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                                ) {
                                    Text(
                                        "抽查",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (quizVisible) palette.accent else palette.ink,
                                        maxLines = 1
                                    )
                                    if (model.todayQuizCards == 0 && !quizVisible) UnseenDot(Modifier.size(4.dp))
                                }
                            }
                        }
                    }
                }
                LibraryCategoryTabs(
                    pagerState = pagerState,
                    onSelect = { idx ->
                        scope.launch {
                            if (reduced) pagerState.scrollToPage(idx)
                            else pagerState.animateScrollToPage(idx, animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f))
                        }
                    },
                    compact = true,
                    categories = SIDEBAR_CATEGORIES,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            val expandedSet = remember(expandedSeries) { expandedSeries.toSet() }
            val accentRail = palette.accent.copy(alpha = 0.30f)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val pagerWidth = maxWidth
            val pagerHeight = maxHeight
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.size(pagerWidth, pagerHeight).testTag("library-pager")
            ) { pageIndex ->
                val cat = SIDEBAR_CATEGORIES[pageIndex]
                val isCurrentPage = pagerState.currentPage == pageIndex
                val entries = remember(courses, cat, expandedSet, model.lastCourseId, model.seenCourseIds, overview) {
                    buildLibraryEntries(courses, cat, expandedSet, model.lastCourseId) { c ->
                        model.isCourseUnseen(c.id, overview.byCourse[c.id] ?: 0L)
                    }
                }
                LazyColumn(
                    state = listStates[pageIndex],
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .size(pagerWidth, pagerHeight)
                        .then(if (isCurrentPage) Modifier.testTag("library") else Modifier.testTag("library-page-${cat.id}"))
                ) {
                    items(entries, key = { it.stableKey }) { entry ->
                        when (entry) {
                            is LibraryEntry.SeriesShelf -> {
                                val hasActive = !recordsVisible && !expressionsVisible && !quizVisible && entry.courses.any { it.id == selectedCourseId }
                                val interaction = remember { MutableInteractionSource() }
                                val pressed by interaction.collectIsPressedAsState()
                                val scale by animateFloatAsState(
                                    if (pressed) .982f else 1f,
                                    if (reduced) snap() else spring(1f, 900f),
                                    label = "sidebar-series-pressure"
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer { scaleX = scale; scaleY = scale }
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (hasActive && !entry.expanded) palette.selected else palette.surface)
                                        .clickable(
                                            interactionSource = interaction,
                                            indication = null,
                                            role = Role.Button,
                                            onClick = {
                                                expandedSeries = if (entry.id in expandedSeries) expandedSeries - entry.id else expandedSeries + entry.id
                                            }
                                        )
                                        .then(if (isCurrentPage) Modifier.testTag("series-${entry.id}") else Modifier)
                                        .semantics {
                                            stateDescription = if (entry.expanded) "已展开 · ${entry.courses.size} 节" else "已折叠 · ${entry.courses.size} 节"
                                        }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .width(3.dp)
                                            .height(26.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (hasActive && !entry.expanded) palette.accent else Color.Transparent)
                                    )
                                    SeriesStackedCover(entry.leadCourse, entry.courses.size, model.repository, 72.dp, 46.dp, badgeFontSize = 9)
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(
                                                entry.title,
                                                fontSize = 14.sp,
                                                lineHeight = 19.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (entry.unseenCount > 0) UnseenDot()
                                        }
                                        Text(
                                            seriesShortSubtitle(entry.leadCourse),
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                            color = palette.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                    SeriesChevron(entry.expanded, palette.muted)
                                }
                            }
                            is LibraryEntry.CourseItem -> {
                                val course = entry.course
                                val isSelected = !recordsVisible && !expressionsVisible && !quizVisible && selectedCourseId == course.id
                                val interaction = remember { MutableInteractionSource() }
                                val pressed by interaction.collectIsPressedAsState()
                                val scale by animateFloatAsState(
                                    if (pressed) .982f else 1f,
                                    if (reduced) snap() else spring(1f, 900f),
                                    label = "sidebar-card-pressure"
                                )
                                val practicedMs = overview.byCourse[course.id] ?: 0L
                                val shape = if (entry.inSeries) {
                                    RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 14.dp, bottomEnd = 14.dp)
                                } else {
                                    RoundedCornerShape(14.dp)
                                }
                                val railMod = if (entry.inSeries) {
                                    Modifier.padding(start = 8.dp).drawBehind {
                                        drawRect(accentRail, topLeft = Offset.Zero, size = Size(2.dp.toPx(), size.height))
                                    }
                                } else {
                                    Modifier
                                }
                                Row(
                                    railMod
                                        .fillMaxWidth()
                                        .graphicsLayer { scaleX = scale; scaleY = scale }
                                        .clip(shape)
                                        .background(if (isSelected) palette.selected else palette.surface)
                                        .clickable(
                                            interactionSource = interaction,
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { onSelectCourse(course) }
                                        )
                                        .then(if (isCurrentPage) Modifier.testTag("course-${course.id}") else Modifier)
                                        .semantics {
                                            stateDescription = if (isSelected) "当前课程 · ${course.seconds} 秒 · ${course.count} 句"
                                            else "${course.seconds} 秒 · ${course.count} 句"
                                        }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .width(3.dp)
                                            .height(26.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (isSelected) palette.accent else Color.Transparent)
                                    )
                                    Box {
                                        Cover(course, model.repository, Modifier.size(72.dp, 46.dp), badgeVisible, tagged = isCurrentPage)
                                        if (model.loadingId == course.id) {
                                            CircularProgressIndicator(
                                                Modifier.align(Alignment.Center).size(20.dp),
                                                color = Color.White,
                                                strokeWidth = 2.dp
                                            )
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(
                                                course.title,
                                                fontSize = 14.sp,
                                                lineHeight = 19.sp,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                color = palette.ink,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f, fill = false)
                                                    .then(if (isCurrentPage) Modifier.testTag("course-title-${course.id}") else Modifier)
                                            )
                                            if (entry.unseen && !isSelected) UnseenDot()
                                        }
                                        val meta = if (practicedMs >= 60_000L) {
                                            "${course.count} 句 · 已练 ${studyDuration(practicedMs)}"
                                        } else {
                                            "${course.label} · ${course.count} 句"
                                        }
                                        Text(
                                            meta,
                                            fontSize = 11.sp,
                                            lineHeight = 16.sp,
                                            color = palette.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        RefreshIndicator(refreshState, refreshing, refreshComplete, Modifier.align(Alignment.TopCenter))
    }
}
