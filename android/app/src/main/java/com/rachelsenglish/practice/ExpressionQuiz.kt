package com.rachelsenglish.practice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

const val QUIZ_MILESTONE_STEP = 5

enum class QuizCardMode { CHOICE, RECALL, LISTEN }

data class QuizMemoryEntry(
    val seen: Int = 0,
    val missed: Int = 0,
    val lastAt: Long = 0L,
    val stability: Double = 0.0,
    val difficulty: Double = 5.0
)
data class QuizDailyStat(
    val cards: Int = 0,
    val rounds: Int = 0,
    val exprKeys: List<String> = emptyList(),
    val missedKeys: Set<String> = emptySet()
)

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
    val isRetry: Boolean = false,
    val rescueHint: Boolean = false,
    val hardChoice: Boolean = false,
    val pureZhRecall: Boolean = false
)

internal data class QuizClozeParts(val before: String, val target: String, val after: String)

private val QuizZhEnglishNoteRegex = Regex("\\s*[（(][^）)]*[A-Za-z][^）)]*[）)]")

/**
 * Strips parenthetical English translator notes embedded in Chinese dialogue subtitles
 * (e.g. `（what are the odds 常用来感叹巧合…）`) so quiz prompts never leak the answer.
 */
internal fun sanitizeQuizPromptZh(raw: String): String =
    QuizZhEnglishNoteRegex.replace(raw, "").trim()

/**
 * Locates the exact Chinese substring inside [sentenceZh] corresponding to the tested expression
 * so the learner's eye locks onto the target phrase in 0.1s without mentally diffing a 3-line sentence.
 */
internal fun quizZhHighlightParts(sentenceZh: String, zhSpan: String, fallbackZh: String): QuizClozeParts? {
    val s = sentenceZh.trim()
    if (s.isEmpty()) return null
    val explicit = zhSpan.trim()
    if (explicit.isNotEmpty()) {
        val idx = s.indexOf(explicit)
        if (idx >= 0) {
            return QuizClozeParts(
                before = s.substring(0, idx),
                target = s.substring(idx, idx + explicit.length),
                after = s.substring(idx + explicit.length)
            )
        }
    }
    val glosses = fallbackZh.split('；', ';').map { it.trim() }.filter { it.length >= 2 }
    for (g in glosses) {
        val idx = s.indexOf(g)
        if (idx >= 0) {
            return QuizClozeParts(
                before = s.substring(0, idx),
                target = s.substring(idx, idx + g.length),
                after = s.substring(idx + g.length)
            )
        }
    }
    return null
}

/**
 * Prefers the exact spoken chunk from the original sentence (`text`, e.g. "have got to",
 * "did our job", "clog things up") over abstract dictionary templates (`do sth.`, `sb.`).
 */
internal fun quizOptionText(expr: CourseExpression): String =
    expr.text.trim().ifEmpty { expr.phrase.trim() }

/**
 * Splits [sentence] around [targetText] case-insensitively, preferring word boundaries
 * so the quiz can show an exact living-sentence cloze and highlight the chunk in place.
 */
internal fun quizClozeParts(sentence: String, targetText: String): QuizClozeParts? {
    val s = sentence.trim()
    val t = targetText.trim()
    if (s.isEmpty() || t.isEmpty()) return null
    val wb = Regex("(?<![A-Za-z0-9])${Regex.escape(t)}(?![A-Za-z0-9])", RegexOption.IGNORE_CASE).find(s)
    val range = wb?.range ?: run {
        val idx = s.indexOf(t, ignoreCase = true)
        if (idx >= 0) idx until (idx + t.length) else null
    } ?: return null
    return QuizClozeParts(
        before = s.substring(0, range.first),
        target = s.substring(range.first, range.last + 1),
        after = s.substring(range.last + 1)
    )
}

/**
 * Calm post-reveal footnote: shows the generalized pattern (`通用表达 · have got to do sth.`)
 * only when it adds transfer value beyond the verbatim spoken chunk, plus the concise gloss.
 */
internal fun quizPatternFootnote(expr: CourseExpression): String {
    val spoken = quizOptionText(expr)
    val pattern = expr.phrase.trim()
    val gloss = shortExpressionGloss(expr.zh)
    return if (pattern.isNotEmpty() && !pattern.equals(spoken, ignoreCase = true)) {
        if (gloss.isNotEmpty()) "通用表达 · $pattern · $gloss" else "通用表达 · $pattern"
    } else {
        gloss
    }
}

internal fun flattenExpressions(courses: List<Course>): List<FlatExpression> {
    val result = ArrayList<FlatExpression>()
    for (course in courses) {
        course.expressions.forEachIndexed { idx, expr ->
            result.add(FlatExpression("${course.id}:${expr.group}:$idx", course, expr))
        }
    }
    return result
}

const val QUIZ_MIN_SENTENCE_LISTENS = 3
const val QUIZ_MIN_COURSE_PRACTICE_MS = 120_000L
const val QUIZ_MAX_COURSE_TARGET_MS = 600_000L

internal fun courseQuizMasteryThresholdMs(courseSeconds: Int): Long =
    maxOf(QUIZ_MIN_COURSE_PRACTICE_MS, minOf(QUIZ_MAX_COURSE_TARGET_MS, courseSeconds.coerceAtLeast(0) * 3_000L))

internal fun parseSentenceListens(raw: String?): Map<String, Int> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = LinkedHashMap<String, Int>()
    raw.lineSequence().forEach { line ->
        val sep = line.lastIndexOf('|')
        if (sep > 0) {
            val key = line.substring(0, sep)
            val count = line.substring(sep + 1).toIntOrNull()?.coerceAtLeast(0) ?: return@forEach
            if (count > 0) out[key] = count
        }
    }
    return out
}

internal fun serializeSentenceListens(counts: Map<String, Int>): String =
    counts.entries.filter { it.value > 0 }.joinToString("\n") { (k, v) -> "${k.replace('|', '_')}|$v" }

/**
 * Only collects expressions the learner has genuinely studied enough to form contextual intuition:
 * 1) The sentence containing this expression has been actively listened to >= 3 times, OR
 * 2) The learner explicitly bookmarked the sentence, OR
 * 3) Historical/deep course mastery fallback: cumulative real listening/shadowing time on the course
 *    reaches `max(2 min, min(10 min, 3x course audio duration))` (and for long episodes, only within
 *    sentences already reached).
 * Merely opening or peeking at a course (`seenCourseIds` / `lastCourseId`) never ambushes the quiz.
 */
internal fun collectLearnedExpressions(
    courses: List<Course>,
    practicedMsByCourse: Map<String, Long>,
    seenCourseIds: Set<String> = emptySet(),
    lastCourseId: String? = null,
    savedKeys: Set<Pair<String, Int>> = emptySet(),
    maxPositionFor: (String) -> Int = { 0 },
    sentenceListens: Map<String, Int> = emptyMap()
): List<FlatExpression> {
    val result = ArrayList<FlatExpression>()
    for (course in courses) {
        if (course.expressions.isEmpty()) continue
        val practicedMs = practicedMsByCourse[course.id] ?: 0L
        val maxPos = maxPositionFor(course.id)
        val courseMastered = practicedMs >= courseQuizMasteryThresholdMs(course.seconds)
        val restrictLongEpisode = course.count > 20 && maxPos < course.count - 3
        val reachLimit = maxOf(maxPos + 1, 8)
        course.expressions.forEachIndexed { idx, expr ->
            val sentenceKey = "${course.id}:${expr.group}"
            val listenCount = sentenceListens[sentenceKey] ?: 0
            val bookmarked = (course.id to expr.group) in savedKeys
            val reachedByCourseMastery = courseMastered && (!restrictLongEpisode || expr.group <= reachLimit)
            if (listenCount >= QUIZ_MIN_SENTENCE_LISTENS || bookmarked || reachedByCourseMastery) {
                result.add(FlatExpression("${course.id}:${expr.group}:$idx", course, expr))
            }
        }
    }
    return result
}

internal fun parseQuizMemory(raw: String?): Map<String, QuizMemoryEntry> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = LinkedHashMap<String, QuizMemoryEntry>()
    raw.lineSequence().forEach { line ->
        val parts = line.split('|')
        if ((parts.size == 4 || parts.size == 6) && parts[0].isNotBlank()) {
            val s = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: return@forEach
            val m = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: return@forEach
            val t = parts[3].toLongOrNull()?.coerceAtLeast(0L) ?: return@forEach
            val stability = if (parts.size == 6) parts[4].toDoubleOrNull()?.coerceIn(0.0, 365.0) ?: 0.0
            else if (s > 0) (if (m > 0) 0.8 else 2.2) else 0.0
            val difficulty = if (parts.size == 6) parts[5].toDoubleOrNull()?.coerceIn(1.0, 10.0) ?: 5.0
            else (5.0 + m * 0.7).coerceIn(1.0, 10.0)
            out[parts[0]] = QuizMemoryEntry(seen = s, missed = m, lastAt = t, stability = stability, difficulty = difficulty)
        }
    }
    return out
}

internal fun serializeQuizMemory(memory: Map<String, QuizMemoryEntry>): String =
    memory.entries.joinToString("\n") { (k, v) ->
        "${k.replace('|', '_')}|${v.seen}|${v.missed}|${v.lastAt}|${"%.3f".format(java.util.Locale.US, v.stability)}|${"%.2f".format(java.util.Locale.US, v.difficulty)}"
    }

internal fun parseQuizDaily(raw: String?): Map<String, QuizDailyStat> {
    if (raw.isNullOrBlank()) return emptyMap()
    val out = LinkedHashMap<String, QuizDailyStat>()
    raw.lineSequence().forEach { line ->
        val parts = line.split('|')
        if ((parts.size == 3 || parts.size == 5) && parts[0].isNotBlank()) {
            val c = parts[1].toIntOrNull()?.coerceAtLeast(0) ?: return@forEach
            val r = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: return@forEach
            val exprKeys = if (parts.size == 5 && parts[3].isNotBlank()) {
                parts[3].split(',').filter { it.isNotBlank() }.distinct()
            } else emptyList()
            val missedKeys = if (parts.size == 5 && parts[4].isNotBlank()) {
                parts[4].split(',').filter { it.isNotBlank() }.toSet()
            } else emptySet()
            out[parts[0]] = QuizDailyStat(cards = c, rounds = r, exprKeys = exprKeys, missedKeys = missedKeys)
        }
    }
    return out
}

internal fun serializeQuizDaily(daily: Map<String, QuizDailyStat>): String =
    daily.entries.joinToString("\n") { (k, v) ->
        val cleanDay = k.replace('|', '_')
        if (v.exprKeys.isEmpty() && v.missedKeys.isEmpty()) {
            "$cleanDay|${v.cards}|${v.rounds}"
        } else {
            val keysStr = v.exprKeys.joinToString(",") { it.replace('|', '_').replace(',', '_') }
            val missedStr = v.missedKeys.joinToString(",") { it.replace('|', '_').replace(',', '_') }
            "$cleanDay|${v.cards}|${v.rounds}|$keysStr|$missedStr"
        }
    }

/**
 * Picks one next zero-pressure card from the learned pool using FSRS DSR priority:
 * - Saves phrases currently closest to the forgetting edge (lowest retrievability R) first
 * - Smoothly upgrades retrieval stage with memory stability: CHOICE -> RECALL -> LISTEN (blind audio)
 * - Avoids repeating the most recently served cards.
 */
internal fun buildQuizCardForExpression(
    chosen: FlatExpression,
    pool: List<FlatExpression>,
    allExpressions: List<FlatExpression>,
    entry: QuizMemoryEntry?,
    turnIndex: Int,
    muted: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    isRetry: Boolean = false,
    random: Random = Random.Default
): QuizCard {
    val poolOptions = pool.map { quizOptionText(it.expression) }.distinctBy { it.lowercase() }
    val allOptions = allExpressions.map { quizOptionText(it.expression) }.distinctBy { it.lowercase() }
    val canChoice = allOptions.size >= 4
    val mode = fsrsTargetMode(entry, canChoice, muted, turnIndex)
    val hardChoice = mode == QuizCardMode.CHOICE && fsrsHardChoice(entry)
    val pureZhRecall = mode == QuizCardMode.RECALL && fsrsPureZhRecall(entry)

    val options = if (mode == QuizCardMode.CHOICE) {
        val targetText = quizOptionText(chosen.expression)
        val distractors = if (hardChoice) {
            pickConfusableDistractors(chosen, allExpressions, random)
        } else {
            val targetLower = targetText.lowercase()
            val samePoolDistractors = poolOptions.filter { it.lowercase() != targetLower }.shuffled(random)
            val extraDistractors = allOptions
                .filter { it.lowercase() != targetLower && samePoolDistractors.none { d -> d.equals(it, ignoreCase = true) } }
                .shuffled(random)
            (samePoolDistractors + extraDistractors).take(3)
        }
        (listOf(targetText) + distractors).shuffled(random)
    } else emptyList()

    val r = fsrsRetrievability(entry, nowMs)
    val rescueHint = entry != null && entry.seen > 0 && r < 0.90

    return QuizCard(
        key = chosen.key,
        course = chosen.course,
        expression = chosen.expression,
        mode = mode,
        options = options,
        isRetry = isRetry,
        rescueHint = rescueHint,
        hardChoice = hardChoice,
        pureZhRecall = pureZhRecall
    )
}

internal fun pickNextQuizCard(
    pool: List<FlatExpression>,
    allExpressions: List<FlatExpression>,
    memory: Map<String, QuizMemoryEntry>,
    savedKeys: Set<Pair<String, Int>>,
    recentKeys: List<String>,
    turnIndex: Int,
    muted: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
    random: Random = Random.Default
): QuizCard? {
    if (pool.isEmpty()) return null
    val recentSet = recentKeys.takeLast(minOf(6, (pool.size - 1).coerceAtLeast(0))).toSet()
    val candidates = pool.filter { it.key !in recentSet }.ifEmpty { pool }

    val scored = candidates.shuffled(random).sortedByDescending { flat ->
        fsrsPriorityScore(
            entry = memory[flat.key],
            bookmarked = (flat.course.id to flat.expression.group) in savedKeys,
            nowMs = nowMs
        )
    }
    // Slight variety among top 2 candidates so consecutive sessions feel fresh.
    val topSlice = scored.take(minOf(2, scored.size))
    val chosen = topSlice[random.nextInt(topSlice.size)]
    return buildQuizCardForExpression(
        chosen = chosen,
        pool = pool,
        allExpressions = allExpressions,
        entry = memory[chosen.key],
        turnIndex = turnIndex,
        muted = muted,
        nowMs = nowMs,
        isRetry = false,
        random = random
    )
}

internal fun quizMilestoneTitle(
    totalCardsAfter: Int,
    previousCards: Int,
    perfectBatch: Boolean
): String {
    val milestones = listOf(50, 100, 200, 300, 500, 1000)
    val crossed = milestones.lastOrNull { previousCards < it && totalCardsAfter >= it }
    return when {
        crossed != null -> "累计拿下 $crossed 词 · 语感正在成形"
        perfectBatch -> "连拿 $QUIZ_MILESTONE_STEP 词 · 反应很稳"
        else -> "又拿下 $QUIZ_MILESTONE_STEP 个表达"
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

private val MicroSparkles: List<SparkleParticle> = List(12) { i ->
    val rng = Random(9103 + i * 41)
    val baseAngle = (i.toFloat() / 12f) * (2f * PI.toFloat())
    SparkleParticle(
        angleRad = baseAngle + (rng.nextFloat() - 0.5f) * 0.22f,
        speed = 0.42f + rng.nextFloat() * 0.48f,
        gravity = 0.14f + rng.nextFloat() * 0.16f,
        sizeDp = 2.6f + rng.nextFloat() * 2.0f,
        isStreak = i % 2 == 0,
        colorIndex = i % 3,
        spinDeg = (rng.nextFloat() - 0.5f) * 180f,
        delayFrac = 0f
    )
}

/** Draw-phase only minimalist sparkle burst (milestone celebration every 5 words). */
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
            progress.animateTo(1f, tween(durationMillis = 1250, easing = LinearEasing))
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

/** Lightweight per-word draw-phase micro-sparkle burst for immediate positive feedback. */
@Composable
private fun MicroSparkleBurst(
    triggerKey: Int,
    modifier: Modifier = Modifier
) {
    val reduced = LocalReduced.current
    val palette = LocalPracticePalette.current
    val amber = remember(palette.dark) { expressionHighlightSwatch(palette.dark) }
    val emerald = remember(palette.dark) { if (palette.dark) Color(0xFF52C99E) else Color(0xFF2E9E78) }
    val colors = remember(emerald, amber, palette.accent) { listOf(emerald, amber, palette.accent) }
    val progress = remember { Animatable(1f) }

    LaunchedEffect(triggerKey, reduced) {
        if (triggerKey > 0 && !reduced) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 560, easing = LinearEasing))
        }
    }
    if (reduced || triggerKey == 0) return

    Canvas(modifier) {
        val t = progress.value
        if (t <= 0f || t >= 1f) return@Canvas
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val maxR = minOf(size.width, size.height) * 0.48f
        val ease = 1f - (1f - t) * (1f - t) * (1f - t)
        val alpha = if (t < 0.15f) t / 0.15f else ((1f - t) / 0.85f).coerceIn(0f, 1f)
        for (p in MicroSparkles) {
            val dist = maxR * p.speed * ease
            val x = cx + cos(p.angleRad) * dist
            val y = cy + sin(p.angleRad) * dist + maxR * p.gravity * t * t
            val sz = p.sizeDp.dp.toPx() * (1f - 0.3f * t)
            val color = colors[p.colorIndex].copy(alpha = alpha * 0.88f)
            if (p.isStreak) {
                rotate(degrees = p.spinDeg * t, pivot = Offset(x, y)) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x - sz, y - sz * 0.32f),
                        size = Size(sz * 2f, sz * 0.64f),
                        cornerRadius = CornerRadius(sz * 0.32f, sz * 0.32f)
                    )
                }
            } else {
                drawCircle(color = color, radius = sz * 0.5f, center = Offset(x, y))
            }
        }
    }
}

/**
 * Standalone, zero-pressure full-screen Flash Quiz ("随手刷一词，学一个算一个"):
 * - Entered via a single right-swipe from Home's "全部" (iOS negative-screen style)
 * - No Home header, no category tabs, no floating mini-player dock collision
 * - Only quizzes expressions from courses & sentences the user has actually learned
 * - Per-word instant positive feedback (+1 counter + micro-sparkle + native audio)
 * - Gentle optional milestone celebration every 5 cleared words (zero forced batch debt).
 */
@Composable
internal fun ExpressionQuizPane(
    model: PracticeModel,
    isActivePage: Boolean,
    sidePad: Dp,
    bottomPad: Dp = 28.dp,
    onClose: (() -> Unit)? = null,
    onOpenCourseSentence: ((Course, Int) -> Unit)? = null,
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

    val today = model.currentDay
    val overview = remember(model, model.studyRevision, today) { studyOverview(model.studySnapshot(), today) }
    val allFlat = remember(model.courses) { flattenExpressions(model.courses) }
    val learnedFlat = remember(model.courses, overview, model.savedKeySet, model.lastCoursePosition, model.sentenceListens) {
        collectLearnedExpressions(
            courses = model.courses,
            practicedMsByCourse = overview.byCourse,
            savedKeys = model.savedKeySet,
            maxPositionFor = model::maxReachedPosition,
            sentenceListens = model.sentenceListens
        )
    }

    var allowWarmupAll by remember { mutableStateOf(false) }
    val activePool = remember(learnedFlat, allFlat, allowWarmupAll) {
        if (learnedFlat.isNotEmpty()) learnedFlat else if (allowWarmupAll) allFlat else emptyList()
    }

    var cardTurn by remember { mutableIntStateOf(0) }
    var recentKeys by remember { mutableStateOf(emptyList<String>()) }
    var retryQueue by remember { mutableStateOf(emptyList<Pair<Int, QuizCard>>()) }
    var batchCleared by remember { mutableIntStateOf(0) }
    var batchStruggled by remember { mutableStateOf<Map<String, QuizCard>>(emptyMap()) }
    var showMilestone by remember { mutableStateOf(false) }
    var showTodaySheet by remember { mutableStateOf(false) }
    var milestoneTitle by remember { mutableStateOf("") }
    var milestoneKey by remember { mutableIntStateOf(0) }
    var wordSparkleKey by remember { mutableIntStateOf(0) }
    var lastGainBanner by remember { mutableStateOf("") }

    var currentCard by remember { mutableStateOf<QuizCard?>(null) }

    // Ensure a card is dealt as soon as the active pool becomes available.
    LaunchedEffect(activePool) {
        if (activePool.isEmpty()) {
            currentCard = null
        } else if (currentCard == null || activePool.none { it.key == currentCard?.key }) {
            currentCard = pickNextQuizCard(
                pool = activePool,
                allExpressions = allFlat,
                memory = model.quizMemory,
                savedKeys = model.savedKeySet,
                recentKeys = recentKeys,
                turnIndex = cardTurn,
                muted = model.quizMuted
            )
        }
    }

    // Per-card transient state
    val cardShownAtMs = remember(cardTurn, currentCard?.key) { System.currentTimeMillis() }
    var selectedOption by remember(cardTurn, currentCard?.key) { mutableStateOf<String?>(null) }
    var revealedRecall by remember(cardTurn, currentCard?.key) { mutableStateOf(false) }
    var usedHint by remember(cardTurn, currentCard?.key) { mutableStateOf(false) }
    var revealedDirect by remember(cardTurn, currentCard?.key) { mutableStateOf(false) }
    var cardResolved by remember(cardTurn, currentCard?.key) { mutableStateOf(false) }
    var cardMissed by remember(cardTurn, currentCard?.key) { mutableStateOf(false) }
    val shakeOffset = remember(cardTurn, currentCard?.key) { Animatable(0f) }

    // Stage 3 blind-listening cards automatically play native sentence audio on arrival.
    LaunchedEffect(cardTurn, currentCard?.key, isActivePage, showMilestone) {
        val c = currentCard
        if (isActivePage && !showMilestone && c != null && c.mode == QuizCardMode.LISTEN && !model.quizMuted) {
            model.playQuizSentence(c.course, c.expression.group)
        }
    }

    fun dealNextCard() {
        // Immediately stop any previous card's playback or in-flight audio load before dealing the next card.
        model.stopQuizAudio()
        val nextTurn = cardTurn + 1
        cardTurn = nextTurn
        lastGainBanner = ""
        val dueIdx = retryQueue.indexOfFirst { it.first <= nextTurn }
        if (dueIdx >= 0) {
            val due = retryQueue[dueIdx].second
            retryQueue = retryQueue.toMutableList().apply { removeAt(dueIdx) }
            currentCard = due.copy(isRetry = true)
            return
        }
        currentCard = pickNextQuizCard(
            pool = activePool,
            allExpressions = allFlat,
            memory = model.quizMemory,
            savedKeys = model.savedKeySet,
            recentKeys = recentKeys,
            turnIndex = nextTurn,
            muted = model.quizMuted
        )
    }

    fun triggerAudio(card: QuizCard) {
        if (!model.quizMuted) {
            model.playQuizSentence(card.course, card.expression.group)
        }
    }

    fun handleMiss(card: QuizCard, gentleReveal: Boolean = false) {
        cardMissed = true
        revealedDirect = gentleReveal
        cardResolved = true
        lastGainBanner = ""
        batchStruggled = batchStruggled + (card.key to card)
        // Quietly re-queue 3 cards later so the user gets a quick confidence win soon.
        if (retryQueue.none { it.second.key == card.key }) {
            retryQueue = retryQueue + ((cardTurn + 3) to card)
        }
        val elapsed = (System.currentTimeMillis() - cardShownAtMs).coerceAtLeast(1L)
        model.recordQuizAnswer(card.key, missed = true, responseMs = elapsed, usedHint = usedHint)
        model.trackFeature(if (gentleReveal) "quiz_reveal_direct" else "quiz_card_${card.mode.name.lowercase()}")
        // Only auto-play audio when staying on a CHOICE card; RECALL & LISTEN already played and advance immediately.
        if (card.mode == QuizCardMode.CHOICE) triggerAudio(card)
        if (!gentleReveal && !reduced) {
            scope.launch {
                shakeOffset.snapTo(0f)
                shakeOffset.animateTo(8f, tween(45))
                shakeOffset.animateTo(-8f, tween(55))
                shakeOffset.animateTo(4f, tween(45))
                shakeOffset.animateTo(0f, tween(45))
            }
        }
    }

    fun handleSuccess(card: QuizCard, autoAdvanceIfMuted: Boolean) {
        cardMissed = false
        revealedDirect = false
        cardResolved = true
        recentKeys = (recentKeys + card.key).takeLast(12)
        val prevLifetime = model.lifetimeQuizCards
        val elapsed = (System.currentTimeMillis() - cardShownAtMs).coerceAtLeast(1L)
        model.recordQuizAnswer(card.key, missed = false, responseMs = elapsed, usedHint = usedHint)
        model.trackFeature("quiz_card_${card.mode.name.lowercase()}")
        batchCleared++
        wordSparkleKey++
        lastGainBanner = "+1 · 已记入今日学习"
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (card.mode == QuizCardMode.CHOICE) triggerAudio(card)

        val hitMilestone = batchCleared >= QUIZ_MILESTONE_STEP
        if (hitMilestone) {
            model.recordQuizRoundComplete()
            model.trackFeature("quiz_milestone_5")
            milestoneTitle = quizMilestoneTitle(
                totalCardsAfter = model.lifetimeQuizCards,
                previousCards = prevLifetime,
                perfectBatch = batchStruggled.isEmpty()
            )
        }

        if (autoAdvanceIfMuted && model.quizMuted) {
            val expectedTurn = cardTurn
            scope.launch {
                delay(if (reduced) 160L else 620L)
                if (cardTurn == expectedTurn) {
                    if (hitMilestone) {
                        milestoneKey++
                        showMilestone = true
                    } else {
                        dealNextCard()
                    }
                }
            }
        }
    }

    fun advanceAfterResolved() {
        if (!cardMissed && batchCleared >= QUIZ_MILESTONE_STEP) {
            model.stopQuizAudio()
            milestoneKey++
            showMilestone = true
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        } else {
            dealNextCard()
        }
    }

    fun continueAfterMilestone() {
        showMilestone = false
        batchCleared = 0
        batchStruggled = emptyMap()
        dealNextCard()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = sidePad)
            .then(if (isActivePage) Modifier.testTag("quiz-pane") else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            // Ultra-quiet standalone top bar: 1 row, zero clutter, zero debt denominator
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp)
                    .heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val todayStat = model.quizDayStatOn(today)
                val todayCount = todayStat.cards
                val todayHasDetails = todayCount > 0 || todayStat.exprKeys.isNotEmpty()
                if (todayHasDetails) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.surface)
                            .clickable(
                                enabled = isActivePage,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    model.trackFeature("quiz_today_drawer_open")
                                    showTodaySheet = true
                                }
                            )
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("quiz-today-count"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = if (todayCount > 0) "今日已刷 $todayCount 词" else "今日 ${todayStat.exprKeys.size} 词",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            color = palette.ink
                        )
                        val chevronColor = palette.muted
                        Box(
                            Modifier
                                .size(9.dp)
                                .drawWithCache {
                                    val stroke = Stroke(1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    val path = Path().apply {
                                        moveTo(size.width * 0.15f, size.height * 0.34f)
                                        lineTo(size.width * 0.5f, size.height * 0.70f)
                                        lineTo(size.width * 0.85f, size.height * 0.34f)
                                    }
                                    onDrawBehind { drawPath(path, chevronColor, style = stroke) }
                                }
                        )
                    }
                } else {
                    Text(
                        text = "随手刷一词",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        color = palette.muted,
                        modifier = Modifier.testTag("quiz-today-count")
                    )
                }
                Spacer(Modifier.weight(1f))
                if (onClose != null) {
                    GlyphButton(
                        label = "返回首页",
                        glyph = "forward",
                        click = onClose,
                        interactive = isActivePage,
                        edge = Alignment.CenterEnd,
                        modifier = Modifier.testTag("quiz-close")
                    )
                }
            }

            // Quiet 5-dot gentle rhythm strip + current phrase familiarity pill (no stressful quota/debt)
            val activeQuizCard = if (!showMilestone && activePool.isNotEmpty()) currentCard else null
            if (activeQuizCard != null) {
                val fam = fsrsFamiliarity(model.quizMemory[activeQuizCard.key])
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(QUIZ_MILESTONE_STEP) { dotIdx ->
                            val filled = dotIdx < batchCleared
                            Box(
                                Modifier
                                    .width(if (filled) 18.dp else 7.dp)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (filled) emerald else palette.track)
                            )
                        }
                    }
                    if (fam != FsrsFamiliarity.UNSEEN) {
                        val famColor = when (fam) {
                            FsrsFamiliarity.INTUITIVE -> emerald
                            FsrsFamiliarity.LEARNING -> palette.accent
                            else -> palette.muted
                        }
                        val famBg = when (fam) {
                            FsrsFamiliarity.INTUITIVE -> emeraldBg
                            FsrsFamiliarity.LEARNING -> palette.selected
                            else -> palette.surface
                        }
                        Text(
                            text = fam.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = famColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(famBg)
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Optical golden-center stage + dedicated bottom thumb-zone action dock
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 18.dp, bottom = if (activeQuizCard != null) 96.dp else bottomPad),
                    verticalArrangement = Arrangement.Center
                ) {
                if (activePool.isEmpty()) {
                    // Serene empty state: never ambush unlearned courses
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(palette.surface)
                            .padding(horizontal = 24.dp, vertical = 28.dp)
                            .testTag("quiz-empty-card"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "你学过的表达，会在这里等你",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.ink,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            "把喜欢的句子听满 3 遍，或点亮书签收藏，里面的地道表达就会自动收录进来——随时右滑刷一个是一个，零压力巩固语感。",
                            fontSize = 13.sp,
                            lineHeight = 21.sp,
                            color = palette.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                        if (allFlat.isNotEmpty()) {
                            Spacer(Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (onClose != null) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.accent)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                role = Role.Button,
                                                onClick = onClose
                                            )
                                            .padding(horizontal = 18.dp, vertical = 11.dp)
                                    ) {
                                        Text("去听一节课", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color.White)
                                    }
                                }
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.background)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { allowWarmupAll = true }
                                        )
                                        .testTag("quiz-warmup-all")
                                        .padding(horizontal = 16.dp, vertical = 11.dp)
                                ) {
                                    Text("先随便热身一词", fontSize = 13.sp, color = palette.muted)
                                }
                            }
                        }
                    }
                } else if (showMilestone) {
                    // Breezy 5-word milestone celebration card (reward, never homework)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(palette.surface)
                            .testTag("quiz-complete-card")
                    ) {
                        CelebrationSparkles(
                            triggerKey = milestoneKey,
                            modifier = Modifier.fillMaxWidth().height(200.dp)
                        )
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val checkScale = remember(milestoneKey) { Animatable(if (reduced) 1f else 0.55f) }
                            LaunchedEffect(milestoneKey, reduced) {
                                if (!reduced) {
                                    checkScale.snapTo(0.55f)
                                    checkScale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f))
                                }
                            }
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .graphicsLayer { scaleX = checkScale.value; scaleY = checkScale.value }
                                    .clip(CircleShape)
                                    .background(emeraldBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(Modifier.size(22.dp)) {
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
                                milestoneTitle.ifEmpty { "又拿下 $QUIZ_MILESTONE_STEP 个表达" },
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.ink,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.testTag("quiz-milestone-title")
                            )
                            Text(
                                "今日已刷 ${model.todayQuizCards} 词 · 全部记入学习记录",
                                fontSize = 12.sp,
                                color = palette.muted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 6.dp)
                            )

                            if (batchStruggled.isNotEmpty()) {
                                Spacer(Modifier.height(18.dp))
                                Box(Modifier.fillMaxWidth().height(1.dp).background(palette.track))
                                Column(
                                    Modifier.fillMaxWidth().padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("刚才卡壳的词 · 点按再听一遍", fontSize = 11.sp, color = palette.muted)
                                    batchStruggled.values.forEach { sc ->
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.background)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    role = Role.Button,
                                                    onClick = { model.playQuizSentence(sc.course, sc.expression.group) }
                                                )
                                                .padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(quizOptionText(sc.expression), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.ink)
                                                Text(shortExpressionGloss(sc.expression.zh), fontSize = 11.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Text("听原声 ›", fontSize = 11.sp, color = palette.accent)
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(20.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (onClose != null) {
                                    Box(
                                        Modifier
                                            .weight(0.85f)
                                            .height(46.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.background)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                role = Role.Button,
                                                onClick = {
                                                    showMilestone = false
                                                    batchCleared = 0
                                                    batchStruggled = emptyMap()
                                                    onClose()
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("先到这", fontSize = 14.sp, color = palette.muted)
                                    }
                                }
                                Box(
                                    Modifier
                                        .weight(1.15f)
                                        .height(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(palette.accent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { continueAfterMilestone() }
                                        )
                                        .testTag("quiz-next-round"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("继续刷", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
                                }
                            }
                        }
                    }
                } else {
                    val card = currentCard
                    if (card != null) {
                        AnimatedContent(
                            targetState = cardTurn to card,
                            transitionSpec = {
                                if (reduced) {
                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                } else {
                                    (slideInHorizontally(spring(0.92f, 520f)) { it / 6 } + fadeIn(tween(150)))
                                        .togetherWith(slideOutHorizontally(tween(110)) { -it / 7 } + fadeOut(tween(90)))
                                }
                            },
                            label = "quiz-single-card"
                        ) { (_, activeCard) ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { translationX = shakeOffset.value },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                // ONE unified pure-white Hero Card (single visual center!)
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(palette.surface)
                                        .testTag("quiz-prompt-card")
                                ) {
                                    // Lightweight per-word micro-sparkle right over the card center on clear
                                    MicroSparkleBurst(
                                        triggerKey = wordSparkleKey,
                                        modifier = Modifier.matchParentSize()
                                    )
                                    Column(Modifier.fillMaxWidth()) {
                                        // Prompt area
                                        Column(
                                            Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    if ((activeCard.mode == QuizCardMode.RECALL || activeCard.mode == QuizCardMode.LISTEN) && !revealedRecall) {
                                                        Modifier.clickable(
                                                            interactionSource = remember { MutableInteractionSource() },
                                                            indication = null,
                                                            role = Role.Button,
                                                            onClick = {
                                                                revealedRecall = true
                                                                if (activeCard.mode == QuizCardMode.RECALL) triggerAudio(activeCard)
                                                            }
                                                        )
                                                    } else if (cardResolved) {
                                                        Modifier.clickable(
                                                            interactionSource = remember { MutableInteractionSource() },
                                                            indication = null,
                                                            role = Role.Button,
                                                            onClick = { advanceAfterResolved() }
                                                        )
                                                    } else Modifier
                                                )
                                                .padding(horizontal = 22.dp, vertical = 22.dp)
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                val prefix = when {
                                                    activeCard.isRetry -> "再巩固 · "
                                                    activeCard.mode == QuizCardMode.LISTEN -> "盲听直觉 · "
                                                    activeCard.pureZhRecall -> "纯中直觉 · "
                                                    activeCard.hardChoice -> "易混辨析 · "
                                                    activeCard.rescueHint -> "快忘了 · 帮你捞回来 · "
                                                    else -> ""
                                                }
                                                val eyebrowColor = when {
                                                    activeCard.isRetry || activeCard.rescueHint -> amber
                                                    activeCard.pureZhRecall || activeCard.hardChoice -> palette.accent
                                                    else -> palette.muted
                                                }
                                                Text(
                                                    text = prefix + "${quizShortCourseTitle(activeCard.course.title)} · 第 ${activeCard.expression.group + 1} 句",
                                                    fontSize = 11.sp,
                                                    color = eyebrowColor,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (cardResolved || revealedRecall || activeCard.mode == QuizCardMode.LISTEN) {
                                                    val showContextJump = onOpenCourseSentence != null && (
                                                        cardMissed || activeCard.isRetry || (model.quizMemory[activeCard.key]?.missed ?: 0) > 0
                                                    )
                                                    if (showContextJump) {
                                                        Text(
                                                            text = "回原课 ›",
                                                            fontSize = 12.sp,
                                                            color = palette.muted,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .clickable(
                                                                    interactionSource = remember { MutableInteractionSource() },
                                                                    indication = null,
                                                                    role = Role.Button,
                                                                    onClick = {
                                                                        model.trackFeature("quiz_open_origin_course")
                                                                        onOpenCourseSentence?.invoke(activeCard.course, activeCard.expression.group)
                                                                    }
                                                                )
                                                                .testTag("quiz-open-course")
                                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = "再听 ▸",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = palette.accent,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .clickable(
                                                                interactionSource = remember { MutableInteractionSource() },
                                                                indication = null,
                                                                role = Role.Button,
                                                                onClick = { model.playQuizSentence(activeCard.course, activeCard.expression.group) }
                                                            )
                                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }

                                            val targetOption = remember(activeCard.key) { quizOptionText(activeCard.expression) }
                                            val cloze = remember(activeCard.key) { quizClozeParts(activeCard.expression.sentence, targetOption) }
                                            val promptZh = remember(activeCard.key) {
                                                sanitizeQuizPromptZh(activeCard.expression.sentenceZh)
                                                    .ifBlank { sanitizeQuizPromptZh(activeCard.expression.zh) }
                                            }
                                            val zhParts = remember(activeCard.key, promptZh) {
                                                quizZhHighlightParts(promptZh, activeCard.expression.zhSpan, activeCard.expression.zh)
                                            }
                                            val footnote = remember(activeCard.key) { quizPatternFootnote(activeCard.expression) }
                                            val isSentenceRevealed = (activeCard.mode == QuizCardMode.CHOICE && cardResolved) || revealedRecall
                                            val clozeHitColor = if (activeCard.mode == QuizCardMode.CHOICE && cardResolved && !cardMissed) emerald else palette.accent
                                            val clozeHitBg = if (activeCard.mode == QuizCardMode.CHOICE && cardResolved && !cardMissed) emeraldBg else palette.selected
                                            val promptZhAnnotated: AnnotatedString? = remember(zhParts, isSentenceRevealed, clozeHitColor, clozeHitBg, palette.ink) {
                                                zhParts?.let { parts ->
                                                    buildAnnotatedString {
                                                        val ctxColor = palette.ink.copy(alpha = if (isSentenceRevealed) 0.86f else 0.72f)
                                                        withStyle(SpanStyle(color = ctxColor)) { append(parts.before) }
                                                        withStyle(SpanStyle(color = clozeHitColor, fontWeight = FontWeight.SemiBold, background = clozeHitBg)) {
                                                            append(parts.target)
                                                        }
                                                        withStyle(SpanStyle(color = ctxColor)) { append(parts.after) }
                                                    }
                                                }
                                            }
                                            val clozeText: AnnotatedString? = remember(cloze, isSentenceRevealed, clozeHitColor, clozeHitBg, palette.ink, palette.accent, palette.selected) {
                                                cloze?.let { parts ->
                                                    buildAnnotatedString {
                                                        val ctxColor = palette.ink.copy(alpha = if (isSentenceRevealed) 0.88f else 0.72f)
                                                        withStyle(SpanStyle(color = ctxColor)) { append(parts.before) }
                                                        if (isSentenceRevealed) {
                                                            withStyle(SpanStyle(color = clozeHitColor, fontWeight = FontWeight.SemiBold, background = clozeHitBg)) {
                                                                append(parts.target)
                                                            }
                                                        } else {
                                                            withStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.Medium, background = palette.selected)) {
                                                                append("\u00A0____\u00A0")
                                                            }
                                                        }
                                                        withStyle(SpanStyle(color = ctxColor)) { append(parts.after) }
                                                    }
                                                }
                                            }

                                            Spacer(Modifier.height(16.dp))
                                            if (activeCard.mode == QuizCardMode.LISTEN && !revealedRecall) {
                                                Text(
                                                    text = "听原声，抓住里面的地道表达",
                                                    fontSize = 20.sp,
                                                    lineHeight = 29.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = palette.ink
                                                )
                                                Text(
                                                    text = "可随时点下方「再听一遍 ▸」重播原句",
                                                    fontSize = 12.sp,
                                                    color = palette.muted,
                                                    modifier = Modifier.padding(top = 8.dp)
                                                )
                                            } else if (activeCard.mode == QuizCardMode.LISTEN && revealedRecall) {
                                                if (clozeText != null) {
                                                    Text(
                                                        text = clozeText,
                                                        fontSize = 19.sp,
                                                        lineHeight = 28.sp,
                                                        modifier = Modifier.testTag("quiz-recall-answer")
                                                    )
                                                } else {
                                                    Text(
                                                        text = targetOption,
                                                        fontSize = 22.sp,
                                                        lineHeight = 29.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.accent,
                                                        modifier = Modifier.testTag("quiz-recall-answer")
                                                    )
                                                }
                                                if (promptZhAnnotated != null) {
                                                    Text(
                                                        text = promptZhAnnotated,
                                                        fontSize = 15.sp,
                                                        lineHeight = 23.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        modifier = Modifier.padding(top = 10.dp)
                                                    )
                                                } else {
                                                    Text(
                                                        text = promptZh,
                                                        fontSize = 15.sp,
                                                        lineHeight = 23.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = palette.ink.copy(alpha = 0.86f),
                                                        modifier = Modifier.padding(top = 10.dp)
                                                    )
                                                }
                                                if (footnote.isNotEmpty()) {
                                                    Text(
                                                        text = footnote,
                                                        fontSize = 12.sp,
                                                        lineHeight = 18.sp,
                                                        color = palette.muted,
                                                        modifier = Modifier.padding(top = 6.dp)
                                                    )
                                                }
                                            } else {
                                                val hideEnglishSkeleton = activeCard.mode == QuizCardMode.RECALL && activeCard.pureZhRecall && !revealedRecall
                                                val zhFontSize = if (hideEnglishSkeleton || clozeText == null) 22.sp else 20.sp
                                                val zhLineHeight = if (hideEnglishSkeleton || clozeText == null) 32.sp else 29.sp
                                                if (promptZhAnnotated != null) {
                                                    Text(
                                                        text = promptZhAnnotated,
                                                        fontSize = zhFontSize,
                                                        lineHeight = zhLineHeight,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                } else {
                                                    Text(
                                                        text = promptZh,
                                                        fontSize = zhFontSize,
                                                        lineHeight = zhLineHeight,
                                                        fontWeight = FontWeight.Medium,
                                                        color = palette.ink
                                                    )
                                                }

                                                if (hideEnglishSkeleton) {
                                                    Text(
                                                        text = "不看英文提示，直接用英文说出高亮部分",
                                                        fontSize = 12.sp,
                                                        lineHeight = 18.sp,
                                                        color = palette.muted,
                                                        modifier = Modifier
                                                            .padding(top = 12.dp)
                                                            .testTag("quiz-pure-zh-cue")
                                                    )
                                                } else if (clozeText != null) {
                                                    Text(
                                                        text = clozeText,
                                                        fontSize = if (activeCard.mode == QuizCardMode.RECALL) (if (revealedRecall) 18.sp else 16.sp) else 15.sp,
                                                        lineHeight = if (activeCard.mode == QuizCardMode.RECALL) 27.sp else 23.sp,
                                                        modifier = Modifier
                                                            .padding(top = if (activeCard.mode == QuizCardMode.RECALL) 12.dp else 10.dp)
                                                            .then(if (activeCard.mode == QuizCardMode.RECALL && revealedRecall) Modifier.testTag("quiz-recall-answer") else Modifier)
                                                    )
                                                } else if (activeCard.mode == QuizCardMode.RECALL && revealedRecall) {
                                                    Spacer(Modifier.height(14.dp))
                                                    Text(
                                                        text = targetOption,
                                                        fontSize = 22.sp,
                                                        lineHeight = 29.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = palette.accent,
                                                        modifier = Modifier.testTag("quiz-recall-answer")
                                                    )
                                                }

                                                if (isSentenceRevealed && footnote.isNotEmpty()) {
                                                    Text(
                                                        text = footnote,
                                                        fontSize = 12.sp,
                                                        lineHeight = 18.sp,
                                                        color = palette.muted,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(top = 8.dp)
                                                    )
                                                }
                                            }
                                        }

                                        if (activeCard.mode == QuizCardMode.CHOICE) {
                                            val choiceTarget = quizOptionText(activeCard.expression)
                                            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(palette.track))
                                            Column(Modifier.fillMaxWidth()) {
                                                activeCard.options.forEachIndexed { optIdx, option ->
                                                    val isCorrectOpt = option.equals(choiceTarget, ignoreCase = true)
                                                    val isPicked = selectedOption == option
                                                    val bgTarget = when {
                                                        !cardResolved -> Color.Transparent
                                                        isCorrectOpt -> if (revealedDirect) palette.selected else emeraldBg
                                                        else -> Color.Transparent
                                                    }
                                                    val bg by animateColorAsState(
                                                        targetValue = bgTarget,
                                                        animationSpec = if (reduced) snap() else tween(160),
                                                        label = "quiz-row-bg"
                                                    )
                                                    val textColor = when {
                                                        !cardResolved -> palette.ink
                                                        isCorrectOpt -> if (revealedDirect) palette.accent else emerald
                                                        isPicked -> errorTint
                                                        else -> palette.muted.copy(alpha = 0.45f)
                                                    }
                                                    if (optIdx > 0) {
                                                        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(palette.track.copy(alpha = 0.6f)))
                                                    }
                                                    Row(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(min = 56.dp)
                                                            .drawBehind { drawRect(bg) }
                                                            .clickable(
                                                                enabled = !cardResolved,
                                                                interactionSource = remember { MutableInteractionSource() },
                                                                indication = null,
                                                                role = Role.Button,
                                                                onClick = {
                                                                    selectedOption = option
                                                                    if (isCorrectOpt) handleSuccess(activeCard, autoAdvanceIfMuted = true)
                                                                    else handleMiss(activeCard)
                                                                }
                                                            )
                                                            .testTag("quiz-option-$optIdx")
                                                            .padding(horizontal = 22.dp, vertical = 15.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        Text(
                                                            text = option,
                                                            fontSize = 15.sp,
                                                            lineHeight = 21.sp,
                                                            fontWeight = if (cardResolved && isCorrectOpt) FontWeight.SemiBold else FontWeight.Normal,
                                                            color = textColor,
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                        if (cardResolved && isCorrectOpt) {
                                                            Text("✓", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (revealedDirect) palette.accent else emerald)
                                                        } else if (cardResolved && isPicked) {
                                                            Text("×", fontSize = 15.sp, color = errorTint)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }

                // Bottom thumb-zone action dock: effortless one-handed tapping with zero orphaned space
                if (activeQuizCard != null) {
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(bottom = bottomPad.coerceAtMost(20.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (activeQuizCard.mode == QuizCardMode.CHOICE) {
                            if (cardResolved) {
                                if (!cardMissed && lastGainBanner.isNotEmpty()) {
                                    Text(lastGainBanner, fontSize = 12.sp, color = emerald, fontWeight = FontWeight.Medium)
                                } else if (cardMissed) {
                                    Text("没关系 · 3 词后再来捞一遍", fontSize = 12.sp, color = palette.muted)
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (cardMissed) palette.surface else palette.accent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { advanceAfterResolved() }
                                        )
                                        .testTag("quiz-next-button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (cardMissed) "记住了 · 下一个 ›" else "下一个 ›",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (cardMissed) palette.accent else Color.White
                                    )
                                }
                            } else {
                                // Zero-shame escape ladder: never force blind guessing!
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!model.quizMuted) {
                                        Box(
                                            Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(palette.selected)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null,
                                                    role = Role.Button,
                                                    onClick = {
                                                        usedHint = true
                                                        model.trackFeature("quiz_audio_hint")
                                                        model.playQuizSentence(activeQuizCard.course, activeQuizCard.expression.group)
                                                    }
                                                )
                                                .testTag("quiz-audio-hint"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                if (usedHint) "再听原声 ▸" else "听原声提示 ▸",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.accent
                                            )
                                        }
                                    }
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
                                                onClick = { handleMiss(activeQuizCard, gentleReveal = true) }
                                            )
                                            .testTag("quiz-reveal-direct"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("真忘了 · 看答案", fontSize = 14.sp, color = palette.muted)
                                    }
                                }
                            }
                        } else if (!revealedRecall) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!model.quizMuted) {
                                    Box(
                                        Modifier
                                            .weight(0.88f)
                                            .height(52.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(palette.surface)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                role = Role.Button,
                                                onClick = {
                                                    if (activeQuizCard.mode == QuizCardMode.RECALL) {
                                                        usedHint = true
                                                        model.trackFeature("quiz_audio_hint")
                                                    }
                                                    model.playQuizSentence(activeQuizCard.course, activeQuizCard.expression.group)
                                                }
                                            )
                                            .testTag("quiz-audio-hint"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            if (activeQuizCard.mode == QuizCardMode.LISTEN) "再听一遍 ▸" else "听原声提示 ▸",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.accent
                                        )
                                    }
                                }
                                Box(
                                    Modifier
                                        .weight(1.12f)
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(palette.accent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = {
                                                revealedRecall = true
                                                if (activeQuizCard.mode == QuizCardMode.RECALL && !usedHint) triggerAudio(activeQuizCard)
                                            }
                                        )
                                        .testTag("quiz-recall-reveal"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (model.quizMuted) {
                                            if (activeQuizCard.mode == QuizCardMode.LISTEN) "听出表达了 · 点此揭晓" else "先试着说出来 · 点此揭晓"
                                        } else "点此揭晓",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White
                                    )
                                }
                            }
                        } else {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier
                                        .weight(0.9f)
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(palette.surface)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = {
                                                handleMiss(activeQuizCard)
                                                dealNextCard()
                                            }
                                        )
                                        .testTag("quiz-recall-missed"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("再巩固", fontSize = 15.sp, color = palette.muted)
                                }
                                Box(
                                    Modifier
                                        .weight(1.1f)
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(emeraldBg)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = {
                                                handleSuccess(activeQuizCard, autoAdvanceIfMuted = false)
                                                advanceAfterResolved()
                                            }
                                        )
                                        .testTag("quiz-recall-gotit"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (activeQuizCard.mode == QuizCardMode.LISTEN) "听懂了 ✓" else "脱口而出 ✓",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = emerald
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTodaySheet) {
        val todayStat = model.quizDayStatOn(today)
        val exprMap = remember(allFlat) { allFlat.associateBy { it.key } }
        TodayQuizSheet(
            stat = todayStat,
            exprMap = exprMap,
            memory = model.quizMemory,
            emerald = emerald,
            emeraldBg = emeraldBg,
            amber = amber,
            onPlayAudio = { flat -> model.playQuizSentence(flat.course, flat.expression.group) },
            onOpenCourseSentence = onOpenCourseSentence?.let { opener ->
                { flat ->
                    model.stopQuizAudio()
                    showTodaySheet = false
                    opener(flat.course, flat.expression.group)
                }
            },
            onDrillMissed = { missedList ->
                model.stopQuizAudio()
                showTodaySheet = false
                if (missedList.isNotEmpty()) {
                    model.trackFeature("quiz_today_drill_missed")
                    showMilestone = false
                    val baseTurn = cardTurn + 1
                    cardTurn = baseTurn
                    lastGainBanner = ""
                    val cards = missedList.mapIndexed { idx, flat ->
                        buildQuizCardForExpression(
                            chosen = flat,
                            pool = activePool.ifEmpty { allFlat },
                            allExpressions = allFlat,
                            entry = model.quizMemory[flat.key],
                            turnIndex = baseTurn + idx,
                            muted = model.quizMuted,
                            isRetry = true
                        )
                    }
                    currentCard = cards.first()
                    val queued = cards.drop(1).mapIndexed { i, c -> (baseTurn + i + 1) to c }
                    val existing = retryQueue.filter { q -> cards.none { it.key == q.second.key } }
                    retryQueue = queued + existing
                }
            },
            onDismiss = {
                model.stopQuizAudio()
                showTodaySheet = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodayQuizSheet(
    stat: QuizDailyStat,
    exprMap: Map<String, FlatExpression>,
    memory: Map<String, QuizMemoryEntry>,
    emerald: Color,
    emeraldBg: Color,
    amber: Color,
    onPlayAudio: (FlatExpression) -> Unit,
    onOpenCourseSentence: ((FlatExpression) -> Unit)?,
    onDrillMissed: (List<FlatExpression>) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalPracticePalette.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close: () -> Unit = {
        scope.launch {
            sheetState.hide()
            onDismiss()
        }
        Unit
    }
    val resolved = remember(stat.exprKeys, stat.missedKeys, exprMap) {
        stat.exprKeys.mapNotNull { key ->
            val flat = exprMap[key] ?: return@mapNotNull null
            flat to (key in stat.missedKeys)
        }.sortedByDescending { it.second }
    }
    val missedList = remember(resolved) { resolved.filter { it.second }.map { it.first } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("quiz-today-sheet"),
        sheetMaxWidth = 560.dp,
        containerColor = Color.Transparent,
        scrimColor = if (palette.dark) Color.Black.copy(alpha = 0.44f) else Color(0xff172539).copy(alpha = 0.16f),
        dragHandle = null,
        sheetState = sheetState
    ) {
        FrostedSurface(Modifier.fillMaxWidth(), radius = 28.dp, weight = SurfaceWeight.Panel) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .padding(top = 12.dp, bottom = 24.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 12.dp)
                        .size(28.dp, 3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(palette.muted.copy(alpha = 0.3f))
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "今日已学词组",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.ink
                        )
                        val subtitle = buildString {
                            if (resolved.isNotEmpty()) {
                                append("共 ${resolved.size} 个词组")
                                if (stat.cards > resolved.size) append(" · 刷过 ${stat.cards} 次")
                            } else {
                                append("今日已刷 ${stat.cards} 次")
                            }
                            if (missedList.isNotEmpty()) append(" · ${missedList.size} 个曾卡壳")
                        }
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = palette.muted,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    GlyphButton("关闭今日词组", "close", close, edge = Alignment.CenterEnd)
                }

                if (missedList.isNotEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.selected)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = { onDrillMissed(missedList) }
                            )
                            .testTag("quiz-today-drill-missed"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "重刷今日卡壳的 ${missedList.size} 个词组 ›",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent
                        )
                    }
                }

                if (resolved.isEmpty()) {
                    Text(
                        text = "接下来新刷的词组会自动收录在这里，方便随时回听原声和复盘。",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = palette.muted,
                        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp)
                    )
                } else {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                            .heightIn(max = 400.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        resolved.forEach { (flat, hadMiss) ->
                            val phraseLabel = flat.expression.phrase.ifBlank { flat.expression.text }
                            val gloss = shortExpressionGloss(flat.expression.zh).ifBlank { flat.expression.zh }
                            val fam = fsrsFamiliarity(memory[flat.key])
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.background)
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (hadMiss) amber else emerald)
                                )
                                Column(Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = phraseLabel,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (fam != FsrsFamiliarity.UNSEEN) {
                                            Text(
                                                text = fam.label,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = when (fam) {
                                                    FsrsFamiliarity.INTUITIVE -> emerald
                                                    FsrsFamiliarity.LEARNING -> palette.accent
                                                    else -> palette.muted
                                                },
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(
                                                        when (fam) {
                                                            FsrsFamiliarity.INTUITIVE -> emeraldBg
                                                            FsrsFamiliarity.LEARNING -> palette.selected
                                                            else -> palette.surface
                                                        }
                                                    )
                                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    if (gloss.isNotBlank()) {
                                        Text(
                                            text = gloss,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp,
                                            color = palette.muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "${quizShortCourseTitle(flat.course.title)} · 第 ${flat.expression.group + 1} 句",
                                        fontSize = 11.sp,
                                        color = palette.muted.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                val accentColor = palette.accent
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(palette.selected)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { onPlayAudio(flat) }
                                        )
                                        .semantics { contentDescription = "听原声" }
                                        .drawWithCache {
                                            val p = Path().apply {
                                                moveTo(size.width * 0.40f, size.height * 0.30f)
                                                lineTo(size.width * 0.72f, size.height * 0.50f)
                                                lineTo(size.width * 0.40f, size.height * 0.70f)
                                                close()
                                            }
                                            onDrawBehind { drawPath(p, accentColor) }
                                        }
                                )
                                if (onOpenCourseSentence != null) {
                                    Text(
                                        text = "原课 ›",
                                        fontSize = 12.sp,
                                        color = palette.muted,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                role = Role.Button,
                                                onClick = { onOpenCourseSentence(flat) }
                                            )
                                            .padding(horizontal = 4.dp, vertical = 6.dp)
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
