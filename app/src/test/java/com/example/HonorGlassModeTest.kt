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
}
