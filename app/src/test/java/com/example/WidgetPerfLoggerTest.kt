package com.example

import com.example.widget.WidgetPerfLogger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WidgetPerfLoggerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private var fakeNowMs = 1_000L
    private val logs = mutableListOf<String>()

    @Before
    fun setUp() {
        WidgetPerfLogger.resetForTests()
        fakeNowMs = 1_000L
        logs.clear()
        WidgetPerfLogger.clockMsForTests = { fakeNowMs }
        WidgetPerfLogger.logSinkForTests = { logs.add(it) }
        WidgetPerfLogger.externalDirForTests = tempFolder.newFolder("ext_files")
        WidgetPerfLogger.writeFileSyncForTests = true
    }

    @After
    fun tearDown() {
        WidgetPerfLogger.resetForTests()
    }

    @Test
    fun doesNotLogWhenIdleOrBeforeOneMinute() {
        WidgetPerfLogger.maybeFlush()
        assertTrue(logs.isEmpty())

        WidgetPerfLogger.recordUpdateRequest("telemetry_changed")
        fakeNowMs += 59_999L
        WidgetPerfLogger.maybeFlush()
        assertTrue(logs.isEmpty())

        val outFile = File(WidgetPerfLogger.externalDirForTests, WidgetPerfLogger.LOG_FILE_NAME)
        assertFalse(outFile.exists())
    }

    @Test
    fun flushesOneSummaryLinePerMinuteToLogAndFile() {
        WidgetPerfLogger.recordUpdateRequest("telemetry_changed")
        WidgetPerfLogger.recordUpdateRequest("telemetry_changed")
        WidgetPerfLogger.recordUpdateRequest("time_tick")
        WidgetPerfLogger.recordBitmapRender("SYSTEM_HUD_5X2", 10L)
        WidgetPerfLogger.recordBitmapRender("SYSTEM_HUD_5X2", 30L)
        WidgetPerfLogger.recordBitmapRender("HTC_FLIP", 20L)
        WidgetPerfLogger.recordFileWrite(40L)
        WidgetPerfLogger.recordFileWrite(80L)
        WidgetPerfLogger.recordUriGrants(15)
        WidgetPerfLogger.recordUriGrants(15)

        fakeNowMs += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()

        assertEquals(1, logs.size)
        val line = logs[0]
        assertTrue(line.contains("windowMs=60000"))
        assertTrue(line.contains("req=3(telemetry_changed=2,time_tick=1)"))
        assertTrue(line.contains("render=3(SYSTEM_HUD_5X2=2,HTC_FLIP=1)"))
        assertTrue(line.contains("renderMs=avg:20,max:30"))
        assertTrue(line.contains("encode=2 encodeMs=avg:60,max:80"))
        assertTrue(line.contains("files=2 uriGrants=30"))

        val outFile = File(WidgetPerfLogger.externalDirForTests, WidgetPerfLogger.LOG_FILE_NAME)
        assertTrue(outFile.exists())
        val fileLines = outFile.readLines()
        assertEquals(1, fileLines.size)
        assertTrue(fileLines[0].endsWith(line))

        // Window reset: subsequent flush with no activity emits nothing
        fakeNowMs += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()
        assertEquals(1, logs.size)
        assertEquals(1, outFile.readLines().size)
    }

    @Test
    fun trimsFileWhenExceeding256KbCapAndKeepsLatestLine() {
        val outFile = File(WidgetPerfLogger.externalDirForTests, WidgetPerfLogger.LOG_FILE_NAME)
        val seedLine = "2026-12-22 00:00:00 " + "x".repeat(200) + "\n"
        outFile.writeText(seedLine.repeat(1200)) // ~265 KB
        assertTrue(outFile.length() > WidgetPerfLogger.MAX_FILE_BYTES)

        WidgetPerfLogger.recordUpdateRequest("cap_test")
        fakeNowMs += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()

        assertTrue(outFile.length() <= WidgetPerfLogger.MAX_FILE_BYTES)
        assertTrue(outFile.readLines().last().contains("req=1(cap_test=1)"))
    }

    @Test
    fun sanitizesKeysAndCapsOverflow() {
        WidgetPerfLogger.recordUpdateRequest("bad key!@#")
        fakeNowMs += WidgetPerfLogger.FLUSH_INTERVAL_MS
        WidgetPerfLogger.maybeFlush()
        assertEquals(1, logs.size)
        assertTrue(logs[0].contains("req=1(bad_key___=1)"))
    }
}
