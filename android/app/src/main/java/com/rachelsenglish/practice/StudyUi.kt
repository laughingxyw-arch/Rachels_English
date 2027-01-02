package com.rachelsenglish.practice

import androidx.compose.animation.*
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
@Composable internal fun UtilityPage(model: PracticeModel, back: () -> Unit, preferences: () -> Unit, open: (Course) -> Unit) {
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
                    lifetimeQuizCards = model.lifetimeQuizCards,
                    lifetimeQuizRounds = model.lifetimeQuizRounds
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
    lifetimeQuizCards: Int = 0,
    lifetimeQuizRounds: Int = 0
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val amber = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    val currentMonth = remember(today) { YearMonth.from(today) }
    val currentWindow = remember(today) { (ChronoUnit.MONTHS.between(YearMonth.of(1970, 1), currentMonth) / 3).toInt() }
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

    suspend fun selectDay(date: LocalDate, showWindow: Boolean = true) {
        selectedText = date.toString()
        if (showWindow) {
            val distance = ChronoUnit.MONTHS.between(YearMonth.from(date), currentMonth).toInt().coerceAtLeast(0)
            val target = (currentWindow - distance / 3).coerceAtLeast(0)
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
                val month = currentMonth.minusMonths((currentWindow - page) * 3L)
                val end = if (page == currentWindow) today else month.atEndOfMonth()
                val first = month.minusMonths(2).atDay(1)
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
                    val target = (currentWindow - distance / 3).coerceAtLeast(0)
                    if (target != months.currentPage) scope.launch {
                        if (reduced) months.scrollToPage(target) else months.animateScrollToPage(target)
                    }
                }
            }
        }
    }

    val activeMonth = currentMonth.minusMonths((currentWindow - months.settledPage) * 3L)
    val monthTotal = remember(overview, activeMonth) { overview.byDay.filterKeys { YearMonth.from(it) == activeMonth }.values.sumOf { it.effectiveMs } }
    val todayTotal = overview.byDay[today]?.effectiveMs ?: 0L
    val recent7 = remember(today) { (6 downTo 0).map { today.minusDays(it.toLong()) } }
    val recent7Max = remember(recent7, totals) { recent7.maxOfOrNull { totals[it] ?: 0L }?.coerceAtLeast(60_000L) ?: 60_000L }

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

    val overviewBlock: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        Text(
                            studyDuration(overview.week.effectiveMs),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.ink,
                            style = TextStyle(fontFeatureSettings = "tnum")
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

            // Card 2: Rhythm & Footprint pure-white card (7-day slender rounded bars + 3-month heatmap)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(palette.surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("近 7 天节律", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = palette.ink, modifier = Modifier.weight(1f))
                    Text(
                        selected.format(DateTimeFormatter.ofPattern("M/d")),
                        fontSize = 11.sp,
                        color = palette.muted,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 10.dp)
                        .height(48.dp)
                        .testTag("study-rhythm-bars"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    recent7.forEach { day ->
                        val ms = totals[day] ?: 0L
                        val frac = if (ms > 0L) (ms.toFloat() / recent7Max.toFloat()).coerceIn(0.16f, 1f) else 0f
                        val isSelected = day == selected
                        val barColor = when {
                            isSelected && ms > 0L -> palette.accent
                            isSelected -> palette.accent.copy(alpha = 0.45f)
                            ms > 0L -> palette.accent.copy(alpha = 0.34f)
                            else -> palette.track
                        }
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Button,
                                    onClick = { scope.launch { selectDay(day) } }
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Box(
                                Modifier
                                    .width(12.dp)
                                    .height(if (ms > 0L) (28.dp * frac).coerceAtLeast(5.dp) else 3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(barColor)
                            )
                            Text(
                                text = if (day == today) "今" else weekdayShortLabel(day.dayOfWeek),
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) palette.accent else palette.muted,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(palette.track))
                HorizontalPager(
                    months,
                    flingBehavior = PagerDefaults.flingBehavior(months, snapAnimationSpec = if (reduced) snap() else spring(1f, 600f)),
                    beyondViewportPageCount = 1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .testTag("study-window")
                        .semantics {
                            this[StudyWindowKey] = activeMonth.toString()
                            customActions = listOf(
                                CustomAccessibilityAction("更早三个月") { browseWindow(-1) },
                                CustomAccessibilityAction("更近三个月") { browseWindow(1) }
                            )
                        }
                ) { page ->
                    val month = remember(page) { currentMonth.minusMonths((currentWindow - page) * 3L) }
                    val end = if (page == currentWindow) today else month.atEndOfMonth()
                    val dates = remember(end) { studyDates(end).filter { it.toEpochDay() >= 0 } }
                    val first = remember(dates) { dates.first().minusDays((dates.first().dayOfWeek.value - 1).toLong()) }
                    val columns = remember(first, end) { (ChronoUnit.DAYS.between(first, end) / 7 + 1).toInt() }
                    val colors = remember(palette) {
                        listOf(
                            palette.track,
                            palette.accent.copy(alpha = .24f),
                            palette.accent.copy(alpha = .46f),
                            palette.accent.copy(alpha = .72f),
                            palette.accent
                        )
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val maxPitch = 21.dp
                        val gridWidth = minOf(maxWidth, maxPitch * columns)
                        val gridHeight = (gridWidth / columns) * 7
                        Column(Modifier.fillMaxWidth()) {
                            Text(
                                "${dates.first().year}.${dates.first().monthValue}—${end.year}.${end.monthValue}",
                                fontSize = 11.sp,
                                color = palette.muted,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Canvas(
                                Modifier
                                    .width(gridWidth)
                                    .height(gridHeight)
                                    .testTag(if (page == months.currentPage) "study-heatmap" else "study-adjacent-heatmap")
                                    .semantics {
                                        contentDescription = "学习日历"
                                        stateDescription = "$selected，${(totals[selected] ?: 0) / 60_000} 分钟"
                                    }
                                    .pointerInput(first, end, columns) {
                                        detectTapGestures { point ->
                                            val week = (point.x / (size.width.toFloat() / columns)).toInt().coerceIn(0, columns - 1)
                                            val weekday = (point.y / (size.height.toFloat() / 7)).toInt().coerceIn(0, 6)
                                            val date = first.plusDays((week * 7 + weekday).toLong())
                                            if (date in dates) scope.launch { selectDay(date) }
                                        }
                                    }
                            ) {
                                val width = size.width / columns
                                val height = size.height / 7
                                val side = (minOf(width, height) - 3.dp.toPx()).coerceAtLeast(4.dp.toPx())
                                val radius = CornerRadius(3.dp.toPx())
                                val inset = 1.dp.toPx()
                                val stepX = if (columns > 1) (size.width - side - inset * 2) / (columns - 1) else 0f
                                val stepY = (size.height - side - inset * 2) / 6f
                                dates.forEach { date ->
                                    val offset = ChronoUnit.DAYS.between(first, date).toInt()
                                    val x = inset + (offset / 7) * stepX
                                    val y = inset + (offset % 7) * stepY
                                    drawRoundRect(colors[studyHeatLevel(totals[date] ?: 0)], Offset(x, y), Size(side, side), radius)
                                    if (date == selected) {
                                        drawRoundRect(
                                            palette.ink,
                                            Offset(x - 1.dp.toPx(), y - 1.dp.toPx()),
                                            Size(side + 2.dp.toPx(), side + 2.dp.toPx()),
                                            radius,
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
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

    val daysBlock: @Composable (Dp) -> Unit = { topPad ->
        HorizontalPager(
            days,
            flingBehavior = PagerDefaults.flingBehavior(days, snapAnimationSpec = if (reduced) snap() else spring(1f, 600f)),
            beyondViewportPageCount = 1,
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topPad)
                .height(detailHeight)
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
            val dayQuizCards = quizCardsOn(date)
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

                // 3dp dual-tone visual ratio bar (Audio blue + Shadow/Quiz amber) immediately visible
                if (dayRows.isNotEmpty() && dayTotals.effectiveMs > 0L) {
                    val audioRatio = (dayTotals.audioMs.toFloat() / dayTotals.effectiveMs.toFloat()).coerceIn(0f, 1f)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 6.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(amber.copy(alpha = 0.78f))
                            .drawBehind {
                                val w = size.width * audioRatio
                                if (w > 0f) {
                                    drawRoundRect(
                                        color = palette.accent,
                                        size = Size(w, size.height),
                                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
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
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(1.dp).background(palette.track))
                }

                dayRows.forEach { row ->
                    val isQuiz = row.course == EXPRESSION_QUIZ_COURSE_ID
                    val course = if (isQuiz) null else courseMap[row.course]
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
                        if (isQuiz) {
                            Box(
                                Modifier
                                    .size(44.dp, 28.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(amber.copy(alpha = if (palette.dark) 0.22f else 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("抽查", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = amber)
                            }
                        } else if (course != null && repo != null) {
                            StudyMiniCover(course, repo)
                        }
                        Text(
                            text = if (isQuiz) "表达快闪抽查" else (course?.title ?: "已移除的课程"),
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
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 680.dp) {
            Row(
                Modifier.fillMaxWidth().testTag("study-landscape-columns"),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1.05f)) { overviewBlock() }
                Column(Modifier.weight(1f)) { daysBlock(6.dp) }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                overviewBlock()
                daysBlock(10.dp)
            }
        }
    }
}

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
