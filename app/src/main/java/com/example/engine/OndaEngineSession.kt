package com.example.engine

import com.example.model.EngineTelemetry
import com.example.model.FrameSnapshot
import com.example.model.InstalledApp
import com.example.model.PhysicsPreset

/**
 * Thread-safe, zero-use-after-free session wrapper around an opaque Rust `OndaEngine` pointer
 * inside `libonda_engine.so`. Reuses primitive float buffers across 60-120Hz frames for zero GC churn.
 */
class OndaEngineSession : AutoCloseable {

    private val handleLock = Any()

    @Volatile
    private var handle: Long = if (OndaNativeBridge.isLoaded) {
        runCatching { OndaNativeBridge.nativeCreate() }.getOrDefault(0L)
    } else {
        0L
    }

    val isActive: Boolean
        get() = handle != 0L && OndaNativeBridge.isLoaded

    val versionString: String = if (isActive) {
        runCatching { OndaNativeBridge.nativeGetVersion() }.getOrDefault("Unavailable")
    } else {
        "Fallback (JVM)"
    }

    val abiInfo: String = if (isActive) {
        runCatching { OndaNativeBridge.nativeGetAbiInfo() }.getOrDefault("Unknown ABI")
    } else {
        "Native lib missing"
    }

    /**
     * Signals that a background thread is actively replacing or re-sorting the Rust index.
     * Frame-loop calls check this flag BEFORE acquiring `handleLock` so the UI thread
     * never blocks waiting on the Rust `Mutex`.
     */
    @Volatile
    var isIndexing: Boolean = false
        private set

    @Volatile
    private var lastFrameSnapshot: FrameSnapshot = FrameSnapshot()

    // Reusable zero-GC frame buffers protected by handleLock.
    private val stateBuf = FloatArray(8)
    private val railBuf = FloatArray(OndaNativeBridge.RAIL_BUCKET_COUNT * OndaNativeBridge.RAIL_TRANSFORM_STRIDE)
    private val telemetryBuf = FloatArray(10)
    @Volatile
    private var appLayoutBuf = FloatArray(128 * OndaNativeBridge.APP_TRANSFORM_STRIDE)

    private inline fun <R> withHandle(fallback: R, block: (Long) -> R): R {
        if (!OndaNativeBridge.isLoaded) return fallback
        synchronized(handleLock) {
            val ptr = handle
            if (ptr == 0L) return fallback
            return runCatching { block(ptr) }.getOrDefault(fallback)
        }
    }

    fun indexApps(
        apps: List<InstalledApp>,
        favorites: List<String>,
        hidden: Set<String>,
    ): Int {
        val favCsv = favorites.joinToString(",")
        val hiddenCsv = hidden.joinToString(",")
        val packed = if (apps.isEmpty()) {
            ""
        } else {
            buildString(apps.size * 56) {
                for (app in apps) {
                    val safeLabel = app.label.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                    val safePkg = app.packageName.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                    val safeAct = app.activityName.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
                    append(app.id).append('\t')
                        .append(safeLabel).append('\t')
                        .append(safePkg).append('\t')
                        .append(safeAct).append('\t')
                        .append(app.launchCount.coerceAtLeast(0)).append('\t')
                        .append(app.lastLaunchedMs.coerceAtLeast(0L)).append('\n')
                }
            }
        }
        isIndexing = true
        return try {
            withHandle(apps.size) { ptr ->
                OndaNativeBridge.nativeIndexApps(ptr, packed, favCsv, hiddenCsv)
            }
        } finally {
            isIndexing = false
        }
    }

    fun updateFlags(favorites: List<String>, hidden: Set<String>): Int {
        val favCsv = favorites.joinToString(",")
        val hiddenCsv = hidden.joinToString(",")
        isIndexing = true
        return try {
            withHandle(0) { ptr ->
                OndaNativeBridge.nativeSetFavoritesAndHidden(ptr, favCsv, hiddenCsv)
            }
        } finally {
            isIndexing = false
        }
    }

    fun recordLaunch(packageName: String, timestampMs: Long) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeRecordLaunch(ptr, packageName, timestampMs.coerceAtLeast(0L))
        }
    }

    fun configureViewport(
        widthPx: Float,
        heightPx: Float,
        density: Float,
        rowHeightPx: Float,
        topInsetPx: Float,
        bottomInsetPx: Float,
        railTopPx: Float,
        railBottomPx: Float,
    ) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeConfigureViewport(
                handle = ptr,
                widthPx = widthPx,
                heightPx = heightPx,
                density = density,
                rowHeightPx = rowHeightPx,
                topInsetPx = topInsetPx,
                bottomInsetPx = bottomInsetPx,
                railTopPx = railTopPx,
                railBottomPx = railBottomPx,
            )
        }
    }

    fun setPhysicsPreset(preset: PhysicsPreset) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeSetPhysicsPreset(ptr, preset.index)
        }
    }

    fun setScrollTarget(targetY: Float) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeSetScrollOffsetTarget(ptr, targetY)
        }
    }

    fun snapScroll(scrollY: Float) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeSnapScrollOffset(ptr, scrollY)
        }
    }

    fun onTouchDown(x: Float, y: Float, zone: Int, timestampMs: Long) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeOnTouchDown(ptr, x, y, zone, timestampMs.coerceAtLeast(0L))
        }
    }

    fun onTouchMove(x: Float, y: Float, timestampMs: Long): Int =
        withHandle(OndaNativeBridge.GESTURE_IDLE) { ptr ->
            OndaNativeBridge.nativeOnTouchMove(ptr, x, y, timestampMs.coerceAtLeast(0L))
        }

    fun onTouchUp(x: Float, y: Float, timestampMs: Long): Int =
        withHandle(OndaNativeBridge.GESTURE_IDLE) { ptr ->
            OndaNativeBridge.nativeOnTouchUp(ptr, x, y, timestampMs.coerceAtLeast(0L))
        }

    fun onTouchCancel() {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeOnTouchCancel(ptr)
        }
    }

    fun jumpToBucket(bucketIndex: Int): Int =
        withHandle(0) { ptr ->
            OndaNativeBridge.nativeJumpToBucket(ptr, bucketIndex.coerceIn(0, 26))
        }

    fun triggerAppOpen(anchorY: Float) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeTriggerAppOpen(ptr, anchorY)
        }
    }

    fun triggerAppClose() {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeTriggerAppClose(ptr)
        }
    }

    fun setSearchOpen(open: Boolean) {
        withHandle(Unit) { ptr ->
            OndaNativeBridge.nativeSetSearchOpen(ptr, open)
        }
    }

    fun stepFrame(dtSeconds: Float): Pair<Boolean, FrameSnapshot> {
        // Non-blocking fast path: reuse the last settled/cached snapshot while background indexing runs.
        if (isIndexing) {
            return true to lastFrameSnapshot
        }
        return withHandle(false to lastFrameSnapshot) { ptr ->
            val safeDt = if (dtSeconds.isFinite()) dtSeconds.coerceIn(0f, 0.05f) else 0f
            val animating = OndaNativeBridge.nativeStepFrame(ptr, safeDt, stateBuf)
            val snapshot = FrameSnapshot(
                scrollY = if (stateBuf[0].isFinite()) stateBuf[0] else 0f,
                scrollVelocity = if (stateBuf[1].isFinite()) stateBuf[1] else 0f,
                waveProgress = if (stateBuf[2].isFinite()) stateBuf[2].coerceIn(0f, 1f) else 0f,
                waveFocusY = if (stateBuf[3].isFinite()) stateBuf[3] else 0f,
                appOpenProgress = if (stateBuf[4].isFinite()) stateBuf[4].coerceIn(0f, 1f) else 0f,
                searchProgress = if (stateBuf[5].isFinite()) stateBuf[5].coerceIn(0f, 1f) else 0f,
                pullHintProgress = if (stateBuf[6].isFinite()) stateBuf[6].coerceIn(0f, 1f) else 0f,
                activeBucket = stateBuf[7].toInt().coerceIn(0, 26),
            )
            lastFrameSnapshot = snapshot
            animating to snapshot
        }
    }

    fun computeAppLayouts(count: Int, mode: Int): FloatArray {
        if (isIndexing) return appLayoutBuf
        return withHandle(appLayoutBuf) { ptr ->
            val safeCount = count.coerceIn(0, 4096)
            val required = safeCount.coerceAtLeast(1) * OndaNativeBridge.APP_TRANSFORM_STRIDE
            if (appLayoutBuf.size < required) {
                appLayoutBuf = FloatArray(required)
            }
            if (safeCount > 0) {
                OndaNativeBridge.nativeComputeAppLayouts(ptr, safeCount, mode, appLayoutBuf)
            }
            appLayoutBuf
        }
    }

    fun computeRailLayouts(): FloatArray {
        if (isIndexing) return railBuf
        return withHandle(railBuf) { ptr ->
            OndaNativeBridge.nativeComputeRailLayouts(ptr, railBuf)
            railBuf
        }
    }

    fun searchAppIds(query: String): IntArray =
        withHandle(IntArray(0)) { ptr ->
            OndaNativeBridge.nativeSearchApps(ptr, query)
        }

    fun getFilteredIds(mode: Int): IntArray =
        withHandle(IntArray(0)) { ptr ->
            OndaNativeBridge.nativeGetFilteredIds(ptr, mode)
        }

    fun getBucketMeta(): IntArray =
        withHandle(IntArray(OndaNativeBridge.RAIL_BUCKET_COUNT * 2)) { ptr ->
            OndaNativeBridge.nativeGetBucketMeta(ptr)
        }

    fun readTelemetry(): EngineTelemetry =
        withHandle(
            EngineTelemetry(version = versionString, abiInfo = abiInfo, isNativeActive = false)
        ) { ptr ->
            OndaNativeBridge.nativeGetTelemetry(ptr, telemetryBuf)
            EngineTelemetry(
                version = versionString,
                abiInfo = abiInfo,
                isNativeActive = true,
                lastStepMicros = if (telemetryBuf[0].isFinite()) telemetryBuf[0] else 0f,
                frameCount = telemetryBuf[1].toLong().coerceAtLeast(0L),
                activeSpringsMask = telemetryBuf[2].toInt(),
                totalIndexedApps = telemetryBuf[3].toInt().coerceAtLeast(0),
                visibleApps = telemetryBuf[4].toInt().coerceAtLeast(0),
                favoriteApps = telemetryBuf[5].toInt().coerceAtLeast(0),
                scrollOffsetPx = if (telemetryBuf[6].isFinite()) telemetryBuf[6] else 0f,
                scrollVelocityPx = if (telemetryBuf[7].isFinite()) telemetryBuf[7] else 0f,
                waveProgress = if (telemetryBuf[8].isFinite()) telemetryBuf[8].coerceIn(0f, 1f) else 0f,
                presetIndex = telemetryBuf[9].toInt().coerceIn(0, 2),
            )
        }

    /** Releases oversized temporary layout buffers and cancels any stale touch state on OS memory pressure. */
    fun trimBuffers() {
        synchronized(handleLock) {
            if (appLayoutBuf.size > 64 * OndaNativeBridge.APP_TRANSFORM_STRIDE) {
                appLayoutBuf = FloatArray(64 * OndaNativeBridge.APP_TRANSFORM_STRIDE)
            }
            val ptr = handle
            if (ptr != 0L && OndaNativeBridge.isLoaded) {
                runCatching { OndaNativeBridge.nativeOnTouchCancel(ptr) }
            }
        }
    }

    override fun close() {
        val ptr: Long
        synchronized(handleLock) {
            ptr = handle
            handle = 0L
        }
        if (ptr != 0L && OndaNativeBridge.isLoaded) {
            runCatching { OndaNativeBridge.nativeDestroy(ptr) }
        }
    }
}
