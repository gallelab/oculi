package org.gallelab.oculi.ml

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.InputStream
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * OpenCLIP 224x224 preprocessor matching `scripts/generate_golden_vectors.py`:
 * - EXIF orientation correction
 * - Shortest-edge resize to 224 px (filtered)
 * - Center crop 224x224
 * - RGB [0, 1] normalized with CLIP_MEAN / CLIP_STD into NCHW FloatArray [1, 3, 224, 224]
 */
object ClipImagePreprocessor {
    const val TARGET_SIZE = 224
    val CLIP_MEAN = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
    val CLIP_STD = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

    fun preprocess(bitmap: Bitmap): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val scale = TARGET_SIZE.toFloat() / min(w, h).toFloat()
        val newW = (w * scale).roundToInt().coerceAtLeast(TARGET_SIZE)
        val newH = (h * scale).roundToInt().coerceAtLeast(TARGET_SIZE)

        val resized = if (newW == w && newH == h) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, newW, newH, true)
        }

        val left = (newW - TARGET_SIZE) / 2
        val top = (newH - TARGET_SIZE) / 2
        val cropped = Bitmap.createBitmap(resized, left, top, TARGET_SIZE, TARGET_SIZE)
        if (resized !== bitmap && resized !== cropped) {
            resized.recycle()
        }

        val pixels = IntArray(TARGET_SIZE * TARGET_SIZE)
        cropped.getPixels(pixels, 0, TARGET_SIZE, 0, 0, TARGET_SIZE, TARGET_SIZE)
        if (cropped !== bitmap) {
            cropped.recycle()
        }

        return normalizeArgbPixels(pixels)
    }

    fun normalizeArgbPixels(pixels: IntArray): FloatArray {
        val planeSize = TARGET_SIZE * TARGET_SIZE
        require(pixels.size == planeSize) { "Expected $planeSize pixels, got ${pixels.size}" }
        val out = FloatArray(3 * planeSize)
        val rOffset = 0
        val gOffset = planeSize
        val bOffset = 2 * planeSize

        for (i in 0 until planeSize) {
            val px = pixels[i]
            val r = ((px ushr 16) and 0xFF) / 255.0f
            val g = ((px ushr 8) and 0xFF) / 255.0f
            val b = (px and 0xFF) / 255.0f

            out[rOffset + i] = (r - CLIP_MEAN[0]) / CLIP_STD[0]
            out[gOffset + i] = (g - CLIP_MEAN[1]) / CLIP_STD[1]
            out[bOffset + i] = (b - CLIP_MEAN[2]) / CLIP_STD[2]
        }
        return out
    }

    fun decodeFromUri(resolver: ContentResolver, uri: Uri): Bitmap? {
        val orientation = resolver.openInputStream(uri)?.use { stream ->
            runCatching {
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        val raw = resolver.openInputStream(uri)?.use { stream ->
            decodeSampledBitmap(stream)
        } ?: return null

        return applyExifOrientation(raw, orientation)
    }

    private fun decodeSampledBitmap(stream: InputStream): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeStream(stream, null, opts)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }
}
