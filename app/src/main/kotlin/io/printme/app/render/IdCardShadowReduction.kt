// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Estimates background light over a coarse grid, then blends a restrained local RGB gain. */
internal fun reduceCardShadows(bitmap: Bitmap) {
    val width = bitmap.width
    val height = bitmap.height
    val columns = minOf(20, width / 12)
    val rows = minOf(13, height / 12)
    if (columns < 3 || rows < 3) return
    val bins = 32
    val histograms = Array(columns * rows) { IntArray(bins) }
    val pixels = IntArray(width)
    val step = if (width >= 600) 3 else 1
    for (y in 0 until height step step) {
        bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
        val rowOffset = y * rows / height * columns
        for (x in 0 until width step step) {
            val value = cardLuma(pixels[x])
            histograms[rowOffset + x * columns / width][value / 8]++
        }
    }
    val tones = histograms.map { histogram ->
        val target = histogram.sum() * 78 / 100
        var count = 0
        val bin = histogram.indexOfFirst {
            count += it
            count > target
        }
        bin * 8 + 4
    }
    val reference = tones.sorted()[tones.size * 3 / 4]
    if (reference < 105) return
    val gains = FloatArray(tones.size) { index ->
        val tone = tones[index]
        // Avoid whitening a dark photo or graphic. Gain is only applied to midtones and highlights.
        val confidence = ((tone - 46f) / 38f).coerceIn(0f, 1f)
        val difference = (reference - tone - 10f).coerceAtLeast(0f)
        (difference / maxOf(tone, 70) * 0.8f).coerceAtMost(0.46f) * confidence
    }
    val gridX = FloatArray(width) { ((it + 0.5f) * columns / width - 0.5f).coerceIn(0f, columns - 1f) }
    for (y in 0 until height) {
        val gridY = ((y + 0.5f) * rows / height - 0.5f).coerceIn(0f, rows - 1f)
        val top = gridY.toInt()
        val bottom = minOf(top + 1, rows - 1)
        val fy = gridY - top
        bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
        for (x in 0 until width) {
            val left = gridX[x].toInt()
            val right = minOf(left + 1, columns - 1)
            val fx = gridX[x] - left
            val topGain = mix(gains[top * columns + left], gains[top * columns + right], fx)
            val bottomGain = mix(gains[bottom * columns + left], gains[bottom * columns + right], fx)
            val gain = mix(topGain, bottomGain, fy)
            if (gain < 0.005f) continue
            val pixel = pixels[x]
            val red = pixel shr 16 and 255
            val green = pixel shr 8 and 255
            val blue = pixel and 255
            val brightest = maxOf(red, green, blue)
            val range = brightest - minOf(red, green, blue)
            val midtoneWeight = ((cardLuma(pixel) - 25f) / 46f).coerceIn(0f, 1f)
            val colorWeight = 1f - (range / 165f).coerceAtMost(0.78f)
            val factor = minOf(1f + gain * midtoneWeight * colorWeight, 255f / maxOf(1, brightest))
            pixels[x] = (pixel and -0x1000000) or ((red * factor).roundToInt() shl 16) or
                ((green * factor).roundToInt() shl 8) or (blue * factor).roundToInt()
        }
        bitmap.setPixels(pixels, 0, width, 0, y, width, 1)
    }
}

private fun cardLuma(pixel: Int): Int =
    (54 * (pixel shr 16 and 255) + 183 * (pixel shr 8 and 255) + 19 * (pixel and 255)) shr 8

private fun mix(first: Float, second: Float, fraction: Float): Float = first + (second - first) * fraction
