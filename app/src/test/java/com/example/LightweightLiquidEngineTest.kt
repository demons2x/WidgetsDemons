package com.example

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.test.core.app.ApplicationProvider
import com.example.graphics.ConditionalRenderingEngine
import com.example.graphics.LightweightAnimationEngine
import com.example.graphics.MemoryManagementEngine
import com.example.graphics.PreRenderedAssetEngine
import com.example.graphics.StaticGlassRenderer
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle
import com.example.widget.CapsuleHudWidgetRenderer
import com.example.widget.HexHudWidgetRenderer
import com.example.widget.HudWidgetRenderer
import com.example.widget.PresetWidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LightweightLiquidEngineTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MemoryManagementEngine.resetStatsForTests()
        ConditionalRenderingEngine.resetForTests()
        LightweightAnimationEngine.resetForTests()
        PreRenderedAssetEngine.resetStatsForTests()
        StaticGlassRenderer.resetCacheStatsForTests()
    }

    @Test
    fun `module E reuses cached shaders, guards duplicates, recommends pixel formats, and handles config and trim`() {
        val colors = intArrayOf(Color.WHITE, Color.TRANSPARENT, Color.CYAN)
        val stops = floatArrayOf(0f, 0.5f, 1f)

        val first = MemoryManagementEngine.getOrCreateLinearGradient(
            0f, 0f, 100f, 200f, colors, stops, Shader.TileMode.CLAMP
        )
        val second = MemoryManagementEngine.getOrCreateLinearGradient(
            0f, 0f, 100f, 200f, colors, stops, Shader.TileMode.CLAMP
        )
        assertSame(first, second)

        val r1 = MemoryManagementEngine.getOrCreateRadialGradient(
            50f, 50f, 40f, colors, stops
        )
        val r2 = MemoryManagementEngine.getOrCreateRadialGradient(
            50f, 50f, 40f, colors, stops
        )
        assertSame(r1, r2)

        val l2a = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            0f, 0f, 10f, 50f, Color.WHITE, Color.TRANSPARENT
        )
        val l2b = MemoryManagementEngine.getOrCreateTwoColorLinearGradient(
            0f, 0f, 10f, 50f, Color.WHITE, Color.TRANSPARENT
        )
        assertSame(l2a, l2b)

        val r2a = MemoryManagementEngine.getOrCreateTwoColorRadialGradient(
            20f, 20f, 30f, Color.YELLOW, Color.TRANSPARENT
        )
        val r2b = MemoryManagementEngine.getOrCreateTwoColorRadialGradient(
            20f, 20f, 30f, Color.YELLOW, Color.TRANSPARENT
        )
        assertSame(r2a, r2b)

        assertEquals(
            Bitmap.Config.ARGB_8888,
            MemoryManagementEngine.recommendBitmapConfig(hasAlpha = true, preserveColorFidelity = false)
        )
        assertEquals(
            Bitmap.Config.ARGB_8888,
            MemoryManagementEngine.recommendBitmapConfig(hasAlpha = false, preserveColorFidelity = true)
        )
        assertEquals(
            Bitmap.Config.RGB_565,
            MemoryManagementEngine.recommendBitmapConfig(hasAlpha = false, preserveColorFidelity = false)
        )

        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        MemoryManagementEngine.putBitmap("test_bmp", bmp)
        MemoryManagementEngine.putBitmap("test_bmp", bmp) // duplicate put must be skipped
        assertSame(bmp, MemoryManagementEngine.getBitmap("test_bmp"))

        val beforeTrim = MemoryManagementEngine.stats()
        assertEquals(4L, beforeTrim.shaderHits)
        assertEquals(4L, beforeTrim.shaderMisses)
        assertEquals(1L, beforeTrim.duplicatePutSkips)
        assertTrue(beforeTrim.shaderHitRatePercent >= 50f)
        assertTrue(beforeTrim.bitmapCacheBytes > 0)
        assertTrue(beforeTrim.bitmapCacheMaxBytes <= 16 * 1024 * 1024)

        // Scenario: configuration change invalidates stale density/orientation/theme assets
        MemoryManagementEngine.onConfigurationChanged()
        val afterConfig = MemoryManagementEngine.stats()
        assertEquals(0, afterConfig.bitmapCacheBytes)
        assertEquals(0, afterConfig.shaderCacheSize)
        assertEquals(1, afterConfig.configInvalidations)

        MemoryManagementEngine.putBitmap("test_bmp", bmp)
        MemoryManagementEngine.trimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        val afterTrim = MemoryManagementEngine.stats()
        assertEquals(0, afterTrim.bitmapCacheBytes)
        assertEquals(0, afterTrim.shaderCacheSize)
        assertEquals(1, afterTrim.trimEvents)
    }

    @Test
    fun `module B performs typed field-level diffing and skips unchanged or invisible surfaces`() {
        val id = "widget_combo_test"
        val baseState = HudTelemetryState(
            hourText = "09",
            minuteText = "15",
            currentTempC = 28,
            humidityPercent = 70,
            weatherCode = 1,
            isDay = true,
            panelOpacity = 0.10f
        )
        val snapBase = ConditionalRenderingEngine.WidgetStateSnapshot.from(baseState, aspectRatio = 2.1f)

        // Initial render processes all fields
        val firstDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapBase)
        assertEquals(ConditionalRenderingEngine.RenderDecision.RENDER, firstDecision.decision)
        assertEquals(ConditionalRenderingEngine.StateField.entries.toSet(), firstDecision.changedFields)
        ConditionalRenderingEngine.commitSnapshot(id, snapBase, "sig_1")

        // Scenario: unchanged static repeat must be skipped with empty diff
        val repeatDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapBase)
        assertEquals(ConditionalRenderingEngine.RenderDecision.SKIP_UNCHANGED, repeatDecision.decision)
        assertTrue(repeatDecision.changedFields.isEmpty())

        // Scenario: single temperature update yields only WEATHER_TEMP
        val tempState = baseState.copy(currentTempC = 30)
        val snapTemp = ConditionalRenderingEngine.WidgetStateSnapshot.from(tempState, aspectRatio = 2.1f)
        val tempDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapTemp)
        assertEquals(ConditionalRenderingEngine.RenderDecision.RENDER, tempDecision.decision)
        assertEquals(setOf(ConditionalRenderingEngine.StateField.WEATHER_TEMP), tempDecision.changedFields)
        ConditionalRenderingEngine.commitSnapshot(id, snapTemp, "sig_2")

        // Scenario: single weather condition change yields only WEATHER_CONDITION
        val rainState = tempState.copy(weatherCode = 61)
        val snapRain = ConditionalRenderingEngine.WidgetStateSnapshot.from(rainState, aspectRatio = 2.1f)
        val rainDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapRain)
        assertEquals(setOf(ConditionalRenderingEngine.StateField.WEATHER_CONDITION), rainDecision.changedFields)
        ConditionalRenderingEngine.commitSnapshot(id, snapRain, "sig_3")

        // Scenario: single clock minute update yields only CLOCK
        val clockState = rainState.copy(minuteText = "16")
        val snapClock = ConditionalRenderingEngine.WidgetStateSnapshot.from(clockState, aspectRatio = 2.1f)
        val clockDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapClock)
        assertEquals(setOf(ConditionalRenderingEngine.StateField.CLOCK), clockDecision.changedFields)
        ConditionalRenderingEngine.commitSnapshot(id, snapClock, "sig_4")

        // Scenario: multiple updates (humidity + battery) yields exact pair
        val multiState = clockState.copy(humidityPercent = 82, batteryPercent = 65)
        val snapMulti = ConditionalRenderingEngine.WidgetStateSnapshot.from(multiState, aspectRatio = 2.1f)
        val multiDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapMulti)
        assertEquals(
            setOf(
                ConditionalRenderingEngine.StateField.WEATHER_HUMIDITY,
                ConditionalRenderingEngine.StateField.BATTERY
            ),
            multiDecision.changedFields
        )
        ConditionalRenderingEngine.commitSnapshot(id, snapMulti, "sig_5")

        // Dirty invalidation triggers render even with same signature
        ConditionalRenderingEngine.markDirty(id, ConditionalRenderingEngine.REGION_CLOCK)
        val dirtyDecision = ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapMulti)
        assertEquals(ConditionalRenderingEngine.RenderDecision.RENDER, dirtyDecision.decision)
        assertTrue(
            ConditionalRenderingEngine.consumePendingRegions(id)
                .contains(ConditionalRenderingEngine.REGION_CLOCK)
        )
        ConditionalRenderingEngine.commitSnapshot(id, snapMulti, "sig_5")

        // Scenario: invisible / removed surface must be skipped
        ConditionalRenderingEngine.setSurfaceVisible(id, false)
        assertEquals(
            ConditionalRenderingEngine.RenderDecision.SKIP_INVISIBLE,
            ConditionalRenderingEngine.evaluateSnapshotUpdate(id, snapBase).decision
        )
        ConditionalRenderingEngine.unregisterSurface(id)

        val stats = ConditionalRenderingEngine.stats()
        assertEquals(1L, stats.renderSkippedUnchangedCount)
        assertEquals(1L, stats.renderSkippedInvisibleCount)
        assertEquals(6L, stats.renderAllowedCount)
        assertEquals(0, stats.trackedSurfaces)
        assertTrue(stats.fieldDiffsComputed >= 7L)
        println(
            "LWE_BENCHMARK_STATE: allowed=${stats.renderAllowedCount}, " +
                "skipped_unchanged=${stats.renderSkippedUnchangedCount}, " +
                "skipped_invisible=${stats.renderSkippedInvisibleCount}, " +
                "diffs=${stats.fieldDiffsComputed}, changed_fields=${stats.totalChangedFieldsProcessed}"
        )
    }

    @Test
    fun `module D enforces 15 FPS decorative, 15-24 lightweight, 30 max cap, and lifecycle plus reduced motion gating`() {
        val decorativeMs = LightweightAnimationEngine.resolveIntervalMs(
            LightweightAnimationEngine.AnimationMode.DECORATIVE
        )
        assertEquals(15, LightweightAnimationEngine.AnimationMode.DECORATIVE.targetFps)
        val decorativeFps = 1000.0 / decorativeMs.toDouble()
        assertTrue("Decorative FPS $decorativeFps should be ~15", decorativeFps in 14.5..15.5)

        val lightweightMs = LightweightAnimationEngine.resolveIntervalMs(
            LightweightAnimationEngine.AnimationMode.NORMAL_LIGHTWEIGHT
        )
        val lightweightFps = 1000.0 / lightweightMs.toDouble()
        assertTrue("Lightweight FPS $lightweightFps should be inside 15..24", lightweightFps in 15.0..24.0)

        val smoothMaxMs = LightweightAnimationEngine.resolveIntervalMs(
            LightweightAnimationEngine.AnimationMode.SMOOTH_MAX
        )
        assertTrue(smoothMaxMs >= LightweightAnimationEngine.HARD_MIN_INTERVAL_MS)
        assertTrue((1000.0 / smoothMaxMs.toDouble()) <= LightweightAnimationEngine.HARD_MAX_FPS)

        // Frame pacing blocks bursts below minimum interval
        assertTrue(
            LightweightAnimationEngine.shouldAdvanceFrame(
                "anim1",
                1000L,
                LightweightAnimationEngine.AnimationMode.DECORATIVE
            )
        )
        assertFalse(
            LightweightAnimationEngine.shouldAdvanceFrame(
                "anim1",
                1016L,
                LightweightAnimationEngine.AnimationMode.DECORATIVE
            )
        )
        assertTrue(
            LightweightAnimationEngine.shouldAdvanceFrame(
                "anim1",
                1068L,
                LightweightAnimationEngine.AnimationMode.DECORATIVE
            )
        )

        // Invisible surface pauses animation immediately
        assertFalse(
            LightweightAnimationEngine.isAnimationAllowed(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isVisible = false
            )
        )
        // Screen off suppresses animation
        assertFalse(
            LightweightAnimationEngine.isAnimationAllowed(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isVisible = true,
                isScreenInteractive = false
            )
        )
        // Power save mode suppresses animation
        assertFalse(
            LightweightAnimationEngine.isAnimationAllowed(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isVisible = true,
                isPowerSaveMode = true
            )
        )
        // Reduced motion accessibility setting suppresses animation
        assertFalse(
            LightweightAnimationEngine.isAnimationAllowed(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isVisible = true,
                isReducedMotion = true
            )
        )
        // Allowed under healthy foreground conditions
        assertTrue(
            LightweightAnimationEngine.isAnimationAllowed(
                enableWidgetWeatherAnimation = true,
                showWeatherSection = true,
                isVisible = true,
                isReducedMotion = false,
                isPowerSaveMode = false,
                batteryPercent = 80
            )
        )

        val animStats = LightweightAnimationEngine.stats()
        assertEquals(2L, animStats.framesEmitted)
        assertEquals(1L, animStats.framesThrottled)
        assertEquals(1, animStats.pausedByLifecycleCount)
        assertEquals(1, animStats.pausedByReducedMotionCount)
        assertEquals(0f, LightweightAnimationEngine.discreteFrameProgress(0, 12), 0.0001f)
        assertEquals(0.5f, LightweightAnimationEngine.discreteFrameProgress(6, 12), 0.0001f)
        println(
            "LWE_BENCHMARK_ANIM: decorative_ms=$decorativeMs, lightweight_ms=$lightweightMs, " +
                "smooth_max_ms=$smoothMaxMs, emitted=${animStats.framesEmitted}, " +
                "throttled=${animStats.framesThrottled}, paused_lifecycle=${animStats.pausedByLifecycleCount}, " +
                "paused_reduced_motion=${animStats.pausedByReducedMotionCount}"
        )
    }

    @Test
    fun `module A pre-renders cached glass tile textures and encodes compact WebP atomically`() {
        val g1 = PreRenderedAssetEngine.getOrCreateSoftGlowBitmap(48, Color.argb(180, 0, 229, 255))
        val g2 = PreRenderedAssetEngine.getOrCreateSoftGlowBitmap(48, Color.argb(180, 0, 229, 255))
        assertNotNull(g1)
        assertSame(g1, g2)

        val stats = PreRenderedAssetEngine.stats()
        assertEquals(1L, stats.preRenderedMisses)
        assertEquals(1L, stats.preRenderedHits)

        // Pre-rendered glass tile texture blit caching
        val tileBmp = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888)
        val tileCanvas = Canvas(tileBmp)
        val tileRect = RectF(20f, 20f, 180f, 120f)

        val tc0 = System.nanoTime()
        StaticGlassRenderer.drawGlassTile(tileCanvas, tileRect, 20f)
        val tileColdMs = (System.nanoTime() - tc0) / 1_000_000.0

        val tw0 = System.nanoTime()
        repeat(10) {
            StaticGlassRenderer.drawGlassTile(tileCanvas, tileRect, 20f)
        }
        val tileWarmAvgMs = ((System.nanoTime() - tw0) / 1_000_000.0) / 10.0

        val tileCache = StaticGlassRenderer.cacheStats()
        assertEquals(1L, tileCache.tileLayerMisses)
        assertEquals(10L, tileCache.tileLayerHits)
        println(
            "LWE_BENCHMARK_TILE: tile_cold_ms=${"%.2f".format(tileColdMs)}, " +
                "tile_warm_avg_ms=${"%.2f".format(tileWarmAvgMs)}, " +
                "tile_hits=${tileCache.tileLayerHits}, tile_misses=${tileCache.tileLayerMisses}"
        )
        tileBmp.recycle()

        val state = HudTelemetryState(currentTempC = 29, isDay = true, panelOpacity = 0.10f)
        val bmp = HudWidgetRenderer.renderBitmap(context, state, widthPx = 480, heightPx = 200)

        val tmpDir = File(context.cacheDir, "lwe_asset_test").apply { mkdirs() }
        val webpFile = File(tmpDir, "widget_test.webp")
        val tmpFile = File(tmpDir, "tmp_widget_test.webp")
        val encoded = PreRenderedAssetEngine.writeBitmapAtomically(
            bitmap = bmp,
            targetFile = webpFile,
            tmpFile = tmpFile,
            lossless = true
        )
        assertTrue(encoded.success)
        assertTrue(webpFile.exists() && webpFile.length() > 0L)

        val pngBytes = ByteArrayOutputStream().use { bos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
            bos.size().toLong()
        }
        println(
            "LWE_BENCHMARK_ENCODE: webp_bytes=${encoded.bytesWritten}, " +
                "png_bytes=$pngBytes, used_webp=${encoded.usedWebP}, encode_ms=${encoded.durationMs}"
        )
        tmpDir.deleteRecursively()
        if (!bmp.isRecycled) bmp.recycle()
    }

    @Test
    fun `module C renders all widget families with zero blur and high shader cache reuse`() {
        val bmp = Bitmap.createBitmap(400, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bounds = RectF(16f, 16f, 384f, 164f)
        val path = Path().apply { addRoundRect(bounds, 32f, 32f, Path.Direction.CW) }

        val firstStartNs = System.nanoTime()
        StaticGlassRenderer.drawGlassSlab(
            canvas = canvas,
            path = path,
            bounds = bounds,
            baseTopColor = Color.rgb(18, 28, 44),
            baseBottomColor = Color.rgb(12, 18, 30),
            opacity = 0.10f,
            isOuterShell = true
        )
        val firstMs = (System.nanoTime() - firstStartNs) / 1_000_000.0

        val afterFirst = MemoryManagementEngine.stats()
        val warmStartNs = System.nanoTime()
        repeat(10) {
            StaticGlassRenderer.drawGlassSlab(
                canvas = canvas,
                path = path,
                bounds = bounds,
                baseTopColor = Color.rgb(18, 28, 44),
                baseBottomColor = Color.rgb(12, 18, 30),
                opacity = 0.10f,
                isOuterShell = true
            )
        }
        val warmAvgMs = ((System.nanoTime() - warmStartNs) / 1_000_000.0) / 10.0
        val afterWarm = MemoryManagementEngine.stats()

        // Zero new shaders allocated across 10 warm slab redraws
        assertEquals(afterFirst.shaderMisses, afterWarm.shaderMisses)
        assertTrue(afterWarm.shaderHits > 0L)
        assertTrue(afterWarm.shaderHitRatePercent > 80f)

        val drawable = StaticGlassRenderer.createStaticGlassDrawable(24f)
        assertNotNull(drawable)

        val state = HudTelemetryState(
            currentTempC = 28,
            humidityPercent = 72,
            windSpeedKmh = 12f,
            isDay = true,
            panelOpacity = 0.10f
        )
        // Cold pass (populates shader cache for COMBO, HEX, CAPSULE, HTC_FLIP)
        val t0 = System.nanoTime()
        val combo = HudWidgetRenderer.renderBitmap(context, state, widthPx = 640, heightPx = 280)
        val comboMs = (System.nanoTime() - t0) / 1_000_000.0

        val t1 = System.nanoTime()
        val hex = HexHudWidgetRenderer.renderBitmap(context, state, widthPx = 640, heightPx = 280)
        val hexMs = (System.nanoTime() - t1) / 1_000_000.0

        val t2 = System.nanoTime()
        val capsule = CapsuleHudWidgetRenderer.renderBitmap(context, state, widthPx = 640, heightPx = 280)
        val capsuleMs = (System.nanoTime() - t2) / 1_000_000.0

        val t3 = System.nanoTime()
        val htc = PresetWidgetRenderer.renderPresetBitmap(
            context, state, WidgetPresetStyle.HTC_FLIP, widthPx = 640, heightPx = 280
        )
        val htcMs = (System.nanoTime() - t3) / 1_000_000.0

        val afterCold = MemoryManagementEngine.stats()

        // Warm pass (measures steady-state render latency & incremental shader hit rate)
        val wt0 = System.nanoTime()
        val comboWarm = HudWidgetRenderer.renderBitmap(context, state, widthPx = 640, heightPx = 280)
        val comboWarmMs = (System.nanoTime() - wt0) / 1_000_000.0

        val wt1 = System.nanoTime()
        val hexWarm = HexHudWidgetRenderer.renderBitmap(context, state, widthPx = 640, heightPx = 280)
        val hexWarmMs = (System.nanoTime() - wt1) / 1_000_000.0

        val wt2 = System.nanoTime()
        val capsuleWarm = CapsuleHudWidgetRenderer.renderBitmap(context, state, widthPx = 640, heightPx = 280)
        val capsuleWarmMs = (System.nanoTime() - wt2) / 1_000_000.0

        val afterWarmAll = MemoryManagementEngine.stats()
        val warmHitDelta = afterWarmAll.shaderHits - afterCold.shaderHits
        val warmMissDelta = afterWarmAll.shaderMisses - afterCold.shaderMisses
        val warmPassHitRate = if (warmHitDelta + warmMissDelta == 0L) 0f else (warmHitDelta * 100f) / (warmHitDelta + warmMissDelta).toFloat()

        assertEquals(640, combo.width)
        assertEquals(280, combo.height)
        assertEquals(640, hex.width)
        assertEquals(640, capsule.width)
        assertEquals(640, htc.width)
        assertTrue(
            "Expected warm pass shader hit rate >= 90% (got ${"%.1f".format(warmPassHitRate)}%, " +
                "evictions=${afterWarmAll.shaderEvictions}, size=${afterWarmAll.shaderCacheSize})",
            warmPassHitRate >= 90f
        )

        println(
            "LWE_BENCHMARK_RENDER: slab_first_ms=${"%.2f".format(firstMs)}, " +
                "slab_warm_avg_ms=${"%.2f".format(warmAvgMs)}, " +
                "combo_cold_ms=${"%.2f".format(comboMs)}, combo_warm_ms=${"%.2f".format(comboWarmMs)}, " +
                "hex_cold_ms=${"%.2f".format(hexMs)}, hex_warm_ms=${"%.2f".format(hexWarmMs)}, " +
                "capsule_cold_ms=${"%.2f".format(capsuleMs)}, capsule_warm_ms=${"%.2f".format(capsuleWarmMs)}, " +
                "htc_cold_ms=${"%.2f".format(htcMs)}, " +
                "shader_hits=${afterWarmAll.shaderHits}, shader_misses=${afterWarmAll.shaderMisses}, " +
                "shader_evictions=${afterWarmAll.shaderEvictions}, " +
                "shader_cache_size=${afterWarmAll.shaderCacheSize}, " +
                "shader_hit_rate=${"%.1f".format(afterWarmAll.shaderHitRatePercent)}%, " +
                "warm_pass_hit_rate=${"%.1f".format(warmPassHitRate)}%"
        )

        bmp.recycle()
        combo.recycle()
        hex.recycle()
        capsule.recycle()
        htc.recycle()
        comboWarm.recycle()
        hexWarm.recycle()
        capsuleWarm.recycle()
    }
}
