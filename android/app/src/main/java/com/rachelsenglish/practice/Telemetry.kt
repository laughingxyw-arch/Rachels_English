package com.rachelsenglish.practice

import android.content.SharedPreferences
import android.os.Build

data class TelemetryUsageRow(val day: String, val event: String, val count: Int)
data class TelemetryErrorRow(val ts: Long, val kind: String, val detail: String)
data class TelemetryBatch(val usage: List<TelemetryUsageRow>, val errors: List<TelemetryErrorRow>) {
    val isEmpty: Boolean get() = usage.isEmpty() && errors.isEmpty()
}

private const val PREF_TELEMETRY_ENABLED = "telemetry-enabled"
private const val PREF_TELEMETRY_USAGE = "telemetry-usage-v1"
private const val PREF_TELEMETRY_ERRORS = "telemetry-errors-v1"
private const val MAX_USAGE_KEYS = 80
private const val MAX_ERROR_ROWS = 20

private fun cleanTelemetryField(raw: String, maxLen: Int): String =
    raw.replace('|', '/').replace('\n', ' ').replace('\r', ' ').trim().take(maxLen)

internal fun parseTelemetryUsage(raw: String?): MutableMap<Pair<String, String>, Int> {
    val out = LinkedHashMap<Pair<String, String>, Int>()
    if (raw.isNullOrBlank()) return out
    raw.lineSequence().forEach { line ->
        val parts = line.split('|')
        if (parts.size == 3 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            val count = parts[2].toIntOrNull() ?: return@forEach
            if (count > 0) out[parts[0] to parts[1]] = (out[parts[0] to parts[1]] ?: 0) + count
        }
    }
    return out
}

internal fun serializeTelemetryUsage(usage: Map<Pair<String, String>, Int>): String =
    usage.entries
        .filter { it.value > 0 }
        .take(MAX_USAGE_KEYS)
        .joinToString("\n") { (key, count) ->
            "${cleanTelemetryField(key.first, 16)}|${cleanTelemetryField(key.second, 48)}|$count"
        }

internal fun parseTelemetryErrors(raw: String?): MutableList<TelemetryErrorRow> {
    val out = ArrayList<TelemetryErrorRow>()
    if (raw.isNullOrBlank()) return out
    raw.lineSequence().forEach { line ->
        val parts = line.split('|', limit = 3)
        if (parts.size == 3 && parts[1].isNotBlank()) {
            val ts = parts[0].toLongOrNull() ?: return@forEach
            out.add(TelemetryErrorRow(ts, parts[1], parts[2]))
        }
    }
    return out.takeLast(MAX_ERROR_ROWS).toMutableList()
}

internal fun serializeTelemetryErrors(errors: List<TelemetryErrorRow>): String =
    errors.takeLast(MAX_ERROR_ROWS).joinToString("\n") { row ->
        "${row.ts}|${cleanTelemetryField(row.kind, 48)}|${cleanTelemetryField(row.detail, 140)}"
    }

/**
 * Lightweight, opt-out (default ON) local telemetry buffer for personal feature-usage analytics
 * and error diagnostics. Aggregates taps into compact daily counters and caps recent error logs.
 */
internal class PracticeTelemetry(private val prefs: SharedPreferences) {
    private val lock = Any()
    private val usage: MutableMap<Pair<String, String>, Int> = parseTelemetryUsage(prefs.getString(PREF_TELEMETRY_USAGE, null))
    private val errors: MutableList<TelemetryErrorRow> = parseTelemetryErrors(prefs.getString(PREF_TELEMETRY_ERRORS, null))

    @Volatile
    var enabled: Boolean = prefs.getBoolean(PREF_TELEMETRY_ENABLED, true)
        private set

    fun setEnabled(value: Boolean) {
        synchronized(lock) {
            enabled = value
            val editor = prefs.edit().putBoolean(PREF_TELEMETRY_ENABLED, value)
            if (!value) {
                usage.clear()
                errors.clear()
                editor.remove(PREF_TELEMETRY_USAGE).remove(PREF_TELEMETRY_ERRORS)
            }
            editor.apply()
        }
    }

    fun recordUsage(event: String, day: String) {
        if (!enabled) return
        val cleanEvent = cleanTelemetryField(event, 48)
        val cleanDay = cleanTelemetryField(day, 16)
        if (cleanEvent.isEmpty() || cleanDay.isEmpty()) return
        synchronized(lock) {
            if (!enabled) return
            val key = cleanDay to cleanEvent
            if (key !in usage && usage.size >= MAX_USAGE_KEYS) return
            usage[key] = (usage[key] ?: 0) + 1
            prefs.edit().putString(PREF_TELEMETRY_USAGE, serializeTelemetryUsage(usage)).apply()
        }
    }

    fun recordError(kind: String, detail: String, nowMs: Long = System.currentTimeMillis(), commitSync: Boolean = false) {
        if (!enabled) return
        val cleanKind = cleanTelemetryField(kind, 48)
        if (cleanKind.isEmpty()) return
        val cleanDetail = cleanTelemetryField(detail, 140)
        synchronized(lock) {
            if (!enabled) return
            errors.add(TelemetryErrorRow(nowMs, cleanKind, cleanDetail))
            while (errors.size > MAX_ERROR_ROWS) errors.removeAt(0)
            val editor = prefs.edit().putString(PREF_TELEMETRY_ERRORS, serializeTelemetryErrors(errors))
            if (commitSync) editor.commit() else editor.apply()
        }
    }

    fun snapshot(): TelemetryBatch = synchronized(lock) {
        if (!enabled) return TelemetryBatch(emptyList(), emptyList())
        TelemetryBatch(
            usage = usage.entries.map { TelemetryUsageRow(it.key.first, it.key.second, it.value) },
            errors = errors.toList()
        )
    }

    /** Subtracts only the exact counts/errors that were successfully uploaded. */
    fun acknowledge(sent: TelemetryBatch) {
        synchronized(lock) {
            for (row in sent.usage) {
                val key = row.day to row.event
                val remaining = (usage[key] ?: 0) - row.count
                if (remaining > 0) usage[key] = remaining else usage.remove(key)
            }
            val sentErrorKeys = sent.errors.mapTo(HashSet()) { Triple(it.ts, it.kind, it.detail) }
            errors.removeAll { Triple(it.ts, it.kind, it.detail) in sentErrorKeys }
            prefs.edit()
                .putString(PREF_TELEMETRY_USAGE, serializeTelemetryUsage(usage))
                .putString(PREF_TELEMETRY_ERRORS, serializeTelemetryErrors(errors))
                .apply()
        }
    }

    fun installUncaughtHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is TelemetryUncaughtHandler) return
        Thread.setDefaultUncaughtExceptionHandler(TelemetryUncaughtHandler(this, previous))
    }

    private class TelemetryUncaughtHandler(
        private val telemetry: PracticeTelemetry,
        private val delegate: Thread.UncaughtExceptionHandler?
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, throwable: Throwable) {
            runCatching {
                val summary = "${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()} (API ${Build.VERSION.SDK_INT})"
                telemetry.recordError("uncaught_exception", summary, commitSync = true)
            }
            delegate?.uncaughtException(thread, throwable)
        }
    }
}
