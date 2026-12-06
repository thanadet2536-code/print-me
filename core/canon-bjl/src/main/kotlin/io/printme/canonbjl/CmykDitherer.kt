// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * Streaming sRGB -> CMYK / Grayscale converter with dot-gain compensation and 8x8 Bayer ordered dithering.
 * Reuses internal row buffers so printing thousands of 600 DPI scanlines allocates zero per-line memory.
 */
class CmykDitherer(
    private val width: Int,
    private val channelOrder: String, // e.g. "CMYK" or "K"
    private val channelBits: IntArray, // bits per pixel per channel in [channelOrder] (1 or 2)
) {
    val numChannels: Int = channelOrder.length
    val lineBytes: IntArray = IntArray(numChannels) { idx ->
        val pxPerByte = 8 / channelBits[idx]
        (width + pxPerByte - 1) / pxPerByte
    }

    // Internal density planes indexed logically: 0=C, 1=M, 2=Y, 3=K
    private val density = Array(4) { ByteArray(width) }
    private val dithered = Array(numChannels) { idx -> ByteArray(lineBytes[idx]) }

    private val lutCmy = IntArray(256) { i ->
        val v = i / 255.0f
        (255.0f * v * (1.0f - DOT_GAIN_CMY * (1.0f - v)) + 0.5f).toInt().coerceIn(0, 255)
    }
    private val lutK = IntArray(256) { i ->
        val v = i / 255.0f
        (255.0f * v * (1.0f - DOT_GAIN_K * (1.0f - v)) + 0.5f).toInt().coerceIn(0, 255)
    }

    /**
     * Converts a single ARGB_8888 pixel row (already padded/cropped to [width] or smaller)
     * into dithered packed bytes for each channel in [channelOrder], returning a bitmask
     * or boolean array indicating which channels contain at least one inked pixel.
     */
    fun ditherArgbLine(
        argb: IntArray,
        offset: Int,
        pixelCount: Int,
        y: Int,
        outHasInk: BooleanArray,
    ): Array<ByteArray> {
        val n = minOf(pixelCount, width)
        val monoOnly = channelOrder == "K"

        if (monoOnly) {
            val kPlane = density[3]
            var hasK = false
            for (x in 0 until n) {
                val px = argb[offset + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                if ((r and g and b) == 0xFF) {
                    kPlane[x] = 0
                } else {
                    val lum = (2126 * r + 7152 * g + 722 * b) / 10000
                    val kRaw = 255 - lum
                    val kVal = lutK[kRaw]
                    kPlane[x] = kVal.toByte()
                    if (kVal != 0) hasK = true
                }
            }
            for (x in n until width) {
                kPlane[x] = 0
            }
            outHasInk[0] = hasK
            if (hasK) {
                ditherChannel(kPlane, channelBits[0], y, dithered[0], lineBytes[0])
            } else {
                dithered[0].fill(0)
            }
            return dithered
        }

        // Full CMYK GCR path
        val cPlane = density[0]
        val mPlane = density[1]
        val yPlane = density[2]
        val kPlane = density[3]
        var anyC = false
        var anyM = false
        var anyY = false
        var anyK = false

        for (x in 0 until n) {
            val px = argb[offset + x]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            if ((r and g and b) == 0xFF) {
                cPlane[x] = 0
                mPlane[x] = 0
                yPlane[x] = 0
                kPlane[x] = 0
            } else {
                val c = 255 - r
                val m = 255 - g
                val yInv = 255 - b
                val k = minOf(c, minOf(m, yInv))
                if (k == 255) {
                    cPlane[x] = 0
                    mPlane[x] = 0
                    yPlane[x] = 0
                    kPlane[x] = lutK[255].toByte()
                    anyK = true
                } else {
                    val denom = 255 - k
                    val cv = lutCmy[(c - k) * 255 / denom]
                    val mv = lutCmy[(m - k) * 255 / denom]
                    val yv = lutCmy[(yInv - k) * 255 / denom]
                    val kv = lutK[k]
                    cPlane[x] = cv.toByte()
                    mPlane[x] = mv.toByte()
                    yPlane[x] = yv.toByte()
                    kPlane[x] = kv.toByte()
                    if (cv != 0) anyC = true
                    if (mv != 0) anyM = true
                    if (yv != 0) anyY = true
                    if (kv != 0) anyK = true
                }
            }
        }
        for (x in n until width) {
            cPlane[x] = 0
            mPlane[x] = 0
            yPlane[x] = 0
            kPlane[x] = 0
        }

        for (chIdx in 0 until numChannels) {
            val chChar = channelOrder[chIdx]
            val (plane, hasInk) = when (chChar) {
                'C' -> cPlane to anyC
                'M' -> mPlane to anyM
                'Y' -> yPlane to anyY
                'K' -> kPlane to anyK
                else -> error("Unsupported ink channel: $chChar")
            }
            outHasInk[chIdx] = hasInk
            if (hasInk) {
                ditherChannel(plane, channelBits[chIdx], y, dithered[chIdx], lineBytes[chIdx])
            } else {
                dithered[chIdx].fill(0)
            }
        }
        return dithered
    }

    private fun ditherChannel(
        src: ByteArray,
        bits: Int,
        y: Int,
        out: ByteArray,
        outBytes: Int,
    ) {
        val th = THRESHOLDS[y and 7]
        if (bits == 1) {
            var x = 0
            var o = 0
            while (x + 8 <= width) {
                val p0 = src[x].toInt() and 0xFF
                val p1 = src[x + 1].toInt() and 0xFF
                val p2 = src[x + 2].toInt() and 0xFF
                val p3 = src[x + 3].toInt() and 0xFF
                val p4 = src[x + 4].toInt() and 0xFF
                val p5 = src[x + 5].toInt() and 0xFF
                val p6 = src[x + 6].toInt() and 0xFF
                val p7 = src[x + 7].toInt() and 0xFF
                if ((p0 or p1 or p2 or p3 or p4 or p5 or p6 or p7) == 0) {
                    out[o++] = 0
                } else {
                    var b = 0
                    if (p0 > th[0]) b = b or 0x80
                    if (p1 > th[1]) b = b or 0x40
                    if (p2 > th[2]) b = b or 0x20
                    if (p3 > th[3]) b = b or 0x10
                    if (p4 > th[4]) b = b or 0x08
                    if (p5 > th[5]) b = b or 0x04
                    if (p6 > th[6]) b = b or 0x02
                    if (p7 > th[7]) b = b or 0x01
                    out[o++] = b.toByte()
                }
                x += 8
            }
            if (x < width) {
                var b = 0
                var k = 0
                while (x < width) {
                    val v = src[x].toInt() and 0xFF
                    if (v > th[k]) {
                        b = b or (1 shl (7 - k))
                    }
                    x++
                    k++
                }
                out[o++] = b.toByte()
            }
            while (o < outBytes) {
                out[o++] = 0
            }
        } else {
            // 2-bit / 3-level ordered dithering
            var x = 0
            var o = 0
            while (x < width) {
                if (x + 4 <= width) {
                    val p0 = src[x].toInt() and 0xFF
                    val p1 = src[x + 1].toInt() and 0xFF
                    val p2 = src[x + 2].toInt() and 0xFF
                    val p3 = src[x + 3].toInt() and 0xFF
                    if ((p0 or p1 or p2 or p3) == 0) {
                        out[o++] = 0
                        x += 4
                        continue
                    }
                }
                var b = 0
                var k = 0
                while (k < 4 && x + k < width) {
                    val v = src[x + k].toInt() and 0xFF
                    val s = v * 2
                    var lvl = if (s >= 510) 2 else if (s >= 255) 1 else 0
                    if (lvl < 2 && s - lvl * 255 > th[(x + k) and 7]) {
                        lvl++
                    }
                    b = b or (lvl shl (6 - 2 * k))
                    k++
                }
                out[o++] = b.toByte()
                x += 4
            }
            while (o < outBytes) {
                out[o++] = 0
            }
        }
    }

    companion object {
        private const val DOT_GAIN_CMY = 0.25f
        private const val DOT_GAIN_K = 0.15f

        private val BAYER8 = arrayOf(
            intArrayOf(0, 32, 8, 40, 2, 34, 10, 42),
            intArrayOf(48, 16, 56, 24, 50, 18, 58, 26),
            intArrayOf(12, 44, 4, 36, 14, 46, 6, 38),
            intArrayOf(60, 28, 52, 20, 62, 30, 54, 22),
            intArrayOf(3, 35, 11, 43, 1, 33, 9, 41),
            intArrayOf(51, 19, 59, 27, 49, 17, 57, 25),
            intArrayOf(15, 47, 7, 39, 13, 45, 5, 37),
            intArrayOf(63, 31, 55, 23, 61, 29, 53, 21),
        )

        private val THRESHOLDS = Array(8) { row ->
            IntArray(8) { col -> BAYER8[row][col] * 4 + 2 }
        }
    }
}
