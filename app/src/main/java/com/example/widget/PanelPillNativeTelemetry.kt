package com.example.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.example.R
import com.example.graphics.ConditionalRenderingEngine.StateField
import com.example.model.HudTelemetryMetrics
import com.example.model.HudTelemetryState
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Native RemoteViews telemetry overlay & per-widget diffing for PANEL_PILL_GLASS_5X2 ONLY.
 *
 * - Keeps battery, temperature, RAM, and storage in native ProgressBar + TextView widgets.
 * - Remembers last-sent field values per appWidgetId so telemetry-only updates emit ONLY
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

    internal data class PartialDiffResult(
        val views: RemoteViews?,
        val changedFieldCount: Int,
        val changedViewIdsForTests: Set<Int> = emptySet()
    )

    private val lastSentByWidget = ConcurrentHashMap<Int, SentTelemetryState>()

    private val TELEMETRY_ONLY_FIELDS = setOf(
        StateField.BATTERY,
        StateField.TEMPERATURE,
        StateField.RAM,
        StateField.STORAGE
    )

    private const val PROGRESS_MAX = 100
    private val RAM_ACCENT = Color.parseColor("#B967FF")
    private val RAM_SPEC_COLOR = Color.parseColor("#F4E5FF")
    private val STORAGE_ACCENT = Color.parseColor("#24CEFF")
    private val STORAGE_SPEC_COLOR = Color.parseColor("#DCF9FF")

    fun isTelemetryOnlyChange(changedFields: Set<StateField>): Boolean {
        return changedFields.isNotEmpty() && changedFields.all { it in TELEMETRY_ONLY_FIELDS }
    }

    fun hasCommittedStateForAll(appWidgetIds: IntArray): Boolean {
        if (appWidgetIds.isEmpty()) return false
        return appWidgetIds.all { lastSentByWidget.containsKey(it) }
    }

    fun getLastSentForTests(appWidgetId: Int): SentTelemetryState? = lastSentByWidget[appWidgetId]

    fun clearWidget(appWidgetId: Int) {
        lastSentByWidget.remove(appWidgetId)
    }

    fun clearAll() {
        lastSentByWidget.clear()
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
     * Populates tile geometry + ALL 4 native telemetry views on a full RemoteViews update
     * (never leaves fields blank or stale after updateAppWidget / process restart / reboot).
     */
    fun applyFull(
        context: Context,
        views: RemoteViews,
        state: HudTelemetryState,
        widgetWidthDp: Float,
        widgetHeightDp: Float,
        appWidgetId: Int? = null
    ) {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val safeWidthDp = widgetWidthDp.coerceAtLeast(120f)
        val safeHeightDp = widgetHeightDp.coerceAtLeast(60f)
        val containerWPx = (safeWidthDp * density).roundToInt().coerceAtLeast(1)
        val containerHPx = (safeHeightDp * density).roundToInt().coerceAtLeast(1)
        val layout = PanelPillHudWidgetRenderer.computeNativeTelemetryLayout(
            state = state,
            containerWidth = containerWPx.toFloat(),
            containerHeight = containerHPx.toFloat()
        )
        val desired = computeDesiredState(state)
        val hasAnyTile = layout.tiles.isNotEmpty()
        views.setViewVisibility(R.id.hud_native_telemetry_layer, if (hasAnyTile) View.VISIBLE else View.GONE)

        applyFullTile(
            views = views,
            bounds = layout.tiles[0],
            containerWPx = containerWPx,
            containerHPx = containerHPx,
            tile = desired.battery,
            wrapId = R.id.hud_tile_battery_wrap,
            innerId = R.id.hud_tile_battery_inner,
            gaugeId = R.id.hud_gauge_battery,
            iconId = R.id.hud_icon_battery,
            valId = R.id.hud_val_battery,
            titleId = R.id.hud_title_battery,
            specId = R.id.hud_spec_battery,
            dynamicTint = true,
            batteryIcon = true
        )
        applyFullTile(
            views = views,
            bounds = layout.tiles[1],
            containerWPx = containerWPx,
            containerHPx = containerHPx,
            tile = desired.temp,
            wrapId = R.id.hud_tile_temp_wrap,
            innerId = R.id.hud_tile_temp_inner,
            gaugeId = R.id.hud_gauge_temp,
            iconId = R.id.hud_icon_temp,
            valId = R.id.hud_val_temp,
            titleId = R.id.hud_title_temp,
            specId = R.id.hud_spec_temp,
            dynamicTint = true,
            batteryIcon = false
        )
        applyFullTile(
            views = views,
            bounds = layout.tiles[2],
            containerWPx = containerWPx,
            containerHPx = containerHPx,
            tile = desired.ram,
            wrapId = R.id.hud_tile_ram_wrap,
            innerId = R.id.hud_tile_ram_inner,
            gaugeId = R.id.hud_gauge_ram,
            iconId = R.id.hud_icon_ram,
            valId = R.id.hud_val_ram,
            titleId = R.id.hud_title_ram,
            specId = R.id.hud_spec_ram,
            dynamicTint = false,
            batteryIcon = false
        )
        applyFullTile(
            views = views,
            bounds = layout.tiles[3],
            containerWPx = containerWPx,
            containerHPx = containerHPx,
            tile = desired.storage,
            wrapId = R.id.hud_tile_storage_wrap,
            innerId = R.id.hud_tile_storage_inner,
            gaugeId = R.id.hud_gauge_storage,
            iconId = R.id.hud_icon_storage,
            valId = R.id.hud_val_storage,
            titleId = R.id.hud_title_storage,
            specId = R.id.hud_spec_storage,
            dynamicTint = false,
            batteryIcon = false
        )

        if (appWidgetId != null) {
            lastSentByWidget[appWidgetId] = desired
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
        bounds: PanelPillHudWidgetRenderer.NativeTileBounds?,
        containerWPx: Int,
        containerHPx: Int,
        tile: SentTileState,
        wrapId: Int,
        innerId: Int,
        gaugeId: Int,
        iconId: Int,
        valId: Int,
        titleId: Int,
        specId: Int,
        dynamicTint: Boolean,
        batteryIcon: Boolean
    ) {
        if (!tile.visible || bounds == null) {
            views.setViewVisibility(wrapId, View.GONE)
            return
        }
        views.setViewVisibility(wrapId, View.VISIBLE)

        val padLeft = (bounds.leftNorm * containerWPx).roundToInt().coerceIn(0, containerWPx)
        val padTop = (bounds.topNorm * containerHPx).roundToInt().coerceIn(0, containerHPx)
        val padRight = ((1f - bounds.rightNorm) * containerWPx).roundToInt().coerceIn(0, containerWPx)
        val padBottom = ((1f - bounds.bottomNorm) * containerHPx).roundToInt().coerceIn(0, containerHPx)
        views.setViewPadding(wrapId, padLeft, padTop, padRight, padBottom)

        val tileWPx = (containerWPx - padLeft - padRight).coerceAtLeast(1)
        val tileHPx = (containerHPx - padTop - padBottom).coerceAtLeast(1)
        val innerPadX = (tileWPx * bounds.barPadXFraction).roundToInt().coerceIn(2, 64)
        views.setViewPadding(innerId, innerPadX, 0, innerPadX, 0)

        val barHPx = (tileHPx * bounds.barHeightFraction).roundToInt().coerceIn(14, 120)
        val valTextPx = (bounds.valTextSizeLogical * bounds.scaleToLogical).coerceIn(10f, 64f)
        val rowTextPx = (bounds.rowTextSizeLogical * bounds.scaleToLogical).coerceIn(9f, 48f)
        val specTextPx = (rowTextPx * 0.94f).coerceIn(8.5f, 44f)

        views.setTextViewTextSize(valId, TypedValue.COMPLEX_UNIT_PX, valTextPx)
        views.setTextViewTextSize(titleId, TypedValue.COMPLEX_UNIT_PX, rowTextPx)
        views.setTextViewTextSize(specId, TypedValue.COMPLEX_UNIT_PX, specTextPx)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setViewLayoutHeight(gaugeId, barHPx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
            val iconSizePx = (barHPx * 0.56f).roundToInt().coerceIn(10, 48)
            views.setViewLayoutWidth(iconId, iconSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
            views.setViewLayoutHeight(iconId, iconSizePx.toFloat(), TypedValue.COMPLEX_UNIT_PX)
            val iconMarginStart = (barHPx * 0.34f).roundToInt().coerceIn(4, 28)
            views.setViewLayoutMargin(iconId, RemoteViews.MARGIN_START, iconMarginStart.toFloat(), TypedValue.COMPLEX_UNIT_PX)
            val valMarginEnd = (barHPx * 0.34f).roundToInt().coerceIn(4, 28)
            views.setViewLayoutMargin(valId, RemoteViews.MARGIN_END, valMarginEnd.toFloat(), TypedValue.COMPLEX_UNIT_PX)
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
