package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.LauncherPrefs
import com.example.model.PhysicsPreset
import com.example.ui.theme.OndaThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.ondaDataStore: DataStore<Preferences> by preferencesDataStore(name = "onda_prefs")

class LauncherPreferences(private val context: Context) {

    private object Keys {
        val FAVORITES = stringPreferencesKey("favorites_csv")
        val HIDDEN = stringPreferencesKey("hidden_csv")
        val LAUNCH_COUNTS = stringPreferencesKey("launch_counts_packed")
        val LAST_LAUNCH = stringPreferencesKey("last_launch_packed")
        val THEME_MODE = intPreferencesKey("theme_mode")
        val WALLPAPER_KEY = stringPreferencesKey("wallpaper_key")
        val FONT_STYLE = intPreferencesKey("font_style")
        val FONT_FAMILY_KEY = stringPreferencesKey("font_family_key")
        val PHYSICS_PRESET = intPreferencesKey("physics_preset")
        val SHOW_ICONS = booleanPreferencesKey("show_icons")
        val SHOW_WAVE_PREVIEW = booleanPreferencesKey("show_wave_preview")
        val CLOCK_24H = booleanPreferencesKey("clock_24h")
        val ENABLE_HAPTICS = booleanPreferencesKey("enable_haptics")
        val DYNAMIC_ISLAND = booleanPreferencesKey("enable_dynamic_island")
        val WEB_SUGGESTIONS = booleanPreferencesKey("enable_web_suggestions")
        val RAIL_ON_LEFT = booleanPreferencesKey("rail_on_left")
        val HOME_CLOCK_Y = floatPreferencesKey("home_clock_y_fraction")
        val HOME_APPS_Y = floatPreferencesKey("home_apps_y_fraction")
        val SEEDED = booleanPreferencesKey("favorites_seeded")
    }

    val prefsFlow: Flow<LauncherPrefs> = context.ondaDataStore.data.map { p ->
        val favs = p[Keys.FAVORITES]
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val hidden = p[Keys.HIDDEN]
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
        LauncherPrefs(
            favorites = favs,
            hidden = hidden,
            launchCounts = decodeIntMap(p[Keys.LAUNCH_COUNTS]),
            lastLaunchTimes = decodeLongMap(p[Keys.LAST_LAUNCH]),
            themeMode = OndaThemeMode.fromId(p[Keys.THEME_MODE] ?: OndaThemeMode.SYSTEM.id),
            wallpaperKey = run {
                val mode = OndaThemeMode.fromId(p[Keys.THEME_MODE] ?: OndaThemeMode.SYSTEM.id)
                com.example.ui.theme.WallpaperCatalog.resolve(p[Keys.WALLPAPER_KEY], mode).key
            },
            fontStyle = com.example.ui.theme.OndaFontStyle.fromId(p[Keys.FONT_STYLE] ?: com.example.ui.theme.OndaFontStyle.SYSTEM.id),
            fontFamilyKey = p[Keys.FONT_FAMILY_KEY]?.takeIf { it.isNotBlank() } ?: when (p[Keys.FONT_STYLE]) {
                com.example.ui.theme.OndaFontStyle.SERIF.id -> "serif"
                com.example.ui.theme.OndaFontStyle.MONO.id -> "monospace"
                else -> "outfit"
            },
            physicsPreset = PhysicsPreset.fromIndex(p[Keys.PHYSICS_PRESET] ?: PhysicsPreset.FLUID.index),
            showAppIcons = p[Keys.SHOW_ICONS] ?: true,
            showWavePreview = p[Keys.SHOW_WAVE_PREVIEW] ?: true,
            use24HourClock = p[Keys.CLOCK_24H] ?: false,
            enableHaptics = p[Keys.ENABLE_HAPTICS] ?: true,
            enableDynamicIsland = p[Keys.DYNAMIC_ISLAND] ?: true,
            enableWebSuggestions = p[Keys.WEB_SUGGESTIONS] ?: true,
            railOnLeft = p[Keys.RAIL_ON_LEFT] ?: false,
            homeClockYFraction = (p[Keys.HOME_CLOCK_Y] ?: 0.04f).coerceIn(0f, 1f),
            homeAppsYFraction = (p[Keys.HOME_APPS_Y] ?: 1.0f).coerceIn(0f, 1f),
            onboardingSeeded = p[Keys.SEEDED] ?: false,
        )
    }

    suspend fun saveSeededFavorites(packages: List<String>) {
        context.ondaDataStore.edit { p ->
            if (p[Keys.SEEDED] != true) {
                p[Keys.FAVORITES] = packages.joinToString(",")
                p[Keys.SEEDED] = true
            }
        }
    }

    suspend fun toggleFavorite(packageName: String) {
        context.ondaDataStore.edit { p ->
            val current = p[Keys.FAVORITES]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toMutableList()
                ?: mutableListOf()
            if (current.contains(packageName)) {
                current.remove(packageName)
            } else {
                current.add(packageName)
            }
            p[Keys.FAVORITES] = current.joinToString(",")
            p[Keys.SEEDED] = true
        }
    }

    suspend fun toggleHidden(packageName: String) {
        context.ondaDataStore.edit { p ->
            val hidden = p[Keys.HIDDEN]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toMutableSet()
                ?: mutableSetOf()
            if (hidden.contains(packageName)) {
                hidden.remove(packageName)
            } else {
                hidden.add(packageName)
                // Also remove from favorites when hiding.
                val favs = p[Keys.FAVORITES]
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() && it != packageName }
                    ?: emptyList()
                p[Keys.FAVORITES] = favs.joinToString(",")
            }
            p[Keys.HIDDEN] = hidden.joinToString(",")
        }
    }

    suspend fun recordLaunch(packageName: String, timestampMs: Long) {
        context.ondaDataStore.edit { p ->
            val counts = decodeIntMap(p[Keys.LAUNCH_COUNTS]).toMutableMap()
            counts[packageName] = (counts[packageName] ?: 0) + 1
            p[Keys.LAUNCH_COUNTS] = encodeMap(counts)

            val times = decodeLongMap(p[Keys.LAST_LAUNCH]).toMutableMap()
            times[packageName] = timestampMs
            p[Keys.LAST_LAUNCH] = encodeMap(times)
        }
    }

    suspend fun setThemeMode(mode: OndaThemeMode) {
        context.ondaDataStore.edit { p ->
            p[Keys.THEME_MODE] = mode.id
            val resolved = com.example.ui.theme.WallpaperCatalog.resolve(p[Keys.WALLPAPER_KEY], mode)
            p[Keys.WALLPAPER_KEY] = resolved.key
        }
    }

    suspend fun setWallpaperKey(key: String) {
        context.ondaDataStore.edit { p ->
            val match = com.example.ui.theme.WallpaperCatalog.all.firstOrNull { it.key == key }
            if (match != null) {
                p[Keys.THEME_MODE] = match.themeMode.id
                p[Keys.WALLPAPER_KEY] = match.key
            }
        }
    }

    suspend fun setFontStyle(style: com.example.ui.theme.OndaFontStyle) {
        context.ondaDataStore.edit {
            it[Keys.FONT_STYLE] = style.id
            it[Keys.FONT_FAMILY_KEY] = when (style) {
                com.example.ui.theme.OndaFontStyle.SYSTEM -> "system"
                com.example.ui.theme.OndaFontStyle.SERIF -> "serif"
                com.example.ui.theme.OndaFontStyle.MONO -> "monospace"
            }
        }
    }

    suspend fun setFontFamilyKey(key: String) {
        context.ondaDataStore.edit {
            it[Keys.FONT_FAMILY_KEY] = key
            it[Keys.FONT_STYLE] = when (key) {
                "serif" -> com.example.ui.theme.OndaFontStyle.SERIF.id
                "monospace" -> com.example.ui.theme.OndaFontStyle.MONO.id
                else -> com.example.ui.theme.OndaFontStyle.SYSTEM.id
            }
        }
    }

    suspend fun setPhysicsPreset(preset: PhysicsPreset) {
        context.ondaDataStore.edit { it[Keys.PHYSICS_PRESET] = preset.index }
    }

    suspend fun setShowIcons(show: Boolean) {
        context.ondaDataStore.edit { it[Keys.SHOW_ICONS] = show }
    }

    suspend fun setShowWavePreview(show: Boolean) {
        context.ondaDataStore.edit { it[Keys.SHOW_WAVE_PREVIEW] = show }
    }

    suspend fun set24HourClock(use24h: Boolean) {
        context.ondaDataStore.edit { it[Keys.CLOCK_24H] = use24h }
    }

    suspend fun setEnableHaptics(enable: Boolean) {
        context.ondaDataStore.edit { it[Keys.ENABLE_HAPTICS] = enable }
    }

    suspend fun setDynamicIslandEnabled(enable: Boolean) {
        context.ondaDataStore.edit { it[Keys.DYNAMIC_ISLAND] = enable }
    }

    suspend fun setWebSuggestionsEnabled(enable: Boolean) {
        context.ondaDataStore.edit { it[Keys.WEB_SUGGESTIONS] = enable }
    }

    suspend fun setRailOnLeft(onLeft: Boolean) {
        context.ondaDataStore.edit { it[Keys.RAIL_ON_LEFT] = onLeft }
    }

    suspend fun setHomeLayoutPositions(clockY: Float, appsY: Float) {
        context.ondaDataStore.edit {
            it[Keys.HOME_CLOCK_Y] = clockY.coerceIn(0f, 1f)
            it[Keys.HOME_APPS_Y] = appsY.coerceIn(0f, 1f)
        }
    }

    suspend fun resetHomeLayoutPositions() {
        context.ondaDataStore.edit {
            it[Keys.HOME_CLOCK_Y] = 0.04f
            it[Keys.HOME_APPS_Y] = 1.0f
        }
    }

    private fun decodeIntMap(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(';').mapNotNull { pair ->
            val idx = pair.lastIndexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = pair.substring(0, idx)
            val v = pair.substring(idx + 1).toIntOrNull() ?: return@mapNotNull null
            k to v
        }.toMap()
    }

    private fun decodeLongMap(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(';').mapNotNull { pair ->
            val idx = pair.lastIndexOf('=')
            if (idx <= 0) return@mapNotNull null
            val k = pair.substring(0, idx)
            val v = pair.substring(idx + 1).toLongOrNull() ?: return@mapNotNull null
            k to v
        }.toMap()
    }

    private fun encodeMap(map: Map<String, *>): String =
        map.entries.joinToString(";") { "${it.key}=${it.value}" }
}
