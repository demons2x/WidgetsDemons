package com.example.widget

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.io.File

/**
 * Shared FileProvider URI permission helper for static widget bitmaps and
 * legacy disk-cache cleanup after removing widget weather frame animations.
 */
internal object WidgetUriPermissions {

    internal const val LEGACY_WEATHER_ANIM_CACHE_DIR = "weather_anim"

    /**
     * Deletes legacy pre-rendered weather animation frame files written by the
     * removed widget ViewFlipper animator (`filesDir/weather_anim`), leaving
     * active static widget bitmaps (`filesDir/hud_widget_render`), preferences,
     * and weather caches untouched.
     */
    fun cleanupLegacyWeatherAnimCache(context: Context): Boolean {
        return runCatching {
            val legacyDir = File(context.applicationContext.filesDir, LEGACY_WEATHER_ANIM_CACHE_DIR)
            if (legacyDir.exists()) {
                legacyDir.deleteRecursively()
            } else {
                false
            }
        }.getOrDefault(false)
    }

    fun grantLauncherPermissions(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val packages = LinkedHashSet<String>()
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val pm = context.packageManager

        runCatching {
            val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    homeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            for (info in matches) {
                info.activityInfo?.packageName?.let { packages.add(it) }
            }
        }

        packages.add("com.android.systemui")
        packages.add("com.google.android.apps.nexuslauncher")
        packages.add("com.android.launcher3")
        packages.add("com.sec.android.app.launcher")
        packages.add("com.hihonor.android.launcher")
        packages.add("com.hihonor.launcher")
        packages.add("com.huawei.android.launcher")
        packages.add("com.miui.home")
        packages.add("com.oppo.launcher")
        packages.add("com.vivo.launcher")
        packages.add("com.bbk.launcher2")
        packages.add("com.transsion.hilauncher")
        packages.add("com.transsion.XOSLauncher")
        packages.add("com.android.launcher")

        var grantCount = 0
        for (pkg in packages) {
            for (uri in uris) {
                grantCount++
                runCatching {
                    context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }
        WidgetPerfLogger.recordUriGrants(grantCount)
    }
}
