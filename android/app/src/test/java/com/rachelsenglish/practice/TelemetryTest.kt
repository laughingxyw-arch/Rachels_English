package com.rachelsenglish.practice

import org.junit.Assert.*
import org.junit.Test

class TelemetryTest {
    @Test fun usageSerializationRoundTripsAndSanitizesDelimiters() {
        val usage = linkedMapOf(
            ("2027-01-01" to "quiz_open_swipe") to 7,
            ("2027-01-01" to "lesson_play") to 12
        )
        val raw = serializeTelemetryUsage(usage)
        val parsed = parseTelemetryUsage(raw)
        assertEquals(7, parsed["2027-01-01" to "quiz_open_swipe"])
        assertEquals(12, parsed["2027-01-01" to "lesson_play"])
    }

    @Test fun errorSerializationCapsAtTwentyAndPreservesDetail() {
        val rows = (1..25).map { i ->
            TelemetryErrorRow(ts = 1000L + i, kind = "audio_error", detail = "msg|$i\nline")
        }
        val parsed = parseTelemetryErrors(serializeTelemetryErrors(rows))
        assertEquals(20, parsed.size)
        assertEquals(1006L, parsed.first().ts)
        assertEquals("msg/25 line", parsed.last().detail)
    }
}
