package com.example.data

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import android.view.WindowManager
import androidx.annotation.DrawableRes
import com.example.ui.theme.WallpaperOption
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Applies any selected Onda [WallpaperOption] (bundled image, procedural gradient,
 * or true black OLED) directly to the Android system wallpaper via [WallpaperManager],
 * so the Recent Apps / Overview screen matches Onda's backdrop seamlessly.
 *
 * Always invoke off the main thread (`Dispatchers.IO`).
 */
object SystemWallpaperHelper {

    private const val MAX_WALLPAPER_WIDTH = 1440
    private const val MAX_WALLPAPER_HEIGHT = 3200
    private const val SOLID_BITMAP_SIZE = 128

    fun applyWallpaper(context: Context, option: WallpaperOption): Boolean {
        val wallpaperManager = runCatching {
            WallpaperManager.getInstance(context)
        }.getOrNull() ?: return false

        if (!wallpaperManager.isWallpaperSupported || !wallpaperManager.isSetWallpaperAllowed) {
            return false
        }

        val (targetW, targetH) = computeTargetSize(context)
        val output = when {
            option.isSolidBlack -> createSolidBlackBitmap()
            option.drawableRes != null -> buildDrawableBitmap(
                context = context,
                resId = option.drawableRes,
                targetW = targetW,
                targetH = targetH,
                scrimTop = option.scrimTop?.toInt(),
                scrimMid = option.scrimMid?.toInt(),
                scrimBottom = option.scrimBottom?.toInt(),
                solidTint = option.solidTint?.toInt(),
            )
            option.gradientColors.size >= 2 -> buildGradientBitmap(
                targetW = targetW,
                targetH = targetH,
                colors = option.gradientColors.map { it.toInt() }.toIntArray(),
            )
            else -> createSolidBlackBitmap()
        } ?: return false

        return try {
            runCatching {
                wallpaperManager.setBitmap(output, null, true, WallpaperManager.FLAG_SYSTEM)
                true
            }.getOrElse {
                runCatching {
                    wallpaperManager.setBitmap(output)
                    true
                }.getOrDefault(false)
            }
        } finally {
            if (!output.isRecycled) {
                output.recycle()
            }
        }
    }

    private fun computeTargetSize(context: Context): Pair<Int, Int> {
        val (rawW, rawH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = context.getSystemService(WindowManager::class.java)
            val bounds = wm?.maximumWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                bounds.width() to bounds.height()
            } else {
                val dm = context.resources.displayMetrics
                dm.widthPixels to dm.heightPixels
            }
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }

        val safeW = rawW.coerceAtLeast(720)
        val safeH = rawH.coerceAtLeast(1280)
        val scaleW = MAX_WALLPAPER_WIDTH.toFloat() / safeW.toFloat()
        val scaleH = MAX_WALLPAPER_HEIGHT.toFloat() / safeH.toFloat()
        val scale = minOf(1f, scaleW, scaleH)
        return (safeW * scale).roundToInt().coerceAtLeast(720) to
            (safeH * scale).roundToInt().coerceAtLeast(1280)
    }

    private fun createSolidBlackBitmap(): Bitmap? = runCatching {
        Bitmap.createBitmap(SOLID_BITMAP_SIZE, SOLID_BITMAP_SIZE, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
        }
    }.getOrNull()

    private fun buildGradientBitmap(
        targetW: Int,
        targetH: Int,
        colors: IntArray,
    ): Bitmap? = try {
        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                targetH.toFloat(),
                colors,
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, targetW.toFloat(), targetH.toFloat(), paint)
        bitmap
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun buildDrawableBitmap(
        context: Context,
        @DrawableRes resId: Int,
        targetW: Int,
        targetH: Int,
        scrimTop: Int?,
        scrimMid: Int?,
        scrimBottom: Int?,
        solidTint: Int?,
    ): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, targetW, targetH)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val source = BitmapFactory.decodeResource(context.resources, resId, decodeOpts) ?: return null
        val output = try {
            Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            source.recycle()
            return null
        }

        try {
            val canvas = Canvas(output)
            val srcRect = computeCenterCropRect(source.width, source.height, targetW, targetH)
            val dstRect = Rect(0, 0, targetW, targetH)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            canvas.drawBitmap(source, srcRect, dstRect, paint)

            if (scrimTop != null && scrimMid != null && scrimBottom != null) {
                val gradientPaint = Paint().apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        0f,
                        targetH.toFloat(),
                        intArrayOf(scrimTop, scrimMid, scrimBottom),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(dstRect, gradientPaint)
            } else if (solidTint != null) {
                canvas.drawColor(solidTint)
            }
            return output
        } catch (_: Throwable) {
            if (!output.isRecycled) output.recycle()
            return null
        } finally {
            if (!source.isRecycled) source.recycle()
        }
    }

    private fun computeCenterCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        val srcRatio = srcW.toFloat() / srcH.toFloat()
        val dstRatio = dstW.toFloat() / dstH.toFloat()
        return if (srcRatio > dstRatio) {
            val cropW = (srcH * dstRatio).roundToInt().coerceIn(1, srcW)
            val left = (srcW - cropW) / 2
            Rect(left, 0, left + cropW, srcH)
        } else {
            val cropH = (srcW / dstRatio).roundToInt().coerceIn(1, srcH)
            val top = (srcH - cropH) / 2
            Rect(0, top, srcW, top + cropH)
        }
    }

    private fun calculateInSampleSize(rawW: Int, rawH: Int, reqW: Int, reqH: Int): Int {
        var inSampleSize = 1
        val maxRatio = max(rawW.toFloat() / reqW.toFloat(), rawH.toFloat() / reqH.toFloat())
        while (inSampleSize * 2 <= maxRatio) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
