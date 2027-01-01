package com.example.ui.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.OndaEngineSession
import com.example.engine.OndaNativeBridge
import com.example.model.AppNotificationPreview
import com.example.model.FrameSnapshot
import com.example.model.InstalledApp
import com.example.ui.components.AppRowItem
import com.example.ui.components.bucketLabel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure, bar-free Niagara-inspired app list driven by the compiled Rust engine.
 * Scrubbing the side alphabet rail immediately glides through simple, clean Jetpack Compose
 * app rows with zero top "All Apps" bar clutter. Pull down at the top, press Back, or press
 * Home to return directly to the home screen.
 */
@Composable
fun AllAppsWaveContent(
    engine: OndaEngineSession,
    apps: List<InstalledApp>,
    showIcons: Boolean,
    railOnLeft: Boolean = false,
    appNotifications: Map<String, AppNotificationPreview> = emptyMap(),
    frame: FrameSnapshot,
    animationTick: Long,
    rowHeightDp: Dp = 56.dp,
    topPaddingPx: Float = -1f,
    onLaunchApp: (InstalledApp, Float) -> Unit,
    onLongPressApp: (InstalledApp) -> Unit,
    onBackHome: () -> Unit,
    onRequestFrame: () -> Unit,
    onRowHeightMeasured: (rowHeightPx: Float, headerPx: Float) -> Unit,
    onVisiblePackagesChanged: (Set<String>) -> Unit = {},
    onPrefetchIcons: (List<InstalledApp>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBackHome)

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val rowHeightPx = with(density) { rowHeightDp.toPx() }
    val pullHomeTriggerPx = with(density) { 64.dp.toPx() }
    val quickFlickDistPx = with(density) { 36.dp.toPx() }

    val pullHomeOffsetPx = remember { Animatable(0f) }
    val currentScrollY by rememberUpdatedState(frame.scrollY)
    val currentOnBackHome by rememberUpdatedState(onBackHome)
    val currentOnRequestFrame by rememberUpdatedState(onRequestFrame)

    val transforms = remember(animationTick, apps.size, frame.scrollY, frame.waveProgress, frame.appOpenProgress) {
        engine.computeAppLayouts(apps.size, OndaNativeBridge.MODE_ALL_APPS)
    }

    // Outer container measures true available height dynamically (supports foldables/split-screen).
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val calmTopPaddingDp = if (topPaddingPx >= 0f) {
            with(density) { topPaddingPx.toDp() }
        } else {
            (maxHeight * 0.35f).coerceAtLeast(180.dp)
        }
        val calmTopPaddingPx = with(density) { calmTopPaddingDp.toPx() }

        LaunchedEffect(rowHeightPx, calmTopPaddingPx) {
            onRowHeightMeasured(rowHeightPx, calmTopPaddingPx)
        }

        // Simple, uncluttered app list viewport anchored in the lower half for calm one-handed browsing.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (railOnLeft) 64.dp else 28.dp,
                    end = if (railOnLeft) 28.dp else 64.dp,
                    top = calmTopPaddingDp,
                )
                .clipToBounds()
                .testTag("all_apps_wave_viewport")
            .pointerInput(apps.size) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val downX = down.position.x
                    val downY = down.position.y
                    val downTime = SystemClock.uptimeMillis()
                    val startedAtTop = currentScrollY <= 4f
                    var isDragging = false
                    var trackingPullHome = false
                    var lastX = downX
                    var lastY = downY
                    engine.onTouchDown(downX, downY, OndaNativeBridge.ZONE_LIST, downTime)

                    while (true) {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (trackingPullHome) {
                                change.consume()
                                val totalDown = lastY - downY
                                val elapsedMs = (SystemClock.uptimeMillis() - downTime).coerceAtLeast(1L)
                                val shouldReturnHome = totalDown >= pullHomeTriggerPx ||
                                    (totalDown >= quickFlickDistPx && elapsedMs < 260L)
                                engine.onTouchCancel()
                                if (shouldReturnHome) {
                                    currentOnBackHome()
                                }
                            } else if (isDragging) {
                                change.consume()
                                engine.onTouchUp(lastX, lastY, SystemClock.uptimeMillis())
                                currentOnRequestFrame()
                            } else {
                                engine.onTouchCancel()
                            }
                            break
                        }
                        lastX = change.position.x
                        lastY = change.position.y
                        val dy = lastY - downY
                        val dx = lastX - downX
                        if (!isDragging && !trackingPullHome && abs(dy) > slop && abs(dy) >= abs(dx) * 0.9f) {
                            if (startedAtTop && dy > 0f && currentScrollY <= 4f) {
                                trackingPullHome = true
                                engine.onTouchCancel()
                            } else {
                                isDragging = true
                            }
                        }
                        if (trackingPullHome) {
                            change.consume()
                            val damped = dy.coerceAtLeast(0f).coerceAtMost(pullHomeTriggerPx * 2f)
                            scope.launch { pullHomeOffsetPx.snapTo(damped) }
                        } else if (isDragging) {
                            change.consume()
                            engine.onTouchMove(lastX, lastY, SystemClock.uptimeMillis())
                            currentOnRequestFrame()
                        }
                    }
                }
            },
    ) {
        val viewportHeightPx = with(density) { maxHeight.toPx() }
        if (apps.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(
                    text = stringResource(R.string.search_no_results),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val firstVisible = (floor(frame.scrollY / rowHeightPx).toInt() - 2).coerceAtLeast(0)
            val visibleCount = (viewportHeightPx / rowHeightPx).toInt() + 5
            val lastVisible = (firstVisible + visibleCount).coerceAtMost(apps.lastIndex)

            LaunchedEffect(firstVisible, lastVisible, apps, showIcons) {
                val visiblePkgs = HashSet<String>((lastVisible - firstVisible + 1).coerceAtLeast(1))
                for (idx in firstVisible..lastVisible) {
                    visiblePkgs.add(apps[idx].packageName)
                }
                onVisiblePackagesChanged(visiblePkgs)

                if (showIcons) {
                    val bufferStart = (firstVisible - 5).coerceAtLeast(0)
                    val bufferEnd = (lastVisible + 5).coerceAtMost(apps.lastIndex)
                    onPrefetchIcons(apps.subList(bufferStart, bufferEnd + 1))
                }
            }

            for (i in firstVisible..lastVisible) {
                val app = apps[i]
                key(app.id) {
                    val showSectionHeader = i == 0 || apps[i - 1].bucketIndex != app.bucketIndex
                    val sectionBadge = if (showSectionHeader) bucketLabel(app.bucketIndex) else ""

                    val base = i * OndaNativeBridge.APP_TRANSFORM_STRIDE
                    val hasTransform = base + 4 < transforms.size
                    val xWave = if (hasTransform) transforms[base] else 0f
                    val yPush = if (hasTransform) transforms[base + 1] else 0f
                    val scale = if (hasTransform) transforms[base + 2].coerceIn(0.82f, 1.18f) else 1f
                    val alpha = if (hasTransform) transforms[base + 3].coerceIn(0f, 1f) else 1f
                    val rowY = i * rowHeightPx - frame.scrollY + yPush
                    val liveNotification = appNotifications[app.packageName]
                        ?: com.example.data.OndaMediaListenerService.getPreview(app.packageName)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeightDp)
                            .graphicsLayer {
                                translationX = if (railOnLeft) -xWave else xWave
                                translationY = rowY
                                scaleX = scale
                                scaleY = scale
                                this.alpha = alpha
                            },
                    ) {
                        AppRowItem(
                            app = app,
                            showIcon = showIcons,
                            showFavoriteDot = true,
                            sectionBadge = sectionBadge,
                            notification = liveNotification,
                            onLaunch = { anchorY -> onLaunchApp(app, anchorY) },
                            onLongPress = { onLongPressApp(app) },
                        )
                    }
                }
            }
        }
        }
    }
}
