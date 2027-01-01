package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Launch
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.InstalledApp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppActionSheet(
    app: InstalledApp,
    onLaunch: (InstalledApp) -> Unit,
    onToggleFavorite: (InstalledApp) -> Unit,
    onToggleHidden: (InstalledApp) -> Unit,
    onOpenInfo: (InstalledApp) -> Unit,
    onUninstall: (InstalledApp) -> Unit,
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
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                AppBadgeIcon(app = app, sizeDp = 42)
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(6.dp))

            SheetActionRow(
                icon = Icons.AutoMirrored.Outlined.Launch,
                label = stringResource(R.string.action_launch_app),
                tag = "sheet_launch_button",
                onClick = { onLaunch(app) },
            )
            SheetActionRow(
                icon = Icons.Outlined.PushPin,
                label = stringResource(
                    if (app.isFavorite) R.string.action_unpin_favorite else R.string.action_pin_favorite
                ),
                tag = "sheet_favorite_button",
                onClick = { onToggleFavorite(app) },
            )
            SheetActionRow(
                icon = if (app.isHidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                label = stringResource(
                    if (app.isHidden) R.string.action_unhide_app else R.string.action_hide_app
                ),
                tag = "sheet_hide_button",
                onClick = { onToggleHidden(app) },
            )
            SheetActionRow(
                icon = Icons.Outlined.Info,
                label = stringResource(R.string.action_app_info),
                tag = "sheet_info_button",
                onClick = { onOpenInfo(app) },
            )
            val context = androidx.compose.ui.platform.LocalContext.current
            val isSystemApp = androidx.compose.runtime.remember(app.packageName) {
                runCatching {
                    val info = context.packageManager.getApplicationInfo(app.packageName, 0)
                    (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                }.getOrDefault(false)
            }
            if (isSystemApp) {
                SheetActionRow(
                    icon = Icons.Outlined.Info,
                    label = "Force stop",
                    tag = "sheet_force_stop_button",
                    isDestructive = true,
                    onClick = { onOpenInfo(app) },
                )
            } else {
                SheetActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = stringResource(R.string.action_uninstall),
                    tag = "sheet_uninstall_button",
                    isDestructive = true,
                    onClick = { onUninstall(app) },
                )
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tag: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp)
            .testTag(tag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = tint,
        )
    }
}
