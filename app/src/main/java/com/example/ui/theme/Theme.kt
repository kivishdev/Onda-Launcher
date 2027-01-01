package com.example.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.SystemWallpaperColorsHelper
import com.example.data.SystemWallpaperPalette

enum class OndaThemeMode(val id: Int) {
    OBSIDIAN(0),
    PAPER(1),
    OLED(2),
    SYSTEM(3);

    companion object {
        fun fromId(id: Int): OndaThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

private val ObsidianScheme = darkColorScheme(
    primary = ObsidianAccent,
    onPrimary = ObsidianBg,
    primaryContainer = ObsidianAccentSoft,
    onPrimaryContainer = ObsidianInk,
    secondary = ObsidianInkMuted,
    onSecondary = ObsidianBg,
    background = ObsidianBg,
    onBackground = ObsidianInk,
    surface = ObsidianSurface,
    onSurface = ObsidianInk,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = ObsidianInkMuted,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutline.copy(alpha = 0.65f),
)

private val PaperScheme = lightColorScheme(
    primary = PaperAccent,
    onPrimary = PaperSurface,
    primaryContainer = PaperAccentSoft,
    onPrimaryContainer = PaperInk,
    secondary = PaperInkMuted,
    onSecondary = PaperSurface,
    background = PaperBg,
    onBackground = PaperInk,
    surface = PaperSurface,
    onSurface = PaperInk,
    surfaceVariant = PaperSurfaceHigh,
    onSurfaceVariant = PaperInkMuted,
    outline = PaperOutline,
    outlineVariant = PaperOutline.copy(alpha = 0.8f),
)

private val OledScheme = darkColorScheme(
    primary = OledAccent,
    onPrimary = OledBg,
    primaryContainer = OledAccentSoft,
    onPrimaryContainer = OledInk,
    secondary = OledInkMuted,
    onSecondary = OledBg,
    background = OledBg,
    onBackground = OledInk,
    surface = OledSurface,
    onSurface = OledInk,
    surfaceVariant = OledSurfaceHigh,
    onSurfaceVariant = OledInkMuted,
    outline = OledOutline,
    outlineVariant = OledOutline.copy(alpha = 0.72f),
)

private val OndaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
)

enum class OndaFontStyle(val id: Int) {
    SYSTEM(0),
    SERIF(1),
    MONO(2);

    companion object {
        fun fromId(id: Int): OndaFontStyle = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

private fun buildSystemColorScheme(
    context: Context,
    palette: SystemWallpaperPalette,
): ColorScheme {
    val isLight = palette.isLightWallpaper
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dynamicScheme = runCatching {
            if (isLight) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
        }.getOrNull()
        if (dynamicScheme != null) {
            // Keep clean contrast for launcher surfaces and settings card borders.
            return dynamicScheme.copy(
                onBackground = if (isLight) PaperInk else ObsidianInk,
                onSurface = if (isLight) PaperInk else ObsidianInk,
                outlineVariant = dynamicScheme.outline.copy(alpha = if (isLight) 0.36f else 0.44f),
            )
        }
    }

    val rawPrimary = palette.primaryColorArgb
    return if (isLight) {
        val accent = if (rawPrimary != null) {
            Color(SystemWallpaperColorsHelper.legibleAccent(rawPrimary, isLightSurface = true))
        } else {
            PaperAccent
        }
        PaperScheme.copy(
            primary = accent,
            primaryContainer = accent.copy(alpha = 0.16f),
            onPrimaryContainer = PaperInk,
        )
    } else {
        val accent = if (rawPrimary != null) {
            Color(SystemWallpaperColorsHelper.legibleAccent(rawPrimary, isLightSurface = false))
        } else {
            ObsidianAccent
        }
        ObsidianScheme.copy(
            primary = accent,
            primaryContainer = accent.copy(alpha = 0.22f),
            onPrimaryContainer = ObsidianInk,
        )
    }
}

@Composable
fun OndaTheme(
    themeMode: OndaThemeMode = OndaThemeMode.SYSTEM,
    systemPalette: SystemWallpaperPalette = SystemWallpaperPalette(),
    fontStyle: OndaFontStyle = OndaFontStyle.SYSTEM,
    fontFamilyKey: String? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme = remember(themeMode, systemPalette, context) {
        when (themeMode) {
            OndaThemeMode.SYSTEM -> buildSystemColorScheme(context, systemPalette)
            OndaThemeMode.OBSIDIAN -> ObsidianScheme
            OndaThemeMode.PAPER -> PaperScheme
            OndaThemeMode.OLED -> OledScheme
        }
    }
    val effectiveKey = fontFamilyKey?.takeIf { it.isNotBlank() } ?: when (fontStyle) {
        OndaFontStyle.SYSTEM -> "outfit"
        OndaFontStyle.SERIF -> "serif"
        OndaFontStyle.MONO -> "monospace"
    }
    val family = androidx.compose.runtime.remember(effectiveKey) {
        SystemFontCatalog.resolveFontFamily(effectiveKey)
    }
    val typography = androidx.compose.runtime.remember(family) {
        OndaTypography.copy(
            displayLarge = OndaTypography.displayLarge.copy(fontFamily = family),
            displayMedium = OndaTypography.displayMedium.copy(fontFamily = family),
            headlineMedium = OndaTypography.headlineMedium.copy(fontFamily = family),
            titleLarge = OndaTypography.titleLarge.copy(fontFamily = family),
            titleMedium = OndaTypography.titleMedium.copy(fontFamily = family),
            bodyLarge = OndaTypography.bodyLarge.copy(fontFamily = family),
            bodyMedium = OndaTypography.bodyMedium.copy(fontFamily = family),
            labelLarge = OndaTypography.labelLarge.copy(fontFamily = family),
            labelMedium = OndaTypography.labelMedium.copy(fontFamily = family),
            labelSmall = OndaTypography.labelSmall.copy(fontFamily = family),
        )
    }

    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        shapes = OndaShapes,
        content = content,
    )
}
