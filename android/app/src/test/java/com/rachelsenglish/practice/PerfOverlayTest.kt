package com.rachelsenglish.practice

import org.junit.Assert.*
import org.junit.Test

class PerfOverlayTest {
    @Test fun aggregates120HzFrameMetricsAndOverrunsAccurately() {
        val agg = FrameMetricsAggregator(windowSize = 60)
        val baseNs = 10_000_000_000L
        // Record 19 fast frames (4.0ms) and 1 slow frame (11.5ms) at 120Hz (budget 8.33ms).
        for (i in 0 until 19) {
            agg.record(
                totalDurationNs = 4_000_000L,
                uiDurationNs = 2_000_000L,
                gpuDurationNs = 1_500_000L,
                vsyncTimestampNs = baseNs + i * 8_333_333L,
                refreshHz = 120f
            )
        }
        agg.record(
            totalDurationNs = 11_500_000L,
            uiDurationNs = 6_500_000L,
            gpuDurationNs = 4_000_000L,
            vsyncTimestampNs = baseNs + 20 * 8_333_333L,
            refreshHz = 120f
        )

        // Duplicate hardware VSYNC timestamps must never inflate FPS above refreshHz.
        val dupNs = baseNs + 20 * 8_333_333L
        agg.record(4_000_000L, 1_500_000L, 1_200_000L, vsyncTimestampNs = dupNs, refreshHz = 120f)
        val snap = agg.snapshot(baseNs + 25 * 8_333_333L)
        assertEquals(120f, snap.refreshHz, 0.01f)
        assertEquals(21, snap.sampleCount)
        assertEquals(20, snap.recentFps)
        assertEquals(1, snap.overrunCount)
        assertEquals(11.5f, snap.maxTotalMs, 0.05f)
        assertTrue(snap.p95TotalMs in 3.9f..4.1f)

        // Reset zeroes all counters cleanly.
        agg.reset(120f)
        val cleared = agg.snapshot(baseNs + 30 * 8_333_333L)
        assertEquals(0, cleared.sampleCount)
        assertEquals(0, cleared.overrunCount)
        assertEquals(0, cleared.recentFps)
    }
}
