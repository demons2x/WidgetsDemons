package com.example.graphics

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Module B — Pre-Rendered Asset Engine.
 *
 * Manages pre-rendered translucent highlight/glow layers in [MemoryManagementEngine]'s
 * byte-capped LRU cache and encodes cached widget bitmaps using compact WebP
 * (with safe PNG fallback if an encoder returns false) to reduce disk IO and CPU time.
 */
object PreRenderedAssetEngine {

    const val IMAGE_EXTENSION = "webp"
    const val LEGACY_PNG_EXTENSION = "png"

    private val encodedFileCount = AtomicInteger(0)
    private val totalEncodedBytes = AtomicLong(0L)
    private val lastEncodeDurationMs = AtomicLong(0L)
    private val preRenderedHits = AtomicLong(0L)
    private val preRenderedMisses = AtomicLong(0L)

    data class EncodeResult(
        val success: Boolean,
        val bytesWritten: Long,
        val durationMs: Long,
        val usedWebP: Boolean
    )

    /**
     * Compresses [bitmap] to [outputStream] using WebP when supported.
     * For transparent widget overlays, [lossless] defaults to true on API 30+ so edges stay razor-sharp.
     */
    fun compressBitmapToWebP(
        bitmap: Bitmap,
        outputStream: OutputStream,
        lossless: Boolean = true,
        quality: Int = 88
    ): Boolean {
        if (bitmap.isRecycled) return false
        val format = resolveWebPFormat(lossless)
        val safeQuality = if (lossless && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            100
        } else {
            quality.coerceIn(70, 96)
        }
        return runCatching {
            bitmap.compress(format, safeQuality, outputStream)
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun resolveWebPFormat(lossless: Boolean): Bitmap.CompressFormat {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
    }

    /**
     * Atomically encodes [bitmap] via [tmpFile] -> [targetFile] using compact WebP encoding
     * and falls back to PNG only if WebP encoding fails on the host runtime.
     */
    fun writeBitmapAtomically(
        bitmap: Bitmap,
        targetFile: File,
        tmpFile: File,
        lossless: Boolean = true,
        quality: Int = 88
    ): EncodeResult {
        val startNs = System.nanoTime()
        var usedWebP = true
        val ok = runCatching {
            FileOutputStream(tmpFile).use { fos ->
                val webpOk = compressBitmapToWebP(bitmap, fos, lossless = lossless, quality = quality)
                if (!webpOk) {
                    usedWebP = false
                    fos.channel.truncate(0L)
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                } else {
                    true
                }
            }
        }.getOrDefault(false)

        if (!ok || tmpFile.length() <= 0L) {
            runCatching { tmpFile.delete() }
            return EncodeResult(
                success = false,
                bytesWritten = 0L,
                durationMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                usedWebP = usedWebP
            )
        }

        if (!tmpFile.renameTo(targetFile)) {
            if (targetFile.exists()) {
                runCatching { targetFile.delete() }
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
        }

        val bytes = targetFile.length()
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        encodedFileCount.incrementAndGet()
        totalEncodedBytes.addAndGet(bytes)
        lastEncodeDurationMs.set(elapsedMs)
        com.example.widget.WidgetPerfLogger.recordFileWrite(elapsedMs)
        return EncodeResult(
            success = true,
            bytesWritten = bytes,
            durationMs = elapsedMs,
            usedWebP = usedWebP
        )
    }

    /**
     * Returns a cached, pre-rendered radial soft glow bitmap at matched resolution,
     * eliminating repeated real-time blur or shader synthesis for decorative halos.
     */
    fun getOrCreateSoftGlowBitmap(
        sizePx: Int,
        innerColor: Int,
        outerColor: Int = Color.TRANSPARENT
    ): Bitmap? {
        val safeSize = sizePx.coerceIn(16, 256)
        val key = "softglow_${safeSize}_${innerColor}_$outerColor"
        MemoryManagementEngine.getBitmap(key)?.let {
            preRenderedHits.incrementAndGet()
            return it
        }
        preRenderedMisses.incrementAndGet()
        val bmp = runCatching {
            Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
        }.getOrNull() ?: return null
        val canvas = Canvas(bmp)
        val half = safeSize * 0.5f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = MemoryManagementEngine.getOrCreateRadialGradient(
                cx = half,
                cy = half,
                radius = half,
                colors = intArrayOf(innerColor, Color.argb(Color.alpha(innerColor) / 3, Color.red(innerColor), Color.green(innerColor), Color.blue(innerColor)), outerColor),
                positions = floatArrayOf(0f, 0.48f, 1f),
                tileMode = Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(half, half, half, paint)
        MemoryManagementEngine.putBitmap(key, bmp)
        return bmp
    }

    fun cleanupStaleWidgetFiles(dir: File, prefix: String, keepCount: Int = 3) {
        val files = dir.listFiles { f ->
            f.isFile &&
                f.name.startsWith(prefix) &&
                (f.name.endsWith(".$IMAGE_EXTENSION") || f.name.endsWith(".$LEGACY_PNG_EXTENSION"))
        } ?: return
        if (files.size > keepCount) {
            files.sortedByDescending { it.lastModified() }
                .drop(keepCount)
                .forEach { old -> runCatching { old.delete() } }
        }
    }

    data class AssetStats(
        val encodedFileCount: Int,
        val totalEncodedBytes: Long,
        val lastEncodeDurationMs: Long,
        val preRenderedHits: Long,
        val preRenderedMisses: Long
    )

    fun stats(): AssetStats = AssetStats(
        encodedFileCount = encodedFileCount.get(),
        totalEncodedBytes = totalEncodedBytes.get(),
        lastEncodeDurationMs = lastEncodeDurationMs.get(),
        preRenderedHits = preRenderedHits.get(),
        preRenderedMisses = preRenderedMisses.get()
    )

    internal fun resetStatsForTests() {
        encodedFileCount.set(0)
        totalEncodedBytes.set(0L)
        lastEncodeDurationMs.set(0L)
        preRenderedHits.set(0L)
        preRenderedMisses.set(0L)
    }
}
