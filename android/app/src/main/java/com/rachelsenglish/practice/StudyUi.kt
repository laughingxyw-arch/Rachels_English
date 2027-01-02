@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.rachelsenglish.practice

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

val StudyWindowKey = SemanticsPropertyKey<String>("StudyWindow")
val StudySelectedDayKey = SemanticsPropertyKey<String>("StudySelectedDay")

private fun weekdayShortLabel(dow: DayOfWeek): String = when (dow) {
    DayOfWeek.MONDAY -> "一"
    DayOfWeek.TUESDAY -> "二"
    DayOfWeek.WEDNESDAY -> "三"
    DayOfWeek.THURSDAY -> "四"
    DayOfWeek.FRIDAY -> "五"
    DayOfWeek.SATURDAY -> "六"
    DayOfWeek.SUNDAY -> "日"
}

/** A snapshot isolates the calendar from live audio ticks. Pager offsets use lazy placement. */
@Composable internal fun UtilityPage(
    model: PracticeModel,
    back: () -> Unit,
    preferences: () -> Unit,
    open: (Course) -> Unit,
    openAtSentence: (Course, Int) -> Unit = { c, _ -> open(c) }
) {
    val palette = LocalPracticePalette.current
    LaunchedEffect(Unit) { model.syncStudy() }
    val today = model.currentDay
    val rows = remember(model, model.studyRevision) { model.studySnapshot().filter { it.audioMs > 0 || it.shadowMs > 0 } }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
            .testTag("utility-records")
    ) {
        val wide = maxWidth >= 680.dp
        val horizontalPad = if (wide) 28.dp else 16.dp
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier
                    .widthIn(max = 1040.dp)
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlyphButton("返回课程", "back", back, edge = Alignment.CenterStart)
                Text("学习记录", fontSize = 19.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                GlyphButton("学习设置", "more", preferences, edge = Alignment.CenterEnd)
            }
            Column(
                Modifier
                    .widthIn(max = 1040.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = horizontalPad)
                    .padding(bottom = 28.dp)
            ) {
                StudyCalendar(
                    rows = rows,
                    courses = model.courses,
                    open = open,
                    today = today,
                    repo = model.repository,
                    quizCardsOn = model::quizCardsOn,
                    quizStatOn = model::quizDayStatOn,
                    openAtSentence = openAtSentence,
                    lifetimeQuizCards = model.lifetimeQuizCards,
                    lifetimeQuizRounds = model.lifetimeQuizRounds,
                    dailyGoalMinutes = model.dailyGoalMinutes,
                    onSelectDailyGoal = model::updateDailyGoalMinutes
                )
            }
        }
    }
}

@Composable internal fun StudyCalendar(
    rows: List<StudyDay>,
    courses: List<Course>,
    open: (Course) -> Unit,
    today: LocalDate = LocalDate.now(),
    repo: CourseRepository? = null,
    quizCardsOn: (LocalDate) -> Int = { 0 },
    quizStatOn: (LocalDate) -> QuizDailyStat = { QuizDailyStat(cards = quizCardsOn(it)) },
    openAtSentence: (Course, Int) -> Unit = { c, _ -> open(c) },
    lifetimeQuizCards: Int = 0,
    lifetimeQuizRounds: Int = 0,
    dailyGoalMinutes: Int = DEFAULT_DAILY_GOAL_MINUTES,
    onSelectDailyGoal: (Int) -> Unit = {}
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val amber = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    val currentMonth = remember(today) { YearMonth.from(today) }
    val currentWindow = remember(today) { ChronoUnit.MONTHS.between(YearMonth.of(1970, 1), currentMonth).toInt() }
    var selectedText by rememberSaveable { mutableStateOf(today.toString()) }
    val selected = LocalDate.parse(selectedText).coerceAtMost(today)
    val months = rememberPagerState(initialPage = currentWindow) { currentWindow + 1 }
    val days = rememberPagerState(initialPage = selected.toEpochDay().toInt()) { today.toEpochDay().toInt() + 1 }
    val scope = rememberCoroutineScope()
    var dayGesturePending by remember { mutableStateOf(false) }
    val overview = remember(rows, today) { studyOverview(rows, today) }
    val totals = remember(overview) { overview.byDay.mapValues { it.value.effectiveMs } }
    var expandedDay by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedText) { expandedDay = null }
    val courseMap = remember(courses) { courses.associateBy { it.id } }
    val exprMap = remember(courses) { flattenExpressions(courses).associateBy { it.key } }

    suspend fun selectDay(date: LocalDate, showWindow: Boolean = true) {
        selectedText = date.toString()
        if (showWindow) {
            val distance = ChronoUnit.MONTHS.between(YearMonth.from(date), currentMonth).toInt().coerceAtLeast(0)
            val target = (currentWindow - distance).coerceAtLeast(0)
            if (target != months.currentPage) scope.launch {
                if (reduced) months.scrollToPage(target) else months.animateScrollToPage(target)
            }
        }
        if (reduced) days.scrollToPage(date.toEpochDay().toInt()) else days.animateScrollToPage(date.toEpochDay().toInt())
    }

    LaunchedEffect(days) { days.interactionSource.interactions.collect { if (it is DragInteraction.Start) dayGesturePending = true } }
    LaunchedEffect(months) {
        snapshotFlow { months.settledPage to months.isScrollInProgress }.collect { (page, moving) ->
            if (!moving) {
                val month = currentMonth.minusMonths((currentWindow - page).toLong())
                val end = if (page == currentWindow) today else month.atEndOfMonth()
                val first = month.atDay(1)
                val date = LocalDate.parse(selectedText)
                if (date < first || date > end) scope.launch { selectDay(end, showWindow = false) }
            }
        }
    }
    LaunchedEffect(days) {
        snapshotFlow { days.settledPage to days.isScrollInProgress }.collect { (page, moving) ->
            if (!moving) {
                val date = LocalDate.ofEpochDay(page.toLong()); selectedText = date.toString()
                if (dayGesturePending) {
                    dayGesturePending = false
                    val distance = ChronoUnit.MONTHS.between(YearMonth.from(date), currentMonth).toInt().coerceAtLeast(0)
                    val target = (currentWindow - distance).coerceAtLeast(0)
                    if (target != months.currentPage) scope.launch {
                        if (reduced) months.scrollToPage(target) else months.animateScrollToPage(target)
                    }
                }
            }
        }
    }

    val activeMonth = currentMonth.minusMonths((currentWindow - months.settledPage).toLong())
    val monthTotal = remember(overview, activeMonth) { overview.byDay.filterKeys { YearMonth.from(it) == activeMonth }.values.sumOf { it.effectiveMs } }
    val todayTotal = overview.byDay[today]?.effectiveMs ?: 0L
    val rhythm = remember(totals, today, dailyGoalMinutes) { computeRhythmWindow(totals, today, dailyGoalMinutes) }
    var goalPickerOpen by rememberSaveable { mutableStateOf(false) }
    val entrance = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) {
            entrance.snapTo(1f)
        } else if (entrance.value < 1f) {
            entrance.animateTo(1f, animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing))
        }
    }
    val entranceProgress: () -> Float = { entrance.value }

    val browseWindow: (Int) -> Boolean = { delta ->
        val target = (months.settledPage + delta).coerceIn(0, currentWindow)
        scope.launch { if (reduced) months.scrollToPage(target) else months.animateScrollToPage(target) }; true
    }
    val browseDay: (Int) -> Boolean = { delta ->
        scope.launch { selectDay(selected.plusDays(delta.toLong()).coerceIn(LocalDate.of(1970, 1, 1), today)) }; true
    }

    val density = LocalDensity.current
    val rowHeight = with(density) { maxOf(56.dp, 44.sp.toDp() + 12.dp) }
    val breakdownHeight = with(density) { maxOf(40.dp, 32.sp.toDp() + 8.dp) }
    val headerHeight = with(density) { maxOf(108.dp, 44.sp.toDp() + 64.dp) } + breakdownHeight
    val detailHeight = remember(overview, rowHeight, headerHeight) {
        maxOf(168.dp, headerHeight + rowHeight * (overview.rowsByDay.values.maxOfOrNull { it.size } ?: 0))
    }

    val overviewCard: @Composable () -> Unit = {
        // Card 1: Core Overview pure-white grouped card (Hero: This Week; Bottom: Today | Month | Lifetime)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.surface)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 9.dp)
                    .testTag("study-week")
                    .semantics(mergeDescendants = true) {}
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("本周练习", fontSize = 12.sp, color = palette.muted, modifier = Modifier.weight(1f))
                    Text(
                        "练习 ${overview.week.days} 天",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (overview.week.days > 0) palette.accent else palette.muted
                    )
                }
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                    AnimatedStudyDurationText(
                        targetMs = overview.week.effectiveMs,
                        progress = entranceProgress,
                        color = palette.ink
                    )
                    if (lifetimeQuizCards > 0) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            "累计抽查 $lifetimeQuizCards 词" + if (lifetimeQuizRounds > 0) " · $lifetimeQuizRounds 轮" else "",
                            fontSize = 11.sp,
                            color = amber,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    Modifier
                        .weight(0.92f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.background)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("今日", fontSize = 11.sp, lineHeight = 15.sp, color = palette.muted, maxLines = 1)
                    Text(
                        if (todayTotal > 0L) studyDuration(todayTotal)
                        else if (overview.pendingTodayAudioMs > 0L) "${overview.pendingTodayAudioMs / 1000} 秒"
                        else "0 分钟",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (todayTotal > 0L) palette.accent else palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
                Column(
                    Modifier
                        .weight(0.92f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.background)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        if (activeMonth == currentMonth) "本月" else "${activeMonth.monthValue} 月",
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = palette.muted,
                        maxLines = 1
                    )
                    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.Bottom) {
                        Text(
                            "${monthTotal / 60_000}",
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.ink,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.alignByBaseline().testTag("study-month-minutes")
                        )
                        Text(" 分钟", fontSize = 11.sp, lineHeight = 18.sp, color = palette.muted, modifier = Modifier.alignByBaseline())
                    }
                }
                Column(
                    Modifier
                        .weight(1.16f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.background)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag("study-lifetime")
                        .semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("累计", fontSize = 11.sp, lineHeight = 15.sp, color = palette.muted, maxLines = 1)
                        Text("·", fontSize = 11.sp, lineHeight = 15.sp, color = palette.muted.copy(alpha = 0.5f), maxLines = 1)
                        Text(
                            "练习 ${overview.lifetime.days} 天",
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = palette.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        studyDuration(overview.lifetime.effectiveMs),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
    }

    val rhythmCard: @Composable (Boolean) -> Unit = { wide ->
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.surface)
                .padding(horizontal = 16.dp, vertical = if (wide) 12.dp else 9.dp)
        ) {
            RollingRhythmSection(
                rhythm = rhythm,
                today = today,
                selected = selected,
                wide = wide,
                goalPickerOpen = goalPickerOpen,
                entranceProgress = entranceProgress,
                onToggleGoalPicker = { goalPickerOpen = !goalPickerOpen },
                onSelectGoal = { minutes ->
                    onSelectDailyGoal(minutes)
                    goalPickerOpen = false
                },
                onSelectDay = { date -> scope.launch { selectDay(date) } }
            )
        }
    }

    val monthCalendarCard: @Composable (Boolean) -> Unit = { wide ->
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.surface)
                .padding(horizontal = 16.dp, vertical = if (wide) 12.dp else 9.dp)
        ) {
            HorizontalPager(
                months,
                flingBehavior = PagerDefaults.flingBehavior(months, snapAnimationSpec = if (reduced) snap() else spring(1f, 600f)),
                beyondViewportPageCount = 1,
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("study-window")
                    .semantics {
                        this[StudyWindowKey] = activeMonth.toString()
                        customActions = listOf(
                            CustomAccessibilityAction("上个月") { browseWindow(-1) },
                            CustomAccessibilityAction("下个月") { browseWindow(1) }
                        )
                    }
            ) { page ->
                val month = remember(page) { currentMonth.minusMonths((currentWindow - page).toLong()) }
                val grid = remember(month, today, totals, dailyGoalMinutes) {
                    computeMonthCalendar(month, today, totals, dailyGoalMinutes)
                }
                MonthHeatmapPage(
                    grid = grid,
                    totals = totals,
                    quizCardsOn = { quizStatOn(it).cards },
                    today = today,
                    selected = selected,
                    wide = wide,
                    isCurrentPage = page == months.currentPage,
                    entranceProgress = entranceProgress,
                    onSelectDay = { date -> scope.launch { selectDay(date) } }
                )
            }
        }
    }

    val daysBlock: @Composable (Dp) -> Unit = { topPad ->
        HorizontalPager(
            days,
            flingBehavior = PagerDefaults.flingBehavior(days, snapAnimationSpec = if (reduced) snap() else spring(1f, 600f)),
            beyondViewportPageCount = 1,
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topPad)
                .heightIn(min = detailHeight)
                .testTag("study-days")
                .semantics {
                    this[StudySelectedDayKey] = selectedText
                    customActions = listOf(
                        CustomAccessibilityAction("前一天") { browseDay(-1) },
                        CustomAccessibilityAction("后一天") { browseDay(1) }
                    )
                }
        ) { page ->
            val date = remember(page) { LocalDate.ofEpochDay(page.toLong()) }
            val dayRows = overview.rowsByDay[date].orEmpty()
            val dayTotals = overview.byDay[date] ?: StudyTotals()
            val dayQuizStat = quizStatOn(date)
            val dayQuizCards = dayQuizStat.cards
            val expanded = expandedDay == date.toString()

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .then(
                            if (dayRows.isNotEmpty()) Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { expandedDay = if (expanded) null else date.toString() }
                            ) else Modifier
                        )
                        .testTag(if (page == days.currentPage) "study-day-summary" else "study-adjacent-day-summary")
                        .semantics {
                            if (dayRows.isNotEmpty()) {
                                contentDescription = "当日学习时长"
                                stateDescription = if (expanded) "时长构成已展开" else "时长构成已收起"
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${date.format(DateTimeFormatter.ofPattern("M 月 d 日"))} · 周${weekdayShortLabel(date.dayOfWeek)}",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.ink
                        )
                        val summaryText = when {
                            dayRows.isNotEmpty() -> studyDuration(dayTotals.effectiveMs) + if (dayQuizCards > 0) " · 抽查 $dayQuizCards 词" else ""
                            date == today && overview.pendingTodayAudioMs > 0 -> "今日已听 ${overview.pendingTodayAudioMs / 1000} 秒 · 满 1 分钟计入"
                            dayQuizCards > 0 -> "抽查 $dayQuizCards 词"
                            else -> "暂无练习"
                        }
                        Text(summaryText, fontSize = 12.sp, color = palette.muted, modifier = Modifier.padding(top = 2.dp))
                    }
                    if (dayRows.isNotEmpty()) {
                        val chevronRotation by animateFloatAsState(
                            targetValue = if (expanded) 180f else 0f,
                            animationSpec = if (reduced) snap() else spring(dampingRatio = 0.88f, stiffness = 520f),
                            label = "breakdown-chevron"
                        )
                        val chevronColor = palette.muted.copy(alpha = 0.78f)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(if (expanded) "收起" else "时长构成", fontSize = 11.sp, color = palette.muted)
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .graphicsLayer { rotationZ = chevronRotation }
                                    .drawWithCache {
                                        val stroke = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        val path = Path().apply {
                                            moveTo(size.width * 0.14f, size.height * 0.34f)
                                            lineTo(size.width * 0.50f, size.height * 0.68f)
                                            lineTo(size.width * 0.86f, size.height * 0.34f)
                                        }
                                        onDrawBehind { drawPath(path, chevronColor, style = stroke) }
                                    }
                            )
                        }
                    }
                }

                // 3dp dual-tone visual ratio bar (Audio blue + Shadow/Quiz amber) smoothly fills left-to-right
                if (dayRows.isNotEmpty() && dayTotals.effectiveMs > 0L) {
                    val audioRatio = (dayTotals.audioMs.toFloat() / dayTotals.effectiveMs.toFloat()).coerceIn(0f, 1f)
                    val trackTint = palette.track.copy(alpha = 0.6f)
                    val amberFill = amber.copy(alpha = 0.78f)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 6.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(trackTint)
                            .drawBehind {
                                val raw = entranceProgress().coerceIn(0f, 1f)
                                val eased = raw * (2f - raw)
                                val totalW = size.width * eased
                                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                                if (totalW > 0f) {
                                    drawRoundRect(
                                        color = amberFill,
                                        size = Size(totalW, size.height),
                                        cornerRadius = radius
                                    )
                                }
                                val audioW = totalW * audioRatio
                                if (audioW > 0f) {
                                    drawRoundRect(
                                        color = palette.accent,
                                        size = Size(audioW, size.height),
                                        cornerRadius = radius
                                    )
                                }
                            }
                    )
                }

                AnimatedVisibility(
                    expanded,
                    enter = if (reduced) EnterTransition.None else expandVertically(spring(1f, 600f)) + fadeIn(tween(140)),
                    exit = if (reduced) ExitTransition.None else shrinkVertically(tween(160)) + fadeOut(tween(100))
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = breakdownHeight)
                            .padding(vertical = 4.dp)
                            .testTag("study-breakdown"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "听音 ${studyDuration(dayTotals.audioMs)} · 跟读 ${studyDuration(dayTotals.shadowMs)}" +
                                if (dayQuizCards > 0) " · 抽查 $dayQuizCards 词" else "",
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                            color = palette.muted
                        )
                    }
                }

                if (dayRows.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                }

                dayRows.forEach { row ->
                    val course = courseMap[row.course]
                    val rowDuration = row.audioMs + row.shadowMs
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = rowHeight)
                            .then(
                                if (course != null) Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { open(course) }
                                ) else Modifier
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (course != null && repo != null) {
                            StudyMiniCover(course, repo)
                        }
                        Text(
                            text = course?.title ?: "已移除的课程",
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            studyDuration(rowDuration),
                            fontSize = 12.sp,
                            color = palette.muted,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .testTag("study-course-duration-${row.course}")
                        )
                        if (course != null) Text("›", color = palette.muted)
                    }
                }

                if (dayQuizStat.cards > 0 || dayQuizStat.exprKeys.isNotEmpty()) {
                    StudyDayQuizSection(
                        stat = dayQuizStat,
                        exprMap = exprMap,
                        amber = amber,
                        hasCourseRows = dayRows.isNotEmpty(),
                        onOpenAtSentence = openAtSentence
                    )
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 680.dp) {
            // Balanced 2x2 tablet dashboard: Left = long-term (Overview + Full-width Month Calendar);
            // Right = recent (Spacious 7-Day Rhythm + Day Details)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .testTag("study-landscape-columns"),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    overviewCard()
                    monthCalendarCard(true)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    rhythmCard(true)
                    daysBlock(0.dp)
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                overviewCard()
                rhythmCard(false)
                monthCalendarCard(false)
                daysBlock(0.dp)
            }
        }
    }
}

@Composable
private fun AnimatedStudyDurationText(
    targetMs: Long,
    progress: () -> Float,
    color: Color
) {
    val label by remember(targetMs) {
        derivedStateOf {
            val p = progress().coerceIn(0f, 1f)
            if (p >= 0.995f || targetMs <= 0L) {
                studyDuration(targetMs)
            } else {
                val eased = 1f - (1f - p) * (1f - p)
                val curMs = (targetMs * eased).toLong()
                studyDuration(curMs)
            }
        }
    }
    Text(
        text = label,
        fontSize = 28.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        style = TextStyle(fontFeatureSettings = "tnum")
    )
}

@Composable
private fun MonthHeatmapPage(
    grid: MonthCalendarGrid,
    totals: Map<LocalDate, Long>,
    quizCardsOn: (LocalDate) -> Int,
    today: LocalDate,
    selected: LocalDate,
    wide: Boolean,
    isCurrentPage: Boolean,
    entranceProgress: () -> Float,
    onSelectDay: (LocalDate) -> Unit
) {
    val palette = LocalPracticePalette.current
    val amber = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    val onAccent = if (palette.dark) Color(0xff102e50) else Color.White
    val rowHeight = if (wide) 32.dp else 34.dp
    val cellCorner = 9.dp
    val dayFont = 11.sp
    val heatColors = remember(palette) {
        listOf(
            palette.background,
            palette.accent.copy(alpha = if (palette.dark) 0.26f else 0.18f),
            palette.accent.copy(alpha = if (palette.dark) 0.46f else 0.38f),
            palette.accent.copy(alpha = if (palette.dark) 0.72f else 0.68f),
            palette.accent
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${grid.month.year} 年 ${grid.month.monthValue} 月",
                fontSize = if (wide) 13.sp else 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Medium,
                color = palette.ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (grid.practicedDays > 0) "练习 ${grid.practicedDays} 天 · 达标 ${grid.reachedDays} 天" else "暂无练习",
                fontSize = if (wide) 11.sp else 10.sp,
                lineHeight = 14.sp,
                color = palette.muted,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        // Weekday column headers aligned 1:1 with the 7 full-width calendar columns
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = if (wide) 8.dp else 6.dp, bottom = 4.dp)
        ) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                Text(
                    text = label,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = palette.muted.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(rowHeight * grid.rows)
                .testTag(if (isCurrentPage) "study-heatmap" else "study-adjacent-heatmap")
                .semantics {
                    contentDescription = "学习日历"
                    stateDescription = "$selected，${(totals[selected] ?: 0) / 60_000} 分钟"
                }
                .pointerInput(grid) {
                    detectTapGestures { point ->
                        val col = ((point.x / size.width.toFloat()) * 7f).toInt().coerceIn(0, 6)
                        val row = ((point.y / size.height.toFloat()) * grid.rows).toInt().coerceIn(0, grid.rows - 1)
                        val cell = grid.cells.getOrNull(row * 7 + col)
                        if (cell?.date != null && !cell.inFuture) {
                            onSelectDay(cell.date)
                        }
                    }
                }
                .drawWithCache {
                    val colW = size.width / 7f
                    val rowH = size.height / grid.rows
                    val gap = 4.dp.toPx()
                    val tileSide = (minOf(colW, rowH) - gap).coerceAtLeast(4.dp.toPx())
                    val tileSize = Size(tileSide, tileSide)
                    val radius = CornerRadius(cellCorner.toPx(), cellCorner.toPx())
                    val selectedStroke = Stroke(width = 1.5.dp.toPx())
                    val baseBg = heatColors[0]
                    val selColor = palette.ink.copy(alpha = 0.85f)

                    val tiles = grid.cells.mapIndexedNotNull { idx, cell ->
                        val date = cell.date ?: return@mapIndexedNotNull null
                        if (cell.inFuture) return@mapIndexedNotNull null
                        val col = idx % 7
                        val row = idx / 7
                        val left = col * colW + (colW - tileSide) / 2f
                        val top = row * rowH + (rowH - tileSide) / 2f
                        val level = studyHeatLevel(totals[date] ?: 0L)
                        MonthHeatTile(
                            offset = Offset(left, top),
                            color = heatColors[level],
                            level = level,
                            isSel = date == selected,
                            hasQuizOnly = level == 0 && quizCardsOn(date) > 0,
                            orderFrac = ((date.dayOfMonth - 1) / 30f).coerceIn(0f, 1f)
                        )
                    }

                    onDrawBehind {
                        val p = entranceProgress().coerceIn(0f, 1f)
                        val quizDotR = 1.6.dp.toPx()
                        tiles.forEach { tile ->
                            val fill = if (tile.level == 0 || p >= 0.995f) {
                                tile.color
                            } else {
                                val tp = ((p - tile.orderFrac * 0.30f) / 0.70f).coerceIn(0f, 1f)
                                val eased = tp * (2f - tp)
                                lerp(baseBg, tile.color, eased)
                            }
                            drawRoundRect(color = fill, topLeft = tile.offset, size = tileSize, cornerRadius = radius)
                            if (tile.hasQuizOnly) {
                                drawCircle(
                                    color = amber.copy(alpha = 0.9f * p),
                                    radius = quizDotR,
                                    center = Offset(
                                        tile.offset.x + tileSide / 2f,
                                        tile.offset.y + tileSide - 3.6.dp.toPx()
                                    )
                                )
                            }
                            if (tile.isSel) {
                                drawRoundRect(
                                    color = selColor,
                                    topLeft = tile.offset,
                                    size = tileSize,
                                    cornerRadius = radius,
                                    style = selectedStroke
                                )
                            }
                        }
                    }
                }
        ) {
            Column(Modifier.fillMaxSize()) {
                for (r in 0 until grid.rows) {
                    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        for (c in 0 until 7) {
                            val cell = grid.cells[r * 7 + c]
                            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                val date = cell.date
                                if (date != null) {
                                    val level = if (cell.inFuture) 0 else studyHeatLevel(totals[date] ?: 0L)
                                    val textColor = when {
                                        cell.inFuture -> palette.muted.copy(alpha = 0.30f)
                                        level >= 3 -> onAccent
                                        level >= 1 -> palette.ink
                                        date == today -> palette.accent
                                        else -> palette.muted.copy(alpha = 0.72f)
                                    }
                                    Text(
                                        text = date.dayOfMonth.toString(),
                                        fontSize = dayFont,
                                        lineHeight = dayFont,
                                        fontWeight = if (date == today || date == selected || level >= 2) FontWeight.Medium else FontWeight.Normal,
                                        color = textColor,
                                        style = TextStyle(fontFeatureSettings = "tnum")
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

@Composable
private fun StudyDayQuizSection(
    stat: QuizDailyStat,
    exprMap: Map<String, FlatExpression>,
    amber: Color,
    hasCourseRows: Boolean,
    onOpenAtSentence: (Course, Int) -> Unit
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val resolved = remember(stat.exprKeys, stat.missedKeys, exprMap) {
        stat.exprKeys.mapNotNull { key ->
            val flat = exprMap[key] ?: return@mapNotNull null
            flat to (key in stat.missedKeys)
        }.sortedByDescending { it.second }
    }
    var showAll by remember(stat.exprKeys) { mutableStateOf(false) }
    var inspectedKey by remember(stat.exprKeys) { mutableStateOf<String?>(null) }
    val visibleItems = if (showAll || resolved.size <= 8) resolved else resolved.take(8)
    val inspected = inspectedKey?.let { key -> resolved.firstOrNull { it.first.key == key } }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = if (hasCourseRows) 12.dp else 8.dp)
            .testTag("study-day-quiz-section")
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudyQuizMiniSpark(dark = palette.dark)
            Text(
                "表达抽查",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = palette.ink,
                modifier = Modifier.weight(1f)
            )
            val countLabel = when {
                resolved.isNotEmpty() && stat.cards > resolved.size -> "${resolved.size} 个词组 · 刷过 ${stat.cards} 次"
                resolved.isNotEmpty() -> "${resolved.size} 个词组"
                else -> "抽查 ${stat.cards} 词" + if (stat.rounds > 0) " · ${stat.rounds} 轮" else ""
            }
            Text(
                countLabel,
                fontSize = 11.sp,
                color = palette.muted,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        if (visibleItems.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                visibleItems.forEach { (flat, hadMiss) ->
                    val active = inspectedKey == flat.key
                    val phraseLabel = flat.expression.phrase.ifBlank { flat.expression.text }
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) palette.selected else palette.background)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { inspectedKey = if (active) null else flat.key }
                            )
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (hadMiss) {
                            Box(
                                Modifier
                                    .size(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(amber)
                            )
                        }
                        Text(
                            text = phraseLabel,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                            color = if (active) palette.accent else palette.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (resolved.size > 8) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(palette.background)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { showAll = !showAll }
                            )
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            if (showAll) "收起" else "+${resolved.size - 8}",
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = palette.accent,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = inspected != null,
                enter = if (reduced) EnterTransition.None else expandVertically(spring(1f, 560f)) + fadeIn(tween(140)),
                exit = if (reduced) ExitTransition.None else shrinkVertically(tween(140)) + fadeOut(tween(100))
            ) {
                inspected?.let { (flat, hadMiss) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.background)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { onOpenAtSentence(flat.course, flat.expression.group) }
                            )
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = shortExpressionGloss(flat.expression.zh).ifBlank { flat.expression.zh },
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.ink
                            )
                            Text(
                                text = flat.course.title + if (hadMiss) " · 需多巩固" else "",
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = if (hadMiss) amber else palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        Text("回原课 ›", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyQuizMiniSpark(dark: Boolean) {
    Box(
        Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .drawWithCache {
                val gradient = Brush.linearGradient(
                    colors = if (dark) listOf(Color(0xFFD08D2B), Color(0xFF9F6015))
                    else listOf(Color(0xFFF6AD3C), Color(0xFFE07D19)),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
                val cx = size.width / 2f
                val cy = size.height / 2f
                val bolt = Path().apply {
                    moveTo(cx + 0.8.dp.toPx(), cy - 4.6.dp.toPx())
                    lineTo(cx - 3.1.dp.toPx(), cy + 0.5.dp.toPx())
                    lineTo(cx - 0.2.dp.toPx(), cy + 0.5.dp.toPx())
                    lineTo(cx - 0.9.dp.toPx(), cy + 4.6.dp.toPx())
                    lineTo(cx + 3.1.dp.toPx(), cy - 0.6.dp.toPx())
                    lineTo(cx + 0.2.dp.toPx(), cy - 0.6.dp.toPx())
                    close()
                }
                onDrawBehind {
                    drawRect(brush = gradient)
                    drawPath(bolt, color = Color.White)
                }
            }
    )
}

@Composable
private fun RollingRhythmSection(
    rhythm: RhythmWindow,
    today: LocalDate,
    selected: LocalDate,
    wide: Boolean,
    goalPickerOpen: Boolean,
    entranceProgress: () -> Float,
    onToggleGoalPicker: () -> Unit,
    onSelectGoal: (Int) -> Unit,
    onSelectDay: (LocalDate) -> Unit
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val onAccent = if (palette.dark) Color(0xff102e50) else Color.White
    val goalChevronRotation by animateFloatAsState(
        targetValue = if (goalPickerOpen) 180f else 0f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.88f, stiffness = 520f),
        label = "goal-chevron"
    )
    val yAxisWidth = 26.dp
    val chartHeight = if (wide) 88.dp else 58.dp
    val ringSize = if (wide) 24.dp else 22.dp

    Column(Modifier.fillMaxWidth()) {
        // Header: Left stacks title + completion/average meta; Right stays clean with ONLY the goal pill
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    "近 7 天节律",
                    fontSize = if (wide) 13.sp else 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink
                )
                Row(
                    Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("达标 ", fontSize = if (wide) 11.sp else 10.sp, lineHeight = 13.sp, color = palette.muted)
                    Text(
                        "${rhythm.reachedCount}/7",
                        fontSize = if (wide) 11.sp else 10.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (rhythm.reachedCount > 0) palette.accent else palette.muted,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        " 天 · 前 7 天日均 ${studyAverageDuration(rhythm.previous7DailyAvgMs)}",
                        fontSize = if (wide) 11.sp else 10.sp,
                        lineHeight = 13.sp,
                        color = palette.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
            val chevronColor = palette.muted.copy(alpha = 0.78f)
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.background)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onToggleGoalPicker
                    )
                    .padding(horizontal = 9.dp, vertical = 4.dp)
                    .testTag("study-daily-goal"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "目标 ${rhythm.goalMinutes} 分钟",
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.ink.copy(alpha = 0.85f),
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Box(
                    Modifier
                        .size(9.dp)
                        .graphicsLayer { rotationZ = goalChevronRotation }
                        .drawWithCache {
                            val stroke = Stroke(1.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            val path = Path().apply {
                                moveTo(size.width * 0.14f, size.height * 0.34f)
                                lineTo(size.width * 0.50f, size.height * 0.68f)
                                lineTo(size.width * 0.86f, size.height * 0.34f)
                            }
                            onDrawBehind { drawPath(path, chevronColor, style = stroke) }
                        }
                )
            }
        }

        // Inline zero-chrome preset selector (no floating popup or harsh lines)
        AnimatedVisibility(
            visible = goalPickerOpen,
            enter = if (reduced) EnterTransition.None else expandVertically(spring(1f, 560f)) + fadeIn(tween(140)),
            exit = if (reduced) ExitTransition.None else shrinkVertically(tween(150)) + fadeOut(tween(100))
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.background)
                    .padding(4.dp)
                    .testTag("study-goal-picker"),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DAILY_GOAL_PRESETS.forEach { preset ->
                    val active = preset == rhythm.goalMinutes
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) palette.surface else Color.Transparent)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { onSelectGoal(preset) }
                            )
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${preset}分",
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) palette.accent else palette.muted,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }
        }

        // Middle: Vertical rounded-top bar chart + dashed daily goal line + right Y-axis
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = if (wide) 10.dp else 7.dp)
                .height(chartHeight),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val gridColor = palette.track.copy(alpha = if (palette.dark) 0.55f else 0.72f)
            val goalLineColor = palette.accent.copy(alpha = if (palette.dark) 0.72f else 0.58f)
            val reachedBarColor = palette.accent
            val partialBarColor = palette.accent.copy(alpha = if (palette.dark) 0.48f else 0.38f)
            val selectedPartialBarColor = palette.accent.copy(alpha = if (palette.dark) 0.74f else 0.66f)

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(rhythm.days) {
                        detectTapGestures { point ->
                            val col = ((point.x / size.width.toFloat()) * rhythm.days.size)
                                .toInt()
                                .coerceIn(0, rhythm.days.lastIndex)
                            onSelectDay(rhythm.days[col].date)
                        }
                    }
                    .drawWithCache {
                        val vInset = 6.dp.toPx()
                        val chartTop = vInset
                        val chartBottom = (size.height - vInset).coerceAtLeast(chartTop + 1f)
                        val chartSpan = chartBottom - chartTop
                        val maxMs = (rhythm.yMaxMinutes * 60_000f).coerceAtLeast(60_000f)
                        val goalY = chartBottom - (rhythm.goalMinutes.toFloat() / rhythm.yMaxMinutes.toFloat()).coerceIn(0f, 1f) * chartSpan
                        val gridStroke = 0.8.dp.toPx()
                        val goalStroke = 1.25.dp.toPx()
                        val gridDash = PathEffect.dashPathEffect(floatArrayOf(2.5.dp.toPx(), 3.dp.toPx()), 0f)
                        val goalDash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f)
                        val colWidth = size.width / rhythm.days.size
                        val barWidth = minOf(10.dp.toPx(), colWidth * 0.38f)
                        val topRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                        val bottomRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        val minBarH = 4.dp.toPx()

                        val gridYs = rhythm.yTicks.map { tick ->
                            tick to (chartBottom - (tick.toFloat() / rhythm.yMaxMinutes.toFloat()).coerceIn(0f, 1f) * chartSpan)
                        }
                        val barSpecs = rhythm.days.mapIndexedNotNull { idx, day ->
                            if (day.effectiveMs <= 0L) null
                            else {
                                val frac = (day.effectiveMs.toFloat() / maxMs).coerceIn(0f, 1f)
                                val barH = (chartSpan * frac).coerceAtLeast(minBarH)
                                val cx = colWidth * (idx + 0.5f)
                                val left = cx - barWidth / 2f
                                val top = (chartBottom - barH).coerceAtLeast(chartTop)
                                val color = when {
                                    day.goalReached -> reachedBarColor
                                    day.date == selected -> selectedPartialBarColor
                                    else -> partialBarColor
                                }
                                val path = Path().apply {
                                    addRoundRect(
                                        RoundRect(
                                            left = left,
                                            top = top,
                                            right = left + barWidth,
                                            bottom = chartBottom,
                                            topLeftCornerRadius = topRadius,
                                            topRightCornerRadius = topRadius,
                                            bottomRightCornerRadius = bottomRadius,
                                            bottomLeftCornerRadius = bottomRadius
                                        )
                                    )
                                }
                                RhythmBarSpec(idx, left, barH, color, path)
                            }
                        }

                        onDrawBehind {
                            val p = entranceProgress().coerceIn(0f, 1f)
                            // Subtle horizontal dotted reference guides (skip exact overlap with goal line)
                            gridYs.forEach { (tick, y) ->
                                if (tick != rhythm.goalMinutes) {
                                    drawLine(
                                        color = gridColor,
                                        start = Offset(0f, y),
                                        end = Offset(size.width, y),
                                        strokeWidth = gridStroke,
                                        pathEffect = if (tick == 0) null else gridDash
                                    )
                                }
                            }
                            // Daily goal dashed line
                            drawLine(
                                color = goalLineColor,
                                start = Offset(0f, goalY),
                                end = Offset(size.width, goalY),
                                strokeWidth = goalStroke,
                                cap = StrokeCap.Round,
                                pathEffect = goalDash
                            )
                            // Vertical rounded-top bars growing smoothly from baseline
                            barSpecs.forEach { bar ->
                                if (p >= 0.995f) {
                                    drawPath(path = bar.fullPath, color = bar.color)
                                } else {
                                    val bp = ((p - bar.idx * 0.045f) / 0.68f).coerceIn(0f, 1f)
                                    val eased = bp * (2f - bp)
                                    val curH = bar.barH * eased
                                    if (curH > 0.5f) {
                                        val curTop = (chartBottom - curH).coerceAtLeast(chartTop)
                                        val r = minOf(barWidth / 2f, curH / 2f)
                                        drawRoundRect(
                                            color = bar.color,
                                            topLeft = Offset(bar.left, curTop),
                                            size = Size(barWidth, chartBottom - curTop),
                                            cornerRadius = CornerRadius(r, r)
                                        )
                                    }
                                }
                            }
                        }
                    }
            )

            // Right-side clean minute scale aligned to top & baseline
            Column(
                Modifier
                    .width(yAxisWidth)
                    .fillMaxHeight()
                    .padding(start = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                rhythm.yTicks.reversed().forEach { tick ->
                    val isGoalTick = tick == rhythm.goalMinutes
                    Text(
                        text = "$tick",
                        fontSize = 10.sp,
                        lineHeight = 11.sp,
                        fontWeight = if (isGoalTick) FontWeight.Medium else FontWeight.Normal,
                        color = if (isGoalTick) palette.accent.copy(alpha = 0.88f) else palette.muted.copy(alpha = 0.72f),
                        textAlign = TextAlign.End,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        // Bottom: Weekday pills + circular completion status rings aligned 1:1 with the 7 bar columns
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = if (wide) 6.dp else 4.dp)
                .testTag("study-rhythm-bars"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                rhythm.days.forEachIndexed { idx, day ->
                    val isToday = day.date == today
                    val isSelected = day.date == selected
                    val weekdayText = if (isToday) "今天" else "周${weekdayShortLabel(day.date.dayOfWeek)}"
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { onSelectDay(day.date) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (wide) 4.dp else 3.dp)
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(
                                    when {
                                        isToday -> palette.accent
                                        isSelected -> palette.accent.copy(alpha = if (palette.dark) 0.24f else 0.14f)
                                        else -> Color.Transparent
                                    }
                                )
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = weekdayText,
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (isToday || isSelected) FontWeight.Medium else FontWeight.Normal,
                                color = when {
                                    isToday -> onAccent
                                    isSelected -> palette.accent
                                    else -> palette.muted
                                },
                                maxLines = 1
                            )
                        }
                        DayCompletionBadge(
                            day = day,
                            dayIndex = idx,
                            isSelected = isSelected,
                            isToday = isToday,
                            badgeSize = ringSize,
                            onAccent = onAccent,
                            entranceProgress = entranceProgress
                        )
                    }
                }
            }
            Spacer(Modifier.width(yAxisWidth))
        }
    }
}

@Composable
private fun DayCompletionBadge(
    day: RhythmDay,
    dayIndex: Int,
    isSelected: Boolean,
    isToday: Boolean,
    badgeSize: Dp,
    onAccent: Color,
    entranceProgress: () -> Float
) {
    val palette = LocalPracticePalette.current
    val ringTrack = palette.track
    val emptyFill = palette.background
    val selectedHalo = palette.accent.copy(alpha = if (palette.dark) 0.55f else 0.42f)

    Box(
        Modifier
            .size(badgeSize)
            .drawWithCache {
                val diameter = size.minDimension
                val center = Offset(size.width / 2f, size.height / 2f)
                val circleRadius = diameter / 2f - 1.dp.toPx()
                val haloRadius = diameter / 2f - 0.6.dp.toPx()
                val arcStrokePx = 2.1.dp.toPx()
                val arcInset = arcStrokePx / 2f + 0.8.dp.toPx()
                val arcSize = Size(diameter - arcInset * 2f, diameter - arcInset * 2f)
                val arcTopLeft = Offset(center.x - arcSize.width / 2f, center.y - arcSize.height / 2f)
                val trackStroke = Stroke(width = 1.9.dp.toPx())
                val progressStroke = Stroke(width = arcStrokePx, cap = StrokeCap.Round)
                val haloStroke = Stroke(width = 1.2.dp.toPx())
                val checkStroke = Stroke(
                    width = (diameter * 0.08f).coerceIn(1.6.dp.toPx(), 2.dp.toPx()),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                val w = size.width
                val h = size.height
                val checkPath = if (day.goalReached) {
                    Path().apply {
                        moveTo(w * 0.29f, h * 0.52f)
                        lineTo(w * 0.44f, h * 0.66f)
                        lineTo(w * 0.72f, h * 0.36f)
                    }
                } else null
                val sweep = if (!day.goalReached && day.effectiveMs > 0L) {
                    (day.goalFraction * 360f).coerceIn(18f, 355f)
                } else 0f

                onDrawBehind {
                    val p = entranceProgress().coerceIn(0f, 1f)
                    val rp = ((p - dayIndex * 0.045f) / 0.68f).coerceIn(0f, 1f)
                    val eased = rp * (2f - rp)
                    when {
                        day.goalReached -> {
                            val r = circleRadius * (0.70f + 0.30f * eased)
                            drawCircle(color = palette.accent.copy(alpha = 0.25f + 0.75f * eased), radius = r, center = center)
                            val checkAlpha = ((eased - 0.30f) / 0.70f).coerceIn(0f, 1f)
                            if (checkAlpha > 0f) {
                                checkPath?.let { drawPath(it, color = onAccent.copy(alpha = checkAlpha), style = checkStroke) }
                            }
                        }
                        day.effectiveMs > 0L -> {
                            drawArc(
                                color = ringTrack,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = trackStroke
                            )
                            val curSweep = sweep * eased
                            if (curSweep > 0.5f) {
                                drawArc(
                                    color = palette.accent,
                                    startAngle = -90f,
                                    sweepAngle = curSweep,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = progressStroke
                                )
                            }
                        }
                        else -> {
                            drawCircle(color = emptyFill, radius = circleRadius, center = center)
                        }
                    }
                    if (isSelected && !isToday && !day.goalReached) {
                        drawCircle(
                            color = selectedHalo,
                            radius = haloRadius,
                            center = center,
                            style = haloStroke
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!day.goalReached) {
            Text(
                text = day.date.dayOfMonth.toString(),
                fontSize = if (badgeSize <= 20.dp) 9.sp else 10.sp,
                lineHeight = if (badgeSize <= 20.dp) 10.sp else 11.sp,
                fontWeight = if (day.effectiveMs > 0L || isSelected) FontWeight.Medium else FontWeight.Normal,
                color = when {
                    day.effectiveMs > 0L -> palette.ink
                    isSelected -> palette.accent
                    else -> palette.muted.copy(alpha = 0.72f)
                },
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

private data class MonthHeatTile(
    val offset: Offset,
    val color: Color,
    val level: Int,
    val isSel: Boolean,
    val hasQuizOnly: Boolean,
    val orderFrac: Float
)

private data class RhythmBarSpec(
    val idx: Int,
    val left: Float,
    val barH: Float,
    val color: Color,
    val fullPath: Path
)

@Composable
private fun StudyMiniCover(course: Course, repo: CourseRepository) {
    val palette = LocalPracticePalette.current
    val bitmap by produceState<android.graphics.Bitmap?>(repo.cachedCover(course), course.id, course.version) {
        value = withContext(Dispatchers.Main.immediate) { repo.cover(course) }
    }
    Box(
        Modifier
            .size(44.dp, 28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(palette.selected)
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
