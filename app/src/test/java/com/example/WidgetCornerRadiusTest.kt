package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.graphics.ConditionalRenderingEngine
import com.example.model.HudTelemetryState
import com.example.model.WidgetCornerRadius
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.widget.HonorGlassMode
import com.example.widget.PresetWidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetCornerRadiusTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `clamping and rounding cover exact 1dp steps from 0dp to 48dp`() {
        assertEquals(0, WidgetCornerRadius.MIN_DP)
        assertEquals(48, WidgetCornerRadius.MAX_DP)
        assertEquals(1, WidgetCornerRadius.STEP_DP)
        assertEquals(24, WidgetCornerRadius.DEFAULT_DP)

        for (dp in 0..48) {
            assertEquals(dp, WidgetCornerRadius.clampDp(dp))
            assertEquals(dp, WidgetCornerRadius.clampDp(dp.toFloat()))
            assertEquals(dp, WidgetCornerRadius.snapDp(dp.toFloat()))
        }

        // Clamping & rounding edge cases
        assertEquals(0, WidgetCornerRadius.clampDp(-1))
        assertEquals(0, WidgetCornerRadius.clampDp(-50f))
        assertEquals(0, WidgetCornerRadius.clampDp(0.4f))
        assertEquals(1, WidgetCornerRadius.clampDp(0.6f))
        assertEquals(12, WidgetCornerRadius.clampDp(12.2f))
        assertEquals(24, WidgetCornerRadius.clampDp(23.5f))
        assertEquals(36, WidgetCornerRadius.clampDp(35.8f))
        assertEquals(48, WidgetCornerRadius.clampDp(48.4f))
        assertEquals(48, WidgetCornerRadius.clampDp(64))
        assertEquals(48, WidgetCornerRadius.clampDp(120f))

        // Non-finite floats fall back to DEFAULT_DP
        assertEquals(24, WidgetCornerRadius.clampDp(Float.NaN))
        assertEquals(24, WidgetCornerRadius.clampDp(Float.POSITIVE_INFINITY))
        assertEquals(24, WidgetCornerRadius.clampDp(Float.NEGATIVE_INFINITY))
    }

    @Test
    fun `logical radius returns true zero at 0dp, scales monotonically, and honors maxRadius cap`() {
        val sampleStops = listOf(0, 1, 12, 24, 36, 48)
        val radii = sampleStops.map { dp ->
            WidgetCornerRadius.toLogicalRadius(dp, logicalHeight = 780f)
        }
        assertEquals(0f, radii.first(), 0.0001f)
        for (i in 0 until radii.lastIndex) {
            assertTrue(
                "Expected radius at ${sampleStops[i]}dp (${radii[i]}) < radius at ${sampleStops[i + 1]}dp (${radii[i + 1]})",
                radii[i] < radii[i + 1]
            )
        }

        // Simulating a small resized widget caps rendered radius safely without altering config
        // raw = 48 * (320 / 160) = 96f > 80f -> capped to 80f
        val cfg = WidgetCustomizationConfig(widgetCornerRadiusDp = 48)
        val capped = WidgetCornerRadius.toLogicalRadius(
            cornerRadiusDp = cfg.widgetCornerRadiusDp,
            logicalHeight = 320f,
            maxRadius = 80f
        )
        assertEquals(80f, capped, 0.001f)
        assertEquals(48, cfg.widgetCornerRadiusDp)
    }

    @Test
    fun `all 49 Honor root background drawables resolve distinctly from 0dp to 48dp`() {
        val resIds = (0..48).map { dp -> HonorGlassMode.resolveRootBackgroundRes(dp) }
        assertEquals(49, resIds.distinct().size)
        for (id in resIds) {
            assertNotEquals(0, id)
        }
        assertEquals(R.drawable.bg_honor_glass_root_00, HonorGlassMode.resolveRootBackgroundRes(-10))
        assertEquals(R.drawable.bg_honor_glass_root_00, HonorGlassMode.resolveRootBackgroundRes(0))
        assertEquals(R.drawable.bg_honor_glass_root_01, HonorGlassMode.resolveRootBackgroundRes(1))
        assertEquals(R.drawable.bg_honor_glass_root_12, HonorGlassMode.resolveRootBackgroundRes(12))
        assertEquals(R.drawable.bg_honor_glass_root_24, HonorGlassMode.resolveRootBackgroundRes(24))
        assertEquals(R.drawable.bg_honor_glass_root_36, HonorGlassMode.resolveRootBackgroundRes(36))
        assertEquals(R.drawable.bg_honor_glass_root_48, HonorGlassMode.resolveRootBackgroundRes(48))
        assertEquals(R.drawable.bg_honor_glass_root_48, HonorGlassMode.resolveRootBackgroundRes(99))
    }

    @Test
    fun `snapshot diff detects widgetCornerRadiusDp changes`() {
        val base = HudTelemetryState(
            currentTempC = 30,
            isDay = true,
            customization = WidgetCustomizationConfig(widgetCornerRadiusDp = 24)
        )
        val updated = base.copy(
            customization = base.customization.copy(widgetCornerRadiusDp = 36)
        )
        val snapA = ConditionalRenderingEngine.WidgetStateSnapshot.from(base, 2.4f)
        val snapB = ConditionalRenderingEngine.WidgetStateSnapshot.from(updated, 2.4f)
        assertEquals(
            setOf(ConditionalRenderingEngine.StateField.SETTINGS),
            ConditionalRenderingEngine.computeFieldDiff(snapA, snapB)
        )
    }

    @Test
    fun `resetting only widgetCornerRadiusDp preserves other customization settings`() {
        val custom = WidgetCustomizationConfig(
            accentColorArgb = 0xFFFF6D00.toInt(),
            backgroundTintArgb = 0xFF1A2332.toInt(),
            fontScale = 1.15f,
            spacingScale = 1.08f,
            widgetCornerRadiusDp = 42,
            showSeconds = true,
            showLunarDate = false,
            showWeatherSection = false
        )
        val resetOnlyCorner = custom.copy(widgetCornerRadiusDp = WidgetCornerRadius.DEFAULT_DP)
        assertEquals(WidgetCornerRadius.DEFAULT_DP, resetOnlyCorner.widgetCornerRadiusDp)
        assertEquals(custom.accentColorArgb, resetOnlyCorner.accentColorArgb)
        assertEquals(custom.backgroundTintArgb, resetOnlyCorner.backgroundTintArgb)
        assertEquals(custom.fontScale, resetOnlyCorner.fontScale, 0.0001f)
        assertEquals(custom.spacingScale, resetOnlyCorner.spacingScale, 0.0001f)
        assertEquals(custom.showSeconds, resetOnlyCorner.showSeconds)
        assertEquals(custom.showLunarDate, resetOnlyCorner.showLunarDate)
        assertEquals(custom.showWeatherSection, resetOnlyCorner.showWeatherSection)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `all 12 widget presets render cleanly across 0, 1, 12, 24, 36, 48 dp and corner geometry differs`() {
        val stops = listOf(0, 1, 12, 24, 36, 48)
        val template = HudTelemetryState(
            currentTempC = 28,
            isDay = true,
            panelOpacity = 0.25f
        )

        for (preset in WidgetPresetStyle.entries) {
            var bitmap0: android.graphics.Bitmap? = null
            var bitmap48: android.graphics.Bitmap? = null

            for (dp in stops) {
                val state = template.copy(
                    customization = WidgetCustomizationConfig(widgetCornerRadiusDp = dp)
                )
                val rendered = PresetWidgetRenderer.renderPresetBitmap(context, state, preset, 480, 200)
                assertEquals(480, rendered.width)
                assertEquals(200, rendered.height)
                when (dp) {
                    0 -> bitmap0 = rendered
                    48 -> bitmap48 = rendered
                    else -> rendered.recycle()
                }
            }

            val b0 = requireNotNull(bitmap0)
            val b48 = requireNotNull(bitmap48)
            if (preset == WidgetPresetStyle.COMBO_5X2 || preset == WidgetPresetStyle.HTC_FLIP) {
                var diffCornerPixels = 0
                for (y in 0 until 32) {
                    for (x in 0 until 32) {
                        if (b0.getPixel(x, y) != b48.getPixel(x, y)) {
                            diffCornerPixels++
                        }
                    }
                }
                assertTrue(
                    "Expected corner pixels of $preset to differ between 0dp and 48dp (diff=$diffCornerPixels)",
                    diffCornerPixels > 0
                )
            }
            b0.recycle()
            b48.recycle()
        }
    }

    @Test
    fun `snapshot diff detects corner radius changes in both Custom Drawn and Honor Glass modes`() {
        for (honorActive in listOf(false, true)) {
            val base = HudTelemetryState(
                currentTempC = 30,
                isDay = true,
                customization = WidgetCustomizationConfig(widgetCornerRadiusDp = 0)
            )
            val updated = base.copy(
                customization = base.customization.copy(widgetCornerRadiusDp = 48)
            )
            val snapA = ConditionalRenderingEngine.WidgetStateSnapshot.from(
                state = base,
                aspectRatio = 2.4f,
                honorGlassActive = honorActive
            )
            val snapB = ConditionalRenderingEngine.WidgetStateSnapshot.from(
                state = updated,
                aspectRatio = 2.4f,
                honorGlassActive = honorActive
            )
            assertEquals(
                "Expected SETTINGS diff for honorGlassActive=$honorActive",
                setOf(ConditionalRenderingEngine.StateField.SETTINGS),
                ConditionalRenderingEngine.computeFieldDiff(snapA, snapB)
            )
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `48dp corner clipping leaves outer corners transparent in both Custom Drawn and Honor Glass modes`() {
        val state48 = HudTelemetryState(
            currentTempC = 28,
            isDay = true,
            panelOpacity = 0.25f,
            customization = WidgetCustomizationConfig(widgetCornerRadiusDp = 48)
        )
        val state0 = state48.copy(
            customization = state48.customization.copy(widgetCornerRadiusDp = 0)
        )
        val rectangularPresets = listOf(
            WidgetPresetStyle.COMBO_5X2,
            WidgetPresetStyle.CAPSULE_GLASS_5X2,
            WidgetPresetStyle.RING_GRID_GLASS_5X2,
            WidgetPresetStyle.SPLIT_GLASS_5X2,
            WidgetPresetStyle.PANEL_PILL_GLASS_5X2,
            WidgetPresetStyle.HTC_FLIP
        )

        for (preset in rectangularPresets) {
            // Custom Drawn mode: 48dp outer corners are clipped transparent; 0dp has drawn corner geometry
            val custom0 = PresetWidgetRenderer.renderPresetBitmap(context, state0, preset, 600, 240)
            val custom48 = PresetWidgetRenderer.renderPresetBitmap(context, state48, preset, 600, 240)
            val honor48 = HonorGlassMode.withOuterGlassSuppressed(true) {
                PresetWidgetRenderer.renderPresetBitmap(context, state48, preset, 600, 240)
            }

            assertEquals("$preset custom48 top-left must be transparent", 0, android.graphics.Color.alpha(custom48.getPixel(4, 4)))
            assertEquals("$preset custom48 bottom-right must be transparent", 0, android.graphics.Color.alpha(custom48.getPixel(595, 235)))
            assertEquals("$preset honor48 top-left must be transparent", 0, android.graphics.Color.alpha(honor48.getPixel(4, 4)))
            assertEquals("$preset honor48 bottom-right must be transparent", 0, android.graphics.Color.alpha(honor48.getPixel(595, 235)))

            var diff0vs48 = 0
            for (y in 0 until 40) {
                for (x in 0 until 40) {
                    if (custom0.getPixel(x, y) != custom48.getPixel(x, y)) diff0vs48++
                }
            }
            assertTrue("Expected $preset Custom Drawn corner pixels to differ 0dp vs 48dp", diff0vs48 > 0)

            custom0.recycle()
            custom48.recycle()
            honor48.recycle()
        }
    }
}
