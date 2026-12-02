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

        val pixels = if (newW == w && newH == h) {
            val out = IntArray(TARGET_SIZE * TARGET_SIZE)
            bitmap.getPixels(out, 0, TARGET_SIZE, 0, 0, TARGET_SIZE, TARGET_SIZE)
            out
        } else {
            val src = IntArray(w * h)
            bitmap.getPixels(src, 0, w, 0, 0, w, h)
            resizeBicubicAndCenterCrop(src, w, h, newW, newH)
        }

        return normalizeArgbPixels(pixels)
    }

    /**
     * Exact separable Keys bicubic (a = -0.5, matching PIL.Image.Resampling.BICUBIC)
     * followed by 224x224 center crop.
     */
    private fun resizeBicubicAndCenterCrop(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): IntArray {
        val cropLeft = (dstW - TARGET_SIZE) / 2
        val cropTop = (dstH - TARGET_SIZE) / 2

        // Horizontal pass for the cropped columns [cropLeft .. cropLeft + TARGET_SIZE)
        val tmpR = FloatArray(srcH * TARGET_SIZE)
        val tmpG = FloatArray(srcH * TARGET_SIZE)
        val tmpB = FloatArray(srcH * TARGET_SIZE)
        val scaleX = srcW.toDouble() / dstW.toDouble()

        for (xOut in 0 until TARGET_SIZE) {
            val dstX = cropLeft + xOut
            val srcX = (dstX + 0.5) * scaleX - 0.5
            val ix = kotlin.math.floor(srcX).toInt()
            val fx = srcX - ix
            val wx0 = cubicWeight(-1.0 - fx)
            val wx1 = cubicWeight(-fx)
            val wx2 = cubicWeight(1.0 - fx)
            val wx3 = cubicWeight(2.0 - fx)
            val x0 = (ix - 1).coerceIn(0, srcW - 1)
            val x1 = ix.coerceIn(0, srcW - 1)
            val x2 = (ix + 1).coerceIn(0, srcW - 1)
            val x3 = (ix + 2).coerceIn(0, srcW - 1)

            for (y in 0 until srcH) {
                val rowOff = y * srcW
                val p0 = src[rowOff + x0]
                val p1 = src[rowOff + x1]
                val p2 = src[rowOff + x2]
                val p3 = src[rowOff + x3]

                val outIdx = y * TARGET_SIZE + xOut
                tmpR[outIdx] = (
                    ((p0 ushr 16) and 0xFF) * wx0 +
                        ((p1 ushr 16) and 0xFF) * wx1 +
                        ((p2 ushr 16) and 0xFF) * wx2 +
                        ((p3 ushr 16) and 0xFF) * wx3
                    ).toFloat()
                tmpG[outIdx] = (
                    ((p0 ushr 8) and 0xFF) * wx0 +
                        ((p1 ushr 8) and 0xFF) * wx1 +
                        ((p2 ushr 8) and 0xFF) * wx2 +
                        ((p3 ushr 8) and 0xFF) * wx3
                    ).toFloat()
                tmpB[outIdx] = (
                    (p0 and 0xFF) * wx0 +
                        (p1 and 0xFF) * wx1 +
                        (p2 and 0xFF) * wx2 +
                        (p3 and 0xFF) * wx3
                    ).toFloat()
            }
        }

        // Vertical pass for the cropped rows [cropTop .. cropTop + TARGET_SIZE)
        val out = IntArray(TARGET_SIZE * TARGET_SIZE)
        val scaleY = srcH.toDouble() / dstH.toDouble()

        for (yOut in 0 until TARGET_SIZE) {
            val dstY = cropTop + yOut
            val srcY = (dstY + 0.5) * scaleY - 0.5
            val iy = kotlin.math.floor(srcY).toInt()
            val fy = srcY - iy
            val wy0 = cubicWeight(-1.0 - fy)
            val wy1 = cubicWeight(-fy)
            val wy2 = cubicWeight(1.0 - fy)
            val wy3 = cubicWeight(2.0 - fy)
            val y0 = (iy - 1).coerceIn(0, srcH - 1) * TARGET_SIZE
            val y1 = iy.coerceIn(0, srcH - 1) * TARGET_SIZE
            val y2 = (iy + 1).coerceIn(0, srcH - 1) * TARGET_SIZE
            val y3 = (iy + 2).coerceIn(0, srcH - 1) * TARGET_SIZE

            val outRow = yOut * TARGET_SIZE
            for (xOut in 0 until TARGET_SIZE) {
                val r = (tmpR[y0 + xOut] * wy0 + tmpR[y1 + xOut] * wy1 + tmpR[y2 + xOut] * wy2 + tmpR[y3 + xOut] * wy3)
                    .roundToInt().coerceIn(0, 255)
                val g = (tmpG[y0 + xOut] * wy0 + tmpG[y1 + xOut] * wy1 + tmpG[y2 + xOut] * wy2 + tmpG[y3 + xOut] * wy3)
                    .roundToInt().coerceIn(0, 255)
                val b = (tmpB[y0 + xOut] * wy0 + tmpB[y1 + xOut] * wy1 + tmpB[y2 + xOut] * wy2 + tmpB[y3 + xOut] * wy3)
                    .roundToInt().coerceIn(0, 255)
                out[outRow + xOut] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    private fun cubicWeight(t: Double): Double {
        val x = kotlin.math.abs(t)
        return when {
            x <= 1.0 -> (1.5 * x - 2.5) * x * x + 1.0
            x < 2.0 -> ((-0.5 * x + 2.5) * x - 4.0) * x + 2.0
            else -> 0.0
        }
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
