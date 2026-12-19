package com.example.widget

/**
 * Guards minute-based widget clock redraws so multiple triggers (AlarmManager,
 * ACTION_TIME_TICK, and in-app sync) cannot re-render or push duplicate RemoteViews
 * within the same epoch minute.
 */
internal object ClockRedrawGuard {
    fun epochMinute(timeMillis: Long = System.currentTimeMillis()): Long = timeMillis / 60_000L

    fun isDuplicateMinuteTick(
        lastRenderedEpochMinute: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        return lastRenderedEpochMinute >= 0L && lastRenderedEpochMinute == epochMinute(nowMillis)
    }

    fun shouldSkipClockTick(
        lastRenderedEpochMinute: Long,
        nowMillis: Long,
        hasRenderedOnce: Boolean,
        forceRender: Boolean = false
    ): Boolean {
        if (forceRender || !hasRenderedOnce) return false
        return isDuplicateMinuteTick(lastRenderedEpochMinute, nowMillis)
    }
}
