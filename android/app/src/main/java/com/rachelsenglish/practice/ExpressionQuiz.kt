package com.rachelsenglish.practice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

const val DEFAULT_QUIZ_BATCH_SIZE = 15

enum class QuizCardMode { CHOICE, RECALL }

data class QuizMemoryEntry(val seen: Int = 0, val missed: Int = 0, val lastAt: Long = 0L)
data class QuizDailyStat(val cards: Int = 0, val rounds: Int = 0)

data class FlatExpression(
    val key: String,
    val course: Course,
    val expression: CourseExpression
)

data class QuizCard(
    val key: String,
    val course: Course,
    val expression: CourseExpression,
    val mode: QuizCardMode,
    val options: List<String>,
    val isRetry: Boolean = false
)

internal fun flattenExpressions(courses: List<Course>): List<FlatExpression> {
    val result = ArrayList<FlatExpression>()
    for (course in courses) {
        course.expressions.forEachIndexed { idx, expr ->
            result.add(FlatExpression("${course.id}:${expr.group}:$idx", course, expr))
        }
    }
    return result
}

internal fun parseQuizMemory(raw: String?): Map<String, QuizMemoryEntry> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val obj = JSONObject(raw)
        val out = LinkedHashMap<String, QuizMemoryEntry>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val item = obj.optJSONObject(k) ?: continue
            out[k] = QuizMemoryEntry(
                seen = item.optInt("s", 0).coerceAtLeast(0),
                missed = item.optInt("m", 0).coerceAtLeast(0),
                lastAt = item.optLong("t", 0L).coerceAtLeast(0L)
            )
        }
        out
    }.getOrDefault(emptyMap())
}

internal fun serializeQuizMemory(memory: Map<String, QuizMemoryEntry>): String {
    val obj = JSONObject()
    memory.forEach { (k, v) ->
        obj.put(k, JSONObject().put("s", v.seen).put("m", v.missed).put("t", v.lastAt))
    }
    return obj.toString()
}

internal fun parseQuizDaily(raw: String?): Map<String, QuizDailyStat> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val obj = JSONObject(raw)
        val out = LinkedHashMap<String, QuizDailyStat>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val item = obj.optJSONObject(k) ?: continue
            out[k] = QuizDailyStat(
                cards = item.optInt("c", 0).coerceAtLeast(0),
                rounds = item.optInt("r", 0).coerceAtLeast(0)
            )
        }
        out
    }.getOrDefault(emptyMap())
}

internal fun serializeQuizDaily(daily: Map<String, QuizDailyStat>): String {
    val obj = JSONObject()
    daily.forEach { (k, v) ->
        obj.put(k, JSONObject().put("c", v.cards).put("r", v.rounds))
    }
    return obj.toString()
}

/**
 * Smart 15-card deck builder:
 * 1) Up to 5 weak expressions (`missed > 0`) prioritized for brainwashing reinforcement
 * 2) Unseen / least-recently-tested expressions so all 195+ phrases rotate fairly
 * 3) Interleaves ~10 fast 4-choice cards with ~5 active-recall flip cards (always starting with CHOICE for flow).
 */
internal fun buildQuizDeck(
    courses: List<Course>,
    memory: Map<String, QuizMemoryEntry>,
    count: Int = DEFAULT_QUIZ_BATCH_SIZE,
    random: Random = Random.Default
): List<QuizCard> {
    val all = flattenExpressions(courses)
    if (all.isEmpty()) return emptyList()
    val targetSize = minOf(count, all.size)

    val weak = all.filter { (memory[it.key]?.missed ?: 0) > 0 }
        .shuffled(random)
        .sortedByDescending { memory[it.key]?.missed ?: 0 }
        .take(minOf(5, targetSize / 3 + 1))

    val pickedKeys = weak.mapTo(HashSet()) { it.key }
    val remaining = all.filter { it.key !in pickedKeys }
        .shuffled(random)
        .sortedWith(compareBy<FlatExpression> { (memory[it.key]?.seen ?: 0) > 0 }.thenBy { memory[it.key]?.lastAt ?: 0L })

    val chosen = (weak + remaining.take((targetSize - weak.size).coerceAtLeast(0))).shuffled(random)

    // Interleave ~1/3 active recall flip cards (positions 3, 6, 9, 12, 14) so momentum builds first.
    val recallSlots = if (chosen.size >= 6) {
        val slots = hashSetOf<Int>()
        val targetRecall = (chosen.size / 3).coerceAtLeast(1)
        var cursor = 2
        while (slots.size < targetRecall && cursor < chosen.size) {
            slots.add(cursor)
            cursor += 3
        }
        if (slots.size < targetRecall) slots.add(chosen.lastIndex)
        slots
    } else emptySet()

    val uniquePhrases = all.map { it.expression.phrase }.distinctBy { it.lowercase() }

    return chosen.mapIndexed { idx, flat ->
        val mode = if (idx in recallSlots && uniquePhrases.size >= 4) QuizCardMode.RECALL
        else if (uniquePhrases.size < 4) QuizCardMode.RECALL
        else QuizCardMode.CHOICE

        val options = if (mode == QuizCardMode.CHOICE) {
            val targetLower = flat.expression.phrase.lowercase()
            val distractors = uniquePhrases
                .filter { it.lowercase() != targetLower }
                .shuffled(random)
                .take(3)
            (listOf(flat.expression.phrase) + distractors).shuffled(random)
        } else {
            emptyList()
        }
        QuizCard(
            key = flat.key,
            course = flat.course,
            expression = flat.expression,
            mode = mode,
            options = options,
            isRetry = false
        )
    }
}

internal fun requeueQuizCard(queue: List<QuizCard>, currentIndex: Int, card: QuizCard): List<QuizCard> {
    val insertAt = minOf(currentIndex + 4, queue.size)
    val updated = queue.toMutableList()
    updated.add(insertAt, card.copy(isRetry = true))
    return updated
}

internal fun quizMilestoneTitle(
    totalRoundsAfter: Int,
    totalCardsAfter: Int,
    previousCards: Int,
    perfectRound: Boolean,
    bestStreak: Int,
    batchSize: Int
): String {
    val milestones = listOf(50, 100, 200, 300, 500, 1000)
    val crossed = milestones.lastOrNull { previousCards < it && totalCardsAfter >= it }
    return when {
        crossed != null -> "累计刷过 $crossed 词 · 语感正在成形"
        totalRoundsAfter <= 1 -> "开启表达直觉 · 第 1 轮完成"
        perfectRound && batchSize >= 10 -> "直觉全连 · 零卡壳通关"
        bestStreak >= 8 -> "最高 $bestStreak 连击 · 反应越来越快"
        else -> "本轮 $batchSize 词全部拿下"
    }
}

internal fun quizShortCourseTitle(title: String): String {
    val head = title.substringBefore('·').trim()
    return if (head.length in 2..12) head else title.take(10)
}

private data class SparkleParticle(
    val angleRad: Float,
    val speed: Float,
    val gravity: Float,
    val sizeDp: Float,
    val isStreak: Boolean,
    val colorIndex: Int,
    val spinDeg: Float,
    val delayFrac: Float
)

private val SparkleParticles: List<SparkleParticle> = List(32) { i ->
    val rng = Random(2401 + i * 73)
    val baseAngle = (i.toFloat() / 32f) * (2f * PI.toFloat())
    val jitter = (rng.nextFloat() - 0.5f) * 0.24f
    SparkleParticle(
        angleRad = baseAngle + jitter,
        speed = 0.45f + rng.nextFloat() * 0.65f,
        gravity = 0.22f + rng.nextFloat() * 0.26f,
        sizeDp = 3.2f + rng.nextFloat() * 3.2f,
        isStreak = i % 3 == 0,
        colorIndex = i % 4,
        spinDeg = (rng.nextFloat() - 0.5f) * 260f,
        delayFrac = (i % 4) * 0.025f
    )
}

/**
 * Draw-phase only minimalist sparkle burst: zero per-frame recomposition,
 * zero per-frame allocations, automatically bypassed under reduced motion.
 */
@Composable
internal fun CelebrationSparkles(
    triggerKey: Int,
    modifier: Modifier = Modifier
) {
    val reduced = LocalReduced.current
    val palette = LocalPracticePalette.current
    val amber = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    val emerald = remember(palette.dark) { if (palette.dark) Color(0xFF52C99E) else Color(0xFF2E9E78) }
    val softAccent = remember(palette.accent) { palette.accent.copy(alpha = 0.55f) }
    val colors = remember(palette.accent, amber, emerald, softAccent) {
        listOf(palette.accent, amber, emerald, softAccent)
    }
    val progress = remember(triggerKey) { Animatable(if (reduced) 1f else 0f) }

    LaunchedEffect(triggerKey, reduced) {
        if (!reduced) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1350, easing = LinearEasing)
            )
        }
    }

    if (reduced) return

    Canvas(modifier.testTag("quiz-celebration-sparkles")) {
        val rawP = progress.value
        if (rawP <= 0f || rawP >= 1f) return@Canvas
        val cx = size.width * 0.5f
        val cy = size.height * 0.42f
        val maxRadius = minOf(size.width, size.height) * 0.52f

        for (p in SparkleParticles) {
            val localT = ((rawP - p.delayFrac) / (1f - p.delayFrac)).coerceIn(0f, 1f)
            if (localT <= 0f || localT >= 1f) continue
            // Fast outward burst with air drag (easeOutCubic) + gentle gravity settle.
            val ease = 1f - (1f - localT) * (1f - localT) * (1f - localT)
            val dist = maxRadius * p.speed * ease
            val x = cx + cos(p.angleRad) * dist
            val y = cy + sin(p.angleRad) * dist + maxRadius * p.gravity * localT * localT
            val alpha = when {
                localT < 0.12f -> localT / 0.12f
                localT > 0.65f -> ((1f - localT) / 0.35f).coerceIn(0f, 1f)
                else -> 1f
            }
            val color = colors[p.colorIndex].copy(alpha = alpha * 0.92f)
            val sz = p.sizeDp.dp.toPx() * (1f - 0.25f * localT)
            if (p.isStreak) {
                rotate(degrees = p.spinDeg * localT, pivot = Offset(x, y)) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x - sz * 1.15f, y - sz * 0.34f),
                        size = Size(sz * 2.3f, sz * 0.68f),
                        cornerRadius = CornerRadius(sz * 0.34f, sz * 0.34f)
                    )
                }
            } else {
                drawCircle(color = color, radius = sz * 0.55f, center = Offset(x, y))
            }
        }
    }
}

/**
 * Embedded one-take 15-word Flash Quiz pane:
 * Lives directly at index 1 of the Home HorizontalPager so one left-swipe enters immediately
 * with Question 1 ready on screen — zero extra "Start" gate.
 */
@Composable
internal fun ExpressionQuizPane(
    model: PracticeModel,
    isActivePage: Boolean,
    sidePad: androidx.compose.ui.unit.Dp,
    bottomPad: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    val palette = LocalPracticePalette.current
    val reduced = LocalReduced.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val amber = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    val emerald = remember(palette.dark) { if (palette.dark) Color(0xFF52C99E) else Color(0xFF2E9E78) }
    val emeraldBg = remember(palette.dark) { if (palette.dark) Color(0xFF19322A) else Color(0xFFE7F6F0) }
    val errorTint = remember(palette.dark) { if (palette.dark) Color(0xFFE07A7A) else Color(0xFFC24A4A) }

    val totalAvailable = remember(model.courses) { totalExpressionCount(model.courses) }
    var roundSeed by remember { mutableIntStateOf(1) }
    var deck by remember(model.courses.size, roundSeed) {
        mutableStateOf(buildQuizDeck(model.courses, model.quizMemory, DEFAULT_QUIZ_BATCH_SIZE))
    }
    var targetCount by remember(model.courses.size, roundSeed) {
        mutableIntStateOf(minOf(DEFAULT_QUIZ_BATCH_SIZE, totalAvailable))
    }
    var cursor by remember(roundSeed) { mutableIntStateOf(0) }
    var clearedKeys by remember(roundSeed) { mutableStateOf(emptySet<String>()) }
    var struggledCards by remember(roundSeed) { mutableStateOf<Map<String, QuizCard>>(emptyMap()) }
    var retryCounts by remember(roundSeed) { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var streak by remember(roundSeed) { mutableIntStateOf(0) }
    var bestStreak by remember(roundSeed) { mutableIntStateOf(0) }
    var startedAtMs by remember(roundSeed) { mutableLongStateOf(0L) }
    var finishedElapsedSec by remember(roundSeed) { mutableIntStateOf(0) }
    var roundRecorded by remember(roundSeed) { mutableStateOf(false) }
    var milestoneBanner by remember(roundSeed) { mutableStateOf("") }

    // Per-card transient interaction states
    var selectedOption by remember(roundSeed, cursor) { mutableStateOf<String?>(null) }
    var revealedRecall by remember(roundSeed, cursor) { mutableStateOf(false) }
    var cardResolved by remember(roundSeed, cursor) { mutableStateOf(false) }
    var cardMissed by remember(roundSeed, cursor) { mutableStateOf(false) }
    val shakeOffset = remember(roundSeed, cursor) { Animatable(0f) }

    val completed = targetCount > 0 && cursor >= deck.size
    val currentCard = deck.getOrNull(cursor)

    LaunchedEffect(completed, roundSeed) {
        if (completed && !roundRecorded && targetCount > 0) {
            roundRecorded = true
            val prevCards = model.lifetimeQuizCards
            model.recordQuizRoundComplete()
            val afterCards = model.lifetimeQuizCards
            val afterRounds = model.lifetimeQuizRounds
            finishedElapsedSec = if (startedAtMs > 0L) {
                ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt().coerceAtLeast(1)
            } else 1
            milestoneBanner = quizMilestoneTitle(
                totalRoundsAfter = afterRounds,
                totalCardsAfter = afterCards,
                previousCards = prevCards,
                perfectRound = struggledCards.isEmpty(),
                bestStreak = bestStreak,
                batchSize = targetCount
            )
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    fun startFreshRound() {
        model.pause()
        roundSeed++
        deck = buildQuizDeck(model.courses, model.quizMemory, DEFAULT_QUIZ_BATCH_SIZE)
        targetCount = deck.size
        cursor = 0
        clearedKeys = emptySet()
        struggledCards = emptyMap()
        retryCounts = emptyMap()
        streak = 0
        bestStreak = 0
        startedAtMs = 0L
        finishedElapsedSec = 0
        roundRecorded = false
        milestoneBanner = ""
    }

    fun advanceToNext() {
        cursor++
    }

    fun triggerAudio(card: QuizCard) {
        if (!model.quizMuted) {
            model.playCourseSentence(card.course, card.expression.group)
        }
    }

    fun handleMiss(card: QuizCard) {
        if (startedAtMs == 0L) startedAtMs = System.currentTimeMillis()
        cardMissed = true
        cardResolved = true
        streak = 0
        struggledCards = struggledCards + (card.key to card)
        val prevRetries = retryCounts[card.key] ?: 0
        if (prevRetries < 2) {
            retryCounts = retryCounts + (card.key to (prevRetries + 1))
            deck = requeueQuizCard(deck, cursor, card)
        } else {
            clearedKeys = clearedKeys + card.key
        }
        model.recordQuizAnswer(card.key, missed = true)
        triggerAudio(card)
        if (!reduced) {
            scope.launch {
                shakeOffset.snapTo(0f)
                shakeOffset.animateTo(10f, tween(45))
                shakeOffset.animateTo(-10f, tween(55))
                shakeOffset.animateTo(6f, tween(45))
                shakeOffset.animateTo(0f, tween(45))
            }
        }
    }

    fun handleSuccess(card: QuizCard, autoAdvanceSilent: Boolean = true) {
        if (startedAtMs == 0L) startedAtMs = System.currentTimeMillis()
        cardMissed = false
        cardResolved = true
        clearedKeys = clearedKeys + card.key
        streak++
        if (streak > bestStreak) bestStreak = streak
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        model.recordQuizAnswer(card.key, missed = false)
        triggerAudio(card)
        if (autoAdvanceSilent && model.quizMuted) {
            val expectedCursor = cursor
            val expectedSeed = roundSeed
            scope.launch {
                delay(if (reduced) 120L else 520L)
                if (cursor == expectedCursor && roundSeed == expectedSeed) advanceToNext()
            }
        }
    }

    val progressTarget = if (targetCount > 0) (clearedKeys.size.toFloat() / targetCount.toFloat()).coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.88f, stiffness = 360f),
        label = "quiz-progress"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = sidePad, end = sidePad, top = 10.dp, bottom = bottomPad)
            .then(if (isActivePage) Modifier.testTag("quiz-pane") else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
            if (totalAvailable == 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(palette.surface)
                        .padding(24.dp)
                ) {
                    Text(
                        "下拉更新课程后，系统会自动汇总核心表达，左滑即可随时开启 15 词快闪抽查。",
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = palette.muted
                    )
                }
                return@Column
            }

            // Quiet status header: progress bar + tabular count + streak pill + mute + shuffle
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (completed) "$targetCount / $targetCount" else "${(clearedKeys.size + 1).coerceAtMost(targetCount)} / $targetCount",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    color = palette.muted,
                    modifier = Modifier.testTag("quiz-progress-label")
                )
                AnimatedVisibility(
                    visible = streak >= 3 && !completed,
                    enter = if (reduced) EnterTransition.None else fadeIn(tween(150)) + scaleIn(spring(0.7f, 600f), initialScale = 0.82f),
                    exit = if (reduced) ExitTransition.None else fadeOut(tween(120))
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(amber.copy(alpha = if (palette.dark) 0.22f else 0.14f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .testTag("quiz-streak-pill")
                    ) {
                        Text(
                            "$streak 连击",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = amber
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (model.quizMuted) "静音" else "原声",
                    fontSize = 12.sp,
                    color = if (model.quizMuted) palette.muted else palette.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = model::toggleQuizMuted
                        )
                        .testTag("quiz-mute-toggle")
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
                Text(
                    text = "换一批",
                    fontSize = 12.sp,
                    color = palette.muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = { startFreshRound() }
                        )
                        .testTag("quiz-restart")
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }

            // 3dp hairline progress track
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.track)
                    .drawBehind {
                        val w = size.width * animatedProgress
                        if (w > 0f) {
                            drawRoundRect(
                                color = palette.accent,
                                size = Size(w, size.height),
                                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                            )
                        }
                    }
            )

            Spacer(Modifier.height(14.dp))

            if (completed) {
                // Settlement celebration card
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(palette.surface)
                        .testTag("quiz-complete-card")
                ) {
                    CelebrationSparkles(
                        triggerKey = roundSeed,
                        modifier = Modifier.fillMaxWidth().height(210.dp)
                    )
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val checkScale = remember(roundSeed) { Animatable(if (reduced) 1f else 0.55f) }
                        LaunchedEffect(roundSeed, reduced) {
                            if (!reduced) {
                                checkScale.snapTo(0.55f)
                                checkScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f))
                            }
                        }
                        Box(
                            Modifier
                                .size(54.dp)
                                .graphicsLayer { scaleX = checkScale.value; scaleY = checkScale.value }
                                .clip(CircleShape)
                                .background(emeraldBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(Modifier.size(24.dp)) {
                                val p = Path().apply {
                                    moveTo(size.width * 0.2f, size.height * 0.52f)
                                    lineTo(size.width * 0.43f, size.height * 0.74f)
                                    lineTo(size.width * 0.82f, size.height * 0.28f)
                                }
                                drawPath(p, emerald, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            milestoneBanner.ifEmpty { "本轮 $targetCount 词全部拿下" },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.ink,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("quiz-milestone-title")
                        )
                        val firstPassCount = (targetCount - struggledCards.size).coerceAtLeast(0)
                        Text(
                            if (struggledCards.isEmpty()) "零卡壳一次通过 · 已计入今日学习记录"
                            else "一次过 $firstPassCount 词 · 回马枪拿下 ${struggledCards.size} 词 · 已计入学习记录",
                            fontSize = 12.sp,
                            color = palette.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp)
                        )

                        Spacer(Modifier.height(18.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.track))
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QuizStatCell("拿下", "$targetCount 词", Modifier.weight(1f))
                            Box(Modifier.width(1.dp).height(20.dp).background(palette.track))
                            QuizStatCell("最高连击", "$bestStreak", Modifier.weight(1f))
                            Box(Modifier.width(1.dp).height(20.dp).background(palette.track))
                            val secText = if (finishedElapsedSec >= 60) "${finishedElapsedSec / 60} 分 ${finishedElapsedSec % 60} 秒" else "$finishedElapsedSec 秒"
                            QuizStatCell("用时", secText, Modifier.weight(1f))
                        }

                        if (struggledCards.isNotEmpty()) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.track))
                            Column(
                                Modifier.fillMaxWidth().padding(top = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "刚才卡壳的词 · 点按再听一遍",
                                    fontSize = 11.sp,
                                    color = palette.muted
                                )
                                struggledCards.values.forEach { sc ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.background)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                role = Role.Button,
                                                onClick = { model.playCourseSentence(sc.course, sc.expression.group) }
                                            )
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(sc.expression.phrase, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.ink)
                                            Text(shortExpressionGloss(sc.expression.zh), fontSize = 12.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text("听原声 ›", fontSize = 11.sp, color = palette.accent)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.accent)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Button,
                                    onClick = { startFreshRound() }
                                )
                                .testTag("quiz-next-round"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("再来一轮 $DEFAULT_QUIZ_BATCH_SIZE 词", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
                        }
                    }
                }
            } else if (currentCard != null) {
                AnimatedContent(
                    targetState = cursor to currentCard,
                    transitionSpec = {
                        if (reduced) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            (slideInHorizontally(spring(0.92f, 520f)) { it / 5 } + fadeIn(tween(150)))
                                .togetherWith(slideOutHorizontally(tween(120)) { -it / 6 } + fadeOut(tween(100)))
                        }
                    },
                    label = "quiz-card-transition"
                ) { (_, card) ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { translationX = shakeOffset.value },
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Main prompt card
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(palette.surface)
                                .then(
                                    if (card.mode == QuizCardMode.RECALL && !revealedRecall) {
                                        Modifier.clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = {
                                                if (startedAtMs == 0L) startedAtMs = System.currentTimeMillis()
                                                revealedRecall = true
                                                triggerAudio(card)
                                            }
                                        )
                                    } else if (cardResolved) {
                                        Modifier.clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { advanceToNext() }
                                        )
                                    } else Modifier
                                )
                                .testTag("quiz-prompt-card")
                                .padding(horizontal = 20.dp, vertical = 22.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = when {
                                        card.isRetry -> "回马枪 · 再反应一次"
                                        card.mode == QuizCardMode.RECALL -> "脱口而出 · 反射翻卡"
                                        else -> "闪电匹配 · 选出地道表达"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (card.isRetry) amber else palette.accent
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "${quizShortCourseTitle(card.course.title)} · %02d".format(card.expression.group + 1),
                                    fontSize = 11.sp,
                                    color = palette.muted
                                )
                            }

                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = card.expression.zh,
                                fontSize = 21.sp,
                                lineHeight = 30.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.ink
                            )

                            if (card.mode == QuizCardMode.RECALL) {
                                Spacer(Modifier.height(16.dp))
                                if (!revealedRecall) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.background)
                                            .padding(horizontal = 14.dp, vertical = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "先在嘴里说出来 · 点此揭晓并听原声",
                                            fontSize = 13.sp,
                                            color = palette.accent,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                } else {
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(palette.track))
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        text = card.expression.phrase,
                                        fontSize = 22.sp,
                                        lineHeight = 29.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accent,
                                        modifier = Modifier.testTag("quiz-recall-answer")
                                    )
                                    if (!card.expression.text.equals(card.expression.phrase, ignoreCase = true)) {
                                        Text(
                                            text = "原句：${card.expression.text}",
                                            fontSize = 12.sp,
                                            lineHeight = 19.sp,
                                            color = palette.muted,
                                            modifier = Modifier.padding(top = 6.dp)
                                        )
                                    }
                                    Row(
                                        Modifier
                                            .padding(top = 10.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                role = Role.Button,
                                                onClick = { model.playCourseSentence(card.course, card.expression.group) }
                                            )
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text("再听原声 ▸", fontSize = 12.sp, color = palette.accent, fontWeight = FontWeight.Medium)
                                    }
                                }
                            } else if (cardResolved) {
                                Spacer(Modifier.height(12.dp))
                                Box(Modifier.fillMaxWidth().height(1.dp).background(palette.track))
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (!card.expression.text.equals(card.expression.phrase, ignoreCase = true)) "原句：${card.expression.text}" else "已自动播放原声，可顺口跟读",
                                        fontSize = 12.sp,
                                        color = palette.muted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "再听 ▸",
                                        fontSize = 12.sp,
                                        color = palette.accent,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                role = Role.Button,
                                                onClick = { model.playCourseSentence(card.course, card.expression.group) }
                                            )
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        // Action area: 4 options (CHOICE) or 2 self-eval buttons (RECALL)
                        if (card.mode == QuizCardMode.CHOICE) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                card.options.forEachIndexed { optIdx, option ->
                                    val isCorrectOpt = option.equals(card.expression.phrase, ignoreCase = true)
                                    val isPicked = selectedOption == option
                                    val bgTarget = when {
                                        !cardResolved -> palette.surface
                                        isCorrectOpt -> emeraldBg
                                        isPicked -> palette.surface.copy(alpha = 0.6f)
                                        else -> palette.surface.copy(alpha = 0.55f)
                                    }
                                    val bg by animateColorAsState(
                                        targetValue = bgTarget,
                                        animationSpec = if (reduced) snap() else tween(160),
                                        label = "quiz-opt-bg"
                                    )
                                    val textColor = when {
                                        !cardResolved -> palette.ink
                                        isCorrectOpt -> emerald
                                        isPicked -> errorTint
                                        else -> palette.muted.copy(alpha = 0.55f)
                                    }
                                    val interaction = remember { MutableInteractionSource() }
                                    val pressed by interaction.collectIsPressedAsState()
                                    val scale by animateFloatAsState(
                                        targetValue = if (pressed && !cardResolved) 0.982f else 1f,
                                        animationSpec = if (reduced) snap() else spring(1f, 900f),
                                        label = "quiz-opt-scale"
                                    )
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .graphicsLayer { scaleX = scale; scaleY = scale }
                                            .clip(RoundedCornerShape(16.dp))
                                            .drawBehind { drawRect(bg) }
                                            .clickable(
                                                enabled = !cardResolved,
                                                interactionSource = interaction,
                                                indication = null,
                                                role = Role.Button,
                                                onClick = {
                                                    selectedOption = option
                                                    if (isCorrectOpt) handleSuccess(card) else handleMiss(card)
                                                }
                                            )
                                            .testTag("quiz-option-$optIdx")
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = option,
                                            fontSize = 15.sp,
                                            lineHeight = 21.sp,
                                            fontWeight = if (cardResolved && isCorrectOpt) FontWeight.SemiBold else FontWeight.Medium,
                                            color = textColor,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (cardResolved && isCorrectOpt) {
                                            Text("✓", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = emerald)
                                        } else if (cardResolved && isPicked) {
                                            Text("×", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = errorTint)
                                        }
                                    }
                                }
                            }
                            if (cardResolved) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (cardMissed) palette.selected else palette.accent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { advanceToNext() }
                                        )
                                        .testTag("quiz-next-button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (cardMissed) "记住了 · 稍后再抽我 ›" else "下一题 ›",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (cardMissed) palette.accent else Color.White
                                    )
                                }
                            }
                        } else if (revealedRecall) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(palette.surface)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = {
                                                handleMiss(card)
                                                advanceToNext()
                                            }
                                        )
                                        .testTag("quiz-recall-missed"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("卡壳了 · 稍后再抽 ↻", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.muted)
                                }
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(palette.accent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = {
                                                handleSuccess(card, autoAdvanceSilent = false)
                                                advanceToNext()
                                            }
                                        )
                                        .testTag("quiz-recall-gotit"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("脱口而出 ✓", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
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
private fun QuizStatCell(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalPracticePalette.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.ink, style = TextStyle(fontFeatureSettings = "tnum"))
        Text(label, fontSize = 11.sp, color = palette.muted, modifier = Modifier.padding(top = 2.dp))
    }
}
