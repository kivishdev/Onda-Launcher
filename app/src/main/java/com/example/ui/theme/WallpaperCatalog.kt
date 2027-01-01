package com.example.ui.theme

import androidx.annotation.DrawableRes
import com.example.R

data class WallpaperOption(
    val key: String,
    val displayName: String,
    val themeMode: OndaThemeMode,
    @param:DrawableRes val drawableRes: Int? = null,
    val gradientColors: List<Long> = emptyList(),
    val scrimTop: Long? = null,
    val scrimMid: Long? = null,
    val scrimBottom: Long? = null,
    val solidTint: Long? = null,
    val isSolidBlack: Boolean = false,
    val isSystemWallpaper: Boolean = false,
)

/**
 * Curated wallpaper collection grouped across System (live phone wallpaper),
 * Obsidian (dark), Paper (light/white), and Pure Black (OLED) themes.
 * Procedural gradients and System mode add zero drawable APK size and zero bitmap RAM.
 */
object WallpaperCatalog {

    const val SYSTEM_KEY = "system_wallpaper"

    val systemOption = WallpaperOption(
        key = SYSTEM_KEY,
        displayName = "Phone wallpaper",
        themeMode = OndaThemeMode.SYSTEM,
        isSystemWallpaper = true,
    )

    val all: List<WallpaperOption> = listOf(
        // System (keeps user's existing wallpaper untouched)
        systemOption,

        // Obsidian (Dark)
        WallpaperOption(
            key = "obsidian_default",
            displayName = "Nordic Mist",
            themeMode = OndaThemeMode.OBSIDIAN,
            drawableRes = R.drawable.img_wallpaper_obsidian,
            scrimTop = 0x660E1117,
            scrimMid = 0x240E1117,
            scrimBottom = 0x720E1117,
        ),
        WallpaperOption(
            key = "obsidian_dunes",
            displayName = "Slate Dunes",
            themeMode = OndaThemeMode.OBSIDIAN,
            drawableRes = R.drawable.img_wallpaper_obsidian_dunes,
            scrimTop = 0x420E1117,
            scrimMid = 0x180E1117,
            scrimBottom = 0x520E1117,
        ),
        WallpaperOption(
            key = "obsidian_aurora",
            displayName = "Midnight Fade",
            themeMode = OndaThemeMode.OBSIDIAN,
            gradientColors = listOf(0xFF0A0D13, 0xFF172230, 0xFF0D1117),
        ),

        // Paper (Normal White / Light)
        WallpaperOption(
            key = "paper_default",
            displayName = "Warm Grain",
            themeMode = OndaThemeMode.PAPER,
            drawableRes = R.drawable.img_wallpaper_paper,
            solidTint = 0x24F6F3EC,
        ),
        WallpaperOption(
            key = "paper_mist",
            displayName = "Silk Waves",
            themeMode = OndaThemeMode.PAPER,
            drawableRes = R.drawable.img_wallpaper_paper_mist,
            solidTint = 0x14FFFFFF,
        ),
        WallpaperOption(
            key = "paper_linen",
            displayName = "Pure Linen",
            themeMode = OndaThemeMode.PAPER,
            gradientColors = listOf(0xFFFFFFFF, 0xFFF7F5F0, 0xFFECE9E2),
        ),

        // Pure Black (OLED)
        WallpaperOption(
            key = "oled_pure",
            displayName = "True Black",
            themeMode = OndaThemeMode.OLED,
            gradientColors = listOf(0xFF000000, 0xFF000000),
            isSolidBlack = true,
        ),
        WallpaperOption(
            key = "oled_eclipse",
            displayName = "Eclipse Arc",
            themeMode = OndaThemeMode.OLED,
            drawableRes = R.drawable.img_wallpaper_oled_eclipse,
        ),
        WallpaperOption(
            key = "oled_vignette",
            displayName = "Soft Abyss",
            themeMode = OndaThemeMode.OLED,
            gradientColors = listOf(0xFF000000, 0xFF0A1018, 0xFF000000),
        ),
    )

    fun optionsForTheme(mode: OndaThemeMode): List<WallpaperOption> =
        all.filter { it.themeMode == mode }

    fun defaultForTheme(mode: OndaThemeMode): WallpaperOption =
        all.firstOrNull { it.themeMode == mode } ?: systemOption

    fun resolve(key: String?, themeMode: OndaThemeMode): WallpaperOption {
        val exact = all.firstOrNull { it.key == key && it.themeMode == themeMode }
        return exact ?: defaultForTheme(themeMode)
    }
}
