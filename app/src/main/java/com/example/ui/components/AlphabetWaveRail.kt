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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt

private val RAIL_LABELS = Array(OndaNativeBridge.RAIL_BUCKET_COUNT) { idx ->
    if (idx < 26) ('A' + idx).toString() else "#"
}

fun bucketLabel(bucketIndex: Int): String =
    RAIL_LABELS.getOrElse(bucketIndex) { "#" }

/**
 * Right-edge Niagara-style magnetic alphabet wave rail.
 * Displays ONLY letters that have installed apps, vertically centered for comfortable
 * one-handed reach. All spring & scroll physics stay inside the Rust engine (`OndaEngine`).
 */
@Composable
fun AlphabetWaveRail(
    engine: OndaEngineSession,
    bucketCounts: IntArray,
    animationTick: Long,
    activeBucket: Int,
    waveProgress: Float,
    waveFocusY: Float,
    showWavePreview: Boolean,
    enableHaptics: Boolean,
    railOnLeft: Boolean = false,
    onRailBoundsChanged: (topPx: Float, bottomPx: Float) -> Unit,
    onScrubStart: () -> Unit,
    onScrubEnd: () -> Unit,
    onRequestFrame: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val railCd = stringResource(R.string.cd_alphabet_rail)
    var lastHapticBucket by remember { mutableIntStateOf(-1) }
    var selectedBucket by remember { mutableIntStateOf(-1) }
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

    val currentVisibleBuckets by rememberUpdatedState(visibleBuckets)
    val currentEnableHaptics by rememberUpdatedState(enableHaptics)
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val currentOnRequestFrame by rememberUpdatedState(onRequestFrame)

    val bubbleSizePx = with(density) { 64.dp.toPx() }
    val railWidthPx = with(density) { 50.dp.toPx() }
    val maxSlotPx = with(density) { 26.dp.toPx() }
    val minSlotPx = with(density) { 14.dp.toPx() }
    val peakArcPx = with(density) { 44.dp.toPx() }
    val sigmaPx = with(density) { 86.dp.toPx() }
    val inv2Sigma2 = 1f / (2f * sigmaPx * sigmaPx)
    val cutoffSq = (sigmaPx * 3.5f) * (sigmaPx * 3.5f)

    // Guarantee preview bubble always shows the exact tapped/scrubbed letter (never flickers to a neighbor).
    val displayBucket = when {
        selectedBucket in visibleBuckets -> selectedBucket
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
        val railHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(120f)
        val count = visibleBuckets.size
        val slotHeightPx = (railHeightPx / count).coerceIn(minSlotPx, maxSlotPx)
        val groupHeightPx = slotHeightPx * count
        val bottomMarginPx = with(density) { 16.dp.toPx() }
        val groupTopLocalPx = (railHeightPx - groupHeightPx - bottomMarginPx).coerceAtLeast(0f)
        val waveLocalFocusY = waveFocusY - railTopInRoot
        val waveActive = waveProgress > 0.005f

        val currentSlotHeight by rememberUpdatedState(slotHeightPx)
        val currentGroupTop by rememberUpdatedState(groupTopLocalPx)
        val currentGroupHeight by rememberUpdatedState(groupHeightPx)

        // Force recomposition on animation ticks for smooth 60-120Hz Rust wave motion.
        @Suppress("UNUSED_EXPRESSION")
        animationTick

        fun bucketForLocalY(localY: Float): Int {
            val buckets = currentVisibleBuckets
            if (buckets.isEmpty()) return 0
            val idx = floor((localY - currentGroupTop) / currentSlotHeight.coerceAtLeast(1f))
                .toInt()
                .coerceIn(0, buckets.lastIndex)
            return buckets[idx]
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        currentOnScrubStart()
                        val minLocalY = currentGroupTop
                        val maxLocalY = currentGroupTop + currentGroupHeight
                        val clampedLocalY = down.position.y.coerceIn(minLocalY, maxLocalY)
                        val downRootY = clampedLocalY + railTopInRoot
                        val t0 = SystemClock.uptimeMillis()
                        engine.onTouchDown(down.position.x, downRootY, OndaNativeBridge.ZONE_ALPHABET_RAIL, t0)
                        val initialBucket = bucketForLocalY(clampedLocalY)
                        selectedBucket = initialBucket
                        engine.jumpToBucket(initialBucket)
                        lastHapticBucket = initialBucket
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
                                val finalBucket = bucketForLocalY(
                                    (lastY - railTopInRoot).coerceIn(minLocalY, maxLocalY),
                                )
                                selectedBucket = finalBucket
                                engine.onTouchUp(lastX, lastY, SystemClock.uptimeMillis())
                                engine.jumpToBucket(finalBucket)
                                lastHapticBucket = -1
                                currentOnScrubEnd()
                                currentOnRequestFrame()
                                break
                            }
                            change.consume()
                            lastX = change.position.x
                            val moveLocalY = change.position.y.coerceIn(minLocalY, maxLocalY)
                            lastY = moveLocalY + railTopInRoot
                            engine.onTouchMove(lastX, lastY, SystemClock.uptimeMillis())
                            val targetBucket = bucketForLocalY(moveLocalY)
                            selectedBucket = targetBucket
                            engine.jumpToBucket(targetBucket)
                            if (targetBucket != lastHapticBucket) {
                                lastHapticBucket = targetBucket
                                if (currentEnableHaptics) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                            currentOnRequestFrame()
                        }
                    }
                },
        ) {
            for (slotIdx in 0 until count) {
                val bucket = visibleBuckets[slotIdx]
                val localCenterY = groupTopLocalPx + (slotIdx + 0.5f) * slotHeightPx
                val gauss = if (waveActive) {
                    val dy = localCenterY - waveLocalFocusY
                    val dySq = dy * dy
                    if (dySq < cutoffSq) exp((-dySq * inv2Sigma2).toDouble()).toFloat() else 0f
                } else {
                    0f
                }
                val isFocused = bucket == displayBucket && waveProgress > 0.1f
                val xMag = gauss * peakArcPx * waveProgress
                val xOff = if (railOnLeft) xMag else -xMag
                val scale = (1f + gauss * 0.62f * waveProgress + if (isFocused) 0.12f else 0f)
                    .coerceIn(0.85f, 1.9f)
                val alpha = (0.68f + gauss * 0.32f * waveProgress).coerceIn(0.45f, 1.0f)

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
                            fontSize = 11.sp,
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

            // Enlarged floating glass letter preview next to the thumb while scrubbing.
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
                    Text(
                        text = bucketLabel(displayBucket),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
