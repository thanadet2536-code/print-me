// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import kotlin.math.hypot
import kotlin.math.roundToInt

/** A bounding-box-relative point on an EXIF-oriented photo. */
internal data class CardPoint(val x: Float, val y: Float)

internal object IdCardImageProcessor {
    private const val CARD_ASPECT = 85.6f / 54f
    private const val DETECTION_DIMENSION = 384
    private const val OUTPUT_WIDTH = 2048

    fun decode(context: Context, uri: Uri, maxDimension: Int = 3200): Bitmap {
        require(maxDimension in 1..4096)
        val bitmap = decodeOrientedBitmap(context, uri, sampleLimit = minOf(2L * maxDimension, 4096L))
        return scaledBitmap(bitmap, maxDimension).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }

    fun defaultCorners(bitmap: Bitmap): List<CardPoint> {
        val aspect = bitmap.width.toFloat() / bitmap.height
        val cropAspect = if (aspect >= 1f) CARD_ASPECT else 1f / CARD_ASPECT
        val insetX = (1f - 0.96f * minOf(1f, cropAspect / aspect)) * 0.5f
        val insetY = (1f - 0.96f * minOf(1f, aspect / cropAspect)) * 0.5f
        return listOf(
            CardPoint(insetX, insetY), CardPoint(1f - insetX, insetY),
            CardPoint(1f - insetX, 1f - insetY), CardPoint(insetX, 1f - insetY),
        )
    }

    fun detectCorners(bitmap: Bitmap): List<CardPoint>? {
        val thumbnail = scaledBitmap(bitmap, DETECTION_DIMENSION)
        return try {
            val pixels = IntArray(thumbnail.width * thumbnail.height)
            thumbnail.getPixels(pixels, 0, thumbnail.width, 0, 0, thumbnail.width, thumbnail.height)
            IdCardBoundaryDetector.detect(pixels, thumbnail.width, thumbnail.height)
        } finally {
            if (thumbnail !== bitmap) thumbnail.recycle()
        }
    }

    fun isValidCorners(corners: List<CardPoint>): Boolean = isCardQuadrilateral(corners)

    /** Renders TL, TR, BR, BL in normalized photo coordinates to the physical card aspect ratio. */
    fun render(bitmap: Bitmap, corners: List<CardPoint>, reduceShadow: Boolean): Bitmap {
        require(isValidCorners(corners))
        val pixels = corners.map { CardPoint(it.x * bitmap.width, it.y * bitmap.height) }
        val horizontal = (distance(pixels[0], pixels[1]) + distance(pixels[3], pixels[2])) * 0.5f
        val vertical = (distance(pixels[0], pixels[3]) + distance(pixels[1], pixels[2])) * 0.5f
        val width = minOf(OUTPUT_WIDTH.toFloat(), maxOf(horizontal, vertical), minOf(horizontal, vertical) * CARD_ASPECT)
            .roundToInt().coerceAtLeast(1)
        val height = (width / CARD_ASPECT).roundToInt().coerceAtLeast(1)
        val start = if (vertical > horizontal) 3 else 0
        val source = FloatArray(8) { i ->
            val point = pixels[(start + i / 2) % 4]
            if (i % 2 == 0) point.x else point.y
        }
        val destination = floatArrayOf(0f, 0f, width.toFloat(), 0f, width.toFloat(), height.toFloat(), 0f, height.toFloat())
        val transform = Matrix()
        check(transform.setPolyToPoly(source, 0, destination, 0, 4))

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { output ->
            val canvas = Canvas(output)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(bitmap, transform, Paint(Paint.FILTER_BITMAP_FLAG))
            if (reduceShadow) reduceCardShadows(output)
        }
    }

    private fun scaledBitmap(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val largestDimension = maxOf(bitmap.width, bitmap.height)
        if (largestDimension <= maxDimension) return bitmap
        val scale = maxDimension.toFloat() / largestDimension
        return Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1), true,
        )
    }

    private fun distance(first: CardPoint, second: CardPoint): Float = hypot(second.x - first.x, second.y - first.y)
}
