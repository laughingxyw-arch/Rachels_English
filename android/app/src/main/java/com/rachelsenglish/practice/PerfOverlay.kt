package com.rachelsenglish.practice

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

data class FramePerfSnapshot(
    val refreshHz: Float = 60f,
    val budgetMs: Float = 16.67f,
    val recentFps: Int = 0,
    val sampleCount: Int = 0,
    val p95TotalMs: Float = 0f,
    val maxTotalMs: Float = 0f,
    val p95UiMs: Float = 0f,
    val p95GpuMs: Float = 0f,
    val overrunCount: Int = 0
)

/**
 * Thread-safe rolling aggregator for hardware Window.FrameMetrics samples.
 * Keeps a fixed-size ring buffer so recording frames allocates zero objects on the hot path.
 */
internal class FrameMetricsAggregator(private val windowSize: Int = 60) {
    private val totalNs = LongArray(windowSize)
    private val uiNs = LongArray(windowSize)
    private val gpuNs = LongArray(windowSize)
    private val stampNs = LongArray(180)
    private var ringCursor = 0
    private var ringFilled = 0
    private var stampCursor = 0
    private var stampFilled = 0
    private var lastStampNs = 0L
    private var sampleCount = 0
    private var overrunCount = 0
    private var currentHz = 60f

    @Synchronized
    fun updateRefreshRate(hz: Float) {
        if (hz.isFinite() && hz in 24f..240f) currentHz = hz
    }

    @Synchronized
    fun record(totalDurationNs: Long, uiDurationNs: Long, gpuDurationNs: Long, vsyncTimestampNs: Long, refreshHz: Float = currentHz) {
        if (totalDurationNs <= 0L) return
        updateRefreshRate(refreshHz)
        val idx = ringCursor
        totalNs[idx] = totalDurationNs
        uiNs[idx] = uiDurationNs.coerceAtLeast(0L)
        gpuNs[idx] = gpuDurationNs.coerceAtLeast(0L)
        ringCursor = (idx + 1) % windowSize
        if (ringFilled < windowSize) ringFilled++

        // Deduplicate identical hardware VSYNC timestamps so batched callbacks never inflate FPS above refreshHz.
        if (vsyncTimestampNs > 0L && vsyncTimestampNs != lastStampNs) {
            lastStampNs = vsyncTimestampNs
            stampNs[stampCursor] = vsyncTimestampNs
            stampCursor = (stampCursor + 1) % stampNs.size
            if (stampFilled < stampNs.size) stampFilled++
        }

        sampleCount++
        val budgetNs = (1_000_000_000.0 / currentHz.toDouble()).toLong()
        if (totalDurationNs > budgetNs) overrunCount++
    }

    @Synchronized
    fun reset(refreshHz: Float = currentHz) {
        updateRefreshRate(refreshHz)
        ringCursor = 0
        ringFilled = 0
        stampCursor = 0
        stampFilled = 0
        lastStampNs = 0L
        sampleCount = 0
        overrunCount = 0
    }

    @Synchronized
    fun snapshot(nowNs: Long): FramePerfSnapshot {
        val hz = currentHz
        val budgetMs = 1000f / hz
        val refNow = if (lastStampNs > 0L && kotlin.math.abs(nowNs - lastStampNs) < 3_000_000_000L) maxOf(nowNs, lastStampNs) else nowNs
        val cutoff = refNow - 1_000_000_000L
        var fps = 0
        for (i in 0 until stampFilled) {
            if (stampNs[i] >= cutoff) fps++
        }
        val cappedFps = fps.coerceAtMost(hz.roundToInt())
        if (ringFilled == 0) {
            return FramePerfSnapshot(refreshHz = hz, budgetMs = budgetMs, recentFps = cappedFps)
        }
        val n = ringFilled
        val totals = LongArray(n) { totalNs[it] }.apply { sort() }
        val uis = LongArray(n) { uiNs[it] }.apply { sort() }
        val gpus = LongArray(n) { gpuNs[it] }.apply { sort() }
        val p95Idx = (ceil(n * 0.95).toInt() - 1).coerceIn(0, n - 1)
        return FramePerfSnapshot(
            refreshHz = hz,
            budgetMs = budgetMs,
            recentFps = cappedFps,
            sampleCount = sampleCount,
            p95TotalMs = totals[p95Idx] / 1_000_000f,
            maxTotalMs = totals[n - 1] / 1_000_000f,
            p95UiMs = uis[p95Idx] / 1_000_000f,
            p95GpuMs = gpus[p95Idx] / 1_000_000f,
            overrunCount = overrunCount
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Activity.currentRefreshRate(): Float {
    val d = if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
    return d?.mode?.refreshRate ?: 60f
}

/**
 * Low-overhead real-device 120Hz frame diagnostics pill backed by Window.OnFrameMetricsAvailableListener.
 * Registers zero listeners and zero background threads when disabled; refreshes UI at 4Hz when enabled
 * so measuring performance does not introduce per-frame recompositions.
 */
@Composable
internal fun PerfDiagnosticsOverlay(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled) return
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return
    val aggregator = remember { FrameMetricsAggregator(windowSize = 60) }
    var snap by remember { mutableStateOf(FramePerfSnapshot(refreshHz = activity.currentRefreshRate())) }
    var resetNotice by remember { mutableStateOf(false) }

    DisposableEffect(activity) {
        aggregator.updateRefreshRate(activity.currentRefreshRate())
        val thread = HandlerThread("perf-frame-metrics", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        val handler = Handler(thread.looper)
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            val ui = metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION).coerceAtLeast(0L) +
                metrics.getMetric(FrameMetrics.ANIMATION_DURATION).coerceAtLeast(0L) +
                metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION).coerceAtLeast(0L) +
                metrics.getMetric(FrameMetrics.DRAW_DURATION).coerceAtLeast(0L)
            val gpu = if (Build.VERSION.SDK_INT >= 31) {
                val direct = metrics.getMetric(FrameMetrics.GPU_DURATION)
                if (direct >= 0L) direct
                else metrics.getMetric(FrameMetrics.SYNC_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION).coerceAtLeast(0L)
            } else {
                metrics.getMetric(FrameMetrics.SYNC_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION).coerceAtLeast(0L)
            }
            val vsyncNs = metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP).takeIf { it > 0L } ?: System.nanoTime()
            aggregator.record(total, ui, gpu, vsyncNs)
        }
        val displayManager = activity.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                aggregator.updateRefreshRate(activity.currentRefreshRate())
            }
        }
        runCatching { activity.window.addOnFrameMetricsAvailableListener(listener, handler) }
        runCatching { displayManager?.registerDisplayListener(displayListener, handler) }
        onDispose {
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
            runCatching { displayManager?.unregisterDisplayListener(displayListener) }
            thread.quitSafely()
        }
    }

    LaunchedEffect(enabled) {
        while (true) {
            delay(250L)
            aggregator.updateRefreshRate(activity.currentRefreshRate())
            snap = aggregator.snapshot(System.nanoTime())
            if (resetNotice) resetNotice = false
        }
    }

    val hzInt = snap.refreshHz.roundToInt()
    val statusColor = when {
        hzInt < 85 -> Color(0xFFFF8A80)
        snap.sampleCount > 0 && snap.p95TotalMs > snap.budgetMs -> Color(0xFFFFD180)
        else -> Color(0xFF69F0AE)
    }
    val line1 = if (resetNotice) {
        "统计已清零 · 请左右滑动测试"
    } else {
        "${hzInt}Hz · ${snap.recentFps} fps · 超时 ${snap.overrunCount}/${snap.sampleCount}"
    }
    val line2 = String.format(
        Locale.US,
        "P95 %.1fms · Max %.1fms · UI %.1f / GPU %.1f",
        snap.p95TotalMs,
        snap.maxTotalMs,
        snap.p95UiMs,
        snap.p95GpuMs
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xD8111722))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = {
                    aggregator.reset(activity.currentRefreshRate())
                    snap = aggregator.snapshot(System.nanoTime())
                    resetNotice = true
                }
            )
            .testTag("perf-diagnostics-hud")
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Text(
            text = line1,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            color = statusColor
        )
        Text(
            text = line2,
            fontSize = 9.sp,
            lineHeight = 12.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            color = Color(0xDCEAF1FB)
        )
    }
}
