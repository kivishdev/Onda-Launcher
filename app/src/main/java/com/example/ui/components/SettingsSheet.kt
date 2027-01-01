package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SmartButton
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.InstalledApp
import com.example.model.LauncherPrefs
import com.example.model.PhysicsPreset
import com.example.ui.theme.OndaFontStyle
import com.example.ui.theme.OndaThemeMode
import com.example.ui.theme.SystemFontOption
import com.example.ui.theme.WallpaperCatalog
import java.util.Locale

private enum class SettingsPage {
    ROOT,
    APPEARANCE,
    FONTS,
    MOTION,
    BEHAVIOR,
    ISLAND,
    HIDDEN_APPS,
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    prefs: LauncherPrefs,
    hiddenApps: List<InstalledApp>,
    isDefaultLauncher: Boolean,
    hasNotificationAccess: Boolean,
    systemFonts: List<SystemFontOption>,
    systemWallpaperPalette: com.example.data.SystemWallpaperPalette = com.example.data.SystemWallpaperPalette(),
    isPreviewMusicActive: Boolean,
    isPreviewCallActive: Boolean,
    onSelectTheme: (OndaThemeMode) -> Unit,
    onSelectWallpaper: (String) -> Unit,
    onApplyWallpaper: () -> Unit,
    onSelectFontFamily: (String) -> Unit,
    onSelectFontStyle: (OndaFontStyle) -> Unit,
    onSelectPreset: (PhysicsPreset) -> Unit,
    onToggleShowIcons: (Boolean) -> Unit,
    onToggleWavePreview: (Boolean) -> Unit,
    onToggle24hClock: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleDynamicIsland: (Boolean) -> Unit,
    onToggleWebSuggestions: (Boolean) -> Unit = {},
    onSelectRailOnLeft: (Boolean) -> Unit,
    onEditHomeLayout: () -> Unit,
    onOpenMediaAccess: () -> Unit,
    onPreviewMusic: () -> Unit,
    onPreviewCall: () -> Unit,
    onStopPreview: () -> Unit,
    onUnhideApp: (InstalledApp) -> Unit,
    onSetDefaultLauncher: () -> Unit,
    onRefreshApps: () -> Unit,
    onCheckUpdates: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentPage by remember { mutableStateOf(SettingsPage.ROOT) }

    BackHandler(enabled = currentPage != SettingsPage.ROOT) {
        currentPage = SettingsPage.ROOT
    }

    val activeFontOption = remember(systemFonts, prefs.fontFamilyKey) {
        systemFonts.firstOrNull { it.key == prefs.fontFamilyKey } ?: systemFonts.firstOrNull()
    }
    val activeWallpaper = remember(prefs.themeMode, prefs.wallpaperKey) {
        WallpaperCatalog.resolve(prefs.wallpaperKey, prefs.themeMode)
    }
    val themeWallpapers = remember(prefs.themeMode) {
        WallpaperCatalog.optionsForTheme(prefs.themeMode)
    }
    val activeThemeLabel = when (prefs.themeMode) {
        OndaThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
        OndaThemeMode.OBSIDIAN -> stringResource(R.string.settings_theme_obsidian)
        OndaThemeMode.PAPER -> stringResource(R.string.settings_theme_paper)
        OndaThemeMode.OLED -> stringResource(R.string.settings_theme_oled)
    }
    val activePresetLabel = when (prefs.physicsPreset) {
        PhysicsPreset.FLUID -> stringResource(R.string.settings_preset_fluid)
        PhysicsPreset.SNAPPY -> stringResource(R.string.settings_preset_snappy)
        PhysicsPreset.SILK -> stringResource(R.string.settings_preset_silk)
    }
    val activeRailLabel = stringResource(
        if (prefs.railOnLeft) R.string.settings_rail_left else R.string.settings_rail_right,
    )
    val pageTitle = when (currentPage) {
        SettingsPage.ROOT -> stringResource(R.string.settings_title)
        SettingsPage.APPEARANCE -> stringResource(R.string.settings_row_theme_title)
        SettingsPage.FONTS -> stringResource(R.string.settings_font_style)
        SettingsPage.MOTION -> stringResource(R.string.settings_section_motion)
        SettingsPage.BEHAVIOR -> stringResource(R.string.settings_row_behavior_title)
        SettingsPage.ISLAND -> stringResource(R.string.settings_dynamic_island)
        SettingsPage.HIDDEN_APPS -> stringResource(R.string.hidden_apps_title)
    }
    val pageSubtitle = when (currentPage) {
        SettingsPage.ROOT -> stringResource(R.string.settings_subtitle)
        SettingsPage.FONTS -> stringResource(R.string.settings_font_count, systemFonts.size)
        SettingsPage.HIDDEN_APPS -> stringResource(R.string.settings_row_hidden_count, hiddenApps.size)
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Clean persistent header with back arrow on sub-pages
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (currentPage != SettingsPage.ROOT) {
                    IconButton(
                        onClick = { currentPage = SettingsPage.ROOT },
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = pageTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (pageSubtitle != null) {
                        Text(
                            text = pageSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                if (currentPage == SettingsPage.ROOT) {
                    IconButton(
                        onClick = onRefreshApps,
                        modifier = Modifier.testTag("settings_refresh_apps_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.settings_refresh_cd),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))

            AnimatedContent(
                targetState = currentPage,
                transitionSpec = {
                    val enteringSubPage = targetState != SettingsPage.ROOT
                    if (enteringSubPage) {
                        (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { it / 5 } + fadeIn()) togetherWith
                            (slideOutHorizontally(spring(stiffness = Spring.StiffnessMedium)) { -it / 6 } + fadeOut())
                    } else {
                        (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) { -it / 5 } + fadeIn()) togetherWith
                            (slideOutHorizontally(spring(stiffness = Spring.StiffnessMedium)) { it / 6 } + fadeOut())
                    }
                },
                label = "settings_page_transition",
            ) { page ->
                when (page) {
                    SettingsPage.ROOT -> {
                        val behaviorSummary = buildList {
                            if (prefs.showAppIcons) add("Icons")
                            add(if (prefs.use24HourClock) "24h" else "12h")
                            if (prefs.enableHaptics) add("Haptics")
                        }.joinToString(" · ")
                        val islandSummary = if (!prefs.enableDynamicIsland) {
                            stringResource(R.string.settings_row_off)
                        } else if (hasNotificationAccess) {
                            "${stringResource(R.string.settings_row_on)} · ${stringResource(R.string.settings_action_connected)}"
                        } else {
                            stringResource(R.string.settings_media_access_needed)
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SettingsSectionHeader(
                                    icon = Icons.Outlined.Palette,
                                    title = stringResource(R.string.settings_section_appearance),
                                )
                                SettingsSectionCard {
                                    SettingsMenuRow(
                                        icon = Icons.Outlined.Wallpaper,
                                        title = stringResource(R.string.settings_row_theme_title),
                                        subtitle = "$activeThemeLabel · ${activeWallpaper.displayName}",
                                        tag = "settings_nav_appearance",
                                        onClick = { currentPage = SettingsPage.APPEARANCE },
                                    )
                                    SectionCardDivider()
                                    SettingsMenuRow(
                                        icon = Icons.Outlined.TextFields,
                                        title = stringResource(R.string.settings_font_style),
                                        subtitle = activeFontOption?.displayName ?: "Outfit",
                                        subtitleFontFamily = activeFontOption?.family,
                                        badge = systemFonts.size.toString(),
                                        tag = "settings_nav_fonts",
                                        onClick = { currentPage = SettingsPage.FONTS },
                                    )
                                    SectionCardDivider()
                                    SettingsMenuRow(
                                        icon = Icons.Outlined.Animation,
                                        title = stringResource(R.string.settings_section_motion),
                                        subtitle = "$activePresetLabel · $activeRailLabel",
                                        tag = "settings_nav_motion",
                                        onClick = { currentPage = SettingsPage.MOTION },
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SettingsSectionHeader(
                                    icon = Icons.Outlined.Tune,
                                    title = stringResource(R.string.settings_section_apps),
                                )
                                SettingsSectionCard {
                                    SettingsMenuRow(
                                        icon = Icons.Outlined.Tune,
                                        title = stringResource(R.string.settings_row_behavior_title),
                                        subtitle = behaviorSummary,
                                        tag = "settings_nav_behavior",
                                        onClick = { currentPage = SettingsPage.BEHAVIOR },
                                    )
                                    SectionCardDivider()
                                    SettingsMenuRow(
                                        icon = Icons.Outlined.SmartButton,
                                        title = stringResource(R.string.settings_dynamic_island),
                                        subtitle = islandSummary,
                                        tag = "settings_nav_island",
                                        onClick = { currentPage = SettingsPage.ISLAND },
                                    )
                                    SectionCardDivider()
                                    SettingsMenuRow(
                                        icon = Icons.Outlined.VisibilityOff,
                                        title = stringResource(R.string.hidden_apps_title),
                                        subtitle = stringResource(R.string.settings_row_hidden_count, hiddenApps.size),
                                        badge = if (hiddenApps.isNotEmpty()) hiddenApps.size.toString() else null,
                                        tag = "settings_nav_hidden_apps",
                                        onClick = { currentPage = SettingsPage.HIDDEN_APPS },
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SettingsSectionHeader(
                                    icon = Icons.Outlined.VerifiedUser,
                                    title = stringResource(R.string.settings_section_permissions),
                                )
                                SettingsSectionCard {
                                    ActionRowItem(
                                        icon = if (isDefaultLauncher) Icons.Outlined.CheckCircle else Icons.Outlined.Home,
                                        title = stringResource(
                                            if (isDefaultLauncher) {
                                                R.string.settings_default_home_active
                                            } else {
                                                R.string.action_set_default_launcher
                                            },
                                        ),
                                        subtitle = stringResource(R.string.settings_launcher_role_desc),
                                        actionLabel = stringResource(
                                            if (isDefaultLauncher) {
                                                R.string.settings_action_active
                                            } else {
                                                R.string.settings_action_set_home
                                            },
                                        ),
                                        isPositiveState = isDefaultLauncher,
                                        tag = "settings_default_launcher_row",
                                        onClick = onSetDefaultLauncher,
                                    )
                                    SectionCardDivider()
                                    ActionRowItem(
                                        icon = if (hasNotificationAccess) {
                                            Icons.Outlined.CheckCircle
                                        } else {
                                            Icons.Outlined.Notifications
                                        },
                                        title = stringResource(
                                            if (hasNotificationAccess) {
                                                R.string.settings_notification_access_connected
                                            } else {
                                                R.string.settings_media_access_needed
                                            },
                                        ),
                                        subtitle = stringResource(R.string.settings_media_access_desc),
                                        actionLabel = stringResource(
                                            if (hasNotificationAccess) {
                                                R.string.settings_action_connected
                                            } else {
                                                R.string.settings_action_manage
                                            },
                                        ),
                                        isPositiveState = hasNotificationAccess,
                                        tag = "settings_media_access_row",
                                        onClick = onOpenMediaAccess,
                                    )
                                    SectionCardDivider()
                                    ActionRowItem(
                                        icon = Icons.Outlined.SystemUpdate,
                                        title = "Check for updates",
                                        subtitle = "Current version: v${com.example.BuildConfig.VERSION_NAME}",
                                        actionLabel = "Check",
                                        isPositiveState = false,
                                        tag = "settings_check_updates_row",
                                        onClick = onCheckUpdates,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.settings_privacy_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    SettingsPage.APPEARANCE -> {
                        SettingsSectionCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_theme_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                UnderlineSelectorRow(
                                    options = listOf(
                                        OndaThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
                                        OndaThemeMode.OBSIDIAN to stringResource(R.string.settings_theme_obsidian),
                                        OndaThemeMode.PAPER to stringResource(R.string.settings_theme_paper),
                                        OndaThemeMode.OLED to stringResource(R.string.settings_theme_oled_short),
                                    ),
                                    selected = prefs.themeMode,
                                    tagPrefix = "theme",
                                    onSelect = onSelectTheme,
                                )
                            }
                            SectionCardDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_wallpaper_style),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (prefs.themeMode == OndaThemeMode.SYSTEM) {
                                    SystemWallpaperPreviewCard(
                                        palette = systemWallpaperPalette,
                                        title = stringResource(R.string.settings_wallpaper_system_name),
                                        subtitle = stringResource(R.string.settings_wallpaper_system_desc),
                                        statusLabel = stringResource(
                                            if (systemWallpaperPalette.isLightWallpaper) {
                                                R.string.settings_wallpaper_system_light
                                            } else {
                                                R.string.settings_wallpaper_system_dark
                                            },
                                        ),
                                        badgeLabel = stringResource(R.string.settings_wallpaper_system_badge),
                                    )
                                } else {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        themeWallpapers.forEach { option ->
                                            WallpaperThumbnailTile(
                                                option = option,
                                                selected = option.key == activeWallpaper.key,
                                                onClick = { onSelectWallpaper(option.key) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                            if (prefs.themeMode != OndaThemeMode.SYSTEM) {
                                SectionCardDivider()
                                ActionRowItem(
                                    icon = Icons.Outlined.Wallpaper,
                                    title = stringResource(R.string.settings_apply_wallpaper),
                                    subtitle = stringResource(R.string.settings_apply_wallpaper_desc),
                                    actionLabel = stringResource(R.string.settings_action_apply),
                                    isPositiveState = false,
                                    tag = "settings_apply_wallpaper_row",
                                    onClick = onApplyWallpaper,
                                )
                            }
                        }
                    }

                    SettingsPage.FONTS -> {
                        SettingsSectionCard {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                maxItemsInEachRow = 3,
                            ) {
                                systemFonts.forEach { fontOption ->
                                    FontPreviewTile(
                                        option = fontOption,
                                        selected = fontOption.key == prefs.fontFamilyKey,
                                        onClick = { onSelectFontFamily(fontOption.key) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                val remainder = systemFonts.size % 3
                                if (remainder != 0) {
                                    repeat(3 - remainder) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    SettingsPage.MOTION -> {
                        SettingsSectionCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_physics_preset),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val presets = listOf(
                                    PhysicsPreset.FLUID to stringResource(R.string.settings_preset_fluid),
                                    PhysicsPreset.SNAPPY to stringResource(R.string.settings_preset_snappy),
                                    PhysicsPreset.SILK to stringResource(R.string.settings_preset_silk),
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    presets.forEachIndexed { index, (preset, label) ->
                                        SegmentedButton(
                                            selected = prefs.physicsPreset == preset,
                                            onClick = { onSelectPreset(preset) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = presets.size,
                                            ),
                                            colors = SegmentedButtonDefaults.colors(
                                                activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                activeBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                                                inactiveContainerColor = Color.Transparent,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                inactiveBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                                            ),
                                            modifier = Modifier.testTag("preset_${preset.name.lowercase(Locale.ROOT)}_chip"),
                                        ) {
                                            Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                        }
                                    }
                                }
                            }
                            SectionCardDivider()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_rail_side),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val sides = listOf(
                                    true to stringResource(R.string.settings_rail_left),
                                    false to stringResource(R.string.settings_rail_right),
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    sides.forEachIndexed { index, (isLeft, label) ->
                                        SegmentedButton(
                                            selected = prefs.railOnLeft == isLeft,
                                            onClick = { onSelectRailOnLeft(isLeft) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = sides.size,
                                            ),
                                            colors = SegmentedButtonDefaults.colors(
                                                activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                                activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                activeBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                                                inactiveContainerColor = Color.Transparent,
                                                inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                inactiveBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                                            ),
                                            modifier = Modifier.testTag(if (isLeft) "rail_left_chip" else "rail_right_chip"),
                                        ) {
                                            Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                        }
                                    }
                                }
                            }
                            SectionCardDivider()
                            ActionRowItem(
                                icon = Icons.Outlined.SwapVert,
                                title = stringResource(R.string.settings_edit_home_layout),
                                subtitle = stringResource(R.string.settings_edit_home_layout_desc),
                                actionLabel = stringResource(R.string.settings_action_edit),
                                isPositiveState = false,
                                tag = "settings_edit_home_layout_row",
                                onClick = onEditHomeLayout,
                            )
                        }
                    }

                    SettingsPage.BEHAVIOR -> {
                        SettingsSectionCard {
                            SettingsToggleRow(
                                icon = Icons.Outlined.GridView,
                                title = stringResource(R.string.settings_show_icons),
                                subtitle = stringResource(R.string.settings_show_icons_desc),
                                checked = prefs.showAppIcons,
                                tag = "toggle_show_icons",
                                onCheckedChange = onToggleShowIcons,
                            )
                            SectionCardDivider()
                            SettingsToggleRow(
                                icon = Icons.Outlined.TextFields,
                                title = stringResource(R.string.settings_show_wave_badge),
                                subtitle = stringResource(R.string.settings_show_wave_badge_desc),
                                checked = prefs.showWavePreview,
                                tag = "toggle_wave_preview",
                                onCheckedChange = onToggleWavePreview,
                            )
                            SectionCardDivider()
                            SettingsToggleRow(
                                icon = Icons.Outlined.Schedule,
                                title = stringResource(R.string.settings_24h_clock),
                                subtitle = null,
                                checked = prefs.use24HourClock,
                                tag = "toggle_24h_clock",
                                onCheckedChange = onToggle24hClock,
                            )
                            SectionCardDivider()
                            SettingsToggleRow(
                                icon = Icons.Outlined.Vibration,
                                title = stringResource(R.string.settings_haptics),
                                subtitle = stringResource(R.string.settings_haptics_desc),
                                checked = prefs.enableHaptics,
                                tag = "toggle_haptics",
                                onCheckedChange = onToggleHaptics,
                            )
                            SectionCardDivider()
                            SettingsToggleRow(
                                icon = Icons.Outlined.Public,
                                title = stringResource(R.string.settings_web_suggestions),
                                subtitle = stringResource(R.string.settings_web_suggestions_desc),
                                checked = prefs.enableWebSuggestions,
                                tag = "toggle_web_suggestions",
                                onCheckedChange = onToggleWebSuggestions,
                            )
                        }
                    }

                    SettingsPage.ISLAND -> {
                        SettingsSectionCard {
                            SettingsToggleRow(
                                icon = Icons.Outlined.SmartButton,
                                title = stringResource(R.string.settings_dynamic_island),
                                subtitle = stringResource(R.string.settings_dynamic_island_desc),
                                checked = prefs.enableDynamicIsland,
                                tag = "toggle_dynamic_island",
                                onCheckedChange = onToggleDynamicIsland,
                            )
                        }
                    }

                    SettingsPage.HIDDEN_APPS -> {
                        SettingsSectionCard {
                            if (hiddenApps.isEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 18.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Visibility,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.hidden_apps_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    )
                                }
                            } else {
                                hiddenApps.forEachIndexed { index, app ->
                                    if (index > 0) SectionCardDivider()
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                    ) {
                                        AppBadgeIcon(app = app, sizeDp = 30)
                                        Text(
                                            text = app.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 12.dp),
                                        )
                                        IconButton(
                                            onClick = { onUnhideApp(app) },
                                            modifier = Modifier.testTag("unhide_${app.packageName}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Visibility,
                                                contentDescription = stringResource(R.string.action_unhide_app),
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
