// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * Pure-Kotlin ARGB test page pattern generator (CMYK bars, grayscale gradient, alignment grid,
 * and 5 / 10 / 15 / 20 mm bottom-margin calibration ticks) so MP287 / G2000 / G2010 can be
 * verified with one tap without requiring an external PDF file.
 */
object TestPagePattern {

    /**
     * Generates a single ARGB_8888 scanline for row [y] inside a printable canvas of [width] x [height]
     * at [dpi] dots per inch, writing into [outRow].
     */
    fun renderRow(
        y: Int,
        width: Int,
        height: Int,
        dpi: Int,
        outRow: IntArray,
    ) {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val cyan = 0xFF00AEEF.toInt()
        val magenta = 0xFFEC008C.toInt()
        val yellow = 0xFFFFF200.toInt()
        val red = 0xFFE53935.toInt()
        val green = 0xFF43A047.toInt()
        val blue = 0xFF1E88E5.toInt()
        val lightGray = 0xFFE0E0E0.toInt()

        outRow.fill(white, 0, width)

        val border = (dpi / 12).coerceAtLeast(8) // ~2.1 mm inner frame
        val mmPx = dpi / 25.4f

        // Outer border box (3 px thick)
        if (y in 0 until 3 || y in (height - 3) until height) {
            outRow.fill(black, 0, width)
            return
        }
        for (t in 0 until 3) {
            if (t < width) outRow[t] = black
            if (width - 1 - t >= 0) outRow[width - 1 - t] = black
        }

        // Top header bar (8..20 mm from top)
        val headerTop = (8 * mmPx).toInt()
        val headerBot = (20 * mmPx).toInt()
        if (y in headerTop until headerBot && width > border * 2) {
            val innerW = width - border * 2
            val blockW = innerW / 7
            for (i in 0 until 7) {
                val color = when (i) {
                    0 -> cyan
                    1 -> magenta
                    2 -> yellow
                    3 -> black
                    4 -> red
                    5 -> green
                    else -> blue
                }
                val startX = border + i * blockW
                val endX = if (i == 6) width - border else border + (i + 1) * blockW
                if (y == headerTop || y == headerBot - 1) {
                    outRow.fill(black, startX, endX)
                } else {
                    outRow.fill(color, startX, endX)
                }
            }
        }

        // Grayscale gradient ramp (25..38 mm from top)
        val rampTop = (25 * mmPx).toInt()
        val rampBot = (38 * mmPx).toInt()
        if (y in rampTop until rampBot && width > border * 2) {
            val innerW = width - border * 2
            for (dx in 0 until innerW) {
                val v = 255 - (dx * 255 / maxOf(1, innerW - 1))
                outRow[border + dx] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }

        // Center alignment grid (44 mm to height - 30 mm)
        val gridTop = (44 * mmPx).toInt()
        val gridBot = height - (30 * mmPx).toInt()
        val gridStep = (10 * mmPx).toInt().coerceAtLeast(24)
        if (y in gridTop..gridBot && width > border * 2) {
            val isHoriz = ((y - gridTop) % gridStep) == 0
            if (isHoriz) {
                outRow.fill(lightGray, border, width - border)
            } else {
                var gx = border
                while (gx < width - border) {
                    outRow[gx] = lightGray
                    gx += gridStep
                }
            }
        }

        // Bottom-margin calibration ruler: horizontal ticks at 5, 10, 15, 20, 25 mm from bottom edge
        val distFromBottomMm = (height - 1 - y) / mmPx
        for (markMm in intArrayOf(5, 10, 15, 20, 25)) {
            val markY = height - 1 - (markMm * mmPx).toInt()
            if (y in (markY - 1)..(markY + 1)) {
                val tickEnd = minOf(width - border, border + (markMm * 3 * mmPx).toInt())
                val color = if (markMm == 15) red else black
                outRow.fill(color, border, tickEnd)
            }
        }
        // Subtle vertical ruler spine at left
        if (distFromBottomMm in 2.0f..27.0f && border + 2 < width) {
            outRow[border] = black
            outRow[border + 1] = black
        }
    }
}
