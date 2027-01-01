package com.example.ui.components

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.OndaEngineSession
import com.example.engine.OndaNativeBridge
import com.example.model.InstalledApp
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt

private const val HOME_STAR_BUCKET = -2

private val RAIL_LABELS = Array(OndaNativeBridge.RAIL_BUCKET_COUNT) { idx ->
    if (idx < 26) ('A' + idx).toString() else "#"
}

fun bucketLabel(bucketIndex: Int): String =
    RAIL_LABELS.getOrElse(bucketIndex) { "#" }

/**
 * Side Niagara-style magnetic alphabet wave rail with a top Star (★) Home shortcut.
 * Starts aligned with the user's positioned Home Favorites Apps block (clamped so all
 * letters remain readable and reachable). Scrubbing/tapping ★ returns smoothly to Home;
 * scrubbing any letter jumps smoothly through All Apps via the Rust engine (`OndaEngine`).
 */
@Composable
fun AlphabetWaveRail(
    engine: OndaEngineSession,
    apps: List<InstalledApp> = emptyList(),
    bucketCounts: IntArray,
    animationTick: Long,
    activeBucket: Int,
    waveProgress: Float,
    waveFocusY: Float,
    showWavePreview: Boolean,
    enableHaptics: Boolean,
    railOnLeft: Boolean = false,
    isOnHome: Boolean = true,
    preferredTopRootPx: Float = 0f,
    rowHeightPx: Float = 0f,
    viewportTopRootPx: Float = 0f,
    viewportHeightPx: Float = 0f,
    onRailBoundsChanged: (topPx: Float, bottomPx: Float) -> Unit,
    onGoHome: () -> Unit,
    onScrubStart: () -> Unit,
    onScrubEnd: () -> Unit,
    onRequestFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val railCd = stringResource(R.string.cd_alphabet_rail)
    val starCd = stringResource(R.string.cd_home_star_shortcut)
    var lastHapticTarget by remember { mutableIntStateOf(-1) }
    var selectedTarget by remember { mutableIntStateOf(-1) }
    var isScrubbing by remember { mutableStateOf(false) }
    var railTopInRoot by remember { mutableIntStateOf(0) }

    // Keep ONLY alphabet buckets that actually contain at least one visible installed app.
    val visibleBuckets = remember(bucketCounts) {
        buildList {
            val limit = minOf(bucketCounts.size, OndaNativeBridge.RAIL_BUCKET_COUNT)
            for (i in 0 until limit) {
                if (bucketCounts[i] > 0) add(i)
            }
        }
    }

    if (visibleBuckets.isEmpty()) return

    val bucketFirstIndex = remember(apps) {
        IntArray(OndaNativeBridge.RAIL_BUCKET_COUNT) { -1 }.also { map ->
            for (idx in apps.indices) {
                val b = apps[idx].bucketIndex
                if (b in map.indices && map[b] < 0) {
                    map[b] = idx
                }
            }
        }
    }

    val currentVisibleBuckets by rememberUpdatedState(visibleBuckets)
    val currentApps by rememberUpdatedState(apps)
    val currentBucketFirstIndex by rememberUpdatedState(bucketFirstIndex)
    val currentRowHeightPx by rememberUpdatedState(rowHeightPx)
    val currentViewportTopRootPx by rememberUpdatedState(viewportTopRootPx)
    val currentViewportHeightPx by rememberUpdatedState(viewportHeightPx)
    val currentEnableHaptics by rememberUpdatedState(enableHaptics)
    val currentOnGoHome by rememberUpdatedState(onGoHome)
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val currentOnRequestFrame by rememberUpdatedState(onRequestFrame)

    val bubbleSizePx = with(density) { 64.dp.toPx() }
    val railWidthPx = with(density) { 50.dp.toPx() }
    val maxSlotPx = with(density) { 24.dp.toPx() }
    val minSlotPx = with(density) { 12.dp.toPx() }
    val firstRowTopInsetPx = with(density) { 10.dp.toPx() }
    val peakArcPx = with(density) { 44.dp.toPx() }
    val sigmaPx = with(density) { 86.dp.toPx() }
    val inv2Sigma2 = 1f / (2f * sigmaPx * sigmaPx)
    val cutoffSq = (sigmaPx * 3.5f) * (sigmaPx * 3.5f)

    // During active scrubbing, always show the exact target under the thumb.
    // Once released, follow the live top-visible bucket from the app list scroll position.
    val displayTarget = when {
        isScrubbing && selectedTarget == HOME_STAR_BUCKET -> HOME_STAR_BUCKET
        isScrubbing && selectedTarget in visibleBuckets -> selectedTarget
        isOnHome -> HOME_STAR_BUCKET
        activeBucket in visibleBuckets -> activeBucket
        else -> visibleBuckets.first()
    }

    BoxWithConstraints(
        modifier = modifier
            .width(50.dp)
            .fillMaxHeight()
            .semantics { contentDescription = railCd }
            .testTag("alphabet_wave_rail")
            .onGloballyPositioned { coords ->
                val top = coords.positionInRoot().y
                val bottom = top + coords.size.height
                railTopInRoot = top.roundToInt()
                onRailBoundsChanged(top, bottom)
            },
    ) {
        val railHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(140f)
        val letterCount = visibleBuckets.size
        val totalSlots = letterCount + 1 // Slot 0 = ★ Home, Slots 1..letterCount = A..Z / #
        val bottomMarginPx = with(density) { 8.dp.toPx() }

        // Align the top of the rail (★) directly across from the first Home app's icon/label line.
        // Fit the slot pitch to the remaining space below that start line so long letter lists
        // stay anchored beside the Home apps instead of getting pushed up toward the clock.
        val rawStartLocalPx = if (preferredTopRootPx > 0f && railTopInRoot > 0) {
            (preferredTopRootPx - railTopInRoot + firstRowTopInsetPx).coerceAtLeast(0f)
        } else {
            0f
        }
        val availableFromStartPx = if (preferredTopRootPx > 0f && railTopInRoot > 0) {
            (railHeightPx - rawStartLocalPx - bottomMarginPx).coerceAtLeast(minSlotPx * totalSlots)
        } else {
            railHeightPx - bottomMarginPx
        }
        val slotHeightPx = (availableFromStartPx / totalSlots).coerceIn(minSlotPx, maxSlotPx)
        val groupHeightPx = slotHeightPx * totalSlots
        val maxGroupTopLocalPx = (railHeightPx - groupHeightPx - bottomMarginPx).coerceAtLeast(0f)
        val groupTopLocalPx = if (preferredTopRootPx > 0f && railTopInRoot > 0) {
            rawStartLocalPx.coerceIn(0f, maxGroupTopLocalPx)
        } else {
            maxGroupTopLocalPx
        }
        val isCompactPitch = slotHeightPx < with(density) { 14.dp.toPx() }
        val starIconSize = if (isCompactPitch) 11.5.dp else 13.dp
        val letterFontSize = if (isCompactPitch) 10.sp else 11.sp

        val waveLocalFocusY = waveFocusY - railTopInRoot
        val waveActive = waveProgress > 0.005f

        val currentSlotHeight by rememberUpdatedState(slotHeightPx)
        val currentGroupTop by rememberUpdatedState(groupTopLocalPx)
        val currentGroupHeight by rememberUpdatedState(groupHeightPx)

        // Force recomposition on animation ticks for smooth 60-120Hz Rust wave motion.
        @Suppress("UNUSED_EXPRESSION")
        animationTick

        fun targetForLocalY(localY: Float): Int {
            val buckets = currentVisibleBuckets
            if (buckets.isEmpty()) return HOME_STAR_BUCKET
            val slotIdx = floor((localY - currentGroupTop) / currentSlotHeight.coerceAtLeast(1f))
                .toInt()
                .coerceIn(0, buckets.size) // 0 = ★, 1..size = letters
            return if (slotIdx == 0) HOME_STAR_BUCKET else buckets[slotIdx - 1]
        }

        /**
         * Same-line scroll math: places the first app of the active letter on the exact
         * horizontal line beside the user's thumb, while smoothly blending the final letter
         * to `maxScroll` so reaching the end of the alphabet rail ALWAYS finishes the app list.
         */
        fun computeAlignedScroll(localY: Float, targetBucket: Int): Float? {
            val list = currentApps
            val buckets = currentVisibleBuckets
            val rowH = currentRowHeightPx
            val vpH = currentViewportHeightPx
            val vpTop = currentViewportTopRootPx
            if (list.isEmpty() || buckets.isEmpty() || rowH <= 1f || vpH <= 1f) return null
            val maxScroll = (list.size * rowH - vpH + rowH * 0.5f).coerceAtLeast(0f)
            if (maxScroll <= 0f) return 0f
            val letterIdx = buckets.indexOf(targetBucket)
            if (letterIdx < 0) return null
            val firstIdx = currentBucketFirstIndex.getOrElse(targetBucket) { -1 }
            if (firstIdx < 0) return null

            val slotH = currentSlotHeight.coerceAtLeast(1f)
            val letterCenterRootY = railTopInRoot + currentGroupTop + (letterIdx + 1.5f) * slotH
            val letterYInList = letterCenterRootY - vpTop
            val sameLineScroll = ((firstIdx + 0.5f) * rowH - letterYInList).coerceIn(0f, maxScroll)

            return if (letterIdx == buckets.lastIndex) {
                val rawLetterOffset = ((localY - currentGroupTop) / slotH) - 1f - letterIdx
                val fracInLastSlot = rawLetterOffset.coerceIn(0f, 1f)
                val blend = ((fracInLastSlot - 0.12f) / 0.88f).coerceIn(0f, 1f)
                (sameLineScroll + (maxScroll - sameLineScroll) * blend).coerceIn(0f, maxScroll)
            } else {
                sameLineScroll
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val minLocalY = currentGroupTop
                        val maxLocalY = currentGroupTop + currentGroupHeight
                        val clampedLocalY = down.position.y.coerceIn(minLocalY, maxLocalY)
                        val downRootY = clampedLocalY + railTopInRoot
                        val t0 = SystemClock.uptimeMillis()
                        val initialTarget = targetForLocalY(clampedLocalY)
                        isScrubbing = true
                        selectedTarget = initialTarget
                        var finishedCleanly = false
                        try {
                            engine.onTouchDown(down.position.x, downRootY, OndaNativeBridge.ZONE_ALPHABET_RAIL, t0)
                            if (initialTarget == HOME_STAR_BUCKET) {
                                engine.setScrollTarget(0f)
                                currentOnGoHome()
                            } else {
                                currentOnScrubStart()
                                val aligned = computeAlignedScroll(clampedLocalY, initialTarget)
                                if (aligned != null) {
                                    engine.setScrollTarget(aligned)
                                } else {
                                    engine.jumpToBucket(initialTarget)
                                }
                            }
                            lastHapticTarget = initialTarget
                            if (currentEnableHaptics) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            currentOnRequestFrame()

                            var lastX = down.position.x
                            var lastY = downRootY
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    finishedCleanly = true
                                    val finalLocalY = (lastY - railTopInRoot).coerceIn(minLocalY, maxLocalY)
                                    val finalTarget = targetForLocalY(finalLocalY)
                                    engine.onTouchUp(lastX, lastY, SystemClock.uptimeMillis())
                                    if (finalTarget == HOME_STAR_BUCKET) {
                                        engine.setScrollTarget(0f)
                                        currentOnGoHome()
                                    } else {
                                        val aligned = computeAlignedScroll(finalLocalY, finalTarget)
                                        if (aligned != null) {
                                            engine.setScrollTarget(aligned)
                                        } else {
                                            engine.jumpToBucket(finalTarget)
                                        }
                                    }
                                    break
                                }
                                change.consume()
                                lastX = change.position.x
                                val moveLocalY = change.position.y.coerceIn(minLocalY, maxLocalY)
                                lastY = moveLocalY + railTopInRoot
                                val target = targetForLocalY(moveLocalY)
                                selectedTarget = target
                                engine.onTouchMove(lastX, lastY, SystemClock.uptimeMillis())
                                // Override Rust's uniform 27-bucket guess with exact same-line visibleBuckets scroll.
                                if (target == HOME_STAR_BUCKET) {
                                    engine.setScrollTarget(0f)
                                    if (lastHapticTarget != HOME_STAR_BUCKET) {
                                        currentOnGoHome()
                                    }
                                } else {
                                    if (lastHapticTarget == HOME_STAR_BUCKET || lastHapticTarget == -1) {
                                        currentOnScrubStart()
                                    }
                                    val aligned = computeAlignedScroll(moveLocalY, target)
                                    if (aligned != null) {
                                        engine.setScrollTarget(aligned)
                                    } else {
                                        engine.jumpToBucket(target)
                                    }
                                }
                                if (target != lastHapticTarget) {
                                    lastHapticTarget = target
                                    if (currentEnableHaptics) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    }
                                }
                                currentOnRequestFrame()
                            }
                        } finally {
                            if (!finishedCleanly) {
                                engine.onTouchCancel()
                            }
                            isScrubbing = false
                            selectedTarget = -1
                            lastHapticTarget = -1
                            currentOnScrubEnd()
                            currentOnRequestFrame()
                        }
                    }
                },
        ) {
            // Slot 0: Star (★) Home shortcut above all alphabet letters.
            run {
                val localCenterY = groupTopLocalPx + 0.5f * slotHeightPx
                val gauss = if (waveActive) {
                    val dy = localCenterY - waveLocalFocusY
                    val dySq = dy * dy
                    if (dySq < cutoffSq) exp((-dySq * inv2Sigma2).toDouble()).toFloat() else 0f
                } else {
                    0f
                }
                val isFocused = displayTarget == HOME_STAR_BUCKET && (waveProgress > 0.1f || isOnHome)
                val xMag = gauss * peakArcPx * waveProgress
                val xOff = if (railOnLeft) xMag else -xMag
                val scale = (1f + gauss * 0.62f * waveProgress + if (isFocused) 0.12f else 0f)
                    .coerceIn(0.85f, 1.9f)
                val alpha = (0.72f + gauss * 0.28f * waveProgress + if (isOnHome) 0.16f else 0f)
                    .coerceIn(0.55f, 1.0f)

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(if (railOnLeft) Alignment.TopStart else Alignment.TopEnd)
                        .size(width = 36.dp, height = 18.dp)
                        .graphicsLayer {
                            translationX = xOff
                            translationY = localCenterY - 9.dp.toPx()
                            scaleX = scale
                            scaleY = scale
                            this.alpha = alpha
                        }
                        .testTag("alphabet_rail_star_home"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = starCd,
                        tint = if (isFocused) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        },
                        modifier = Modifier.size(starIconSize),
                    )
                }
            }

            // Slots 1..letterCount: Installed app alphabet buckets (A..Z, #).
            for (i in 0 until letterCount) {
                val bucket = visibleBuckets[i]
                val slotIdx = i + 1
                val localCenterY = groupTopLocalPx + (slotIdx + 0.5f) * slotHeightPx
                val gauss = if (waveActive) {
                    val dy = localCenterY - waveLocalFocusY
                    val dySq = dy * dy
                    if (dySq < cutoffSq) exp((-dySq * inv2Sigma2).toDouble()).toFloat() else 0f
                } else {
                    0f
                }
                val isFocused = bucket == displayTarget && !isOnHome
                val xMag = gauss * peakArcPx * waveProgress
                val xOff = if (railOnLeft) xMag else -xMag
                val restingHighlightScale = if (isFocused && !waveActive) 0.16f else 0f
                val scale = (1f + gauss * 0.62f * waveProgress + (if (isFocused) 0.12f else 0f) + restingHighlightScale)
                    .coerceIn(0.85f, 1.9f)
                val alpha = (if (isFocused) 0.96f else 0.62f + gauss * 0.38f * waveProgress).coerceIn(0.45f, 1.0f)

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(if (railOnLeft) Alignment.TopStart else Alignment.TopEnd)
                        .size(width = 36.dp, height = 18.dp)
                        .graphicsLayer {
                            translationX = xOff
                            translationY = localCenterY - 9.dp.toPx()
                            scaleX = scale
                            scaleY = scale
                            this.alpha = alpha
                        },
                ) {
                    Text(
                        text = RAIL_LABELS[bucket],
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = letterFontSize,
                            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (isFocused) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        },
                    )
                }
            }

            // Enlarged floating glass preview next to the thumb while scrubbing (shows ★ or letter).
            if (showWavePreview && waveProgress > 0.06f) {
                val bubbleY = (waveLocalFocusY - bubbleSizePx * 0.5f)
                    .coerceIn(0f, (railHeightPx - bubbleSizePx).coerceAtLeast(0f))
                val bubbleDist = railWidthPx + with(density) { 44.dp.toPx() }
                val bubbleX = if (railOnLeft) bubbleDist else -bubbleDist
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(if (railOnLeft) Alignment.TopStart else Alignment.TopEnd)
                        .offset { IntOffset(bubbleX.roundToInt(), bubbleY.roundToInt()) }
                        .graphicsLayer {
                            val pop = 0.72f + waveProgress * 0.28f
                            scaleX = pop
                            scaleY = pop
                            alpha = waveProgress.coerceIn(0f, 1f)
                        }
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f)),
                ) {
                    if (displayTarget == HOME_STAR_BUCKET) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = starCd,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp),
                        )
                    } else {
                        Text(
                            text = bucketLabel(displayTarget),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}
