package com.example

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.example.util.DeviceAppLauncher
import com.example.widget.SystemHudWidgetProvider

/**
 * Lightweight invisible Activity used by Home Screen widget hotspots so tapping
 * the Flip Clock or Weather Icon executes full multi-fallback Intent resolution
 * without Android 12+ background trampoline restrictions or flashing MainActivity.
 */
class WidgetShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shortcut = intent?.getStringExtra(SystemHudWidgetProvider.EXTRA_WIDGET_SHORTCUT)
        when (shortcut) {
            SystemHudWidgetProvider.SHORTCUT_CLOCK -> {
                if (!DeviceAppLauncher.openClockSettings(this)) {
                    Toast.makeText(
                        this,
                        "Không tìm thấy ứng dụng Đồng hồ / Báo thức trên thiết bị.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            SystemHudWidgetProvider.SHORTCUT_WEATHER -> {
                if (!DeviceAppLauncher.openWeatherApp(this)) {
                    Toast.makeText(
                        this,
                        "Thiết bị chưa cài ứng dụng Thời tiết mặc định.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
