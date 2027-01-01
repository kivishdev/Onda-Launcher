package com.example.data

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.graphics.ColorUtils

/**
 * Zero-permission palette derived from the user's active system wallpaper via
 * [WallpaperManager.getWallpaperColors] (API 27+) or OS night mode fallback (API 26).
 */
data class SystemWallpaperPalette(
    val isLightWallpaper: Boolean = false,
    val primaryColorArgb: Int? = null,
    val secondaryColorArgb: Int? = null,
    val tertiaryColorArgb: Int? = null,
)

object SystemWallpaperColorsHelper {

    fun readPalette(context: Context): SystemWallpaperPalette {
        val systemNightLightFallback = !isSystemNightMode(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            return SystemWallpaperPalette(isLightWallpaper = systemNightLightFallback)
        }
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull()
            ?: return SystemWallpaperPalette(isLightWallpaper = systemNightLightFallback)

        val colors = runCatching {
            wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        }.getOrNull() ?: return SystemWallpaperPalette(isLightWallpaper = systemNightLightFallback)

        return fromWallpaperColors(colors, systemNightLightFallback)
    }

    fun registerListener(
        context: Context,
        onPaletteChanged: (SystemWallpaperPalette) -> Unit,
    ): AutoCloseable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        val wm = runCatching { WallpaperManager.getInstance(context) }.getOrNull() ?: return null
        val fallbackLight = { !isSystemNightMode(context) }
        val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
            if ((which and WallpaperManager.FLAG_SYSTEM) == 0) return@OnColorsChangedListener
            val palette = if (colors != null) {
                fromWallpaperColors(colors, fallbackLight())
            } else {
                readPalette(context)
            }
            onPaletteChanged(palette)
        }
        return runCatching {
            wm.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
            AutoCloseable {
                runCatching { wm.removeOnColorsChangedListener(listener) }
            }
        }.getOrNull()
    }

    private fun fromWallpaperColors(
        colors: WallpaperColors,
        fallbackIsLight: Boolean,
    ): SystemWallpaperPalette {
        val primary = runCatching { colors.primaryColor.toArgb() }.getOrNull()
        val secondary = runCatching { colors.secondaryColor?.toArgb() }.getOrNull()
        val tertiary = runCatching { colors.tertiaryColor?.toArgb() }.getOrNull()

        val isLight = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val hints = colors.colorHints
            when {
                (hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0 -> true
                (hints and WallpaperColors.HINT_SUPPORTS_DARK_THEME) != 0 -> false
                primary != null -> ColorUtils.calculateLuminance(primary) > 0.52
                else -> fallbackIsLight
            }
        } else {
            if (primary != null) {
                ColorUtils.calculateLuminance(primary) > 0.52
            } else {
                fallbackIsLight
            }
        }

        return SystemWallpaperPalette(
            isLightWallpaper = isLight,
            primaryColorArgb = primary,
            secondaryColorArgb = secondary,
            tertiaryColorArgb = tertiary,
        )
    }

    /** Produces a legible accent color harmonized for either light or dark surfaces. */
    fun legibleAccent(rawArgb: Int, isLightSurface: Boolean): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rawArgb, hsl)
        // Gently enrich washed-out grays while keeping calm saturation.
        if (hsl[1] < 0.22f) hsl[1] = 0.28f
        hsl[1] = hsl[1].coerceAtMost(0.72f)
        hsl[2] = if (isLightSurface) {
            hsl[2].coerceIn(0.28f, 0.44f)
        } else {
            hsl[2].coerceIn(0.66f, 0.84f)
        }
        return ColorUtils.HSLToColor(hsl)
    }

    private fun isSystemNightMode(context: Context): Boolean {
        val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mask == Configuration.UI_MODE_NIGHT_YES
    }

    fun blendWithScrim(argb: Int?, fallback: Int, alpha: Float): Int {
        val base = argb ?: fallback
        val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(a, Color.red(base), Color.green(base), Color.blue(base))
    }
}
