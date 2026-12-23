package com.example.widget

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.graphics.LightweightAnimationEngine
import com.example.graphics.PreRenderedAssetEngine
import com.example.model.HudTelemetryState
import com.example.model.WidgetPresetStyle
import com.example.weather.WeatherIcons
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Generates, disk-caches, and shares 12 transparent WebP weather animation frames
 * via [FileProvider] for the Home Screen AppWidget's [android.widget.ViewFlipper]
 * ONLY when widget animation is explicitly enabled and allowed by [WidgetAnimationPolicy].
 *
 * Caching by (style, weatherEffect, isDay, sceneBucket, resolution) avoids frame generation on
 * routine updates while keeping Binder IPC payloads < 8 KB and decoded memory strictly <= 7 MB.
 */
object WidgetWeatherAnimator {

    const val FRAME_COUNT = 12
    const val MAX_DECODED_ANIM_BYTES = 7L * 1024L * 1024L
    private const val ANIM_ROOT_DIR = "weather_anim"
    private const val CACHE_VERSION = "v39"
    private const val DEFAULT_WIDGET_ASPECT = 2.45f

    private val genLock = Any()
    private val grantedCacheKeys = ConcurrentHashMap.newKeySet<String>()

    data class FrameResolution(val width: Int, val height: Int)

    fun estimateDecodedMemoryBytes(
        resolution: FrameResolution,
        frameCount: Int = FRAME_COUNT
    ): Long {
        return resolution.width.toLong() * resolution.height.toLong() * 4L * frameCount.toLong()
    }

    fun resolveFrameResolution(context: Context, targetAspect: Float = DEFAULT_WIDGET_ASPECT): FrameResolution {
        val dm = context.resources.displayMetrics
        return resolveFrameResolutionForMetrics(
            screenWidthPixels = dm.widthPixels,
            screenHeightPixels = dm.heightPixels,
            targetAspect = targetAspect
        )
    }

    fun resolveFrameResolutionForMetrics(
        screenWidthPixels: Int,
        screenHeightPixels: Int,
        targetAspect: Float = DEFAULT_WIDGET_ASPECT
    ): FrameResolution {
        val w = screenWidthPixels.coerceAtLeast(480).toLong()
        val h = screenHeightPixels.coerceAtLeast(800).toLong()
        val screenCapBytes = 6L * w * h
        val clampedAspect = targetAspect.coerceIn(1.55f, 2.95f)
        // <= 25% resolution cap vs legacy (260 -> 216, ~16.9% reduction) keeps weather icons crisp
        // while keeping 24 ARGB_8888 frames strictly <= 13 MB (~10.5 MB typical).
        var baseHeight = when {
            screenCapBytes >= 16_000_000L -> 216
            screenCapBytes >= 10_500_000L -> 198
            screenCapBytes >= 6_500_000L -> 182
            else -> 166
        }
        var frameWidth = (baseHeight * clampedAspect).toInt().coerceIn(360, 560)
        val maxFramePixels = MAX_DECODED_ANIM_BYTES / (4L * FRAME_COUNT.toLong())
        if (frameWidth.toLong() * baseHeight.toLong() > maxFramePixels) {
            val scaleDown = kotlin.math.sqrt(
                maxFramePixels.toDouble() / (frameWidth.toDouble() * baseHeight.toDouble())
            )
            baseHeight = (baseHeight * scaleDown).toInt().coerceAtLeast(150)
            frameWidth = (baseHeight * clampedAspect).toInt().coerceIn(320, 560)
        }
        return FrameResolution(frameWidth, baseHeight)
    }

    private fun stylePrefix(preset: WidgetPresetStyle): String {
        return "${CACHE_VERSION}_${preset.name.lowercase()}"
    }

    private fun buildCacheKey(
        context: Context,
        state: HudTelemetryState,
        res: FrameResolution,
        preset: WidgetPresetStyle
    ): String {
        val bucket = when (preset) {
            WidgetPresetStyle.HEX_GLASS_5X2 ->
                HexHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.CAPSULE_GLASS_5X2 ->
                CapsuleHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.SPLIT_GLASS_5X2 ->
                SplitHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.S_CURVE_GLASS_5X2 ->
                SCurveHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.RING_GRID_GLASS_5X2 ->
                RingGridHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.BEVEL_GLASS_5X2 ->
                BevelHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 ->
                CircuitArchHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 ->
                OrbGlassHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.BENTO_GLASS_5X2 ->
                BentoHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            WidgetPresetStyle.PANEL_PILL_GLASS_5X2 ->
                PanelPillHudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
            else ->
                HudWidgetRenderer.computeSceneBucket(context, state, res.width, res.height)
        }
        val dayTag = if (state.isDay) "day" else "night"
        val wxIconNum = WeatherIcons.iconNumber(state.weatherCode, state.isDay)
        return "${stylePrefix(preset)}_${state.weatherEffect.name.lowercase()}_wx${wxIconNum}_${dayTag}_${bucket}_${res.width}x${res.height}"
    }

    fun getCachedFrameUrisIfReady(
        context: Context,
        state: HudTelemetryState,
        targetAspect: Float = DEFAULT_WIDGET_ASPECT,
        preset: WidgetPresetStyle = WidgetPresetStyle.COMBO_5X2
    ): List<Uri>? {
        val appContext = context.applicationContext
        val res = resolveFrameResolution(appContext, targetAspect)
        val key = buildCacheKey(appContext, state, res, preset)
        val dir = File(File(appContext.filesDir, ANIM_ROOT_DIR), key)
        if (!dir.isDirectory) return null

        val files = ArrayList<File>(FRAME_COUNT)
        for (i in 0 until FRAME_COUNT) {
            val f = File(dir, frameFileName(i))
            if (!f.exists() || f.length() <= 0L) return null
            files.add(f)
        }

        val uris = toProviderUris(appContext, files) ?: return null
        if (!grantedCacheKeys.contains(key)) {
            grantLauncherPermissions(appContext, uris)
            if (grantedCacheKeys.size > 32) grantedCacheKeys.clear()
            grantedCacheKeys.add(key)
        }
        return uris
    }

    fun ensureFramesReady(
        context: Context,
        state: HudTelemetryState,
        targetAspect: Float = DEFAULT_WIDGET_ASPECT,
        preset: WidgetPresetStyle = WidgetPresetStyle.COMBO_5X2
    ): Pair<List<Uri>?, Boolean> {
        getCachedFrameUrisIfReady(context, state, targetAspect, preset)?.let { return it to false }

        val appContext = context.applicationContext
        val res = resolveFrameResolution(appContext, targetAspect)
        val key = buildCacheKey(appContext, state, res, preset)
        val currentStylePrefix = "${stylePrefix(preset)}_"

        synchronized(genLock) {
            getCachedFrameUrisIfReady(appContext, state, targetAspect, preset)?.let { return it to false }

            val rootDir = File(appContext.filesDir, ANIM_ROOT_DIR).apply { mkdirs() }
            rootDir.listFiles()?.forEach { child ->
                if (child.isDirectory && !child.name.startsWith("${CACHE_VERSION}_") && !child.name.contains("_tmp_")) {
                    child.deleteRecursively()
                }
            }
            val targetDir = File(rootDir, key)
            val tempDir = File(rootDir, "${key}_tmp_${System.nanoTime()}")
            tempDir.mkdirs()

            val generatedSuccess = runCatching {
                for (i in 0 until FRAME_COUNT) {
                    val progress = LightweightAnimationEngine.discreteFrameProgress(i, FRAME_COUNT)
                    val renderStartNs = System.nanoTime()
                    val frameBmp = when (preset) {
                        WidgetPresetStyle.HEX_GLASS_5X2 -> HexHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.CAPSULE_GLASS_5X2 -> CapsuleHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.SPLIT_GLASS_5X2 -> SplitHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.S_CURVE_GLASS_5X2 -> SCurveHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.RING_GRID_GLASS_5X2 -> RingGridHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.BEVEL_GLASS_5X2 -> BevelHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.CIRCUIT_ARCH_GLASS_5X2 -> CircuitArchHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.TRIPLE_ORB_GLASS_5X2 -> OrbGlassHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.BENTO_GLASS_5X2 -> BentoHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        WidgetPresetStyle.PANEL_PILL_GLASS_5X2 -> PanelPillHudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                        else -> HudWidgetRenderer.renderAnimatedWeatherOverlayBitmap(
                            context = appContext,
                            state = state,
                            widthPx = res.width,
                            heightPx = res.height,
                            loopProgress = progress
                        )
                    }
                    val renderElapsedMs = ((System.nanoTime() - renderStartNs) / 1_000_000L).coerceAtLeast(0L)
                    WidgetPerfLogger.recordBitmapRender("ANIM_${preset.name}", renderElapsedMs)
                    val outFile = File(tempDir, frameFileName(i))
                    val tmpFile = File(tempDir, "tmp_${frameFileName(i)}")
                    try {
                        PreRenderedAssetEngine.writeBitmapAtomically(
                            bitmap = frameBmp,
                            targetFile = outFile,
                            tmpFile = tmpFile,
                            lossless = true
                        )
                    } finally {
                        if (!frameBmp.isRecycled) frameBmp.recycle()
                    }
                }

                if (targetDir.exists()) {
                    targetDir.deleteRecursively()
                }
                if (!tempDir.renameTo(targetDir)) {
                    tempDir.copyRecursively(targetDir, overwrite = true)
                    tempDir.deleteRecursively()
                }

                // Prune older weather animation folders for the same widget style so presets never delete each other
                rootDir.listFiles()?.forEach { child ->
                    if (child.isDirectory && child.name.startsWith(currentStylePrefix) && child.name != key) {
                        child.deleteRecursively()
                    }
                }
            }.isSuccess

            if (!generatedSuccess) {
                tempDir.deleteRecursively()
                return null to false
            }

            val files = (0 until FRAME_COUNT).map { File(targetDir, frameFileName(it)) }
            val uris = toProviderUris(appContext, files) ?: return null to false
            grantLauncherPermissions(appContext, uris)
            if (grantedCacheKeys.size > 32) grantedCacheKeys.clear()
            grantedCacheKeys.add(key)
            return uris to true
        }
    }

    private fun frameFileName(index: Int): String =
        "f_${index.toString().padStart(2, '0')}.${PreRenderedAssetEngine.IMAGE_EXTENSION}"

    private fun toProviderUris(context: Context, files: List<File>): List<Uri>? {
        return runCatching {
            val authority = "${context.packageName}.widgetfileprovider"
            files.map { file -> FileProvider.getUriForFile(context, authority, file) }
        }.getOrNull()
    }

    internal fun grantLauncherPermissions(context: Context, uris: List<Uri>) {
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
