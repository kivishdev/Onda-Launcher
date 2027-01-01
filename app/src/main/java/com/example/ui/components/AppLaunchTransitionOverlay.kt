package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.InstalledApp

/**
 * Spring-driven app launch transition overlay animated directly by Rust's `app_open` spring.
 */
@Composable
fun AppLaunchTransitionOverlay(
    launchingApp: InstalledApp?,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    if (launchingApp == null || progress <= 0.01f) return

    val clamped = progress.coerceIn(0f, 1f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = clamped
                val cornerPx = (1f - clamped) * 64f
                if (cornerPx > 0f) {
                    clip = true
                    shape = RoundedCornerShape(cornerPx)
                }
            }
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f)),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                val scale = 0.80f + clamped * 0.25f
                scaleX = scale
                scaleY = scale
                translationY = (1f - clamped) * 48f
            },
        ) {
            Box(
                modifier = Modifier.clip(RoundedCornerShape(18.dp))
            ) {
                AppBadgeIcon(app = launchingApp, sizeDp = 64)
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = launchingApp.label,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.opening_app_subtitle),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
