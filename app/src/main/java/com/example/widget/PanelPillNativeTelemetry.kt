package com.example.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.example.R
import com.example.graphics.ConditionalRenderingEngine.StateField
import com.example.model.ClockStyle
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import com.example.model.WidgetCornerRadius
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Native RemoteViews binder & per-widget diffing for PANEL_PILL_GLASS_5X2 ONLY.
 *
 * - Shares one proportional LinearLayout skeleton across clock (TextClock), date/location,
 *   refresh capsule, weather card, and 2x2 telemetry cards so views stay aligned at ANY actual
 *   launcher size. Never derives view positions or card padding from reported widget size.
 * - Remembers last-sent telemetry values per appWidgetId so telemetry-only updates emit ONLY
 *   changed fields via [android.appwidget.AppWidgetManager.partiallyUpdateAppWidget].
 * - Emits zero IPC when no rendered telemetry field changed.
 * - Never affects the other 11 widget providers.
 */
internal object PanelPillNativeTelemetry {

    internal data class SentTileState(
        val visible: Boolean,
        val progress: Int,
        val valueText: String,
        val specText: String,
        val accentArgb: Int,
        val specColorArgb: Int,
        val isCharging: Boolean = false
    )

    internal data class SentTelemetryState(
        val battery: SentTileState,
        val temp: SentTileState,
        val ram: SentTileState,
        val storage: SentTileState
    )

    internal data class SentNativeState(
        val telemetry: SentTelemetryState,
        val clockFormatPattern: String,
        val isFlipClock: Boolean,
        val gregorianDateText: String,
        val showLunar: Boolean,
        val lunarText: String,
        val hasLocation: Boolean,
        val locationName: String,
        val refreshTitle: String,
        val refreshSub: String,
        val refreshIconColorArgb: Int,
        val cornerRadiusDp: Int = WidgetCornerRadius.DEFAULT_DP,
        val displayLocationText: String = locationName
    )

    internal data class LastLayoutMetrics(
        val widgetWidthDp: Float,
        val spacingScale: Float,
        val subDateSp: Float
    )

    internal data class PartialDiffResult(
        val views: RemoteViews?,
        val changedFieldCount: Int,
        val changedViewIdsForTests: Set<Int> = emptySet()
    )

    private val lastSentByWidget = ConcurrentHashMap<Int, SentTelemetryState>()
    private val lastNativeSentByWidget = ConcurrentHashMap<Int, SentNativeState>()
    private val lastLayoutMetricsByWidget = ConcurrentHashMap<Int, LastLayoutMetrics>()

    private val TELEMETRY_ONLY_FIELDS = setOf(
        StateField.BATTERY,
        StateField.TEMPERATURE,
        StateField.RAM,
        StateField.STORAGE
    )

    private const val PROGRESS_MAX = 100
    internal const val LOCATION_MAX_TEXT_SP = 8.5f
    internal const val LOCATION_MIN_TEXT_SP = 6.0f
    private const val LOCATION_SEPARATOR = " - "
    private const val LEFT_COLUMN_WEIGHT = 435f / 1000f
    private const val LEFT_COLUMN_INNER_PAD_DP = 6f // 4dp left + 2dp right
    private const val PIN_ICON_TOTAL_DP = 13f // 9dp icon + 2dp start + 2dp end
    private const val LOCATION_FIT_MARGIN_DP = 1f
    private val RAM_ACCENT = Color.parseColor("#B967FF")
    private val RAM_SPEC_COLOR = Color.parseColor("#F4E5FF")
    private val STORAGE_ACCENT = Color.parseColor("#24CEFF")
    private val STORAGE_SPEC_COLOR = Color.parseColor("#DCF9FF")
    private val REFRESH_IDLE_ICON_COLOR = Color.parseColor("#FFE2E8F0")

    fun isTelemetryOnlyChange(changedFields: Set<StateField>): Boolean {
        return changedFields.isNotEmpty() && changedFields.all { it in TELEMETRY_ONLY_FIELDS }
    }

    fun isFlipClockStyle(state: HudTelemetryState): Boolean {
        return state.customization.clockStyle == ClockStyle.HTC_FLIP ||
            state.customization.clockStyle == ClockStyle.FLIP_ANIMATED
    }

    fun resolveClockFormatPattern(state: HudTelemetryState): String {
        val showSeconds = state.customization.showSeconds
        return when {
            state.use24Hour && showSeconds -> "HH:mm:ss"
            state.use24Hour -> "HH:mm"
            showSeconds -> "hh:mm:ss"
            else -> "hh:mm"
        }
    }

    fun hasCommittedStateForAll(appWidgetIds: IntArray): Boolean {
        if (appWidgetIds.isEmpty()) return false
        return appWidgetIds.all { lastSentByWidget.containsKey(it) && lastNativeSentByWidget.containsKey(it) }
    }

    fun getLastSentForTests(appWidgetId: Int): SentTelemetryState? = lastSentByWidget[appWidgetId]

    fun getLastNativeSentForTests(appWidgetId: Int): SentNativeState? = lastNativeSentByWidget[appWidgetId]

    fun clearWidget(appWidgetId: Int) {
        lastSentByWidget.remove(appWidgetId)
        lastNativeSentByWidget.remove(appWidgetId)
        lastLayoutMetricsByWidget.remove(appWidgetId)
    }

    fun clearAll() {
        lastSentByWidget.clear()
        lastNativeSentByWidget.clear()
        lastLayoutMetricsByWidget.clear()
    }

    /**
     * Signature of ONLY the inputs that affect the rendered weather card bitmap
     * ([PanelPillHudWidgetRenderer.renderWeatherCardContentBitmap]), its aspect ratio,
     * container layout geometry, or clock rendering mode (flip vs TextClock).
     *
     * Intentionally excludes clock digits (`hourText`, `minuteText`, `second`), `use24Hour`
     * (when non-flip TextClock), `gregorianDateText`, `lunarDateText`, `showLunarDate`,
     * `weatherUpdatedAtMillis`, `isWeatherLoading`, `weatherSource`, and telemetry values so
     * those update purely as native RemoteViews text/progress with ZERO bitmap renders.
     */
    fun buildWeatherImageKey(
        state: HudTelemetryState,
        targetAspect: Float,
        honorGlassActive: Boolean
    ): String {
        val cfg = state.customization
        val crDp = WidgetCornerRadius.clampDp(cfg.widgetCornerRadiusDp)
        val aspectKey = (targetAspect.coerceIn(1.55f, 2.95f) * 100f).roundToInt()
        val fontKey = (cfg.fontScale.coerceIn(0.85f, 1.15f) * 100f).roundToInt()
        val spacingKey = (cfg.spacingScale.coerceIn(0.85f, 1.15f) * 100f).roundToInt()
        val opacityKey = (state.panelOpacity * 100f).roundToInt()
        val windKey = state.windSpeedKmh?.roundToInt()
        val uvKey = state.uvIndex?.roundToInt()
        return buildString(192) {
            append("ws=").append(cfg.showWeatherSection)
            append("|wx=").append(state.weatherCode)
            append('|').append(state.weatherEffect.name)
            append("|day=").append(state.isDay)
            append("|t=").append(state.currentTempC)
            append("|hi=").append(state.highTempC)
            append("|lo=").append(state.lowTempC)
            append("|f=").append(state.useFahrenheit)
            append("|loc=").append(state.locationName)
            append("|cond=").append(state.weatherConditionLabel)
            append("|hum=").append(state.humidityPercent)
            append("|w=").append(windKey).append(',').append(state.windSpeedUnit.name)
            append("|uv=").append(uvKey)
            append("|th=").append(state.themeMode.name)
            append("|op=").append(opacityKey)
            append("|ac=").append(cfg.accentColorArgb)
            append("|bg=").append(cfg.backgroundTintArgb)
            append("|fs=").append(fontKey)
            append("|sp=").append(spacingKey)
            append("|cr=").append(crDp)
            append("|tabs=").append(cfg.showBatteryTab).append(',').append(cfg.showTempTab)
            append(',').append(cfg.showRamTab).append(',').append(cfg.showStorageTab)
            append("|cs=").append(cfg.clockStyle.name)
            append("|sec=").append(cfg.showSeconds)
            append("|ar=").append(aspectKey)
            append("|hg=").append(honorGlassActive)
        }
    }

    internal fun computeLocationAvailableWidthPx(
        context: Context,
        showLunar: Boolean,
        lunarText: String,
        widgetWidthDp: Float,
        spacingScale: Float,
        subDateSp: Float
    ): Float {
        val dm = context.resources.displayMetrics
        val density = dm.density.coerceAtLeast(1f)
        val spacing = spacingScale.coerceIn(0.85f, 1.15f)
        val safeWidthDp = widgetWidthDp.coerceAtLeast(160f)

        val outerPadX = (10f * spacing * density).roundToInt().coerceIn(4, 36)
        val colGapDp = (8f * spacing).coerceIn(5f, 12f)
        val contentWidthPx = (safeWidthDp * density - outerPadX * 2f - colGapDp * density).coerceAtLeast(0f)
        val leftColWidthPx = contentWidthPx * LEFT_COLUMN_WEIGHT
        val rowWidthPx = (leftColWidthPx - LEFT_COLUMN_INNER_PAD_DP * density).coerceAtLeast(0f)

        val lunarWidthPx = if (showLunar && lunarText.isNotEmpty()) {
            val lunarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, subDateSp, dm)
            }
            lunarPaint.measureText(lunarText)
        } else {
            0f
        }
        return (rowWidthPx - lunarWidthPx - PIN_ICON_TOTAL_DP * density).coerceAtLeast(0f)
    }

    internal fun resolveDisplayLocationText(
        context: Context,
        locationName: String,
        showLunar: Boolean,
        lunarText: String,
        widgetWidthDp: Float,
        spacingScale: Float,
        subDateSp: Float
    ): String {
        val trimmed = locationName.trim()
        if (trimmed.isEmpty()) return ""
        val sepIndex = trimmed.indexOf(LOCATION_SEPARATOR)
        if (sepIndex <= 0) return trimmed

        val availPx = computeLocationAvailableWidthPx(
            context = context,
            showLunar = showLunar,
            lunarText = lunarText,
            widgetWidthDp = widgetWidthDp,
            spacingScale = spacingScale,
            subDateSp = subDateSp
        )
        val dm = context.resources.displayMetrics
        val density = dm.density.coerceAtLeast(1f)
        val minPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LOCATION_MIN_TEXT_SP, dm)
        }
        val usablePx = (availPx - LOCATION_FIT_MARGIN_DP * density).coerceAtLeast(0f)
        return if (minPaint.measureText(trimmed) <= usablePx) {
            trimmed
        } else {
            trimmed.substring(0, sepIndex).trim().ifEmpty { trimmed }
        }
    }

    private fun resolveLegacyLocationTextSizeSp(
        context: Context,
        displayLocationText: String,
        showLunar: Boolean,
        lunarText: String,
        widgetWidthDp: Float,
        spacingScale: Float,
        subDateSp: Float
    ): Float {
        val maxSp = subDateSp.coerceIn(LOCATION_MIN_TEXT_SP, LOCATION_MAX_TEXT_SP)
        if (displayLocationText.isEmpty()) return maxSp
        val availPx = computeLocationAvailableWidthPx(
            context = context,
            showLunar = showLunar,
            lunarText = lunarText,
            widgetWidthDp = widgetWidthDp,
            spacingScale = spacingScale,
            subDateSp = subDateSp
        )
        val dm = context.resources.displayMetrics
        val usablePx = (availPx - LOCATION_FIT_MARGIN_DP * dm.density.coerceAtLeast(1f)).coerceAtLeast(0f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        var sp = maxSp
        while (sp > LOCATION_MIN_TEXT_SP) {
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, dm)
            if (paint.measureText(displayLocationText) <= usablePx) return sp
            sp = (sp - 0.5f).coerceAtLeast(LOCATION_MIN_TEXT_SP)
        }
        return LOCATION_MIN_TEXT_SP
    }

    fun computeDesiredNativeState(
        state: HudTelemetryState,
        displayLocationTextOverride: String? = null
    ): SentNativeState {
        val cfg = state.customization
        val telemetry = computeDesiredState(state)
        val flipClock = isFlipClockStyle(state)
        val showLunar = cfg.showLunarDate && state.lunarDateText.isNotBlank()
        val lunarText = if (showLunar) "${state.lunarDateText} •" else ""
        val hasLocation = state.locationName.isNotBlank()
        val displayLocation = if (hasLocation) {
            displayLocationTextOverride ?: state.locationName
        } else {
            ""
        }
        val syncStampMillis = if (state.weatherUpdatedAtMillis > 0L) {
            state.weatherUpdatedAtMillis
        } else {
            state.lastUpdatedMillis
        }
        val updatedTimeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(syncStampMillis))
        val topStatusText = "Cập nhật lúc $updatedTimeStr"
        val subStatusText = if (state.isWeatherLoading) {
            "Đang đồng bộ • ${state.locationName}"
        } else {
            "${state.weatherSource.label} • ${state.locationName}"
        }
        val refreshColor = if (state.isWeatherLoading) cfg.accentColorArgb else REFRESH_IDLE_ICON_COLOR
        return SentNativeState(
            telemetry = telemetry,
            clockFormatPattern = resolveClockFormatPattern(state),
            isFlipClock = flipClock,
            gregorianDateText = state.gregorianDateText,
            showLunar = showLunar,
            lunarText = lunarText,
            hasLocation = hasLocation,
            locationName = state.locationName,
            refreshTitle = topStatusText,
            refreshSub = subStatusText,
            refreshIconColorArgb = refreshColor,
            cornerRadiusDp = WidgetCornerRadius.clampDp(cfg.widgetCornerRadiusDp),
            displayLocationText = displayLocation
        )
    }

    @androidx.annotation.DrawableRes
    fun resolveShellBackgroundRes(cornerRadiusDp: Int): Int {
        return when (WidgetCornerRadius.clampDp(cornerRadiusDp)) {
            0 -> R.drawable.bg_widget_pill_shell_00
            1 -> R.drawable.bg_widget_pill_shell_01
            2 -> R.drawable.bg_widget_pill_shell_02
            3 -> R.drawable.bg_widget_pill_shell_03
            4 -> R.drawable.bg_widget_pill_shell_04
            5 -> R.drawable.bg_widget_pill_shell_05
            6 -> R.drawable.bg_widget_pill_shell_06
            7 -> R.drawable.bg_widget_pill_shell_07
            8 -> R.drawable.bg_widget_pill_shell_08
            9 -> R.drawable.bg_widget_pill_shell_09
            10 -> R.drawable.bg_widget_pill_shell_10
            11 -> R.drawable.bg_widget_pill_shell_11
            12 -> R.drawable.bg_widget_pill_shell_12
            13 -> R.drawable.bg_widget_pill_shell_13
            14 -> R.drawable.bg_widget_pill_shell_14
            15 -> R.drawable.bg_widget_pill_shell_15
            16 -> R.drawable.bg_widget_pill_shell_16
            17 -> R.drawable.bg_widget_pill_shell_17
            18 -> R.drawable.bg_widget_pill_shell_18
            19 -> R.drawable.bg_widget_pill_shell_19
            20 -> R.drawable.bg_widget_pill_shell_20
            21 -> R.drawable.bg_widget_pill_shell_21
            22 -> R.drawable.bg_widget_pill_shell_22
            23 -> R.drawable.bg_widget_pill_shell_23
            24 -> R.drawable.bg_widget_pill_shell_24
            25 -> R.drawable.bg_widget_pill_shell_25
            26 -> R.drawable.bg_widget_pill_shell_26
            27 -> R.drawable.bg_widget_pill_shell_27
            28 -> R.drawable.bg_widget_pill_shell_28
            29 -> R.drawable.bg_widget_pill_shell_29
            30 -> R.drawable.bg_widget_pill_shell_30
            31 -> R.drawable.bg_widget_pill_shell_31
            32 -> R.drawable.bg_widget_pill_shell_32
            33 -> R.drawable.bg_widget_pill_shell_33
            34 -> R.drawable.bg_widget_pill_shell_34
            35 -> R.drawable.bg_widget_pill_shell_35
            36 -> R.drawable.bg_widget_pill_shell_36
            37 -> R.drawable.bg_widget_pill_shell_37
            38 -> R.drawable.bg_widget_pill_shell_38
            39 -> R.drawable.bg_widget_pill_shell_39
            40 -> R.drawable.bg_widget_pill_shell_40
            41 -> R.drawable.bg_widget_pill_shell_41
            42 -> R.drawable.bg_widget_pill_shell_42
            43 -> R.drawable.bg_widget_pill_shell_43
            44 -> R.drawable.bg_widget_pill_shell_44
            45 -> R.drawable.bg_widget_pill_shell_45
            46 -> R.drawable.bg_widget_pill_shell_46
            47 -> R.drawable.bg_widget_pill_shell_47
            48 -> R.drawable.bg_widget_pill_shell_48
            else -> R.drawable.bg_widget_pill_shell
        }
    }

    /**
     * Applies the exact rounded-corner outer glass shell drawable (0..48 dp) to
     * `R.id.widget_root` in original glass mode ONLY (never alters Honor mode).
     */
    fun applyShellCornerBackground(views: RemoteViews, cornerRadiusDp: Int) {
        views.setInt(
            R.id.widget_root,
            "setBackgroundResource",
            resolveShellBackgroundRes(cornerRadiusDp)
        )
    }

    fun computeDesiredState(state: HudTelemetryState): SentTelemetryState {
        val cfg = state.customization

        val batPct = state.batteryPercent.coerceIn(0, 100)
        val batAccent = HudTelemetryMetrics.resolveBatteryColorArgb(batPct)
        val batHi = HudTelemetryMetrics.resolveBatteryHighlightArgb(batPct)
        val batTile = SentTileState(
            visible = cfg.showBatteryTab,
            progress = batPct.coerceIn(0, PROGRESS_MAX),
            valueText = if (state.isCharging) "+$batPct%" else "$batPct%",
            specText = if (state.isCharging) "Đang sạc" else "",
            accentArgb = batAccent,
            specColorArgb = batHi,
            isCharging = state.isCharging
        )

        val tempC = state.batteryTempC
        val tempAccent = HudTelemetryMetrics.resolveTemperatureColorArgb(tempC)
        val tempHi = HudTelemetryMetrics.resolveTemperatureHighlightArgb(tempC)
        val tempRatio = (tempC / 50f).coerceIn(0.06f, 1f)
        val tempVal = if (state.useFahrenheit) {
            String.format(Locale.US, "%.1f°F", (tempC * 9f / 5f) + 32f)
        } else {
            String.format(Locale.US, "%.1f°C", tempC)
        }
        val tempTile = SentTileState(
            visible = cfg.showTempTab,
            progress = (tempRatio * PROGRESS_MAX).roundToInt().coerceIn(0, PROGRESS_MAX),
            valueText = tempVal,
            specText = HudTelemetryMetrics.resolveTemperatureStatusLabel(tempC),
            accentArgb = tempAccent,
            specColorArgb = tempHi
        )

        val ramPct = state.ramUsedPercent.coerceIn(0, 100)
        val ramTile = SentTileState(
            visible = cfg.showRamTab,
            progress = ramPct.coerceIn(0, PROGRESS_MAX),
            valueText = "$ramPct%",
            specText = HudTelemetryMetrics.formatCapacityRatio(state.ramUsedGb, state.ramTotalGb).orEmpty(),
            accentArgb = RAM_ACCENT,
            specColorArgb = RAM_SPEC_COLOR
        )

        val storagePct = state.storageUsedPercent.coerceIn(0, 100)
        val storageTile = SentTileState(
            visible = cfg.showStorageTab,
            progress = storagePct.coerceIn(0, PROGRESS_MAX),
            valueText = "$storagePct%",
            specText = HudTelemetryMetrics.formatCapacityRatio(state.storageUsedGb, state.storageTotalGb).orEmpty(),
            accentArgb = STORAGE_ACCENT,
            specColorArgb = STORAGE_SPEC_COLOR
        )

        return SentTelemetryState(
            battery = batTile,
            temp = tempTile,
            ram = ramTile,
            storage = storageTile
        )
    }

    /**
     * Populates proportional visibility, spacing, TextClock format, left-column text,
     * and all 4 native telemetry views on a full RemoteViews update.
     *
     * Positioning is strictly defined by XML LinearLayout weights and small symmetric dp gaps.
     * [widgetWidthDp] / [widgetHeightDp] are used ONLY to gently clamp font sizes.
     */
    fun applyFull(
        context: Context,
        views: RemoteViews,
        state: HudTelemetryState,
        widgetWidthDp: Float,
        widgetHeightDp: Float,
        appWidgetId: Int? = null
    ) {
        val cfg = state.customization
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val spacing = cfg.spacingScale.coerceIn(0.85f, 1.15f)
        val fontScale = cfg.fontScale.coerceIn(0.85f, 1.15f)

        val safeWidthDp = widgetWidthDp.coerceAtLeast(160f)
        val safeHeightDp = widgetHeightDp.coerceAtLeast(80f)
        val sizeFactor = min(safeWidthDp / 360f, safeHeightDp / 148f).coerceIn(0.84f, 1.12f)
        val effectiveScale = (sizeFactor * fontScale).coerceIn(0.78f, 1.18f)

        val subDateSp = (8.5f * effectiveScale).coerceIn(7.0f, 10.5f)
        val baseDesiredNative = computeDesiredNativeState(state)
        val displayLocation = if (baseDesiredNative.hasLocation) {
            resolveDisplayLocationText(
                context = context,
                locationName = baseDesiredNative.locationName,
                showLunar = baseDesiredNative.showLunar,
                lunarText = baseDesiredNative.lunarText,
                widgetWidthDp = safeWidthDp,
                spacingScale = spacing,
                subDateSp = subDateSp
            )
        } else {
            ""
        }
        val desiredNative = baseDesiredNative.copy(displayLocationText = displayLocation)
        val desired = desiredNative.telemetry
        val showBattery = desired.battery.visible
        val showTemp = desired.temp.visible
        val showRam = desired.ram.visible
        val showStorage = desired.storage.visible
        val showTopRow = showBattery || showTemp
        val showBottomRow = showRam || showStorage
        val hasAnyTile = showTopRow || showBottomRow
        val showWeather = cfg.showWeatherSection
        val hasRightColumn = showWeather || hasAnyTile

        // 0. Original glass mode outer shell corner radius (0..48 dp); leave Honor mode untouched
        if (!HonorGlassMode.isActive(context)) {
            applyShellCornerBackground(views, desiredNative.cornerRadiusDp)
        }

        // 1. Symmetric spacingScale-based outer padding & gaps (independent of reported size)
        val outerPadX = (10f * spacing * density).roundToInt().coerceIn(4, 36)
        val outerPadY = (6f * spacing * density).roundToInt().coerceIn(3, 28)
        views.setViewPadding(R.id.hud_native_content, outerPadX, outerPadY, outerPadX, outerPadY)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val colGapDp = (8f * spacing).coerceIn(5f, 12f)
            val rightGapDp = (4f * spacing).coerceIn(2.5f, 8f)
            val cardGapDp = (4f * spacing).coerceIn(2.5f, 8f)
            views.setViewLayoutWidth(R.id.hud_col_gap, colGapDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(R.id.hud_right_gap, rightGapDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(R.id.hud_telemetry_row_gap, cardGapDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutWidth(R.id.hud_row_top_gap, cardGapDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutWidth(R.id.hud_row_bottom_gap, cardGapDp, TypedValue.COMPLEX_UNIT_DIP)
        }

        // 2. Proportional container visibilities (0..4 tabs + optional weather section)
        views.setViewVisibility(R.id.hud_col_gap, if (hasRightColumn) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_right_column, if (hasRightColumn) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_weather_hotspot, if (showWeather) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_right_gap, if (showWeather && hasAnyTile) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_native_telemetry_layer, if (hasAnyTile) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_telemetry_row_top, if (showTopRow) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_row_top_gap, if (showBattery && showTemp) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_telemetry_row_bottom, if (showBottomRow) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_row_bottom_gap, if (showRam && showStorage) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.hud_telemetry_row_gap, if (showTopRow && showBottomRow) View.VISIBLE else View.GONE)

        // 3. Left Zone: Native TextClock (follows app 12h/24h & system timezone automatically)
        val flipClock = desiredNative.isFlipClock
        if (flipClock) {
            views.setViewVisibility(R.id.hud_native_clock, View.GONE)
            views.setViewVisibility(R.id.hud_clock_flip_image, View.VISIBLE)
        } else {
            views.setViewVisibility(R.id.hud_native_clock, View.VISIBLE)
            views.setViewVisibility(R.id.hud_clock_flip_image, View.GONE)
            val pattern = desiredNative.clockFormatPattern
            views.setCharSequence(R.id.hud_native_clock, "setFormat12Hour", pattern)
            views.setCharSequence(R.id.hud_native_clock, "setFormat24Hour", pattern)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                val legacySp = (if (cfg.showSeconds) 36f else 48f) * effectiveScale
                views.setTextViewTextSize(
                    R.id.hud_native_clock,
                    TypedValue.COMPLEX_UNIT_SP,
                    legacySp.coerceIn(26f, 60f)
                )
            }
        }

        // 4. Left Zone: Date, lunar + location, and bottom sync/refresh pill
        // On API 26+, XML autoSizeTextType="uniform" handles date, location & refresh text dynamically
        // against the ACTUAL launcher width so we avoid calling setTextViewTextSize on them.
        views.setTextViewText(R.id.hud_date_gregorian, desiredNative.gregorianDateText)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            views.setTextViewTextSize(
                R.id.hud_date_gregorian,
                TypedValue.COMPLEX_UNIT_SP,
                (11.5f * effectiveScale).coerceIn(9.0f, 13.5f)
            )
        }

        if (desiredNative.showLunar) {
            views.setViewVisibility(R.id.hud_date_lunar, View.VISIBLE)
            views.setTextViewText(R.id.hud_date_lunar, desiredNative.lunarText)
            views.setTextViewTextSize(R.id.hud_date_lunar, TypedValue.COMPLEX_UNIT_SP, subDateSp)
        } else {
            views.setViewVisibility(R.id.hud_date_lunar, View.GONE)
            views.setTextViewText(R.id.hud_date_lunar, "")
        }

        views.setViewVisibility(R.id.hud_date_pin_icon, if (desiredNative.hasLocation) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.hud_date_location, desiredNative.displayLocationText)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            val legacyLocSp = resolveLegacyLocationTextSizeSp(
                context = context,
                displayLocationText = desiredNative.displayLocationText,
                showLunar = desiredNative.showLunar,
                lunarText = desiredNative.lunarText,
                widgetWidthDp = safeWidthDp,
                spacingScale = spacing,
                subDateSp = subDateSp
            )
            views.setTextViewTextSize(R.id.hud_date_location, TypedValue.COMPLEX_UNIT_SP, legacyLocSp)
        }

        views.setTextViewText(R.id.hud_refresh_title, desiredNative.refreshTitle)
        views.setTextViewText(R.id.hud_refresh_sub, desiredNative.refreshSub)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            views.setTextViewTextSize(
                R.id.hud_refresh_title,
                TypedValue.COMPLEX_UNIT_SP,
                (9.0f * effectiveScale).coerceIn(7.5f, 10.5f)
            )
            views.setTextViewTextSize(
                R.id.hud_refresh_sub,
                TypedValue.COMPLEX_UNIT_SP,
                (7.0f * effectiveScale).coerceIn(6.0f, 8.5f)
            )
        }
        views.setInt(
            R.id.hud_refresh_icon,
            "setColorFilter",
            desiredNative.refreshIconColorArgb
        )

        // 5. Right bottom telemetry tiles (clamped sizes, strictly proportional bounds)
        val singleRow = showTopRow != showBottomRow
        val tallTile = !showWeather || singleRow
        val valTextSp = (if (tallTile) 10.0f else 9.0f) * effectiveScale
        val titleTextSp = (if (tallTile) 8.2f else 7.2f) * effectiveScale
        val specTextSp = (if (tallTile) 7.4f else 6.4f) * effectiveScale
        val clampedValSp = valTextSp.coerceIn(7.5f, 11.5f)
        val clampedTitleSp = titleTextSp.coerceIn(6.5f, 9.5f)
        val clampedSpecSp = specTextSp.coerceIn(5.8f, 8.5f)
        val barHeightDp = when {
            !showWeather && singleRow -> 23f
            tallTile -> 20f
            else -> 15.5f
        }.let { (it * sizeFactor).coerceIn(14f, 24f) }
        val iconSizeDp = (barHeightDp * 0.56f).coerceIn(8.5f, 13f)
        val tilePadX = (6f * spacing * density).roundToInt().coerceIn(2, 24)
        val tilePadY = (1.5f * spacing * density).roundToInt().coerceIn(1, 10)

        applyFullTile(
            views = views,
            tile = desired.battery,
            wrapId = R.id.hud_tile_battery_wrap,
            innerId = R.id.hud_tile_battery_inner,
            gaugeId = R.id.hud_gauge_battery,
            iconId = R.id.hud_icon_battery,
            valId = R.id.hud_val_battery,
            titleId = R.id.hud_title_battery,
            specId = R.id.hud_spec_battery,
            tilePadX = tilePadX,
            tilePadY = tilePadY,
            barHeightDp = barHeightDp,
            iconSizeDp = iconSizeDp,
            valTextSp = clampedValSp,
            titleTextSp = clampedTitleSp,
            specTextSp = clampedSpecSp,
            dynamicTint = true,
            batteryIcon = true
        )
        applyFullTile(
            views = views,
            tile = desired.temp,
            wrapId = R.id.hud_tile_temp_wrap,
            innerId = R.id.hud_tile_temp_inner,
            gaugeId = R.id.hud_gauge_temp,
            iconId = R.id.hud_icon_temp,
            valId = R.id.hud_val_temp,
            titleId = R.id.hud_title_temp,
            specId = R.id.hud_spec_temp,
            tilePadX = tilePadX,
            tilePadY = tilePadY,
            barHeightDp = barHeightDp,
            iconSizeDp = iconSizeDp,
            valTextSp = clampedValSp,
            titleTextSp = clampedTitleSp,
            specTextSp = clampedSpecSp,
            dynamicTint = true,
            batteryIcon = false
        )
        applyFullTile(
            views = views,
            tile = desired.ram,
            wrapId = R.id.hud_tile_ram_wrap,
            innerId = R.id.hud_tile_ram_inner,
            gaugeId = R.id.hud_gauge_ram,
            iconId = R.id.hud_icon_ram,
            valId = R.id.hud_val_ram,
            titleId = R.id.hud_title_ram,
            specId = R.id.hud_spec_ram,
            tilePadX = tilePadX,
            tilePadY = tilePadY,
            barHeightDp = barHeightDp,
            iconSizeDp = iconSizeDp,
            valTextSp = clampedValSp,
            titleTextSp = clampedTitleSp,
            specTextSp = clampedSpecSp,
            dynamicTint = false,
            batteryIcon = false
        )
        applyFullTile(
            views = views,
            tile = desired.storage,
            wrapId = R.id.hud_tile_storage_wrap,
            innerId = R.id.hud_tile_storage_inner,
            gaugeId = R.id.hud_gauge_storage,
            iconId = R.id.hud_icon_storage,
            valId = R.id.hud_val_storage,
            titleId = R.id.hud_title_storage,
            specId = R.id.hud_spec_storage,
            tilePadX = tilePadX,
            tilePadY = tilePadY,
            barHeightDp = barHeightDp,
            iconSizeDp = iconSizeDp,
            valTextSp = clampedValSp,
            titleTextSp = clampedTitleSp,
            specTextSp = clampedSpecSp,
            dynamicTint = false,
            batteryIcon = false
        )

        if (appWidgetId != null) {
            lastSentByWidget[appWidgetId] = desired
            lastNativeSentByWidget[appWidgetId] = desiredNative
            lastLayoutMetricsByWidget[appWidgetId] = LastLayoutMetrics(
                widgetWidthDp = safeWidthDp,
                spacingScale = spacing,
                subDateSp = subDateSp
            )
        }
    }

    /**
     * Builds a minimal [RemoteViews] containing ONLY telemetry view IDs that changed for
     * [appWidgetId]. Returns `views = null, changedFieldCount = 0` when nothing changed.
     */
    fun buildPartialDiff(
        packageName: String,
        layoutResId: Int,
        appWidgetId: Int,
        state: HudTelemetryState
    ): PartialDiffResult {
        val prev = lastSentByWidget[appWidgetId] ?: return PartialDiffResult(null, 0)
        val curr = computeDesiredState(state)
        if (prev == curr) {
            return PartialDiffResult(views = null, changedFieldCount = 0)
        }

        val views = RemoteViews(packageName, layoutResId)
        val changedIds = LinkedHashSet<Int>(8)
        var changedFields = 0

        changedFields += diffTile(
            views = views,
            prev = prev.battery,
            curr = curr.battery,
            wrapId = R.id.hud_tile_battery_wrap,
            gaugeId = R.id.hud_gauge_battery,
            iconId = R.id.hud_icon_battery,
            valId = R.id.hud_val_battery,
            specId = R.id.hud_spec_battery,
            dynamicTint = true,
            batteryIcon = true,
            changedIds = changedIds
        )
        changedFields += diffTile(
            views = views,
            prev = prev.temp,
            curr = curr.temp,
            wrapId = R.id.hud_tile_temp_wrap,
            gaugeId = R.id.hud_gauge_temp,
            iconId = R.id.hud_icon_temp,
            valId = R.id.hud_val_temp,
            specId = R.id.hud_spec_temp,
            dynamicTint = true,
            batteryIcon = false,
            changedIds = changedIds
        )
        changedFields += diffTile(
            views = views,
            prev = prev.ram,
            curr = curr.ram,
            wrapId = R.id.hud_tile_ram_wrap,
            gaugeId = R.id.hud_gauge_ram,
            iconId = R.id.hud_icon_ram,
            valId = R.id.hud_val_ram,
            specId = R.id.hud_spec_ram,
            dynamicTint = false,
            batteryIcon = false,
            changedIds = changedIds
        )
        changedFields += diffTile(
            views = views,
            prev = prev.storage,
            curr = curr.storage,
            wrapId = R.id.hud_tile_storage_wrap,
            gaugeId = R.id.hud_gauge_storage,
            iconId = R.id.hud_icon_storage,
            valId = R.id.hud_val_storage,
            specId = R.id.hud_spec_storage,
            dynamicTint = false,
            batteryIcon = false,
            changedIds = changedIds
        )

        lastSentByWidget[appWidgetId] = curr
        lastNativeSentByWidget[appWidgetId]?.let { prevNative ->
            lastNativeSentByWidget[appWidgetId] = prevNative.copy(telemetry = curr)
        }
        if (changedFields == 0) {
            return PartialDiffResult(views = null, changedFieldCount = 0)
        }
        return PartialDiffResult(
            views = views,
            changedFieldCount = changedFields,
            changedViewIdsForTests = changedIds
        )
    }

    /**
     * Builds a minimal [RemoteViews] containing ONLY native fields (clock format, date,
     * lunar date, location text, refresh status pill, and 4 telemetry tiles) that changed
     * for [appWidgetId]. Returns `views = null, changedFieldCount = 0` when nothing changed
     * (e.g. a minute tick when TextClock updates the time natively), emitting zero IPC.
     */
    fun buildNativePartialDiff(
        packageName: String,
        layoutResId: Int,
        appWidgetId: Int,
        state: HudTelemetryState,
        context: Context? = null
    ): PartialDiffResult {
        val prev = lastNativeSentByWidget[appWidgetId] ?: return PartialDiffResult(null, 0)
        val rawCurr = computeDesiredNativeState(state)
        val resolvedDisplayLocation = if (!rawCurr.hasLocation) {
            ""
        } else {
            val metrics = lastLayoutMetricsByWidget[appWidgetId]
            if (context != null && metrics != null) {
                resolveDisplayLocationText(
                    context = context,
                    locationName = rawCurr.locationName,
                    showLunar = rawCurr.showLunar,
                    lunarText = rawCurr.lunarText,
                    widgetWidthDp = metrics.widgetWidthDp,
                    spacingScale = metrics.spacingScale,
                    subDateSp = metrics.subDateSp
                )
            } else if (
                prev.locationName == rawCurr.locationName &&
                prev.showLunar == rawCurr.showLunar &&
                prev.lunarText == rawCurr.lunarText
            ) {
                prev.displayLocationText
            } else {
                rawCurr.locationName
            }
        }
        val curr = rawCurr.copy(displayLocationText = resolvedDisplayLocation)
        if (prev == curr) {
            return PartialDiffResult(views = null, changedFieldCount = 0)
        }

        val views = RemoteViews(packageName, layoutResId)
        val changedIds = LinkedHashSet<Int>(12)
        var changedFields = 0

        if (prev.cornerRadiusDp != curr.cornerRadiusDp && layoutResId != R.layout.widget_panel_pill_hud_hg) {
            applyShellCornerBackground(views, curr.cornerRadiusDp)
            changedIds.add(R.id.widget_root)
            changedFields++
        }

        if (!curr.isFlipClock && prev.clockFormatPattern != curr.clockFormatPattern) {
            views.setCharSequence(R.id.hud_native_clock, "setFormat12Hour", curr.clockFormatPattern)
            views.setCharSequence(R.id.hud_native_clock, "setFormat24Hour", curr.clockFormatPattern)
            changedIds.add(R.id.hud_native_clock)
            changedFields++
        }

        if (prev.gregorianDateText != curr.gregorianDateText) {
            views.setTextViewText(R.id.hud_date_gregorian, curr.gregorianDateText)
            changedIds.add(R.id.hud_date_gregorian)
            changedFields++
        }

        if (prev.showLunar != curr.showLunar || prev.lunarText != curr.lunarText) {
            if (curr.showLunar) {
                if (prev.showLunar != curr.showLunar) {
                    views.setViewVisibility(R.id.hud_date_lunar, View.VISIBLE)
                }
                views.setTextViewText(R.id.hud_date_lunar, curr.lunarText)
            } else {
                views.setViewVisibility(R.id.hud_date_lunar, View.GONE)
                views.setTextViewText(R.id.hud_date_lunar, "")
            }
            changedIds.add(R.id.hud_date_lunar)
            changedFields++
        }

        if (prev.hasLocation != curr.hasLocation) {
            views.setViewVisibility(R.id.hud_date_pin_icon, if (curr.hasLocation) View.VISIBLE else View.GONE)
            changedIds.add(R.id.hud_date_pin_icon)
            changedFields++
        }
        if (prev.displayLocationText != curr.displayLocationText) {
            views.setTextViewText(R.id.hud_date_location, curr.displayLocationText)
            changedIds.add(R.id.hud_date_location)
            changedFields++
        }

        if (prev.refreshTitle != curr.refreshTitle) {
            views.setTextViewText(R.id.hud_refresh_title, curr.refreshTitle)
            changedIds.add(R.id.hud_refresh_title)
            changedFields++
        }
        if (prev.refreshSub != curr.refreshSub) {
            views.setTextViewText(R.id.hud_refresh_sub, curr.refreshSub)
            changedIds.add(R.id.hud_refresh_sub)
            changedFields++
        }
        if (prev.refreshIconColorArgb != curr.refreshIconColorArgb) {
            views.setInt(R.id.hud_refresh_icon, "setColorFilter", curr.refreshIconColorArgb)
            changedIds.add(R.id.hud_refresh_icon)
            changedFields++
        }

        changedFields += diffTile(
            views = views,
            prev = prev.telemetry.battery,
            curr = curr.telemetry.battery,
            wrapId = R.id.hud_tile_battery_wrap,
            gaugeId = R.id.hud_gauge_battery,
            iconId = R.id.hud_icon_battery,
            valId = R.id.hud_val_battery,
            specId = R.id.hud_spec_battery,
            dynamicTint = true,
            batteryIcon = true,
            changedIds = changedIds
        )
        changedFields += diffTile(
            views = views,
            prev = prev.telemetry.temp,
            curr = curr.telemetry.temp,
            wrapId = R.id.hud_tile_temp_wrap,
            gaugeId = R.id.hud_gauge_temp,
            iconId = R.id.hud_icon_temp,
            valId = R.id.hud_val_temp,
            specId = R.id.hud_spec_temp,
            dynamicTint = true,
            batteryIcon = false,
            changedIds = changedIds
        )
        changedFields += diffTile(
            views = views,
            prev = prev.telemetry.ram,
            curr = curr.telemetry.ram,
            wrapId = R.id.hud_tile_ram_wrap,
            gaugeId = R.id.hud_gauge_ram,
            iconId = R.id.hud_icon_ram,
            valId = R.id.hud_val_ram,
            specId = R.id.hud_spec_ram,
            dynamicTint = false,
            batteryIcon = false,
            changedIds = changedIds
        )
        changedFields += diffTile(
            views = views,
            prev = prev.telemetry.storage,
            curr = curr.telemetry.storage,
            wrapId = R.id.hud_tile_storage_wrap,
            gaugeId = R.id.hud_gauge_storage,
            iconId = R.id.hud_icon_storage,
            valId = R.id.hud_val_storage,
            specId = R.id.hud_spec_storage,
            dynamicTint = false,
            batteryIcon = false,
            changedIds = changedIds
        )

        lastSentByWidget[appWidgetId] = curr.telemetry
        lastNativeSentByWidget[appWidgetId] = curr
        if (changedFields == 0) {
            return PartialDiffResult(views = null, changedFieldCount = 0)
        }
        return PartialDiffResult(
            views = views,
            changedFieldCount = changedFields,
            changedViewIdsForTests = changedIds
        )
    }

    private fun applyFullTile(
        views: RemoteViews,
        tile: SentTileState,
        wrapId: Int,
        innerId: Int,
        gaugeId: Int,
        iconId: Int,
        valId: Int,
        titleId: Int,
        specId: Int,
        tilePadX: Int,
        tilePadY: Int,
        barHeightDp: Float,
        iconSizeDp: Float,
        valTextSp: Float,
        titleTextSp: Float,
        specTextSp: Float,
        dynamicTint: Boolean,
        batteryIcon: Boolean
    ) {
        if (!tile.visible) {
            views.setViewVisibility(wrapId, View.GONE)
            return
        }
        views.setViewVisibility(wrapId, View.VISIBLE)
        views.setViewPadding(innerId, tilePadX, tilePadY, tilePadX, tilePadY)

        views.setTextViewTextSize(valId, TypedValue.COMPLEX_UNIT_SP, valTextSp)
        views.setTextViewTextSize(titleId, TypedValue.COMPLEX_UNIT_SP, titleTextSp)
        views.setTextViewTextSize(specId, TypedValue.COMPLEX_UNIT_SP, specTextSp)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setViewLayoutHeight(gaugeId, barHeightDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutWidth(iconId, iconSizeDp, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(iconId, iconSizeDp, TypedValue.COMPLEX_UNIT_DIP)
        }

        views.setProgressBar(gaugeId, PROGRESS_MAX, tile.progress, false)
        if (dynamicTint && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(gaugeId, "setProgressTintList", ColorStateList.valueOf(tile.accentArgb))
        }
        if (batteryIcon) {
            views.setImageViewResource(
                iconId,
                if (tile.isCharging) R.drawable.ic_widget_pill_battery_charging else R.drawable.ic_widget_pill_battery
            )
        }
        views.setTextViewText(valId, tile.valueText)
        if (tile.specText.isNotBlank()) {
            views.setViewVisibility(specId, View.VISIBLE)
            views.setTextViewText(specId, tile.specText)
            views.setTextColor(specId, tile.specColorArgb)
        } else {
            views.setViewVisibility(specId, View.GONE)
            views.setTextViewText(specId, "")
        }
    }

    private fun diffTile(
        views: RemoteViews,
        prev: SentTileState,
        curr: SentTileState,
        wrapId: Int,
        gaugeId: Int,
        iconId: Int,
        valId: Int,
        specId: Int,
        dynamicTint: Boolean,
        batteryIcon: Boolean,
        changedIds: MutableSet<Int>
    ): Int {
        if (prev == curr) return 0
        var count = 0

        if (prev.visible != curr.visible) {
            views.setViewVisibility(wrapId, if (curr.visible) View.VISIBLE else View.GONE)
            changedIds.add(wrapId)
            count++
        }
        if (!curr.visible) return count

        if (prev.progress != curr.progress) {
            views.setProgressBar(gaugeId, PROGRESS_MAX, curr.progress, false)
            changedIds.add(gaugeId)
            count++
        }
        if (dynamicTint && prev.accentArgb != curr.accentArgb && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(gaugeId, "setProgressTintList", ColorStateList.valueOf(curr.accentArgb))
            changedIds.add(gaugeId)
            count++
        }
        if (batteryIcon && prev.isCharging != curr.isCharging) {
            views.setImageViewResource(
                iconId,
                if (curr.isCharging) R.drawable.ic_widget_pill_battery_charging else R.drawable.ic_widget_pill_battery
            )
            changedIds.add(iconId)
            count++
        }
        if (prev.valueText != curr.valueText) {
            views.setTextViewText(valId, curr.valueText)
            changedIds.add(valId)
            count++
        }
        if (prev.specText != curr.specText || prev.specColorArgb != curr.specColorArgb) {
            if (curr.specText.isNotBlank()) {
                views.setViewVisibility(specId, View.VISIBLE)
                views.setTextViewText(specId, curr.specText)
                views.setTextColor(specId, curr.specColorArgb)
            } else {
                views.setViewVisibility(specId, View.GONE)
                views.setTextViewText(specId, "")
            }
            changedIds.add(specId)
            count++
        }
        return count
    }
}
