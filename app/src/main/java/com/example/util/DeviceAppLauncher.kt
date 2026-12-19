package com.example.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock

/**
 * Resolves and launches built-in system Clock/Alarm settings and OEM Weather apps
 * cleanly across Pixel/AOSP, Samsung, Xiaomi, OPPO/Realme, OnePlus, Vivo, ASUS, Honor, Huawei, and HTC.
 */
object DeviceAppLauncher {

    private val clockPackages = listOf(
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.android.deskclock",
        "com.coloros.alarmclock",
        "com.oplus.alarmclock",
        "com.oneplus.deskclock",
        "com.vivo.alarmclock",
        "com.bbk.alarmclock",
        "com.android.BBKClock",
        "com.asus.deskclock",
        "com.htc.android.worldclock",
        "com.zui.deskclock",
        "com.lenovo.deskclock",
        "com.sonyericsson.organizer",
        "com.transsion.deskclock",
        "com.miui.clock",
        "com.hihonor.deskclock",
        "com.huawei.deskclock",
        "com.android.alarmclock"
    )

    private val weatherPackages = listOf(
        "com.google.android.apps.weather",
        "com.sec.android.daemonapp",
        "com.miui.weather2",
        "com.coloros.weather2",
        "com.coloros.weather",
        "com.oplus.weather",
        "com.heytap.weather",
        "com.oneplus.weather",
        "com.vivo.weather",
        "com.asus.weathertime",
        "com.htc.Weather",
        "com.huawei.android.totemweather",
        "com.hihonor.android.totemweather",
        "com.sonyericsson.weather",
        "com.sonymobile.weather",
        "com.motorola.timeweatherwidget",
        "com.nothing.weather",
        "com.transsion.weather",
        "com.lge.sizechangable.weather",
        "org.breezyweather",
        "com.accuweather.android",
        "com.weather.Weather"
    )

    fun getClockCandidateIntents(context: Context): List<Intent> {
        val pm = context.packageManager
        val candidates = ArrayList<Intent>()

        addResolvedIntents(
            pm = pm,
            selfPackage = context.packageName,
            baseIntent = Intent(AlarmClock.ACTION_SHOW_ALARMS),
            keepAction = true,
            out = candidates
        )

        for (pkg in clockPackages) {
            val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            candidates.add(launch)
        }

        addResolvedIntents(
            pm = pm,
            selfPackage = context.packageName,
            baseIntent = Intent(AlarmClock.ACTION_SET_ALARM),
            keepAction = true,
            out = candidates
        )

        addResolvedIntents(
            pm = pm,
            selfPackage = context.packageName,
            baseIntent = Intent(AlarmClock.ACTION_SHOW_TIMERS),
            keepAction = true,
            out = candidates
        )

        return candidates
    }

    fun getWeatherCandidateIntents(context: Context): List<Intent> {
        val pm = context.packageManager
        val candidates = ArrayList<Intent>()

        // 1. Standard Android APP_WEATHER category (query without MATCH_DEFAULT_ONLY so OEM apps without CATEGORY_DEFAULT are still found)
        val appWeatherIntent = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_WEATHER")
        addResolvedIntents(
            pm = pm,
            selfPackage = context.packageName,
            baseIntent = appWeatherIntent,
            keepAction = true,
            category = "android.intent.category.APP_WEATHER",
            out = candidates
        )

        val selectorWeather = Intent.makeMainSelectorActivity(
            Intent.ACTION_MAIN,
            "android.intent.category.APP_WEATHER"
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (pm.resolveActivity(selectorWeather, 0) != null) {
            candidates.add(selectorWeather)
        }

        // 2. Direct launcher Intents for Pixel / OEM / built-in Weather apps
        for (pkg in weatherPackages) {
            val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            candidates.add(launch)
        }

        // 3. Google App built-in Weather experience (used on Pixel / Google Play devices without standalone Weather APK)
        val googleWeatherIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("dynact://velour/weather/WeatherActivity")
        ).apply {
            setPackage("com.google.android.googlequicksearchbox")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (pm.resolveActivity(googleWeatherIntent, 0) != null) {
            candidates.add(googleWeatherIntent)
        }

        // 4. Custom weather:// scheme handlers
        addResolvedIntents(
            pm = pm,
            selfPackage = context.packageName,
            baseIntent = Intent(Intent.ACTION_VIEW, Uri.parse("weather://")),
            keepAction = true,
            out = candidates
        )

        // 5. Last-resort Google Weather web search card (for AOSP / clean emulators with no OEM Weather app)
        val webWeather = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=weather")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (pm.resolveActivity(webWeather, PackageManager.MATCH_DEFAULT_ONLY) != null) {
            candidates.add(webWeather)
        }

        return candidates
    }

    fun resolveClockIntent(context: Context): Intent? = getClockCandidateIntents(context).firstOrNull()

    fun resolveWeatherIntent(context: Context): Intent? = getWeatherCandidateIntents(context).firstOrNull()

    fun openClockSettings(context: Context): Boolean {
        return launchFirstWorking(context, getClockCandidateIntents(context))
    }

    fun openWeatherApp(context: Context): Boolean {
        return launchFirstWorking(context, getWeatherCandidateIntents(context))
    }

    private fun launchFirstWorking(context: Context, candidates: List<Intent>): Boolean {
        for (candidate in candidates) {
            val launchIntent = Intent(candidate).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return false
    }

    private fun addResolvedIntents(
        pm: PackageManager,
        selfPackage: String,
        baseIntent: Intent,
        keepAction: Boolean,
        category: String? = null,
        out: MutableList<Intent>
    ) {
        val resolved = runCatching { pm.queryIntentActivities(baseIntent, 0) }.getOrNull().orEmpty()
        for (info in resolved) {
            val ai = info.activityInfo ?: continue
            if (!ai.exported || ai.packageName == selfPackage) continue
            val perm = ai.permission
            if (perm != null && perm != "com.android.alarm.permission.SET_ALARM") continue

            val explicit = Intent(if (keepAction) baseIntent else Intent(Intent.ACTION_MAIN)).apply {
                if (category != null) addCategory(category)
                component = ComponentName(ai.packageName, ai.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            out.add(explicit)
        }
    }
}
