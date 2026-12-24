package com.example.widget

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Lightweight, zero-timer, zero-wakeup in-memory telemetry for measuring widget redraw
 * frequency, render/encode durations, file writes, and URI permission grants.
 *
 * Emits at most one summary line per minute via [Log.i] with tag [LOG_TAG]
 * (active in both debug and release builds) and appends the same line off the main
 * thread to `widgetperf.txt` in `getExternalFilesDir(null)` (capped at 256 KB).
 * Flushed opportunistically from existing widget update events only when activity occurred.
 *
 * Never logs personal data (locations, city names, coordinates, or user identifiers).
 */
internal object WidgetPerfLogger {

    const val LOG_TAG = "WidgetPerf"
    const val LOG_FILE_NAME = "widgetperf.txt"
    internal const val FLUSH_INTERVAL_MS = 60_000L
    internal const val MAX_FILE_BYTES = 256L * 1024L
    private const val KEEP_TAIL_BYTES = 128L * 1024L
    private const val MAX_MAP_KEYS = 16
    private const val MAX_KEY_LENGTH = 32

    private val lock = Any()
    private val fileLock = Any()

    private val fileExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "widget-perf-log").apply {
            isDaemon = true
        }
    }

    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    }

    @Volatile
    private var appContext: Context? = null

    private var hasWindowStart = false
    private var lastFlushMs = 0L

    private var totalRequests = 0L
    private val requestsByReason = LinkedHashMap<String, Long>()

    private var totalRenders = 0L
    private val rendersByStyle = LinkedHashMap<String, Long>()
    private var renderTotalMs = 0L
    private var renderMaxMs = 0L

    private var encodeCount = 0L
    private var encodeTotalMs = 0L
    private var encodeMaxMs = 0L

    private var filesWritten = 0L
    private var uriGrants = 0L

    private var partialUpdates = 0L
    private val partialByStyle = LinkedHashMap<String, Long>()
    private var partialFields = 0L
    private var partialSkipped = 0L

    @Volatile
    internal var clockMsForTests: (() -> Long)? = null

    @Volatile
    internal var logSinkForTests: ((String) -> Unit)? = null

    @Volatile
    internal var externalDirForTests: File? = null

    @Volatile
    internal var writeFileSyncForTests: Boolean = false

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext ?: context
        }
    }

    fun recordUpdateRequest(reason: String) {
        val key = sanitizeKey(reason, fallback = "unspecified")
        val line = synchronized(lock) {
            ensureWindowStartedLocked()
            totalRequests++
            incrementMapLocked(requestsByReason, key)
            maybeDrainLocked(nowMs())
        }
        emitIfPresent(line)
    }

    fun recordBitmapRender(style: String, durationMs: Long) {
        val key = sanitizeKey(style, fallback = "unknown_style")
        val safeDuration = durationMs.coerceAtLeast(0L)
        val line = synchronized(lock) {
            ensureWindowStartedLocked()
            totalRenders++
            incrementMapLocked(rendersByStyle, key)
            renderTotalMs += safeDuration
            if (safeDuration > renderMaxMs) {
                renderMaxMs = safeDuration
            }
            maybeDrainLocked(nowMs())
        }
        emitIfPresent(line)
    }

    fun recordFileWrite(encodeDurationMs: Long) {
        val safeDuration = encodeDurationMs.coerceAtLeast(0L)
        val line = synchronized(lock) {
            ensureWindowStartedLocked()
            filesWritten++
            encodeCount++
            encodeTotalMs += safeDuration
            if (safeDuration > encodeMaxMs) {
                encodeMaxMs = safeDuration
            }
            maybeDrainLocked(nowMs())
        }
        emitIfPresent(line)
    }

    fun recordUriGrants(count: Int) {
        if (count <= 0) return
        val line = synchronized(lock) {
            ensureWindowStartedLocked()
            uriGrants += count.toLong()
            maybeDrainLocked(nowMs())
        }
        emitIfPresent(line)
    }

    fun recordPartialUpdate(style: String, changedFieldCount: Int) {
        val key = sanitizeKey(style, fallback = "unknown_style")
        val safeFields = changedFieldCount.coerceAtLeast(0).toLong()
        val line = synchronized(lock) {
            ensureWindowStartedLocked()
            partialUpdates++
            partialFields += safeFields
            incrementMapLocked(partialByStyle, key)
            maybeDrainLocked(nowMs())
        }
        emitIfPresent(line)
    }

    fun recordPartialSkipped(style: String) {
        sanitizeKey(style, fallback = "unknown_style")
        val line = synchronized(lock) {
            ensureWindowStartedLocked()
            partialSkipped++
            maybeDrainLocked(nowMs())
        }
        emitIfPresent(line)
    }

    fun maybeFlush() {
        val line = synchronized(lock) {
            maybeDrainLocked(nowMs())
        }
        emitIfPresent(line)
    }

    private fun nowMs(): Long = clockMsForTests?.invoke() ?: (System.nanoTime() / 1_000_000L)

    private fun ensureWindowStartedLocked() {
        if (!hasWindowStart) {
            hasWindowStart = true
            lastFlushMs = nowMs()
        }
    }

    private fun incrementMapLocked(map: MutableMap<String, Long>, key: String) {
        val existing = map[key]
        if (existing != null) {
            map[key] = existing + 1L
        } else if (map.size < MAX_MAP_KEYS) {
            map[key] = 1L
        } else {
            map["other"] = (map["other"] ?: 0L) + 1L
        }
    }

    private fun hasActivityLocked(): Boolean {
        return totalRequests > 0L ||
            totalRenders > 0L ||
            encodeCount > 0L ||
            filesWritten > 0L ||
            uriGrants > 0L ||
            partialUpdates > 0L ||
            partialSkipped > 0L
    }

    private fun maybeDrainLocked(currentMs: Long): String? {
        if (!hasWindowStart || !hasActivityLocked()) return null
        val elapsedMs = currentMs - lastFlushMs
        if (elapsedMs < FLUSH_INTERVAL_MS) return null

        val reqStr = formatBreakdown(requestsByReason)
        val renderStyleStr = formatBreakdown(rendersByStyle)
        val partialStyleStr = formatBreakdown(partialByStyle)
        val renderAvgMs = if (totalRenders > 0L) renderTotalMs / totalRenders else 0L
        val encodeAvgMs = if (encodeCount > 0L) encodeTotalMs / encodeCount else 0L

        val summary = buildString(256) {
            append("windowMs=").append(elapsedMs)
            append(" req=").append(totalRequests)
            if (reqStr.isNotEmpty()) append('(').append(reqStr).append(')')
            append(" render=").append(totalRenders)
            if (renderStyleStr.isNotEmpty()) append('(').append(renderStyleStr).append(')')
            append(" renderMs=avg:").append(renderAvgMs).append(",max:").append(renderMaxMs)
            append(" encode=").append(encodeCount)
            append(" encodeMs=avg:").append(encodeAvgMs).append(",max:").append(encodeMaxMs)
            append(" files=").append(filesWritten)
            append(" uriGrants=").append(uriGrants)
            append(" partial=").append(partialUpdates)
            if (partialStyleStr.isNotEmpty()) append('(').append(partialStyleStr).append(')')
            append(" partialFields=").append(partialFields)
            append(" partialSkip=").append(partialSkipped)
        }

        lastFlushMs = currentMs
        totalRequests = 0L
        requestsByReason.clear()
        totalRenders = 0L
        rendersByStyle.clear()
        renderTotalMs = 0L
        renderMaxMs = 0L
        encodeCount = 0L
        encodeTotalMs = 0L
        encodeMaxMs = 0L
        filesWritten = 0L
        uriGrants = 0L
        partialUpdates = 0L
        partialByStyle.clear()
        partialFields = 0L
        partialSkipped = 0L

        return summary
    }

    private fun emitIfPresent(line: String?) {
        if (line == null) return
        val sink = logSinkForTests
        if (sink != null) {
            sink(line)
        } else {
            runCatching { Log.i(LOG_TAG, line) }
        }
        val ts = timestampFormat.get()?.format(Date()).orEmpty()
        val fileLine = if (ts.isNotEmpty()) "$ts $line\n" else "$line\n"
        if (writeFileSyncForTests) {
            appendLineToFile(fileLine)
        } else {
            runCatching {
                fileExecutor.execute { appendLineToFile(fileLine) }
            }
        }
    }

    private fun resolveLogFile(): File? {
        val dir = externalDirForTests
            ?: runCatching { appContext?.getExternalFilesDir(null) }.getOrNull()
            ?: return null
        if (!dir.exists()) {
            runCatching { dir.mkdirs() }
        }
        return File(dir, LOG_FILE_NAME)
    }

    private fun appendLineToFile(formattedLine: String) {
        val file = resolveLogFile() ?: return
        val newBytes = formattedLine.toByteArray(Charsets.UTF_8)
        if (newBytes.size.toLong() > MAX_FILE_BYTES) return
        synchronized(fileLock) {
            runCatching {
                if (file.exists() && file.length() + newBytes.size.toLong() > MAX_FILE_BYTES) {
                    trimFileToTail(file, newBytes)
                } else {
                    FileOutputStream(file, true).use { fos ->
                        fos.write(newBytes)
                    }
                }
            }
        }
    }

    private fun trimFileToTail(file: File, newBytes: ByteArray) {
        val existing = file.readBytes()
        val maxKeep = (KEEP_TAIL_BYTES - newBytes.size.toLong()).coerceAtLeast(0L).toInt()
        val keptStart = if (existing.size > maxKeep) {
            val rawStart = existing.size - maxKeep
            val nlIndex = (rawStart until existing.size).firstOrNull { existing[it] == '\n'.code.toByte() }
            if (nlIndex != null && nlIndex + 1 < existing.size) nlIndex + 1 else rawStart
        } else {
            0
        }
        FileOutputStream(file, false).use { fos ->
            if (keptStart < existing.size) {
                fos.write(existing, keptStart, existing.size - keptStart)
            }
            fos.write(newBytes)
        }
    }

    private fun formatBreakdown(map: Map<String, Long>): String {
        if (map.isEmpty()) return ""
        return map.entries.joinToString(",") { "${it.key}=${it.value}" }
    }

    private fun sanitizeKey(raw: String, fallback: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return fallback
        val out = StringBuilder(trimmed.length.coerceAtMost(MAX_KEY_LENGTH))
        for (ch in trimmed) {
            if (out.length >= MAX_KEY_LENGTH) break
            if (ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == '.') {
                out.append(ch)
            } else {
                out.append('_')
            }
        }
        return if (out.isEmpty()) fallback else out.toString()
    }

    internal fun resetForTests() {
        synchronized(lock) {
            hasWindowStart = false
            lastFlushMs = 0L
            totalRequests = 0L
            requestsByReason.clear()
            totalRenders = 0L
            rendersByStyle.clear()
            renderTotalMs = 0L
            renderMaxMs = 0L
            encodeCount = 0L
            encodeTotalMs = 0L
            encodeMaxMs = 0L
            filesWritten = 0L
            uriGrants = 0L
            partialUpdates = 0L
            partialByStyle.clear()
            partialFields = 0L
            partialSkipped = 0L
        }
        appContext = null
        clockMsForTests = null
        logSinkForTests = null
        externalDirForTests = null
        writeFileSyncForTests = false
    }
}
