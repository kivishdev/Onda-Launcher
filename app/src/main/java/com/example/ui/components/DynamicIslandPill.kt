package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.model.CallIslandState
import com.example.model.MediaTrackState
import com.example.ui.theme.IslandAccent
import com.example.ui.theme.IslandActionSurface
import com.example.ui.theme.IslandArtFallbackBg
import com.example.ui.theme.IslandBarIdle
import com.example.ui.theme.IslandBg
import com.example.ui.theme.IslandCallAccent
import com.example.ui.theme.IslandCallBadgeBg
import com.example.ui.theme.IslandInk
import com.example.ui.theme.IslandInkMuted
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pure-black hardware-integrated Dynamic Island rendered exclusively inside Onda Launcher.
 * Supports:
 * - **Live Calls** (cellular + VoIP): priority over music, flowing dual-harmonic sine wave animation,
 *   live mm:ss call timer, return-to-call tap, and end/decline action when exposed by the dialer.
 * - **Music**: rounded album art + 4 animated slate-blue audio bars, expanding inline with
 *   Previous / Play-Pause / Next controls.
 *
 * All animations pause completely when backgrounded or idle.
 */
@Composable
fun DynamicIslandPill(
    call: CallIslandState?,
    track: MediaTrackState?,
    visible: Boolean,
    expanded: Boolean,
    enableHaptics: Boolean,
    onToggleExpand: () -> Unit,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onOpenMediaApp: () -> Unit,
    onOpenCall: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    var isScreenOn by remember(powerManager) {
        mutableStateOf(powerManager?.isInteractive != false)
    }

    // Active calls always take priority over background music.
    val isCallMode = call != null
    val shouldShow = visible && (call != null || track != null)

    DisposableEffect(lifecycleOwner, powerManager) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    isScreenOn = powerManager?.isInteractive != false
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Register ACTION_SCREEN_OFF/ON only while the Dynamic Island is actually visible.
    DisposableEffect(context, powerManager, shouldShow) {
        if (!shouldShow) {
            onDispose { }
        } else {
            // Re-sync in case screen state changed while Dynamic Island was hidden.
            isScreenOn = powerManager?.isInteractive != false
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    when (intent?.action) {
                        Intent.ACTION_SCREEN_OFF -> isScreenOn = false
                        Intent.ACTION_SCREEN_ON -> isScreenOn = true
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    val isActiveForeground = isResumed && isScreenOn && shouldShow
    val islandCd = stringResource(
        if (isCallMode) R.string.cd_dynamic_island_call else R.string.cd_dynamic_island,
    )

    fun hapticTick() {
        if (enableHaptics) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (shouldShow && expanded) {
            BackHandler(onBack = onCollapse)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onCollapse,
                    ),
            )
        }

        AnimatedVisibility(
            visible = shouldShow,
            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                scaleIn(
                    initialScale = 0.72f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                ),
            exit = fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                scaleOut(
                    targetScale = 0.76f,
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                ),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                )
                .padding(top = 6.dp, start = 16.dp, end = 16.dp),
        ) {
            val cornerRadius by animateDpAsState(
                targetValue = if (expanded) 28.dp else 22.dp,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "island_corner",
            )
            val shape = RoundedCornerShape(cornerRadius)

            Surface(
                shape = shape,
                color = IslandBg,
                shadowElevation = if (expanded) 12.dp else 6.dp,
                modifier = Modifier
                    .then(
                        if (expanded) {
                            Modifier
                                .fillMaxWidth()
                                .widthIn(max = 356.dp)
                        } else {
                            Modifier
                        },
                    )
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                    .semantics { contentDescription = islandCd }
                    .testTag("dynamic_island_pill"),
            ) {
                AnimatedContent(
                    targetState = Pair(isCallMode, expanded),
                    transitionSpec = {
                        fadeIn(spring(stiffness = Spring.StiffnessMedium)) togetherWith
                            fadeOut(spring(stiffness = Spring.StiffnessMedium))
                    },
                    label = "island_content",
                ) { (showCall, isExpanded) ->
                    if (showCall && call != null) {
                        CallIslandContent(
                            call = call,
                            expanded = isExpanded,
                            isActiveForeground = isActiveForeground,
                            onHaptic = ::hapticTick,
                            onToggleExpand = onToggleExpand,
                            onOpenCall = onOpenCall,
                            onEndCall = onEndCall,
                        )
                    } else if (track != null) {
                        MusicIslandContent(
                            track = track,
                            expanded = isExpanded,
                            isActiveForeground = isActiveForeground,
                            onHaptic = ::hapticTick,
                            onToggleExpand = onToggleExpand,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onOpenMediaApp = onOpenMediaApp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallIslandContent(
    call: CallIslandState,
    expanded: Boolean,
    isActiveForeground: Boolean,
    onHaptic: () -> Unit,
    onToggleExpand: () -> Unit,
    onOpenCall: () -> Unit,
    onEndCall: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val showTimer = !call.isIncoming && call.startElapsedMs > 0L
    var elapsedSec by remember(call.key, call.startElapsedMs, showTimer) {
        mutableLongStateOf(
            if (showTimer) {
                ((SystemClock.elapsedRealtime() - call.startElapsedMs) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            },
        )
    }

    // Drift-free 1-second timer runs ONLY once call is answered/active, visible, foreground, and screen on.
    LaunchedEffect(lifecycleOwner, call.key, call.startElapsedMs, showTimer, isActiveForeground) {
        if (showTimer && isActiveForeground) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    elapsedSec = ((SystemClock.elapsedRealtime() - call.startElapsedMs) / 1000L).coerceAtLeast(0L)
                    delay(1000L)
                }
            }
        }
    }

    val timerText = remember(elapsedSec) { formatCallDuration(elapsedSec) }
    val incomingPulseAlpha = if (call.isIncoming && isActiveForeground) {
        val infinite = rememberInfiniteTransition(label = "call_ring_pulse")
        val a by infinite.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "call_ring_alpha",
        )
        a
    } else {
        1f
    }

    if (!expanded) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, color = IslandInk.copy(alpha = 0.2f)),
                    role = Role.Button,
                    onClick = {
                        onHaptic()
                        onToggleExpand()
                    },
                )
                .padding(horizontal = 12.dp)
                .testTag("dynamic_island_call_compact"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(IslandCallBadgeBg),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = IslandCallAccent.copy(alpha = incomingPulseAlpha),
                        modifier = Modifier.size(15.dp),
                    )
                }

                LiveCallWave(
                    isAnimating = isActiveForeground,
                    isIncoming = call.isIncoming,
                    modifier = Modifier
                        .width(44.dp)
                        .height(18.dp),
                )

                Text(
                    text = if (showTimer) timerText else stringResource(R.string.call_incoming_short),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = IslandCallAccent,
                    maxLines = 1,
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        role = Role.Button,
                        onClick = {
                            onHaptic()
                            onOpenCall()
                        },
                    )
                    .padding(vertical = 2.dp)
                    .testTag("dynamic_island_call_info"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(IslandCallBadgeBg),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = IslandCallAccent.copy(alpha = incomingPulseAlpha),
                        modifier = Modifier.size(22.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = call.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = IslandInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (showTimer) "${call.subtitle} · $timerText" else call.subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = IslandCallAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                LiveCallWave(
                    isAnimating = isActiveForeground,
                    isIncoming = call.isIncoming,
                    modifier = Modifier
                        .width(56.dp)
                        .height(24.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(IslandActionSurface)
                        .clickable(
                            role = Role.Button,
                            onClick = {
                                onHaptic()
                                onOpenCall()
                            },
                        )
                        .testTag("dynamic_island_open_call"),
                ) {
                    Text(
                        text = stringResource(R.string.action_return_to_call),
                        style = MaterialTheme.typography.labelLarge,
                        color = IslandInk,
                        maxLines = 1,
                    )
                }

                if (call.canEndCall) {
                    IconButton(
                        onClick = {
                            onHaptic()
                            onEndCall()
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(IslandActionSurface)
                            .testTag("dynamic_island_end_call"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CallEnd,
                            contentDescription = stringResource(R.string.cd_end_call),
                            tint = IslandInk,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicIslandContent(
    track: MediaTrackState,
    expanded: Boolean,
    isActiveForeground: Boolean,
    onHaptic: () -> Unit,
    onToggleExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onOpenMediaApp: () -> Unit,
) {
    if (!expanded) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, color = IslandInk.copy(alpha = 0.2f)),
                    role = Role.Button,
                    onClick = {
                        onHaptic()
                        onToggleExpand()
                    },
                )
                .padding(horizontal = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AlbumArtThumb(
                    track = track,
                    size = 26.dp,
                    isCircular = true,
                )
                AudioWaveformBars(
                    isAnimating = track.isPlaying && isActiveForeground,
                    isPlaying = track.isPlaying,
                    barCount = 4,
                    maxHeight = 16.dp,
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        role = Role.Button,
                        onClick = {
                            onHaptic()
                            onOpenMediaApp()
                        },
                    )
                    .padding(vertical = 2.dp)
                    .testTag("dynamic_island_track_info"),
            ) {
                AlbumArtThumb(
                    track = track,
                    size = 48.dp,
                    isCircular = false,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = IslandInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (track.artist.isNotBlank()) {
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = IslandInkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AudioWaveformBars(
                    isAnimating = track.isPlaying && isActiveForeground,
                    isPlaying = track.isPlaying,
                    barCount = 4,
                    maxHeight = 18.dp,
                )
                Spacer(modifier = Modifier.width(2.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        onHaptic()
                        onSkipPrevious()
                    },
                    enabled = track.canSkipPrevious,
                    modifier = Modifier.testTag("dynamic_island_prev"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_media_previous),
                        tint = if (track.canSkipPrevious) IslandInk else IslandBarIdle,
                        modifier = Modifier.size(26.dp),
                    )
                }

                IconButton(
                    onClick = {
                        onHaptic()
                        onTogglePlayPause()
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(IslandArtFallbackBg)
                        .testTag("dynamic_island_play_pause"),
                ) {
                    Icon(
                        imageVector = if (track.isPlaying) {
                            Icons.Rounded.Pause
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = stringResource(
                            if (track.isPlaying) R.string.cd_media_pause else R.string.cd_media_play,
                        ),
                        tint = IslandInk,
                        modifier = Modifier.size(28.dp),
                    )
                }

                IconButton(
                    onClick = {
                        onHaptic()
                        onSkipNext()
                    },
                    enabled = track.canSkipNext,
                    modifier = Modifier.testTag("dynamic_island_next"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.cd_media_next),
                        tint = if (track.canSkipNext) IslandInk else IslandBarIdle,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

/**
 * Flowing dual-harmonic sinusoidal wave representing a live ongoing or incoming voice call.
 * Uses pure GPU Path strokes with tapered edge envelope and pauses completely off-screen.
 */
@Composable
private fun LiveCallWave(
    isAnimating: Boolean,
    isIncoming: Boolean,
    modifier: Modifier = Modifier,
) {
    val phase = if (isAnimating) {
        val infinite = rememberInfiniteTransition(label = "call_wave")
        val p by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (isIncoming) 900 else 1350,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "call_wave_phase",
        )
        p
    } else {
        0f
    }

    val primaryPath = remember { Path() }
    val secondaryPath = remember { Path() }
    val strokeWidth = if (isIncoming) 2.2.dp else 2.dp

    val twoPi = (2.0 * PI).toFloat()
    val wrappedPhase = ((phase % twoPi) + twoPi) % twoPi

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h * 0.5f
        val maxAmp = (h * 0.38f) * if (isAnimating) 1f else 0.45f
        val steps = 28

        primaryPath.reset()
        secondaryPath.reset()

        for (i in 0..steps) {
            val t = i.toFloat() / steps.toFloat()
            val x = t * w
            // Smooth sinusoidal envelope tapers both ends gently inside the pill.
            val env = sin(t * PI).toFloat()
            // Integer harmonic multiplier (2f) + wrapped 0..2π phase prevents jitter/jumps on long calls.
            val y1 = midY + sin(t * 2.4 * PI - wrappedPhase).toFloat() * maxAmp * env
            val y2 = midY + sin(t * 3.1 * PI - wrappedPhase * 2f + 1.3f).toFloat() * (maxAmp * 0.62f) * env
            if (i == 0) {
                primaryPath.moveTo(x, y1)
                secondaryPath.moveTo(x, y2)
            } else {
                primaryPath.lineTo(x, y1)
                secondaryPath.lineTo(x, y2)
            }
        }

        val sw = strokeWidth.toPx()
        drawPath(
            path = secondaryPath,
            color = IslandAccent.copy(alpha = 0.55f),
            style = Stroke(width = sw * 0.85f, cap = StrokeCap.Round),
        )
        drawPath(
            path = primaryPath,
            color = IslandCallAccent,
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun AlbumArtThumb(
    track: MediaTrackState,
    size: Dp,
    isCircular: Boolean,
) {
    val clipShape = if (isCircular) CircleShape else RoundedCornerShape(12.dp)
    if (track.artwork != null) {
        Image(
            bitmap = track.artwork,
            contentDescription = stringResource(R.string.cd_album_art),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(clipShape),
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .clip(clipShape)
                .background(IslandArtFallbackBg),
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = IslandAccent,
                modifier = Modifier.size(size * 0.56f),
            )
        }
    }
}

@Composable
private fun AudioWaveformBars(
    isAnimating: Boolean,
    isPlaying: Boolean,
    barCount: Int,
    maxHeight: Dp,
) {
    val barColor = if (isPlaying) IslandAccent else IslandBarIdle
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        modifier = Modifier.height(maxHeight),
    ) {
        if (!isAnimating) {
            val restingFractions = floatArrayOf(0.28f, 0.42f, 0.34f, 0.24f)
            for (i in 0 until barCount) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(maxHeight * restingFractions[i % restingFractions.size])
                        .clip(RoundedCornerShape(2.dp))
                        .background(barColor),
                )
            }
        } else {
            val infinite = rememberInfiniteTransition(label = "island_eq")
            val durations = intArrayOf(520, 410, 610, 470)
            val mins = floatArrayOf(0.24f, 0.36f, 0.20f, 0.30f)
            val maxs = floatArrayOf(0.92f, 1.00f, 0.78f, 0.88f)
            for (i in 0 until barCount) {
                val frac by infinite.animateFloat(
                    initialValue = mins[i % mins.size],
                    targetValue = maxs[i % maxs.size],
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = durations[i % durations.size], easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "eq_bar_$i",
                )
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .height(maxHeight * frac)
                        .clip(RoundedCornerShape(2.dp))
                        .background(barColor),
                )
            }
        }
    }
}

private fun formatCallDuration(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hrs = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
