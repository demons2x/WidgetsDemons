package com.example

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.robolectric.Shadows

/**
 * Shared Robolectric JUnit rule that:
 * 1. Publishes a valid sticky ACTION_BATTERY_CHANGED broadcast so WorkManager's
 *    BatteryNotLowController never throws NPE when production battery constraints run.
 * 2. Initializes WorkManager in deterministic synchronous test mode via WorkManagerTestInitHelper.
 * 3. Cancels and prunes all queued/periodic work and closes the test WorkDatabase on teardown.
 */
class WorkManagerTestRule : TestWatcher() {

    override fun starting(description: Description) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val batteryIntent = Intent(Intent.ACTION_BATTERY_CHANGED).apply {
            putExtra(BatteryManager.EXTRA_PRESENT, true)
            putExtra(BatteryManager.EXTRA_LEVEL, 80)
            putExtra(BatteryManager.EXTRA_SCALE, 100)
            putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
            putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            putExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD)
            putExtra(BatteryManager.EXTRA_TEMPERATURE, 300)
        }
        @Suppress("DEPRECATION")
        context.sendStickyBroadcast(batteryIntent)

        val config = Configuration.Builder()
            .setMinimumLoggingLevel(Log.WARN)
            .setExecutor(SynchronousExecutor())
            .setTaskExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    override fun finished(description: Description) {
        runCatching {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val wm = WorkManager.getInstance(context)
            wm.cancelAllWork().result.get()
            wm.pruneWork().result.get()
        }
        runCatching {
            WorkManagerTestInitHelper.closeWorkDatabase()
        }
    }
}
