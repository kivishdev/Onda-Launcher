package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.InstalledApp
import com.example.model.LauncherPrefs
import com.example.model.PhysicsPreset
import com.example.ui.theme.OndaThemeMode
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    prefs: LauncherPrefs,
    hiddenApps: List<InstalledApp>,
    isDefaultLauncher: Boolean,
    hasNotificationAccess: Boolean,
    isPreviewMusicActive: Boolean,
    isPreviewCallActive: Boolean,
    onSelectTheme: (OndaThemeMode) -> Unit,
    onSelectPreset: (PhysicsPreset) -> Unit,
    onToggleShowIcons: (Boolean) -> Unit,
    onToggleWavePreview: (Boolean) -> Unit,
    onToggle24hClock: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleDynamicIsland: (Boolean) -> Unit,
    onSelectRailOnLeft: (Boolean) -> Unit,
    onOpenMediaAccess: () -> Unit,
    onPreviewMusic: () -> Unit,
    onPreviewCall: () -> Unit,
    onStopPreview: () -> Unit,
    onUnhideApp: (InstalledApp) -> Unit,
    onSetDefaultLauncher: () -> Unit,
    onRefreshApps: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(
                    onClick = onRefreshApps,
                    modifier = Modifier.testTag("settings_refresh_apps_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Refresh app index",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Scroll & Animation Feel
            SectionLabel(stringResource(R.string.settings_physics_preset))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SegmentedChip(
                    label = stringResource(R.string.settings_preset_fluid),
                    selected = prefs.physicsPreset == PhysicsPreset.FLUID,
                    tag = "preset_fluid_chip",
                    onClick = { onSelectPreset(PhysicsPreset.FLUID) },
                    modifier = Modifier.weight(1f),
                )
                SegmentedChip(
                    label = stringResource(R.string.settings_preset_snappy),
                    selected = prefs.physicsPreset == PhysicsPreset.SNAPPY,
                    tag = "preset_snappy_chip",
                    onClick = { onSelectPreset(PhysicsPreset.SNAPPY) },
                    modifier = Modifier.weight(1f),
                )
                SegmentedChip(
                    label = stringResource(R.string.settings_preset_silk),
                    selected = prefs.physicsPreset == PhysicsPreset.SILK,
                    tag = "preset_silk_chip",
                    onClick = { onSelectPreset(PhysicsPreset.SILK) },
                    modifier = Modifier.weight(1f),
                )
            }

            // Appearance Section
            SectionLabel(stringResource(R.string.settings_section_appearance))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SegmentedChip(
                    label = stringResource(R.string.settings_theme_obsidian),
                    selected = prefs.themeMode == OndaThemeMode.OBSIDIAN,
                    tag = "theme_obsidian_chip",
                    onClick = { onSelectTheme(OndaThemeMode.OBSIDIAN) },
                    modifier = Modifier.weight(1f),
                )
                SegmentedChip(
                    label = stringResource(R.string.settings_theme_paper),
                    selected = prefs.themeMode == OndaThemeMode.PAPER,
                    tag = "theme_paper_chip",
                    onClick = { onSelectTheme(OndaThemeMode.PAPER) },
                    modifier = Modifier.weight(1f),
                )
                SegmentedChip(
                    label = stringResource(R.string.settings_theme_oled),
                    selected = prefs.themeMode == OndaThemeMode.OLED,
                    tag = "theme_oled_chip",
                    onClick = { onSelectTheme(OndaThemeMode.OLED) },
                    modifier = Modifier.weight(1f),
                )
            }

            SectionLabel(stringResource(R.string.settings_rail_side))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SegmentedChip(
                    label = stringResource(R.string.settings_rail_left),
                    selected = prefs.railOnLeft,
                    tag = "rail_left_chip",
                    onClick = { onSelectRailOnLeft(true) },
                    modifier = Modifier.weight(1f),
                )
                SegmentedChip(
                    label = stringResource(R.string.settings_rail_right),
                    selected = !prefs.railOnLeft,
                    tag = "rail_right_chip",
                    onClick = { onSelectRailOnLeft(false) },
                    modifier = Modifier.weight(1f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ToggleRow(
                    title = stringResource(R.string.settings_show_icons),
                    subtitle = stringResource(R.string.settings_show_icons_desc),
                    checked = prefs.showAppIcons,
                    tag = "toggle_show_icons",
                    onCheckedChange = onToggleShowIcons,
                )
                ToggleRow(
                    title = stringResource(R.string.settings_show_wave_badge),
                    subtitle = stringResource(R.string.settings_show_wave_badge_desc),
                    checked = prefs.showWavePreview,
                    tag = "toggle_wave_preview",
                    onCheckedChange = onToggleWavePreview,
                )
                ToggleRow(
                    title = stringResource(R.string.settings_24h_clock),
                    subtitle = null,
                    checked = prefs.use24HourClock,
                    tag = "toggle_24h_clock",
                    onCheckedChange = onToggle24hClock,
                )
                ToggleRow(
                    title = stringResource(R.string.settings_haptics),
                    subtitle = stringResource(R.string.settings_haptics_desc),
                    checked = prefs.enableHaptics,
                    tag = "toggle_haptics",
                    onCheckedChange = onToggleHaptics,
                )
                ToggleRow(
                    title = stringResource(R.string.settings_dynamic_island),
                    subtitle = stringResource(R.string.settings_dynamic_island_desc),
                    checked = prefs.enableDynamicIsland,
                    tag = "toggle_dynamic_island",
                    onCheckedChange = onToggleDynamicIsland,
                )
            }

            if (prefs.enableDynamicIsland) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .clickable(onClick = onOpenMediaAccess)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_media_access_row"),
                ) {
                    Icon(
                        imageVector = if (hasNotificationAccess) {
                            Icons.Outlined.CheckCircle
                        } else {
                            Icons.Outlined.MusicNote
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                if (hasNotificationAccess) {
                                    R.string.settings_media_access_connected
                                } else {
                                    R.string.settings_media_access_needed
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.settings_media_access_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                SectionLabel(stringResource(R.string.settings_island_preview))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SegmentedChip(
                        label = stringResource(R.string.settings_island_preview_music),
                        selected = isPreviewMusicActive,
                        tag = "preview_music_chip",
                        onClick = onPreviewMusic,
                        modifier = Modifier.weight(1f),
                    )
                    SegmentedChip(
                        label = stringResource(R.string.settings_island_preview_call),
                        selected = isPreviewCallActive,
                        tag = "preview_call_chip",
                        onClick = onPreviewCall,
                        modifier = Modifier.weight(1f),
                    )
                    if (isPreviewMusicActive || isPreviewCallActive) {
                        SegmentedChip(
                            label = stringResource(R.string.settings_island_preview_stop),
                            selected = false,
                            tag = "preview_stop_chip",
                            onClick = onStopPreview,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            // Default Launcher Role Row
            SectionLabel(stringResource(R.string.settings_section_apps))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .clickable(onClick = onSetDefaultLauncher)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("settings_default_launcher_row"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Home,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isDefaultLauncher) "Onda is your default home" else stringResource(R.string.action_set_default_launcher),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_launcher_role_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Hidden Apps list
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${stringResource(R.string.hidden_apps_title)} (${hiddenApps.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (hiddenApps.isEmpty()) {
                    Text(
                        text = stringResource(R.string.hidden_apps_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                } else {
                    hiddenApps.forEach { app ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .padding(vertical = 4.dp),
                        ) {
                            AppBadgeIcon(app = app, sizeDp = 30)
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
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

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SegmentedChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.background.copy(alpha = 0.55f)
                }
            )
            .clickable(onClick = onClick)
            .testTag(tag),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp)
            .testTag(tag),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}
