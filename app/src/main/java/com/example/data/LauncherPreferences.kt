package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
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
        val FONT_STYLE = intPreferencesKey("font_style")
        val PHYSICS_PRESET = intPreferencesKey("physics_preset")
        val SHOW_ICONS = booleanPreferencesKey("show_icons")
        val SHOW_WAVE_PREVIEW = booleanPreferencesKey("show_wave_preview")
        val CLOCK_24H = booleanPreferencesKey("clock_24h")
        val ENABLE_HAPTICS = booleanPreferencesKey("enable_haptics")
        val DYNAMIC_ISLAND = booleanPreferencesKey("enable_dynamic_island")
        val RAIL_ON_LEFT = booleanPreferencesKey("rail_on_left")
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
            themeMode = OndaThemeMode.fromId(p[Keys.THEME_MODE] ?: OndaThemeMode.OBSIDIAN.id),
            fontStyle = com.example.ui.theme.OndaFontStyle.fromId(p[Keys.FONT_STYLE] ?: com.example.ui.theme.OndaFontStyle.SYSTEM.id),
            physicsPreset = PhysicsPreset.fromIndex(p[Keys.PHYSICS_PRESET] ?: PhysicsPreset.FLUID.index),
            showAppIcons = p[Keys.SHOW_ICONS] ?: true,
            showWavePreview = p[Keys.SHOW_WAVE_PREVIEW] ?: true,
            use24HourClock = p[Keys.CLOCK_24H] ?: false,
            enableHaptics = p[Keys.ENABLE_HAPTICS] ?: true,
            enableDynamicIsland = p[Keys.DYNAMIC_ISLAND] ?: true,
            railOnLeft = p[Keys.RAIL_ON_LEFT] ?: false,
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
        context.ondaDataStore.edit { it[Keys.THEME_MODE] = mode.id }
    }

    suspend fun setFontStyle(style: com.example.ui.theme.OndaFontStyle) {
        context.ondaDataStore.edit { it[Keys.FONT_STYLE] = style.id }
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

    suspend fun setRailOnLeft(onLeft: Boolean) {
        context.ondaDataStore.edit { it[Keys.RAIL_ON_LEFT] = onLeft }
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
