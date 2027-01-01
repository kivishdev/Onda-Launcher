package com.example.engine

/**
 * Direct JNI bridge to the compiled Rust native engine (`libonda_engine.so`).
 * Handles app indexing, fuzzy search ranking, touch gesture tracking,
 * harmonic spring physics, and Niagara-style wave layout calculations off the JVM heap.
 */
object OndaNativeBridge {
    const val ZONE_LIST = 0
    const val ZONE_ALPHABET_RAIL = 1
    const val ZONE_SEARCH = 2

    const val MODE_ALL_APPS = 0
    const val MODE_FAVORITES = 1
    const val MODE_HIDDEN = 2

    const val GESTURE_IDLE = 0
    const val GESTURE_PENDING = 1
    const val GESTURE_SCROLLING = 2
    const val GESTURE_SCRUBBING_RAIL = 3
    const val GESTURE_PULL_SEARCH = 4
    const val GESTURE_TAP = 5
    const val GESTURE_FLING = 6

    const val RAIL_BUCKET_COUNT = 27
    const val APP_TRANSFORM_STRIDE = 5 // xOffset, yOffset, scale, alpha, focus
    const val RAIL_TRANSFORM_STRIDE = 4 // xOffset, yCenter, scale, alpha

    val isLoaded: Boolean = try {
        System.loadLibrary("onda_engine")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    external fun nativeCreate(): Long

    @JvmStatic
    external fun nativeDestroy(handle: Long)

    @JvmStatic
    external fun nativeGetVersion(): String

    @JvmStatic
    external fun nativeGetAbiInfo(): String

    @JvmStatic
    external fun nativeIndexApps(
        handle: Long,
        packedApps: String,
        favoritesCsv: String,
        hiddenCsv: String,
    ): Int

    @JvmStatic
    external fun nativeSetFavoritesAndHidden(
        handle: Long,
        favoritesCsv: String,
        hiddenCsv: String,
    ): Int

    @JvmStatic
    external fun nativeRecordLaunch(
        handle: Long,
        packageName: String,
        timestampMs: Long,
    )

    @JvmStatic
    external fun nativeConfigureViewport(
        handle: Long,
        widthPx: Float,
        heightPx: Float,
        density: Float,
        rowHeightPx: Float,
        topInsetPx: Float,
        bottomInsetPx: Float,
        railTopPx: Float,
        railBottomPx: Float,
    )

    @JvmStatic
    external fun nativeSetPhysicsPreset(handle: Long, presetIndex: Int)

    @JvmStatic
    external fun nativeSetScrollOffsetTarget(handle: Long, targetY: Float)

    @JvmStatic
    external fun nativeSnapScrollOffset(handle: Long, scrollY: Float)

    @JvmStatic
    external fun nativeOnTouchDown(
        handle: Long,
        x: Float,
        y: Float,
        zone: Int,
        timestampMs: Long,
    )

    @JvmStatic
    external fun nativeOnTouchMove(
        handle: Long,
        x: Float,
        y: Float,
        timestampMs: Long,
    ): Int

    @JvmStatic
    external fun nativeOnTouchUp(
        handle: Long,
        x: Float,
        y: Float,
        timestampMs: Long,
    ): Int

    @JvmStatic
    external fun nativeOnTouchCancel(handle: Long)

    @JvmStatic
    external fun nativeJumpToBucket(handle: Long, bucketIndex: Int): Int

    @JvmStatic
    external fun nativeTriggerAppOpen(handle: Long, anchorY: Float)

    @JvmStatic
    external fun nativeTriggerAppClose(handle: Long)

    @JvmStatic
    external fun nativeSetSearchOpen(handle: Long, open: Boolean)

    @JvmStatic
    external fun nativeStepFrame(
        handle: Long,
        dtSeconds: Float,
        outState: FloatArray,
    ): Boolean

    @JvmStatic
    external fun nativeComputeAppLayouts(
        handle: Long,
        count: Int,
        mode: Int,
        outTransforms: FloatArray,
    ): Int

    @JvmStatic
    external fun nativeComputeRailLayouts(
        handle: Long,
        outRail: FloatArray,
    ): Int

    @JvmStatic
    external fun nativeSearchApps(handle: Long, query: String): IntArray

    @JvmStatic
    external fun nativeGetFilteredIds(handle: Long, mode: Int): IntArray

    @JvmStatic
    external fun nativeGetBucketMeta(handle: Long): IntArray

    @JvmStatic
    external fun nativeGetTelemetry(handle: Long, outStats: FloatArray)

    @JvmStatic
    external fun nativeGetActiveBucket(handle: Long): Int
}
