package com.example.graphics

import com.example.model.HudTelemetryState
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Module B — Event-Driven State Engine.
 *
 * Replaces polling-based UI update decisions with strict state comparison,
 * dirty flags, dependency-aware field-level diffing, and lifecycle visibility gating.
 */
object ConditionalRenderingEngine {

    enum class RenderDecision {
        RENDER,
        SKIP_INVISIBLE,
        SKIP_UNCHANGED
    }

    enum class StateField {
        CLOCK,
        DATE_LOCATION,
        WEATHER_TEMP,
        WEATHER_CONDITION,
        WEATHER_HUMIDITY,
        WEATHER_WIND_UV,
        BATTERY,
        TEMPERATURE,
        RAM,
        STORAGE,
        SETTINGS,
        LAYOUT
    }

    /**
     * Single canonical immutable snapshot of the values that affect rendered widget UI.
     * Shared across both Combo and Preset widget rendering paths (V7).
     */
    data class WidgetStateSnapshot(
        val hourText: String,
        val minuteText: String,
        val displayedSecond: Int = -1,
        val use24Hour: Boolean,
        val dateAndLocationKey: String,
        val currentTempC: Int?,
        val highLowTempKey: String,
        val weatherConditionKey: String,
        val humidityPercent: Int?,
        val windUvKey: String,
        val batteryKey: String,
        val thermalKey: String,
        val ramKey: String,
        val storageKey: String,
        val settingsKey: String,
        val layoutKey: String
    ) {
        fun toSignatureString(surfaceTag: String): String = buildString(256) {
            append(surfaceTag).append('|')
            append(hourText).append(':').append(minuteText).append(':').append(displayedSecond).append('|')
            append(use24Hour).append('|')
            append(dateAndLocationKey).append('|')
            append(currentTempC).append('|')
            append(highLowTempKey).append('|')
            append(weatherConditionKey).append('|')
            append(humidityPercent).append('|')
            append(windUvKey).append('|')
            append(batteryKey).append('|')
            append(thermalKey).append('|')
            append(ramKey).append('|')
            append(storageKey).append('|')
            append(settingsKey).append('|')
            append(layoutKey)
        }

        companion object {
            fun from(
                state: HudTelemetryState,
                aspectRatio: Float,
                hasAnimOverlay: Boolean = false,
                honorGlassActive: Boolean = false
            ): WidgetStateSnapshot {
                val showSeconds = state.customization.showSeconds
                val displayedSecond = if (showSeconds) state.second else -1
                val weatherUpdatedAtMinute = state.weatherUpdatedAtMillis / 60_000L
                val crDp = com.example.model.WidgetCornerRadius.clampDp(state.customization.widgetCornerRadiusDp)
                return WidgetStateSnapshot(
                    hourText = state.hourText,
                    minuteText = state.minuteText,
                    displayedSecond = displayedSecond,
                    use24Hour = state.use24Hour,
                    dateAndLocationKey = "${state.gregorianDateText}|${state.lunarDateText}|${state.locationName}",
                    currentTempC = state.currentTempC,
                    highLowTempKey = "${state.highTempC}|${state.lowTempC}|${state.useFahrenheit}",
                    weatherConditionKey = "${state.weatherCode}|${state.weatherEffect.name}|${state.isDay}|${state.isWeatherLoading}|${state.isWeatherStale}|${state.weatherSource.name}|${state.weatherConditionLabel}|wm=$weatherUpdatedAtMinute",
                    humidityPercent = state.humidityPercent,
                    windUvKey = "${state.windSpeedKmh?.roundToInt()}|${state.windSpeedUnit.name}|${state.uvIndex?.roundToInt()}",
                    batteryKey = "${state.batteryPercent}|${state.batteryAvailable}|${state.isCharging}",
                    thermalKey = "${(state.batteryTempC * 10f).roundToInt()}|${state.batteryTempAvailable}",
                    ramKey = "${state.ramUsedPercent}|${state.ramAvailable}|${(state.ramUsedGb * 10f).roundToInt()}|${(state.ramTotalGb * 10f).roundToInt()}",
                    storageKey = "${state.storageUsedPercent}|${state.storageAvailable}|${(state.storageUsedGb * 10f).roundToInt()}|${(state.storageTotalGb * 10f).roundToInt()}",
                    settingsKey = "${state.themeMode.name}|${(state.panelOpacity * 100f).roundToInt()}|${state.customization.clockStyle.name}|${state.customization.accentColorArgb}|${state.customization.backgroundTintArgb}|${(state.customization.fontScale * 100f).roundToInt()}|${(state.customization.spacingScale * 100f).roundToInt()}|cr=$crDp|sec=$showSeconds|${state.customization.showLunarDate}|${state.customization.showWeatherSection}|${state.customization.showBatteryTab}|${state.customization.showTempTab}|${state.customization.showRamTab}|${state.customization.showStorageTab}|anim=${state.customization.enableWidgetWeatherAnimation}|$hasAnimOverlay|hg=$honorGlassActive",
                    layoutKey = "${(aspectRatio * 100f).roundToInt()}"
                )
            }
        }
    }

    data class UpdateDecision(
        val decision: RenderDecision,
        val changedFields: Set<StateField>
    ) {
        val shouldRender: Boolean
            get() = decision == RenderDecision.RENDER
    }

    private data class SurfaceState(
        @Volatile var lastSignature: String? = null,
        @Volatile var lastSnapshot: WidgetStateSnapshot? = null,
        @Volatile var visible: Boolean = true,
        @Volatile var dirty: Boolean = true,
        val dirtyRegions: MutableSet<String> = ConcurrentHashMap.newKeySet()
    )

    private val surfaces = ConcurrentHashMap<String, SurfaceState>()
    private val renderAllowedCount = AtomicLong(0L)
    private val renderSkippedUnchangedCount = AtomicLong(0L)
    private val renderSkippedInvisibleCount = AtomicLong(0L)
    private val dirtyInvalidationCount = AtomicLong(0L)
    private val fieldDiffsComputed = AtomicLong(0L)
    private val totalChangedFieldsProcessed = AtomicLong(0L)

    /**
     * Computes the exact set of visible fields that changed between [previous] and [current].
     * Unchanged fields are never added, enabling targeted partial updates.
     */
    fun computeFieldDiff(
        previous: WidgetStateSnapshot?,
        current: WidgetStateSnapshot
    ): Set<StateField> {
        fieldDiffsComputed.incrementAndGet()
        if (previous == null) {
            val all = StateField.entries.toSet()
            totalChangedFieldsProcessed.addAndGet(all.size.toLong())
            return all
        }
        val changed = LinkedHashSet<StateField>(4)
        if (previous.hourText != current.hourText ||
            previous.minuteText != current.minuteText ||
            previous.displayedSecond != current.displayedSecond ||
            previous.use24Hour != current.use24Hour
        ) {
            changed.add(StateField.CLOCK)
        }
        if (previous.dateAndLocationKey != current.dateAndLocationKey) changed.add(StateField.DATE_LOCATION)
        if (previous.currentTempC != current.currentTempC ||
            previous.highLowTempKey != current.highLowTempKey
        ) {
            changed.add(StateField.WEATHER_TEMP)
        }
        if (previous.weatherConditionKey != current.weatherConditionKey) changed.add(StateField.WEATHER_CONDITION)
        if (previous.humidityPercent != current.humidityPercent) changed.add(StateField.WEATHER_HUMIDITY)
        if (previous.windUvKey != current.windUvKey) changed.add(StateField.WEATHER_WIND_UV)
        if (previous.batteryKey != current.batteryKey) changed.add(StateField.BATTERY)
        if (previous.thermalKey != current.thermalKey) changed.add(StateField.TEMPERATURE)
        if (previous.ramKey != current.ramKey) changed.add(StateField.RAM)
        if (previous.storageKey != current.storageKey) changed.add(StateField.STORAGE)
        if (previous.settingsKey != current.settingsKey) changed.add(StateField.SETTINGS)
        if (previous.layoutKey != current.layoutKey) changed.add(StateField.LAYOUT)
        totalChangedFieldsProcessed.addAndGet(changed.size.toLong())
        return changed
    }

    fun evaluateSnapshotUpdate(
        surfaceId: String,
        snapshot: WidgetStateSnapshot,
        force: Boolean = false
    ): UpdateDecision {
        val state = surfaces.computeIfAbsent(surfaceId) { SurfaceState() }
        if (!force && !state.visible) {
            renderSkippedInvisibleCount.incrementAndGet()
            return UpdateDecision(RenderDecision.SKIP_INVISIBLE, emptySet())
        }
        val diff = computeFieldDiff(state.lastSnapshot, snapshot)
        if (!force && !state.dirty && diff.isEmpty()) {
            renderSkippedUnchangedCount.incrementAndGet()
            return UpdateDecision(RenderDecision.SKIP_UNCHANGED, emptySet())
        }
        renderAllowedCount.incrementAndGet()
        return UpdateDecision(RenderDecision.RENDER, diff)
    }

    fun commitSnapshot(surfaceId: String, snapshot: WidgetStateSnapshot, signature: String = "") {
        val state = surfaces.computeIfAbsent(surfaceId) { SurfaceState() }
        state.lastSnapshot = snapshot
        if (signature.isNotEmpty()) {
            state.lastSignature = signature
        }
        state.dirty = false
        state.dirtyRegions.clear()
    }

    fun setSurfaceVisible(surfaceId: String, visible: Boolean) {
        val state = surfaces.computeIfAbsent(surfaceId) { SurfaceState() }
        val becameVisible = !state.visible && visible
        state.visible = visible
        if (becameVisible) {
            state.dirty = true
        }
    }

    fun markDirty(surfaceId: String, regionTag: String = REGION_ALL) {
        val state = surfaces.computeIfAbsent(surfaceId) { SurfaceState() }
        state.dirty = true
        state.dirtyRegions.add(regionTag)
        dirtyInvalidationCount.incrementAndGet()
    }

    fun shouldRender(
        surfaceId: String,
        stateSignature: String,
        force: Boolean = false
    ): RenderDecision {
        val state = surfaces.computeIfAbsent(surfaceId) { SurfaceState() }
        if (!force && !state.visible) {
            renderSkippedInvisibleCount.incrementAndGet()
            return RenderDecision.SKIP_INVISIBLE
        }
        val unchanged = !force && !state.dirty && state.lastSignature == stateSignature
        if (unchanged) {
            renderSkippedUnchangedCount.incrementAndGet()
            return RenderDecision.SKIP_UNCHANGED
        }
        renderAllowedCount.incrementAndGet()
        return RenderDecision.RENDER
    }

    fun commitRendered(surfaceId: String, stateSignature: String) {
        val state = surfaces.computeIfAbsent(surfaceId) { SurfaceState() }
        state.lastSignature = stateSignature
        state.dirty = false
        state.dirtyRegions.clear()
    }

    fun consumePendingRegions(surfaceId: String): Set<String> {
        val state = surfaces[surfaceId] ?: return emptySet()
        if (state.dirtyRegions.isEmpty()) return emptySet()
        val snapshot = state.dirtyRegions.toSet()
        state.dirtyRegions.clear()
        return snapshot
    }

    fun unregisterSurface(surfaceId: String) {
        surfaces.remove(surfaceId)
    }

    data class RenderStats(
        val trackedSurfaces: Int,
        val renderAllowedCount: Long,
        val renderSkippedUnchangedCount: Long,
        val renderSkippedInvisibleCount: Long,
        val dirtyInvalidationCount: Long,
        val fieldDiffsComputed: Long,
        val totalChangedFieldsProcessed: Long
    ) {
        val totalSkippedCount: Long
            get() = renderSkippedUnchangedCount + renderSkippedInvisibleCount
    }

    fun stats(): RenderStats = RenderStats(
        trackedSurfaces = surfaces.size,
        renderAllowedCount = renderAllowedCount.get(),
        renderSkippedUnchangedCount = renderSkippedUnchangedCount.get(),
        renderSkippedInvisibleCount = renderSkippedInvisibleCount.get(),
        dirtyInvalidationCount = dirtyInvalidationCount.get(),
        fieldDiffsComputed = fieldDiffsComputed.get(),
        totalChangedFieldsProcessed = totalChangedFieldsProcessed.get()
    )

    internal fun resetForTests() {
        surfaces.clear()
        renderAllowedCount.set(0L)
        renderSkippedUnchangedCount.set(0L)
        renderSkippedInvisibleCount.set(0L)
        dirtyInvalidationCount.set(0L)
        fieldDiffsComputed.set(0L)
        totalChangedFieldsProcessed.set(0L)
    }

    const val REGION_ALL = "all"
    const val REGION_CLOCK = "clock"
    const val REGION_WEATHER = "weather"
    const val REGION_METRICS = "metrics"
}
