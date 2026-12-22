package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import com.example.graphics.ConditionalRenderingEngine
import com.example.graphics.StaticGlassRenderer
import com.example.model.HudTelemetryState
import com.example.widget.HonorGlassMode
import com.example.widget.SystemHudWidgetProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HonorGlassModeTest {

    private lateinit var context: Context

    private val widgetLayoutPairs = listOf(
        R.layout.widget_system_hud to R.layout.widget_system_hud_hg,
        R.layout.widget_hex_hud to R.layout.widget_hex_hud_hg,
        R.layout.widget_capsule_hud to R.layout.widget_capsule_hud_hg,
        R.layout.widget_split_hud to R.layout.widget_split_hud_hg,
        R.layout.widget_s_curve_hud to R.layout.widget_s_curve_hud_hg,
        R.layout.widget_ring_grid_hud to R.layout.widget_ring_grid_hud_hg,
        R.layout.widget_bevel_hud to R.layout.widget_bevel_hud_hg,
        R.layout.widget_circuit_arch_hud to R.layout.widget_circuit_arch_hud_hg,
        R.layout.widget_orb_glass_hud to R.layout.widget_orb_glass_hud_hg,
        R.layout.widget_bento_hud to R.layout.widget_bento_hud_hg,
        R.layout.widget_panel_pill_hud to R.layout.widget_panel_pill_hud_hg,
        R.layout.widget_style_simple to R.layout.widget_style_simple_hg
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        HonorGlassMode.resetForTests()
        HonorGlassMode.setEnabled(context, false)
    }

    @After
    fun tearDown() {
        HonorGlassMode.setEnabled(context, false)
        HonorGlassMode.resetForTests()
    }

    @Test
    fun `device check is case-insensitive and defaults to OFF`() {
        assertTrue(HonorGlassMode.isHonorDevice("HONOR", "other"))
        assertTrue(HonorGlassMode.isHonorDevice("honor", "other"))
        assertTrue(HonorGlassMode.isHonorDevice("other", "Honor"))
        assertFalse(HonorGlassMode.isHonorDevice("Google", "google"))
        assertFalse(HonorGlassMode.isHonorDevice("Samsung", "samsung"))
        assertFalse(HonorGlassMode.isEnabled(context))
        assertFalse(HonorGlassMode.isActive(context))
    }

    @Test
    fun `isActive requires both HONOR device and switch enabled`() {
        HonorGlassMode.deviceOverrideForTests = false
        HonorGlassMode.setEnabled(context, true)
        assertFalse(HonorGlassMode.isActive(context))

        HonorGlassMode.deviceOverrideForTests = true
        assertTrue(HonorGlassMode.isActive(context))

        HonorGlassMode.setEnabled(context, false)
        assertFalse(HonorGlassMode.isActive(context))
    }

    @Test
    fun `resolveLayoutRes maps all 12 layouts to _hg when active and falls back safely`() {
        HonorGlassMode.deviceOverrideForTests = true
        HonorGlassMode.setEnabled(context, true)

        for ((normalRes, hgRes) in widgetLayoutPairs) {
            assertEquals(hgRes, HonorGlassMode.resolveLayoutRes(context, normalRes, appOnly = false))
            assertEquals(normalRes, HonorGlassMode.resolveLayoutRes(context, normalRes, appOnly = true))
        }

        // Missing _hg variant falls back safely to the normal layout
        val fallback = HonorGlassMode.resolveLayoutRes(context, android.R.layout.simple_list_item_1)
        assertEquals(android.R.layout.simple_list_item_1, fallback)

        // When disabled, always returns normal layout
        HonorGlassMode.setEnabled(context, false)
        for ((normalRes, _) in widgetLayoutPairs) {
            assertEquals(normalRes, HonorGlassMode.resolveLayoutRes(context, normalRes, appOnly = false))
        }
    }

    @Test
    fun `all 12 _hg layouts inflate with required card_background_layer tags and preserved IDs`() {
        val parent = FrameLayout(context)
        for ((_, hgRes) in widgetLayoutPairs) {
            val views = RemoteViews(context.packageName, hgRes)
            val root = views.apply(context, parent)
            assertEquals(android.R.id.background, root.id)
            assertEquals(HonorGlassMode.TAG_BACKGROUND_LAYER, root.tag)
            assertTrue("clipToOutline must be true for $hgRes", root.clipToOutline)
            assertNotNull("background drawable must exist for $hgRes", root.background)

            val contentId = if (hgRes == R.layout.widget_style_simple_hg) {
                R.id.style_widget_root
            } else {
                R.id.widget_root
            }
            val content = root.findViewById<View>(contentId)
            assertNotNull("Content view $contentId must exist in $hgRes", content)
            assertEquals(HonorGlassMode.TAG_CONTENT_LAYER, content.tag)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `outer faux glass slab is skipped when Honor outer suppression is active`() {
        val bounds = RectF(16f, 16f, 224f, 124f)
        val path = Path().apply { addRoundRect(bounds, 24f, 24f, Path.Direction.CW) }

        val normalBmp = Bitmap.createBitmap(240, 140, Bitmap.Config.ARGB_8888)
        StaticGlassRenderer.drawGlassSlab(
            canvas = Canvas(normalBmp),
            path = path,
            bounds = bounds,
            baseTopColor = Color.rgb(20, 30, 48),
            baseBottomColor = Color.rgb(12, 18, 30),
            opacity = 0.10f,
            isOuterShell = true
        )

        val honorBmp = Bitmap.createBitmap(240, 140, Bitmap.Config.ARGB_8888)
        val innerBmp = Bitmap.createBitmap(240, 140, Bitmap.Config.ARGB_8888)
        HonorGlassMode.withOuterGlassSuppressed(true) {
            StaticGlassRenderer.drawGlassSlab(
                canvas = Canvas(honorBmp),
                path = path,
                bounds = bounds,
                baseTopColor = Color.rgb(20, 30, 48),
                baseBottomColor = Color.rgb(12, 18, 30),
                opacity = 0.10f,
                isOuterShell = true
            )
            StaticGlassRenderer.drawGlassSlab(
                canvas = Canvas(innerBmp),
                path = path,
                bounds = bounds,
                baseTopColor = Color.rgb(20, 30, 48),
                baseBottomColor = Color.rgb(12, 18, 30),
                opacity = 0.10f,
                isOuterShell = false
            )
        }

        // Normal outer slab paints non-transparent pixels; suppressed outer slab stays completely clear
        assertNotEquals(0, normalBmp.getPixel(16, 70))
        assertEquals(0, honorBmp.getPixel(16, 70))
        assertEquals(0, honorBmp.getPixel(120, 70))
        // Inner glass panels remain intact under Honor outer suppression
        assertNotEquals(0, innerBmp.getPixel(16, 70))

        normalBmp.recycle()
        honorBmp.recycle()
        innerBmp.recycle()
    }

    @Test
    fun `snapshot diff detects Honor mode toggle and pin preview stays app-only`() {
        val state = HudTelemetryState(currentTempC = 29, isDay = true, panelOpacity = 0.10f)
        val snapOff = ConditionalRenderingEngine.WidgetStateSnapshot.from(state, 2.4f, honorGlassActive = false)
        val snapOn = ConditionalRenderingEngine.WidgetStateSnapshot.from(state, 2.4f, honorGlassActive = true)
        assertEquals(
            setOf(ConditionalRenderingEngine.StateField.SETTINGS),
            ConditionalRenderingEngine.computeFieldDiff(snapOff, snapOn)
        )

        HonorGlassMode.deviceOverrideForTests = true
        HonorGlassMode.setEnabled(context, true)

        val homeViews = SystemHudWidgetProvider.buildRemoteViews(context, state)
        assertEquals(R.layout.widget_system_hud_hg, homeViews.layoutId)

        val pinPreview = SystemHudWidgetProvider.buildPinPreviewRemoteViews(context, state)
        assertEquals(R.layout.widget_system_hud, pinPreview.layoutId)
    }

    @Test
    fun `Honor RemoteViews root background matches exact corner radius across 0 to 48 dp on apply and reapply`() {
        HonorGlassMode.deviceOverrideForTests = true
        HonorGlassMode.setEnabled(context, true)
        val parent = FrameLayout(context)
        val stops = listOf(0, 1, 4, 12, 24, 36, 48)
        val density = context.resources.displayMetrics.density

        fun assertRootRadius(views: RemoteViews, root: View, expectedDp: Int, label: String) {
            assertEquals("$label root id", android.R.id.background, root.id)
            assertEquals("$label tag", HonorGlassMode.TAG_BACKGROUND_LAYER, root.tag)
            assertTrue("$label clipToOutline", root.clipToOutline)
            val gd = root.background as? android.graphics.drawable.GradientDrawable
            assertNotNull("$label background must be GradientDrawable", gd)
            val expectedPx = expectedDp * density
            assertEquals("$label cornerRadius at ${expectedDp}dp", expectedPx, gd!!.cornerRadius, 0.5f)
            val outline = android.graphics.Outline()
            if (gd.bounds.isEmpty) {
                gd.setBounds(0, 0, 400, 200)
            }
            gd.getOutline(outline)
            if (expectedDp > 0) {
                assertTrue("$label outline radius > 0 at ${expectedDp}dp", outline.radius > 0f)
            } else {
                assertEquals("$label outline radius must be 0 at 0dp", 0f, outline.radius, 0.5f)
            }
            // Prevent unused warning on views
            assertTrue(views.layoutId != 0)
        }

        // Verify fresh inflate across all stops for Combo + HTC Flip
        for (dp in stops) {
            val state = HudTelemetryState(
                currentTempC = 28,
                isDay = true,
                customization = com.example.model.WidgetCustomizationConfig(widgetCornerRadiusDp = dp)
            )
            val comboViews = SystemHudWidgetProvider.buildRemoteViews(context, state)
            assertEquals(R.layout.widget_system_hud_hg, comboViews.layoutId)
            assertRootRadius(comboViews, comboViews.apply(context, parent), dp, "COMBO_5X2")

            val htcViews = com.example.widget.WidgetCoordinator.buildPresetRemoteViews(
                appContext = context,
                providerClass = com.example.widget.HtcFlipWidgetProvider::class.java,
                preset = com.example.model.WidgetPresetStyle.HTC_FLIP,
                state = state,
                targetAspect = 2.05f,
                renderedUri = null
            )
            assertEquals(R.layout.widget_style_simple_hg, htcViews.layoutId)
            assertRootRadius(htcViews, htcViews.apply(context, parent), dp, "HTC_FLIP")
        }

        // Verify reapply transitions: 24 -> 0 -> 48 -> 12 -> 24 without leaving stale radius
        val sequence = listOf(24, 0, 48, 12, 24)
        val initial = SystemHudWidgetProvider.buildRemoteViews(
            context,
            HudTelemetryState(customization = com.example.model.WidgetCustomizationConfig(widgetCornerRadiusDp = sequence.first()))
        )
        val reusedRoot = initial.apply(context, parent)
        for (dp in sequence) {
            val updated = SystemHudWidgetProvider.buildRemoteViews(
                context,
                HudTelemetryState(customization = com.example.model.WidgetCustomizationConfig(widgetCornerRadiusDp = dp))
            )
            updated.reapply(context, reusedRoot)
            assertRootRadius(updated, reusedRoot, dp, "REAPPLY")
        }
    }

    @Test
    fun `Honor raw _hg XML defaults to 0dp and partial RemoteViews override to configured radius`() {
        val parent = FrameLayout(context)
        val density = context.resources.displayMetrics.density

        // Inflate raw _hg XML (defaults to 0dp square so launcher never locks at a hardcoded 24dp)
        val initial = RemoteViews(context.packageName, R.layout.widget_system_hud_hg)
        val root = initial.apply(context, parent)
        val initialGd = root.background as android.graphics.drawable.GradientDrawable
        assertEquals(0f, initialGd.cornerRadius, 0.5f)
        initialGd.setBounds(0, 0, 400, 200)
        val outline = android.graphics.Outline()
        initialGd.getOutline(outline)
        assertEquals(0f, outline.radius, 0.5f)

        // Apply partial RemoteViews carrying only applyRootCornerBackground(48)
        val partial48 = RemoteViews(context.packageName, R.layout.widget_system_hud_hg).apply {
            HonorGlassMode.applyRootCornerBackground(this, 48)
        }
        partial48.reapply(context, root)
        assertEquals(48f * density, (root.background as android.graphics.drawable.GradientDrawable).cornerRadius, 0.5f)

        // Partial override to 24dp
        val partial24 = RemoteViews(context.packageName, R.layout.widget_system_hud_hg).apply {
            HonorGlassMode.applyRootCornerBackground(this, 24)
        }
        partial24.reapply(context, root)
        assertEquals(24f * density, (root.background as android.graphics.drawable.GradientDrawable).cornerRadius, 0.5f)

        // Partial override back to 0dp
        val partial0 = RemoteViews(context.packageName, R.layout.widget_system_hud_hg).apply {
            HonorGlassMode.applyRootCornerBackground(this, 0)
        }
        partial0.reapply(context, root)
        assertEquals(0f, (root.background as android.graphics.drawable.GradientDrawable).cornerRadius, 0.5f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `all 11 Combo providers apply Honor root corner radius consistently`() {
        HonorGlassMode.deviceOverrideForTests = true
        HonorGlassMode.setEnabled(context, true)
        val parent = FrameLayout(context)
        val density = context.resources.displayMetrics.density
        val state = HudTelemetryState(
            currentTempC = 30,
            isDay = true,
            customization = com.example.model.WidgetCustomizationConfig(widgetCornerRadiusDp = 36)
        )
        val allComboViews = listOf(
            "COMBO" to SystemHudWidgetProvider.buildRemoteViews(context, state),
            "HEX" to com.example.widget.HexHudWidgetProvider.buildRemoteViews(context, state),
            "CAPSULE" to com.example.widget.CapsuleHudWidgetProvider.buildRemoteViews(context, state),
            "SPLIT" to com.example.widget.SplitHudWidgetProvider.buildRemoteViews(context, state),
            "SCURVE" to com.example.widget.SCurveHudWidgetProvider.buildRemoteViews(context, state),
            "RING_GRID" to com.example.widget.RingGridHudWidgetProvider.buildRemoteViews(context, state),
            "BEVEL" to com.example.widget.BevelHudWidgetProvider.buildRemoteViews(context, state),
            "CIRCUIT_ARCH" to com.example.widget.CircuitArchHudWidgetProvider.buildRemoteViews(context, state),
            "ORB_GLASS" to com.example.widget.OrbGlassHudWidgetProvider.buildRemoteViews(context, state),
            "BENTO" to com.example.widget.BentoHudWidgetProvider.buildRemoteViews(context, state),
            "PANEL_PILL" to com.example.widget.PanelPillHudWidgetProvider.buildRemoteViews(context, state)
        )
        for ((name, views) in allComboViews) {
            val root = views.apply(context, parent)
            val gd = root.background as android.graphics.drawable.GradientDrawable
            assertEquals("$name cornerRadius", 36f * density, gd.cornerRadius, 0.5f)
            assertTrue("$name clipToOutline", root.clipToOutline)
        }
    }

    @Test
    fun `switching between Custom Drawn and Honor Glass preserves configured corner radius`() {
        HonorGlassMode.deviceOverrideForTests = true
        val parent = FrameLayout(context)
        val density = context.resources.displayMetrics.density
        val state = HudTelemetryState(
            currentTempC = 29,
            isDay = true,
            customization = com.example.model.WidgetCustomizationConfig(widgetCornerRadiusDp = 12)
        )

        HonorGlassMode.setEnabled(context, false)
        val customViews = SystemHudWidgetProvider.buildRemoteViews(context, state)
        assertEquals(R.layout.widget_system_hud, customViews.layoutId)

        HonorGlassMode.setEnabled(context, true)
        val honorViews = SystemHudWidgetProvider.buildRemoteViews(context, state)
        assertEquals(R.layout.widget_system_hud_hg, honorViews.layoutId)
        val honorRoot = honorViews.apply(context, parent)
        assertEquals(12f * density, (honorRoot.background as android.graphics.drawable.GradientDrawable).cornerRadius, 0.5f)

        HonorGlassMode.setEnabled(context, false)
        val restoredViews = SystemHudWidgetProvider.buildRemoteViews(context, state)
        assertEquals(R.layout.widget_system_hud, restoredViews.layoutId)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `Honor outer glass suppression clips foreground content strictly inside 48dp outer corner arc`() {
        val presets = listOf(
            com.example.model.WidgetPresetStyle.COMBO_5X2,
            com.example.model.WidgetPresetStyle.CAPSULE_GLASS_5X2,
            com.example.model.WidgetPresetStyle.RING_GRID_GLASS_5X2,
            com.example.model.WidgetPresetStyle.BEVEL_GLASS_5X2,
            com.example.model.WidgetPresetStyle.SPLIT_GLASS_5X2,
            com.example.model.WidgetPresetStyle.PANEL_PILL_GLASS_5X2,
            com.example.model.WidgetPresetStyle.HTC_FLIP
        )
        val state48 = HudTelemetryState(
            currentTempC = 28,
            isDay = true,
            panelOpacity = 0.25f,
            customization = com.example.model.WidgetCustomizationConfig(widgetCornerRadiusDp = 48)
        )

        for (preset in presets) {
            val bmp = HonorGlassMode.withOuterGlassSuppressed(true) {
                com.example.widget.PresetWidgetRenderer.renderPresetBitmap(context, state48, preset, 600, 240)
            }
            // Extreme corner pixels far outside the 48dp rounded arc must stay completely transparent
            assertEquals("$preset top-left corner alpha must be 0 in Honor mode", 0, Color.alpha(bmp.getPixel(4, 4)))
            assertEquals("$preset top-right corner alpha must be 0 in Honor mode", 0, Color.alpha(bmp.getPixel(595, 4)))
            assertEquals("$preset bottom-left corner alpha must be 0 in Honor mode", 0, Color.alpha(bmp.getPixel(4, 235)))
            assertEquals("$preset bottom-right corner alpha must be 0 in Honor mode", 0, Color.alpha(bmp.getPixel(595, 235)))
            bmp.recycle()
        }
    }
}
