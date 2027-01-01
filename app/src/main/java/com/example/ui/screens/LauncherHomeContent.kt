package com.example.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.OndaEngineSession
import com.example.engine.OndaNativeBridge
import com.example.model.FrameSnapshot
import com.example.model.InstalledApp
import com.example.ui.components.AppRowItem
import com.example.ui.components.ClockHeader
import kotlin.math.abs

@Composable
fun LauncherHomeContent(
    engine: OndaEngineSession,
    favorites: List<InstalledApp>,
    totalVisibleApps: Int,
    showIcons: Boolean,
    use24HourClock: Boolean,
    railOnLeft: Boolean = false,
    frame: FrameSnapshot,
    animationTick: Long,
    onLaunchApp: (InstalledApp, Float) -> Unit,
    onLongPressApp: (InstalledApp) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenClock: () -> Unit,
    onRequestFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val homeTransforms = remember(animationTick, favorites.size, frame.appOpenProgress, frame.searchProgress) {
        engine.computeAppLayouts(favorites.size, OndaNativeBridge.MODE_FAVORITES)
    }
    var swipeUpProgress by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                val triggerDist = 72.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val downX = down.position.x
                    val downY = down.position.y
                    var trackingSwipeUp = false
                    var trackingPullDown = false
                    var lastX = downX
                    var lastY = downY
                    engine.onTouchDown(downX, downY, OndaNativeBridge.ZONE_LIST, SystemClock.uptimeMillis())

                    while (true) {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (trackingSwipeUp) {
                                change.consume()
                                val totalUp = downY - lastY
                                swipeUpProgress = 0f
                                engine.onTouchCancel()
                                if (totalUp >= triggerDist) {
                                    onOpenSearch()
                                }
                            } else if (trackingPullDown) {
                                change.consume()
                                engine.onTouchUp(lastX, lastY, SystemClock.uptimeMillis())
                                onRequestFrame()
                            } else {
                                engine.onTouchCancel()
                            }
                            break
                        }
                        lastX = change.position.x
                        lastY = change.position.y
                        val dy = lastY - downY
                        val dx = lastX - downX
                        if (!trackingSwipeUp && !trackingPullDown && abs(dy) > slop && abs(dy) > abs(dx) * 1.15f) {
                            if (dy < 0f) {
                                trackingSwipeUp = true
                            } else {
                                trackingPullDown = true
                            }
                        }
                        if (trackingSwipeUp) {
                            change.consume()
                            swipeUpProgress = ((-dy) / triggerDist).coerceIn(0f, 1.25f)
                        } else if (trackingPullDown) {
                            change.consume()
                            engine.onTouchMove(lastX, lastY, SystemClock.uptimeMillis())
                            onRequestFrame()
                        }
                    }
                }
            },
    ) {
        // Minimalist Settings action anchored cleanly in the top-right corner.
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 6.dp, end = 6.dp)
                .graphicsLayer {
                    alpha = (1f - frame.appOpenProgress * 1.1f).coerceIn(0f, 1f)
                }
                .testTag("home_settings_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = stringResource(R.string.action_settings),
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.86f),
                modifier = Modifier.size(22.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (railOnLeft) 64.dp else 28.dp,
                    end = if (railOnLeft) 28.dp else 64.dp,
                ),
        ) {
            Spacer(modifier = Modifier.height(64.dp))

        ClockHeader(
            use24HourClock = use24HourClock,
            appCount = totalVisibleApps,
            pullHintProgress = maxOf(frame.pullHintProgress, swipeUpProgress.coerceAtMost(1f)),
            onTimeClick = onOpenClock,
            modifier = Modifier
                .graphicsLayer {
                    translationY = frame.pullHintProgress * 22f - swipeUpProgress * 28f - frame.searchProgress * 32f
                    alpha = (1f - frame.appOpenProgress * 0.9f).coerceIn(0f, 1f)
                }
                .testTag("home_clock_header"),
        )

        Spacer(modifier = Modifier.weight(1f))

        if (favorites.isEmpty()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .padding(vertical = 12.dp, horizontal = 8.dp)
                    .widthIn(max = 320.dp),
            ) {
                Text(
                    text = stringResource(R.string.favorites_empty_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.favorites_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
            ) {
                favorites.forEachIndexed { idx, app ->
                    val base = idx * OndaNativeBridge.APP_TRANSFORM_STRIDE
                    val tx = if (base + 4 < homeTransforms.size) homeTransforms[base] else 0f
                    val ty = if (base + 4 < homeTransforms.size) homeTransforms[base + 1] else 0f
                    val sc = if (base + 4 < homeTransforms.size) homeTransforms[base + 2] else 1f
                    val al = if (base + 4 < homeTransforms.size) homeTransforms[base + 3] else 1f
                    AppRowItem(
                        app = app,
                        showIcon = showIcons,
                        emphasize = true,
                        onLaunch = { anchorY -> onLaunchApp(app, anchorY) },
                        onLongPress = { onLongPressApp(app) },
                        modifier = Modifier.graphicsLayer {
                            translationX = if (railOnLeft) -tx else tx
                            translationY = ty
                            scaleX = sc.coerceIn(0.85f, 1.15f)
                            scaleY = sc.coerceIn(0.85f, 1.15f)
                            alpha = al.coerceIn(0f, 1f)
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

            // Quiet minimalist Search pill at bottom with 48dp+ touch target.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(bottom = 18.dp)
                    .graphicsLayer {
                        alpha = (1f - frame.appOpenProgress * 1.1f).coerceIn(0f, 1f)
                        translationY = frame.appOpenProgress * 28f
                    },
            ) {
                MinimalPillAction(
                    icon = Icons.Outlined.Search,
                    label = stringResource(R.string.quick_pill_search),
                    tag = "home_search_button",
                    onClick = onOpenSearch,
                )
            }
        }
    }
}

@Composable
private fun MinimalPillAction(
    icon: ImageVector,
    label: String?,
    tag: String,
    onClick: () -> Unit,
    contentDescription: String? = label,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.68f))
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (label != null) 16.dp else 14.dp,
                vertical = 13.dp,
            )
            .testTag(tag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.90f),
            modifier = Modifier.size(20.dp),
        )
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.92f),
            )
        }
    }
}
