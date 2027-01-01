package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

enum class OndaThemeMode(val id: Int) {
    OBSIDIAN(0),
    PAPER(1),
    OLED(2);

    companion object {
        fun fromId(id: Int): OndaThemeMode = entries.firstOrNull { it.id == id } ?: OBSIDIAN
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

@Composable
fun OndaTheme(
    themeMode: OndaThemeMode = OndaThemeMode.OBSIDIAN,
    fontStyle: OndaFontStyle = OndaFontStyle.SYSTEM,
    content: @Composable () -> Unit,
) {
    val scheme = when (themeMode) {
        OndaThemeMode.OBSIDIAN -> ObsidianScheme
        OndaThemeMode.PAPER -> PaperScheme
        OndaThemeMode.OLED -> OledScheme
    }
    val family = when (fontStyle) {
        OndaFontStyle.SYSTEM -> androidx.compose.ui.text.font.FontFamily.Default
        OndaFontStyle.SERIF -> androidx.compose.ui.text.font.FontFamily.Serif
        OndaFontStyle.MONO -> androidx.compose.ui.text.font.FontFamily.Monospace
    }
    val typography = OndaTypography.copy(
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

    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        shapes = OndaShapes,
        content = content,
    )
}
