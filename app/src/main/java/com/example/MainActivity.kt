package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppThemeMode
import com.example.ui.HudAppShell
import com.example.ui.HudViewModel
import com.example.ui.theme.HudWidgetTheme
import com.example.widget.SystemHudWidgetProvider

class MainActivity : ComponentActivity() {
    private var pendingShortcut by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingShortcut = intent?.getStringExtra(SystemHudWidgetProvider.EXTRA_WIDGET_SHORTCUT)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            val viewModel: HudViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val lifecycleOwner = LocalLifecycleOwner.current
            val useDark = uiState.hudState.themeMode == AppThemeMode.DARK
            var appliedDark by remember { mutableStateOf(true) }

            LaunchedEffect(useDark) {
                if (useDark == appliedDark) return@LaunchedEffect
                appliedDark = useDark
                enableEdgeToEdge(
                    statusBarStyle = if (useDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    },
                    navigationBarStyle = if (useDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
            }

            LaunchedEffect(pendingShortcut) {
                val shortcut = pendingShortcut ?: return@LaunchedEffect
                pendingShortcut = null
                viewModel.handleWidgetShortcut(shortcut)
            }

            DisposableEffect(lifecycleOwner, viewModel) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> viewModel.setForegroundActive(true)
                        Lifecycle.Event.ON_RESUME -> viewModel.syncClockNow()
                        Lifecycle.Event.ON_STOP -> viewModel.setForegroundActive(false)
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    viewModel.setForegroundActive(false)
                }
            }

            HudWidgetTheme(themeMode = uiState.hudState.themeMode) {
                HudAppShell(
                    viewModel = viewModel,
                    uiState = uiState
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShortcut = intent.getStringExtra(SystemHudWidgetProvider.EXTRA_WIDGET_SHORTCUT)
    }
}
