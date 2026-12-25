package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.example.graphics.StaticGlassRenderer
import com.example.model.HudTelemetryState
import com.example.model.WeatherEffectType
import com.example.model.WidgetCustomizationConfig
import com.example.model.WidgetPresetStyle
import com.example.widget.HonorGlassMode
import com.example.widget.PanelPillHudWidgetProvider
import com.example.widget.PanelPillNativeTelemetry
import com.example.widget.PresetWidgetRenderer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetVisualGuardsTest {

    @get:Rule
    val workManagerRule = WorkManagerTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        HonorGlassMode.resetForTests()
        HonorGlassMode.setEnabled(context, false)
        PanelPillNativeTelemetry.clearAll()
    }

    @Test
    fun cornerRadius_all49PanelPillShellDrawables_resolveDistinctlyAndApplyInNormalModeOnly() {
        val resIds = (0..48).map { dp -> PanelPillNativeTelemetry.resolveShellBackgroundRes(dp) }
        assertEquals("Must have 49 distinct shell drawables (0..48dp)", 49, resIds.distinct().size)
        for (dp in 0..48) {
            val id = resIds[dp]
            assertNotEquals("Shell drawable missing for ${dp}dp", 0, id)
            val drawable = ContextCompat.getDrawable(context, id) as? GradientDrawable
            assertNotNull("Expected GradientDrawable for ${dp}dp", drawable)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val expectedPx = dp * context.resources.displayMetrics.density
                assertEquals(
                    "Corner radius mismatch on bg_widget_pill_shell_${"%02d".format(dp)}",
                    expectedPx,
                    drawable!!.cornerRadius,
                    0.5f
                )
            }
        }

        // Verify full update applies exact 0, 24, 48dp shell background in normal mode
        HonorGlassMode.deviceOverrideForTests = false
        HonorGlassMode.setEnabled(context, false)
        val base = sampleState()
        for (dp in listOf(0, 24, 48)) {
            val state = base.copy(customization = base.customization.copy(widgetCornerRadiusDp = dp))
            val rv = PanelPillHudWidgetProvider.host.buildRemoteViews(
                context = context,
                state = state,
                targetAspect = 2.45f,
                widgetWidthDp = 360f,
                widgetHeightDp = 148f,
                appWidgetId = 900 + dp
            )
            val host = FrameLayout(context)
            val inflated = rv.apply(context, host)
            val root = inflated.findViewById<View>(R.id.widget_root)
            val bg = root.background as? GradientDrawable
            assertNotNull("Expected GradientDrawable background on widget_root for ${dp}dp", bg)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                assertEquals(
                    "Inflated widget_root corner radius must match ${dp}dp in normal mode",
                    dp * context.resources.displayMetrics.density,
                    bg!!.cornerRadius,
                    0.5f
                )
            }
        }

        // Verify partial diff updates widget_root when corner radius changes in normal mode
        PanelPillNativeTelemetry.clearAll()
        val state24 = base.copy(customization = base.customization.copy(widgetCornerRadiusDp = 24))
        val state48 = base.copy(customization = base.customization.copy(widgetCornerRadiusDp = 48))
        val rvInitial = PanelPillHudWidgetProvider.host.buildRemoteViews(
            context = context,
            state = state24,
            appWidgetId = 777
        )
        rvInitial.apply(context, FrameLayout(context))
        val diff = PanelPillNativeTelemetry.buildNativePartialDiff(
            packageName = context.packageName,
            layoutResId = R.layout.widget_panel_pill_hud,
            appWidgetId = 777,
            state = state48
        )
        assertNotNull("Corner radius change must emit partial diff", diff.views)
        assertTrue(
            "Partial diff must update R.id.widget_root on corner radius change",
            diff.changedViewIdsForTests.contains(R.id.widget_root)
        )

        // Verify Honor mode is untouched (no bg_widget_pill_shell_* applied to widget_root)
        HonorGlassMode.deviceOverrideForTests = true
        HonorGlassMode.setEnabled(context, true)
        val hgDiff = PanelPillNativeTelemetry.buildNativePartialDiff(
            packageName = context.packageName,
            layoutResId = R.layout.widget_panel_pill_hud_hg,
            appWidgetId = 777,
            state = state24
        )
        assertTrue(
            "Honor mode partial diff must NOT touch R.id.widget_root shell drawable",
            !hgDiff.changedViewIdsForTests.contains(R.id.widget_root)
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun cornerRadius_all12Widgets_differAt0_24_and48dp() {
        val base = sampleState()
        val w = 640
        val h = 260
        for (preset in WidgetPresetStyle.entries) {
            val b0 = PresetWidgetRenderer.renderPresetBitmap(
                context,
                base.copy(customization = base.customization.copy(widgetCornerRadiusDp = 0)),
                preset, w, h
            )
            val b24 = PresetWidgetRenderer.renderPresetBitmap(
                context,
                base.copy(customization = base.customization.copy(widgetCornerRadiusDp = 24)),
                preset, w, h
            )
            val b48 = PresetWidgetRenderer.renderPresetBitmap(
                context,
                base.copy(customization = base.customization.copy(widgetCornerRadiusDp = 48)),
                preset, w, h
            )

            val diff0vs24 = when (preset) {
                WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> countDiffCornerPixels(inflatePanelPillRoot(0, w, h), inflatePanelPillRoot(24, w, h), 80)
                WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> countDiffOrbShoulderPixels(b0, b24)
                else -> countDiffCornerPixels(b0, b24, 80)
            }
            val diff24vs48 = when (preset) {
                WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> countDiffCornerPixels(inflatePanelPillRoot(24, w, h), inflatePanelPillRoot(48, w, h), 80)
                WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> countDiffOrbShoulderPixels(b24, b48)
                else -> countDiffCornerPixels(b24, b48, 80)
            }
            val diff0vs48 = when (preset) {
                WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> countDiffCornerPixels(inflatePanelPillRoot(0, w, h), inflatePanelPillRoot(48, w, h), 80)
                WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> countDiffOrbShoulderPixels(b0, b48)
                else -> countDiffCornerPixels(b0, b48, 80)
            }

            assertTrue("$preset corner must differ 0dp vs 24dp (diff=$diff0vs24)", diff0vs24 > 0)
            assertTrue("$preset corner must differ 24dp vs 48dp (diff=$diff24vs48)", diff24vs48 > 0)
            assertTrue("$preset corner must differ 0dp vs 48dp (diff=$diff0vs48)", diff0vs48 > 0)

            b0.recycle()
            b24.recycle()
            b48.recycle()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun locationIconColor_isGreen22C55E_acrossSharedConstantXmlAndAll12Widgets() {
        val expected = 0xFF22C55E.toInt()
        assertEquals(expected, StaticGlassRenderer.Tokens.LOCATION_PIN_COLOR_ARGB)
        assertEquals(expected, ContextCompat.getColor(context, R.color.widget_location_pin_green))

        // Verify XML vector icon renders #22C55E pixels (used by both normal and *_hg Panel Pill layouts)
        val pinDrawable = requireNotNull(ContextCompat.getDrawable(context, R.drawable.ic_widget_pill_location))
        val pinBmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        val pinCanvas = Canvas(pinBmp)
        pinDrawable.setBounds(0, 0, 48, 48)
        pinDrawable.draw(pinCanvas)
        assertTrue(
            "ic_widget_pill_location must render #22C55E green pixels",
            countMatchingColorPixels(pinBmp, expected, tolerance = 16) > 50
        )
        pinBmp.recycle()

        // Verify both Panel Pill normal & *_hg layouts reference ic_widget_pill_location on hud_date_pin_icon
        for (layoutRes in listOf(R.layout.widget_panel_pill_hud, R.layout.widget_panel_pill_hud_hg)) {
            val view = android.view.LayoutInflater.from(context).inflate(layoutRes, FrameLayout(context), false)
            val icon = view.findViewById<ImageView>(R.id.hud_date_pin_icon)
            assertNotNull("hud_date_pin_icon missing in $layoutRes", icon)
            val iconBmp = Bitmap.createBitmap(36, 36, Bitmap.Config.ARGB_8888)
            val iconCanvas = Canvas(iconBmp)
            icon.drawable.setBounds(0, 0, 36, 36)
            icon.drawable.draw(iconCanvas)
            assertTrue(
                "Layout $layoutRes location icon must render #22C55E green pixels",
                countMatchingColorPixels(iconBmp, expected, tolerance = 16) > 20
            )
            iconBmp.recycle()
        }

        // Verify all 12 widget renderers emit #22C55E green pin pixels (normal + outer-glass-suppressed)
        val state = sampleState()
        for (preset in WidgetPresetStyle.entries) {
            val normalBmp = PresetWidgetRenderer.renderPresetBitmap(context, state, preset, 960, 380)
            val normalMatches = countMatchingColorPixels(normalBmp, expected, tolerance = 28)
            assertTrue(
                "$preset (normal) must render #22C55E location pin pixels (found=$normalMatches)",
                normalMatches > 0
            )
            normalBmp.recycle()

            val honorBmp = HonorGlassMode.withOuterGlassSuppressed(true) {
                PresetWidgetRenderer.renderPresetBitmap(context, state, preset, 960, 380)
            }
            val honorMatches = countMatchingColorPixels(honorBmp, expected, tolerance = 28)
            assertTrue(
                "$preset (*_hg / suppressed) must render #22C55E location pin pixels (found=$honorMatches)",
                honorMatches > 0
            )
            honorBmp.recycle()
        }
    }

    @Test
    fun borderOpacity_staysAtOrBelowHalfOfOriginalLimits_inCodeAndXml() {
        // StaticGlassRenderer tokens (half of original values)
        assertTrue("OUTER_DARK_CONTOUR_ALPHA must be <= 38", StaticGlassRenderer.Tokens.OUTER_DARK_CONTOUR_ALPHA <= 38)
        assertTrue("INNER_DARK_CONTOUR_ALPHA must be <= 22", StaticGlassRenderer.Tokens.INNER_DARK_CONTOUR_ALPHA <= 22)
        assertTrue("OUTER_INNER_RIDGE_ALPHAS max must be <= 102", StaticGlassRenderer.Tokens.OUTER_INNER_RIDGE_ALPHAS.max() <= 102)
        assertTrue("INNER_INNER_RIDGE_ALPHAS max must be <= 80", StaticGlassRenderer.Tokens.INNER_INNER_RIDGE_ALPHAS.max() <= 80)
        assertTrue("OUTER_SPECULAR_RIM_ALPHAS max must be <= 112", StaticGlassRenderer.Tokens.OUTER_SPECULAR_RIM_ALPHAS.max() <= 112)
        assertTrue("INNER_SPECULAR_RIM_ALPHAS max must be <= 91", StaticGlassRenderer.Tokens.INNER_SPECULAR_RIM_ALPHAS.max() <= 91)
        assertTrue("TILE_SPECULAR_RIM_ALPHAS max must be <= 91", StaticGlassRenderer.Tokens.TILE_SPECULAR_RIM_ALPHAS.max() <= 91)

        // Panel Pill XML drawables (shell + inner cards + refresh capsule)
        val drawableDir = listOf(
            File("src/main/res/drawable"),
            File("app/src/main/res/drawable")
        ).firstOrNull { it.isDirectory }
        assertNotNull("Could not locate res/drawable directory", drawableDir)

        val checkedFiles = mutableListOf(
            "bg_widget_pill_shell.xml",
            "bg_widget_pill_weather_card.xml",
            "bg_widget_pill_card_battery.xml",
            "bg_widget_pill_card_temp.xml",
            "bg_widget_pill_card_ram.xml",
            "bg_widget_pill_card_storage.xml",
            "bg_widget_pill_refresh.xml"
        )
        for (dp in 0..48) {
            checkedFiles.add("bg_widget_pill_shell_${"%02d".format(dp)}.xml")
        }

        val factory = DocumentBuilderFactory.newInstance()
        for (fileName in checkedFiles) {
            val file = File(drawableDir!!, fileName)
            assertTrue("Missing drawable file: $fileName", file.isFile)
            val doc = factory.newDocumentBuilder().parse(file)
            val strokes = doc.getElementsByTagName("stroke")
            assertTrue("Expected <stroke> in $fileName", strokes.length > 0)
            for (i in 0 until strokes.length) {
                val colorAttr = strokes.item(i).attributes
                    ?.getNamedItem("android:color")?.nodeValue
                    ?: continue
                val parsed = Color.parseColor(colorAttr)
                val alpha = Color.alpha(parsed)
                assertTrue(
                    "Border stroke alpha in $fileName ($colorAttr, alpha=$alpha) exceeds softened limit 60",
                    alpha <= 60
                )
            }
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun exportAfterPreviewImages() {
        val outDir = File("build/reports/before_after").apply { mkdirs() }
        HonorGlassMode.deviceOverrideForTests = false
        HonorGlassMode.setEnabled(context, false)

        val radiusStops = listOf(0, 24, 48)
        val renderedStops = radiusStops.map { dp ->
            val bmp = renderPanelPillComposite(dp = dp, wPx = 1080, hPx = 444)
            savePng(bmp, File(outDir, "panel_pill_after_${dp}dp.png"))
            dp to bmp
        }

        // Side-by-side 0 / 24 / 48dp strip
        val strip = Bitmap.createBitmap(1080, 3 * 468, Bitmap.Config.ARGB_8888)
        val sc = Canvas(strip)
        drawBackdrop(sc, strip.width, strip.height)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f
            isFakeBoldText = true
        }
        renderedStops.forEachIndexed { idx, (dp, bmp) ->
            val yOff = idx * 468f
            sc.drawBitmap(bmp, 0f, yOff + 24f, null)
            sc.drawText("PANEL_PILL_GLASS_5X2  •  cornerRadius = ${dp}dp", 24f, yOff + 22f, labelPaint)
            bmp.recycle()
        }
        savePng(strip, File(outDir, "panel_pill_radius_strip.png"))
        strip.recycle()

        // 12-widget contact sheet showing softer borders + #22C55E green pins
        val presets = WidgetPresetStyle.entries
        val cellW = 640
        val cellH = 260
        val cols = 2
        val rows = (presets.size + 1) / 2
        val sheet = Bitmap.createBitmap(cols * (cellW + 24) + 24, rows * (cellH + 44) + 24, Bitmap.Config.ARGB_8888)
        val shc = Canvas(sheet)
        drawBackdrop(shc, sheet.width, sheet.height)
        val state = sampleState()
        presets.forEachIndexed { index, preset ->
            val col = index % cols
            val row = index / cols
            val x = 24f + col * (cellW + 24)
            val y = 24f + row * (cellH + 44)
            shc.drawText(preset.name, x + 8f, y + 22f, labelPaint.apply { textSize = 20f })
            val bmp = if (preset == WidgetPresetStyle.PANEL_PILL_GLASS_5X2) {
                val full = renderPanelPillComposite(dp = 24, wPx = 1080, hPx = 444)
                Bitmap.createScaledBitmap(full, cellW, cellH, true).also { full.recycle() }
            } else {
                PresetWidgetRenderer.renderPresetBitmap(context, state, preset, cellW, cellH)
            }
            shc.drawBitmap(bmp, x, y + 30f, null)
            bmp.recycle()
        }
        savePng(sheet, File(outDir, "all_12_widgets_after_sheet.png"))
        sheet.recycle()
    }

    private fun inflatePanelPillRoot(dp: Int, wPx: Int, hPx: Int): Bitmap {
        val state = sampleState().copy(customization = sampleState().customization.copy(widgetCornerRadiusDp = dp))
        val rv = PanelPillHudWidgetProvider.host.buildRemoteViews(
            context = context,
            state = state,
            targetAspect = wPx.toFloat() / hPx.toFloat(),
            widgetWidthDp = wPx / context.resources.displayMetrics.density,
            widgetHeightDp = hPx / context.resources.displayMetrics.density,
            appWidgetId = 500 + dp
        )
        val host = FrameLayout(context)
        val inflated = rv.apply(context, host)
        inflated.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY)
        )
        inflated.layout(0, 0, wPx, hPx)
        val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        inflated.draw(Canvas(bmp))
        return bmp
    }

    private fun renderPanelPillComposite(dp: Int, wPx: Int, hPx: Int): Bitmap {
        val out = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        drawBackdrop(c, wPx, hPx)
        val pad = 16
        val widgetBmp = inflatePanelPillRoot(dp, wPx - pad * 2, hPx - pad * 2)
        c.drawBitmap(widgetBmp, pad.toFloat(), pad.toFloat(), null)
        widgetBmp.recycle()
        return out
    }

    private fun drawBackdrop(canvas: Canvas, w: Int, h: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(
                    Color.rgb(18, 28, 52),
                    Color.rgb(42, 62, 92),
                    Color.rgb(92, 68, 58)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }

    private fun savePng(bmp: Bitmap, file: File) {
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun countDiffCornerPixels(a: Bitmap, b: Bitmap, cornerSize: Int): Int {
        var diff = 0
        val cs = cornerSize.coerceAtMost(minOf(a.width, a.height) / 2)
        for (y in 0 until cs) {
            for (x in 0 until cs) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
                val rx = a.width - 1 - x
                val ry = a.height - 1 - y
                if (a.getPixel(rx, ry) != b.getPixel(rx, ry)) diff++
            }
        }
        return diff
    }

    private fun countDiffOrbShoulderPixels(a: Bitmap, b: Bitmap): Int {
        var diff = 0
        val xStart = (a.width * 0.25f).toInt()
        val xEnd = (a.width * 0.75f).toInt()
        val bandH = (a.height * 0.30f).toInt()
        for (y in 0 until bandH) {
            for (x in xStart until xEnd) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
                val by = a.height - 1 - y
                if (a.getPixel(x, by) != b.getPixel(x, by)) diff++
            }
        }
        return diff
    }

    private fun countMatchingColorPixels(bmp: Bitmap, target: Int, tolerance: Int): Int {
        val tr = Color.red(target)
        val tg = Color.green(target)
        val tb = Color.blue(target)
        var count = 0
        for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                val p = bmp.getPixel(x, y)
                if (Color.alpha(p) < 120) continue
                if (abs(Color.red(p) - tr) <= tolerance &&
                    abs(Color.green(p) - tg) <= tolerance &&
                    abs(Color.blue(p) - tb) <= tolerance
                ) {
                    count++
                }
            }
        }
        return count
    }

    private fun sampleState(): HudTelemetryState = HudTelemetryState(
        hourText = "16",
        minuteText = "23",
        gregorianDateText = "Thứ Năm, 24 tháng 12",
        lunarDateText = "Âm lịch 16 tháng 11",
        locationName = "Tân An - Cần Thơ",
        currentTempC = 31,
        highTempC = 31,
        lowTempC = 27,
        humidityPercent = 62,
        windSpeedKmh = 14f,
        uvIndex = 3f,
        weatherCode = 2,
        weatherConditionLabel = "Mây rải rác",
        weatherEffect = WeatherEffectType.PARTLY_CLOUDY,
        isDay = true,
        batteryPercent = 68,
        batteryTempC = 36.0f,
        ramUsedPercent = 60,
        ramUsedGb = 9.0f,
        ramTotalGb = 14.9f,
        storageUsedPercent = 22,
        storageUsedGb = 100.0f,
        storageTotalGb = 448.0f,
        panelOpacity = 0.25f,
        customization = WidgetCustomizationConfig(
            showWeatherSection = true,
            showLunarDate = true,
            widgetCornerRadiusDp = 24
        )
    )
}
