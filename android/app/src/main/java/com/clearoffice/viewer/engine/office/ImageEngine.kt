package com.clearoffice.viewer.engine.office

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

data class LoadedImageModel(
    val bitmap: Bitmap,
    val widthPx: Int,
    val heightPx: Int,
    val sizeBytes: Long,
    val mimeLabel: String,
    val cameraInfo: String? = null
)

object ImageEngine {

    fun load(file: File): LoadedImageModel? {
        if (!file.exists()) return null

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val rawW = boundsOpts.outWidth.coerceAtLeast(1)
        val rawH = boundsOpts.outHeight.coerceAtLeast(1)

        // Keep high detail up to 4096px (only downsample truly huge images safely)
        var sample = 1
        while ((rawW / sample) > 4096 || (rawH / sample) > 4096) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
        val exifOrient = exif?.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        ) ?: ExifInterface.ORIENTATION_NORMAL

        val exifRotation = when (exifOrient) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }

        if (exifRotation != 0f) {
            val matrix = Matrix().apply { postRotate(exifRotation) }
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }

        val make = exif?.getAttribute(ExifInterface.TAG_MAKE)
        val model = exif?.getAttribute(ExifInterface.TAG_MODEL)
        val cameraInfo = listOfNotNull(make, model).joinToString(" ").trim().takeIf { it.isNotEmpty() }

        return LoadedImageModel(
            bitmap = bitmap,
            widthPx = bitmap.width,
            heightPx = bitmap.height,
            sizeBytes = file.length(),
            mimeLabel = file.extension.uppercase(Locale.US).ifBlank { "IMG" },
            cameraInfo = cameraInfo
        )
    }

    @Suppress("DEPRECATION")
    fun decodeRegionIfUltraHighRes(
        file: File,
        normLeft: Float,
        normTop: Float,
        normRight: Float,
        normBottom: Float,
        maxDimPx: Int = 2048
    ): Bitmap? {
        if (!file.exists()) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 4096 && rawH <= 4096) return null

        return runCatching {
            val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false)
            try {
                val r = Rect(
                    (normLeft * rawW).roundToInt().coerceIn(0, rawW - 2),
                    (normTop * rawH).roundToInt().coerceIn(0, rawH - 2),
                    (normRight * rawW).roundToInt().coerceIn(1, rawW),
                    (normBottom * rawH).roundToInt().coerceIn(1, rawH)
                )
                if (r.width() < 8 || r.height() < 8) return null
                var sample = 1
                while ((r.width() / sample) > maxDimPx || (r.height() / sample) > maxDimPx) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = max(1, sample)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                decoder.decodeRegion(r, opts)
            } finally {
                decoder.recycle()
            }
        }.getOrNull()
    }
}
