package com.example.widget

import android.content.Context
import android.os.Build
import androidx.annotation.LayoutRes

/**
 * Manages the optional "Chế độ Honor" (Honor Launcher backdrop glass) mode.
 *
 * Stored in SharedPreferences ("honor_launcher_glass", default false) for instant synchronous
 * reads from RemoteViews builders and widget providers without DataStore migration overhead.
 *
 * Takes effect ONLY when:
 *   1. The toggle is enabled by the user, AND
 *   2. [Build.MANUFACTURER] or [Build.BRAND] equals "HONOR" (case-insensitive), AND
 *   3. The caller is rendering a home-screen widget (app-only previews always stay normal).
 *
 * Note: Launcher recognition of `android:tag="card_background_layer=1/0"` is inferred from
 * Widget Pro and has not been verified on physical Honor firmware.
 */
object HonorGlassMode {

    const val PREFS_NAME = "hud_honor_glass_prefs"
    const val KEY_HONOR_LAUNCHER_GLASS = "honor_launcher_glass"
    const val TAG_BACKGROUND_LAYER = "card_background_layer=1"
    const val TAG_CONTENT_LAYER = "card_background_layer=0"

    private val suppressOuterGlassLocal = object : ThreadLocal<Boolean>() {
        override fun initialValue(): Boolean = false
    }

    /**
     * Optional override strictly for JVM/Robolectric tests.
     */
    @Volatile
    internal var deviceOverrideForTests: Boolean? = null

    fun isHonorDevice(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean {
        return manufacturer.equals("HONOR", ignoreCase = true) ||
            brand.equals("HONOR", ignoreCase = true)
    }

    fun isHonorDeviceNow(): Boolean {
        return deviceOverrideForTests ?: isHonorDevice()
    }

    fun isEnabled(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_HONOR_LAUNCHER_GLASS, false)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_HONOR_LAUNCHER_GLASS, enabled).apply()
    }

    fun isActive(context: Context): Boolean {
        return isHonorDeviceNow() && isEnabled(context)
    }

    fun isOuterGlassSuppressed(): Boolean {
        return suppressOuterGlassLocal.get() == true
    }

    fun <T> withOuterGlassSuppressed(suppress: Boolean, block: () -> T): T {
        if (!suppress) return block()
        val prev = suppressOuterGlassLocal.get() ?: false
        suppressOuterGlassLocal.set(true)
        return try {
            block()
        } finally {
            suppressOuterGlassLocal.set(prev)
        }
    }

    /**
     * Resolves the `_hg` layout variant when Honor glass mode is active and NOT app-only.
     * Falls back safely to [normalLayoutRes] if the `_hg` resource does not exist.
     */
    @LayoutRes
    fun resolveLayoutRes(
        context: Context,
        @LayoutRes normalLayoutRes: Int,
        appOnly: Boolean = false
    ): Int {
        if (appOnly || !isActive(context)) return normalLayoutRes
        return runCatching {
            val res = context.resources
            val entryName = res.getResourceEntryName(normalLayoutRes)
            if (entryName.endsWith("_hg")) return normalLayoutRes
            val hgId = res.getIdentifier("${entryName}_hg", "layout", context.packageName)
            if (hgId != 0) hgId else normalLayoutRes
        }.getOrDefault(normalLayoutRes)
    }

    @androidx.annotation.DrawableRes
    fun resolveRootBackgroundRes(cornerRadiusDp: Int): Int {
        return when (com.example.model.WidgetCornerRadius.clampDp(cornerRadiusDp)) {
            0 -> com.example.R.drawable.bg_honor_glass_root_00
            1 -> com.example.R.drawable.bg_honor_glass_root_01
            2 -> com.example.R.drawable.bg_honor_glass_root_02
            3 -> com.example.R.drawable.bg_honor_glass_root_03
            4 -> com.example.R.drawable.bg_honor_glass_root_04
            5 -> com.example.R.drawable.bg_honor_glass_root_05
            6 -> com.example.R.drawable.bg_honor_glass_root_06
            7 -> com.example.R.drawable.bg_honor_glass_root_07
            8 -> com.example.R.drawable.bg_honor_glass_root_08
            9 -> com.example.R.drawable.bg_honor_glass_root_09
            10 -> com.example.R.drawable.bg_honor_glass_root_10
            11 -> com.example.R.drawable.bg_honor_glass_root_11
            12 -> com.example.R.drawable.bg_honor_glass_root_12
            13 -> com.example.R.drawable.bg_honor_glass_root_13
            14 -> com.example.R.drawable.bg_honor_glass_root_14
            15 -> com.example.R.drawable.bg_honor_glass_root_15
            16 -> com.example.R.drawable.bg_honor_glass_root_16
            17 -> com.example.R.drawable.bg_honor_glass_root_17
            18 -> com.example.R.drawable.bg_honor_glass_root_18
            19 -> com.example.R.drawable.bg_honor_glass_root_19
            20 -> com.example.R.drawable.bg_honor_glass_root_20
            21 -> com.example.R.drawable.bg_honor_glass_root_21
            22 -> com.example.R.drawable.bg_honor_glass_root_22
            23 -> com.example.R.drawable.bg_honor_glass_root_23
            24 -> com.example.R.drawable.bg_honor_glass_root_24
            25 -> com.example.R.drawable.bg_honor_glass_root_25
            26 -> com.example.R.drawable.bg_honor_glass_root_26
            27 -> com.example.R.drawable.bg_honor_glass_root_27
            28 -> com.example.R.drawable.bg_honor_glass_root_28
            29 -> com.example.R.drawable.bg_honor_glass_root_29
            30 -> com.example.R.drawable.bg_honor_glass_root_30
            31 -> com.example.R.drawable.bg_honor_glass_root_31
            32 -> com.example.R.drawable.bg_honor_glass_root_32
            33 -> com.example.R.drawable.bg_honor_glass_root_33
            34 -> com.example.R.drawable.bg_honor_glass_root_34
            35 -> com.example.R.drawable.bg_honor_glass_root_35
            36 -> com.example.R.drawable.bg_honor_glass_root_36
            37 -> com.example.R.drawable.bg_honor_glass_root_37
            38 -> com.example.R.drawable.bg_honor_glass_root_38
            39 -> com.example.R.drawable.bg_honor_glass_root_39
            40 -> com.example.R.drawable.bg_honor_glass_root_40
            41 -> com.example.R.drawable.bg_honor_glass_root_41
            42 -> com.example.R.drawable.bg_honor_glass_root_42
            43 -> com.example.R.drawable.bg_honor_glass_root_43
            44 -> com.example.R.drawable.bg_honor_glass_root_44
            45 -> com.example.R.drawable.bg_honor_glass_root_45
            46 -> com.example.R.drawable.bg_honor_glass_root_46
            47 -> com.example.R.drawable.bg_honor_glass_root_47
            48 -> com.example.R.drawable.bg_honor_glass_root_48
            else -> com.example.R.drawable.bg_honor_glass_root
        }
    }

    /**
     * Applies the exact rounded-corner transparent backdrop drawable (`0..48 dp`) to
     * Honor Launcher's `@android:id/background` (`card_background_layer=1`) container.
     * Calling this on both full and partial RemoteViews updates prevents the launcher from
     * reverting to the XML default (`bg_honor_glass_root` = 24 dp) after re-inflation.
     */
    fun applyRootCornerBackground(views: android.widget.RemoteViews, cornerRadiusDp: Int) {
        views.setInt(
            android.R.id.background,
            "setBackgroundResource",
            resolveRootBackgroundRes(cornerRadiusDp)
        )
    }

    @Suppress("unused")
    internal fun resetForTests() {
        deviceOverrideForTests = null
        suppressOuterGlassLocal.set(false)
    }
}
