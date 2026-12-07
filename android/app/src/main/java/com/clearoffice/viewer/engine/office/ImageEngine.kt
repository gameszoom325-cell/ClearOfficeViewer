package com.clearoffice.viewer.engine.office

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.Locale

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

        // Downsample safely only if huge (> 2400px) so device RAM stays happy while keeping full detail
        var sample = 1
        while ((rawW / sample) > 2400 || (rawH / sample) > 2400) {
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
            widthPx = rawW,
            heightPx = rawH,
            sizeBytes = file.length(),
            mimeLabel = file.extension.uppercase(Locale.US).ifBlank { "IMG" },
            cameraInfo = cameraInfo
        )
    }
}
