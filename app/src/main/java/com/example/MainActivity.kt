package com.example

import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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

    private fun saveCrashLog(text: String) {
        getSharedPreferences("onda_crash", Context.MODE_PRIVATE)
            .edit()
            .putString("last_crash", text)
            .commit()
    }

    private fun showCrashScreen(crashText: String) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111111"))
            setPadding(40, 100, 40, 60)
        }
        val title = TextView(this).apply {
            text = "Onda Crash Log (v1.0.3-crashlog)"
            setTextColor(Color.parseColor("#FF6B6B"))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 24)
        }
        val copyBtn = Button(this).apply {
            text = "Copy Log"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Onda Crash Log", crashText))
                Toast.makeText(this@MainActivity, "Copied!", Toast.LENGTH_SHORT).show()
            }
        }
        val clearBtn = Button(this).apply {
            text = "Clear & Retry"
            setOnClickListener {
                getSharedPreferences("onda_crash", Context.MODE_PRIVATE).edit().clear().commit()
                recreate()
            }
        }
        btnRow.addView(copyBtn)
        btnRow.addView(clearBtn)

        val scroll = ScrollView(this)
        val body = TextView(this).apply {
            text = crashText
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        scroll.addView(body)
        root.addView(title)
        root.addView(btnRow)
        root.addView(scroll)
        setContentView(root)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val trace = "Thread: ${thread.name}\n\n" + Log.getStackTraceString(throwable)
            runCatching { saveCrashLog(trace) }
            defaultHandler?.uncaughtException(thread, throwable)
        }

        super.onCreate(savedInstanceState)

        val savedCrash = getSharedPreferences("onda_crash", Context.MODE_PRIVATE)
            .getString("last_crash", null)
        if (!savedCrash.isNullOrBlank()) {
            showCrashScreen(savedCrash)
            return
        }

        try {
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

            // Force ViewModel init inside try/catch so startup crashes are shown on screen.
            val vm = viewModel
            setContent {
                val state by vm.uiState.collectAsStateWithLifecycle()
                OndaTheme(themeMode = state.prefs.themeMode) {
                    LauncherRootScreen(viewModel = vm)
                }
            }
        } catch (t: Throwable) {
            val trace = "onCreate crash:\n\n" + Log.getStackTraceString(t)
            saveCrashLog(trace)
            showCrashScreen(trace)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.resetTransientState()
        viewModel.refreshDefaultLauncherStatus()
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
        @Suppress("DEPRECATION")
        val aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        @Suppress("DEPRECATION")
        val shouldTrim = aggressive ||
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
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
