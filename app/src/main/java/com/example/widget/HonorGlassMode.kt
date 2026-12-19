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

    @Suppress("unused")
    internal fun resetForTests() {
        deviceOverrideForTests = null
        suppressOuterGlassLocal.set(false)
    }
}
