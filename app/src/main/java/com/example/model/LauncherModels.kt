package com.example.model

import androidx.compose.ui.graphics.ImageBitmap
import com.example.ui.theme.OndaThemeMode

data class InstalledApp(
    val id: Int,
    val label: String,
    val packageName: String,
    val activityName: String,
    val icon: ImageBitmap? = null,
    val bucketIndex: Int,
    val isFavorite: Boolean = false,
    val isHidden: Boolean = false,
    val launchCount: Int = 0,
    val lastLaunchedMs: Long = 0L,
    val userSerial: Long = 0L,
) {
    val iconKey: String get() = "$userSerial:$packageName/$activityName"
}

enum class PhysicsPreset(val index: Int) {
    FLUID(0),
    SNAPPY(1),
    SILK(2);

    companion object {
        fun fromIndex(index: Int): PhysicsPreset = entries.firstOrNull { it.index == index } ?: FLUID
    }
}

data class EngineTelemetry(
    val version: String = "Unavailable",
    val abiInfo: String = "Not loaded",
    val isNativeActive: Boolean = false,
    val lastStepMicros: Float = 0f,
    val frameCount: Long = 0L,
    val activeSpringsMask: Int = 0,
    val totalIndexedApps: Int = 0,
    val visibleApps: Int = 0,
    val favoriteApps: Int = 0,
    val scrollOffsetPx: Float = 0f,
    val scrollVelocityPx: Float = 0f,
    val waveProgress: Float = 0f,
    val presetIndex: Int = 0,
    val isLowRamDevice: Boolean = false,
    val iconCacheKb: Int = 0,
)

data class LauncherPrefs(
    val favorites: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val launchCounts: Map<String, Int> = emptyMap(),
    val lastLaunchTimes: Map<String, Long> = emptyMap(),
    val themeMode: OndaThemeMode = OndaThemeMode.SYSTEM,
    val wallpaperKey: String = "system_wallpaper",
    val fontStyle: com.example.ui.theme.OndaFontStyle = com.example.ui.theme.OndaFontStyle.SYSTEM,
    val fontFamilyKey: String = "outfit",
    val physicsPreset: PhysicsPreset = PhysicsPreset.FLUID,
    val showAppIcons: Boolean = true,
    val showWavePreview: Boolean = true,
    val use24HourClock: Boolean = false,
    val enableHaptics: Boolean = true,
    val enableDynamicIsland: Boolean = true,
    val enableWebSuggestions: Boolean = true,
    val railOnLeft: Boolean = false,
    val homeClockYFraction: Float = 0.04f,
    val homeAppsYFraction: Float = 1.0f,
    val onboardingSeeded: Boolean = false,
)

data class FrameSnapshot(
    val scrollY: Float = 0f,
    val scrollVelocity: Float = 0f,
    val waveProgress: Float = 0f,
    val waveFocusY: Float = 0f,
    val appOpenProgress: Float = 0f,
    val searchProgress: Float = 0f,
    val pullHintProgress: Float = 0f,
    val activeBucket: Int = 0,
)

enum class LauncherSurface {
    HOME,
    ALL_APPS,
}

data class MediaTrackState(
    val packageName: String,
    val title: String,
    val artist: String,
    val artwork: ImageBitmap?,
    val isPlaying: Boolean,
    val canSkipNext: Boolean,
    val canSkipPrevious: Boolean,
)

data class CallIslandState(
    val key: String,
    val packageName: String,
    val title: String,
    val subtitle: String,
    val isIncoming: Boolean,
    val startTimeMs: Long,
    val startElapsedMs: Long,
    val canEndCall: Boolean,
)

data class AppNotificationPreview(
    val packageName: String,
    val title: String,
    val text: String,
    val count: Int,
    val latestWhenMs: Long,
    val canReply: Boolean = false,
)

