package com.example

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.LauncherSurface
import com.example.ui.screens.LauncherRootScreen
import com.example.ui.theme.OndaTheme
import com.example.viewmodel.LauncherViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: LauncherViewModel by viewModels()

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Skip mid-update removals (EXTRA_REPLACING == true) to avoid icon flicker & double scans.
            val isReplacing = intent?.getBooleanExtra(Intent.EXTRA_REPLACING, false) == true
            if (intent?.action == Intent.ACTION_PACKAGE_REMOVED && isReplacing) {
                return
            }
            viewModel.reloadInstalledAppsDebounced()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(packageReceiver, filter)
        }

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            OndaTheme(
                themeMode = state.prefs.themeMode,
                systemPalette = state.systemWallpaperPalette,
                fontStyle = state.prefs.fontStyle,
                fontFamilyKey = state.prefs.fontFamilyKey,
            ) {
                LauncherRootScreen(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.resetTransientState()
        viewModel.refreshDefaultLauncherStatus()
        viewModel.refreshSystemWallpaperPalette()
        viewModel.refreshMediaAccess()
        viewModel.refreshTelemetry()
    }

    override fun onPause() {
        viewModel.onRailTouchStateChanged(false)
        viewModel.engine.trimBuffers()
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val isUiHidden = level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        @Suppress("DEPRECATION")
        val isRunningLow = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        @Suppress("DEPRECATION")
        val isBackgroundPressure = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        val aggressive = isRunningLow || isBackgroundPressure
        @Suppress("DEPRECATION")
        val shouldTrim = aggressive || isUiHidden ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
        if (shouldTrim) {
            viewModel.onTrimMemory(aggressive = aggressive)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        viewModel.onTrimMemory(aggressive = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing system Home while on Onda cleanly collapses overlays back to the calm Home screen.
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            viewModel.resetTransientState()
            viewModel.closeSearch()
            viewModel.closeSettings()
            viewModel.closeAppMenu()
            viewModel.openSurface(LauncherSurface.HOME)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(packageReceiver) }
        super.onDestroy()
    }
}
