package com.example.ui.screens

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.OndaEngineSession
import com.example.engine.OndaNativeBridge
import com.example.model.AppNotificationPreview
import com.example.model.FrameSnapshot
import com.example.model.InstalledApp
import com.example.ui.components.AppRowItem
import com.example.ui.components.ClockHeader
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun LauncherHomeContent(
    engine: OndaEngineSession,
    favorites: List<InstalledApp>,
    allApps: List<InstalledApp> = emptyList(),
    totalVisibleApps: Int,
    showIcons: Boolean,
    use24HourClock: Boolean,
    railOnLeft: Boolean = false,
    clockYFraction: Float = 0.04f,
    appsYFraction: Float = 1.0f,
    isLayoutEditing: Boolean = false,
    appNotifications: Map<String, AppNotificationPreview> = emptyMap(),
    frame: FrameSnapshot,
    animationTick: Long,
    onLaunchApp: (InstalledApp, Float) -> Unit,
    onLongPressApp: (InstalledApp) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenClock: () -> Unit,
    onSaveLayoutPositions: (Float, Float) -> Unit = { _, _ -> },
    onResetLayoutPositions: () -> Unit = {},
    onExitLayoutEdit: () -> Unit = {},
    onAppsTopMeasured: (Float) -> Unit = {},
    onRequestFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val homeTransforms = remember(animationTick, favorites.size, frame.appOpenProgress, frame.searchProgress) {
        engine.computeAppLayouts(favorites.size, OndaNativeBridge.MODE_FAVORITES)
    }
    var swipeUpProgress by remember { mutableFloatStateOf(0f) }

    var draftClockFrac by remember { mutableFloatStateOf(clockYFraction.coerceIn(0f, 1f)) }
    var draftAppsFrac by remember { mutableFloatStateOf(appsYFraction.coerceIn(draftClockFrac, 1f)) }
    var isDraggingClock by remember { mutableStateOf(false) }
    var isDraggingApps by remember { mutableStateOf(false) }
    var hitBoundClock by remember { mutableStateOf(false) }
    var hitBoundApps by remember { mutableStateOf(false) }

    LaunchedEffect(clockYFraction, appsYFraction, isDraggingClock, isDraggingApps) {
        if (!isDraggingClock && !isDraggingApps) {
            val safeClock = clockYFraction.coerceIn(0f, 1f)
            draftClockFrac = safeClock
            draftAppsFrac = appsYFraction.coerceIn(safeClock, 1f)
        }
    }

    var clockHeightPx by remember { mutableFloatStateOf(with(density) { 120.dp.toPx() }) }
    var appsHeightPx by remember { mutableFloatStateOf(with(density) { 260.dp.toPx() }) }

    val minTopPx = with(density) { 54.dp.toPx() }
    val bottomClearancePx = with(density) { (if (isLayoutEditing) 118.dp else 94.dp).toPx() }
    val minGapPx = with(density) { 20.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(isLayoutEditing) {
                if (isLayoutEditing) return@pointerInput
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
        val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val usableHeight = (containerH - minTopPx - bottomClearancePx)
            .coerceAtLeast(clockHeightPx + appsHeightPx + minGapPx)
        val slackPx = (usableHeight - clockHeightPx - appsHeightPx - minGapPx).coerceAtLeast(0f)

        val safeClockFrac = draftClockFrac.coerceIn(0f, 1f)
        val safeAppsFrac = draftAppsFrac.coerceIn(safeClockFrac, 1f)
        val clockTopPx = minTopPx + safeClockFrac * slackPx
        val appsTopPx = minTopPx + clockHeightPx + minGapPx + safeAppsFrac * slackPx

        val horizontalStart = if (railOnLeft) 64.dp else 28.dp
        val horizontalEnd = if (railOnLeft) 28.dp else 64.dp

        // Minimalist underlined "Settings" action anchored cleanly in the top-right corner.
        if (!isLayoutEditing) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 12.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 10.dp)
                    .graphicsLayer {
                        alpha = (1f - frame.appOpenProgress * 1.1f).coerceIn(0f, 1f)
                    }
                    .testTag("home_settings_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_settings),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.90f),
                )
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)),
                )
            }
        }

        // Draggable vertical-only Clock & Date block (strictly clamped above Apps with minGapPx)
        val clockDragCd = stringResource(R.string.cd_drag_clock)
        val clockDragModifier = if (isLayoutEditing) {
            Modifier
                .semantics { contentDescription = clockDragCd }
                .pointerInput(slackPx) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDraggingClock = true
                            hitBoundClock = false
                        },
                        onDragEnd = {
                            isDraggingClock = false
                            hitBoundClock = false
                            onSaveLayoutPositions(draftClockFrac, draftAppsFrac)
                        },
                        onDragCancel = {
                            isDraggingClock = false
                            hitBoundClock = false
                            onSaveLayoutPositions(draftClockFrac, draftAppsFrac)
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            if (slackPx <= 1f) return@detectVerticalDragGestures
                            val maxAllowed = draftAppsFrac
                            val rawNext = draftClockFrac + (dragAmount / slackPx)
                            val clamped = rawNext.coerceIn(0f, maxAllowed)
                            val atBound = clamped == 0f || clamped == maxAllowed
                            if (atBound && !hitBoundClock && rawNext != clamped) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                hitBoundClock = true
                            } else if (!atBound) {
                                hitBoundClock = false
                            }
                            draftClockFrac = clamped
                        },
                    )
                }
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = horizontalStart, end = horizontalEnd)
                .offset { IntOffset(0, clockTopPx.roundToInt()) }
                .onSizeChanged { clockHeightPx = it.height.toFloat().coerceAtLeast(1f) },
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (isLayoutEditing) {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.28f)
                } else {
                    Color.Transparent
                },
                border = if (isLayoutEditing) {
                    BorderStroke(
                        width = if (isDraggingClock) 1.5.dp else 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDraggingClock) 0.95f else 0.55f),
                    )
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (isLayoutEditing) {
                            DragHandleBar(modifier = Modifier.align(Alignment.CenterHorizontally))
                        }
                        ClockHeader(
                            use24HourClock = use24HourClock,
                            appCount = totalVisibleApps,
                            pullHintProgress = if (isLayoutEditing) 0f else maxOf(frame.pullHintProgress, swipeUpProgress.coerceAtMost(1f)),
                            onTimeClick = { if (!isLayoutEditing) onOpenClock() },
                            modifier = Modifier
                                .padding(
                                    horizontal = if (isLayoutEditing) 10.dp else 0.dp,
                                    vertical = if (isLayoutEditing) 6.dp else 0.dp,
                                )
                                .graphicsLayer {
                                    if (!isLayoutEditing) {
                                        translationY = frame.pullHintProgress * 22f - swipeUpProgress * 28f - frame.searchProgress * 32f
                                        alpha = (1f - frame.appOpenProgress * 0.9f).coerceIn(0f, 1f)
                                    }
                                }
                                .testTag("home_clock_header"),
                        )
                    }
                    if (isLayoutEditing) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .then(clockDragModifier)
                                .testTag("home_drag_clock_overlay"),
                        )
                    }
                }
            }
        }

        // Draggable vertical-only Favorites Apps block (strictly clamped below Clock with minGapPx)
        val appsDragCd = stringResource(R.string.cd_drag_apps)
        val appsDragModifier = if (isLayoutEditing) {
            Modifier
                .semantics { contentDescription = appsDragCd }
                .pointerInput(slackPx) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDraggingApps = true
                            hitBoundApps = false
                        },
                        onDragEnd = {
                            isDraggingApps = false
                            hitBoundApps = false
                            onSaveLayoutPositions(draftClockFrac, draftAppsFrac)
                        },
                        onDragCancel = {
                            isDraggingApps = false
                            hitBoundApps = false
                            onSaveLayoutPositions(draftClockFrac, draftAppsFrac)
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            if (slackPx <= 1f) return@detectVerticalDragGestures
                            val minAllowed = draftClockFrac
                            val rawNext = draftAppsFrac + (dragAmount / slackPx)
                            val clamped = rawNext.coerceIn(minAllowed, 1f)
                            val atBound = clamped == minAllowed || clamped == 1f
                            if (atBound && !hitBoundApps && rawNext != clamped) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                hitBoundApps = true
                            } else if (!atBound) {
                                hitBoundApps = false
                            }
                            draftAppsFrac = clamped
                        },
                    )
                }
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = horizontalStart, end = horizontalEnd)
                .widthIn(max = 460.dp)
                .offset { IntOffset(0, appsTopPx.roundToInt()) }
                .onGloballyPositioned { coords ->
                    onAppsTopMeasured(coords.positionInRoot().y)
                }
                .onSizeChanged { appsHeightPx = it.height.toFloat().coerceAtLeast(1f) },
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (isLayoutEditing) {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.28f)
                } else {
                    Color.Transparent
                },
                border = if (isLayoutEditing) {
                    BorderStroke(
                        width = if (isDraggingApps) 1.5.dp else 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = if (isDraggingApps) 0.95f else 0.55f),
                    )
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = if (isLayoutEditing) 8.dp else 0.dp,
                                vertical = if (isLayoutEditing) 6.dp else 0.dp,
                            ),
                    ) {
                        if (isLayoutEditing) {
                            DragHandleBar(modifier = Modifier.align(Alignment.CenterHorizontally))
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        val topHomeNotifs = remember(appNotifications) {
                            if (appNotifications.isEmpty()) {
                                emptyList()
                            } else {
                                appNotifications.values
                                    .sortedByDescending { it.latestWhenMs }
                                    .take(2)
                            }
                        }
                        val topHomeNotifPkgs = remember(topHomeNotifs) {
                            topHomeNotifs.mapTo(HashSet()) { it.packageName }
                        }
                        val favoritePkgs = remember(favorites) {
                            favorites.mapTo(HashSet()) { it.packageName }
                        }
                        val extraNotifRows = remember(topHomeNotifs, favoritePkgs, allApps) {
                            if (topHomeNotifs.isEmpty() || allApps.isEmpty()) {
                                emptyList()
                            } else {
                                val byPkg = allApps.associateBy { it.packageName }
                                topHomeNotifs.mapNotNull { preview ->
                                    if (preview.packageName in favoritePkgs) {
                                        null
                                    } else {
                                        byPkg[preview.packageName]?.let { app -> app to preview }
                                    }
                                }
                            }
                        }

                        if (extraNotifRows.isNotEmpty() && !isLayoutEditing) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                extraNotifRows.forEach { (app, preview) ->
                                    AppRowItem(
                                        app = app,
                                        showIcon = showIcons,
                                        emphasize = true,
                                        isPinnedIcon = true,
                                        notification = preview,
                                        onLaunch = { anchorY -> onLaunchApp(app, anchorY) },
                                        onLongPress = { onLongPressApp(app) },
                                        modifier = Modifier.graphicsLayer {
                                            alpha = (1f - frame.appOpenProgress * 0.9f).coerceIn(0f, 1f)
                                        },
                                    )
                                }
                            }
                            if (favorites.isNotEmpty()) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f),
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }

                        if (favorites.isEmpty() && extraNotifRows.isEmpty()) {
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
                        } else if (favorites.isNotEmpty()) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxWidth(),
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
                                        isPinnedIcon = true,
                                        notification = if (app.packageName in topHomeNotifPkgs) {
                                            appNotifications[app.packageName]
                                        } else {
                                            null
                                        },
                                        onLaunch = { anchorY -> if (!isLayoutEditing) onLaunchApp(app, anchorY) },
                                        onLongPress = { if (!isLayoutEditing) onLongPressApp(app) },
                                        modifier = Modifier.graphicsLayer {
                                            if (!isLayoutEditing) {
                                                translationX = if (railOnLeft) -tx else tx
                                                translationY = ty
                                                scaleX = sc.coerceIn(0.85f, 1.15f)
                                                scaleY = sc.coerceIn(0.85f, 1.15f)
                                                alpha = al.coerceIn(0f, 1f)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (isLayoutEditing) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .then(appsDragModifier)
                                .testTag("home_drag_apps_overlay"),
                        )
                    }
                }
            }
        }

        // Bottom control: calm Search pill normally, floating Reset/Done bar during Edit Mode
        AnimatedVisibility(
            visible = !isLayoutEditing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = horizontalStart, bottom = 18.dp)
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

        AnimatedVisibility(
            visible = isLayoutEditing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 4.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.home_edit_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .height(48.dp)
                            .clickable {
                                draftClockFrac = 0.04f
                                draftAppsFrac = 1.0f
                                onResetLayoutPositions()
                            }
                            .padding(horizontal = 12.dp)
                            .testTag("home_edit_reset_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.home_edit_reset),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .width(32.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
                        )
                    }
                    Button(
                        onClick = {
                            onSaveLayoutPositions(draftClockFrac, draftAppsFrac)
                            onExitLayoutEdit()
                        },
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("home_edit_done_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.home_edit_done),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DragHandleBar(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(top = 8.dp, bottom = 2.dp)
            .width(38.dp)
            .height(4.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
    )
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
