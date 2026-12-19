package com.example.widget

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HudFonts(
    val chakra: Typeface,
    val vietnam: Typeface,
    val orbitron: Typeface
) {
    companion object {
        @Volatile
        private var cached: HudFonts? = null

        fun fallback(): HudFonts {
            return cached ?: HudFonts(
                chakra = Typeface.DEFAULT_BOLD,
                vietnam = Typeface.SANS_SERIF,
                orbitron = Typeface.MONOSPACE
            )
        }

        suspend fun loadAsync(context: Context): HudFonts {
            cached?.let { return it }
            return withContext(Dispatchers.IO) { load(context) }
        }

        fun load(context: Context): HudFonts {
            cached?.let { return it }
            return synchronized(this) {
                cached?.let { return@synchronized it }
                val appCtx = context.applicationContext
                val medium = runCatching {
                    ResourcesCompat.getFont(appCtx, R.font.be_vietnam_pro_medium)
                }.getOrNull()
                    ?: runCatching { ResourcesCompat.getFont(appCtx, R.font.be_vietnam_pro_regular) }.getOrNull()
                    ?: Typeface.SANS_SERIF
                val bold = runCatching {
                    ResourcesCompat.getFont(appCtx, R.font.be_vietnam_pro_bold)
                }.getOrNull()
                    ?: runCatching { ResourcesCompat.getFont(appCtx, R.font.be_vietnam_pro_semibold) }.getOrNull()
                    ?: medium
                val orbitron = runCatching { ResourcesCompat.getFont(appCtx, R.font.orbitron) }.getOrNull()
                    ?: Typeface.MONOSPACE
                HudFonts(chakra = bold, vietnam = medium, orbitron = orbitron).also { cached = it }
            }
        }
    }
}
