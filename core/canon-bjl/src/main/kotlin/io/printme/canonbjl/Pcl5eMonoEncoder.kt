// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.OutputStream

/**
 * Streaming universal HP PCL 5e / PCL 5 monochrome raster encoder.
 *
 * Supports native 300 DPI (EconoMode ON) and 600 DPI (EconoMode OFF),
 * 8x8 Bayer ordered dithering (`1 = black dot`, `0 = white`, MSB-first bit packing),
 * vertical blank-line skipping (`ESC *b{n}Y`), trailing-zero byte trimming,
 * and TIFF PackBits compression mode 2 (`ESC *b2M`, `ESC *b{n}W`).
 */
class Pcl5eMonoEncoder(
    private val out: OutputStream,
    private val paperSize: PaperSize,
    private val printMode: PrintMode,
    private val jobName: String = "PrintMe",
) : PageRasterEncoder {

    val econoMode: Boolean = printMode.dpi < 600

    override val dpi: Int = if (printMode.dpi < 600) 300 else 600
    override val printableWidthPx: Int = paperSize.printableWidthPx(dpi) and 7.inv()
    override val printableHeightPx: Int = paperSize.printableHeightPx(dpi)

    private val paperCode: Int = pclPaperCode(paperSize)
    private val rowBytes: Int = printableWidthPx ushr 3
    private val rowBuf = ByteArray(rowBytes)
    // Extra headroom past PackBits.maxCompressedSize because PackBits.compress stops
    // literal scanning at (length - 2) and can emit two 1-byte runs at the tail.
    private val compBuf = ByteArray(PackBits.maxCompressedSize(rowBytes) + 16)
    private val cmdBuf = ByteArray(16)
    private val digitBuf = ByteArray(12)

    private var pendingBlankLines = 0
    private var rowsDone = 0
    private var inPage = false

    override fun startJob() {
        pendingBlankLines = 0
        rowsDone = 0
        inPage = false

        val safeName = sanitizeJobName(jobName)
        val econoStr = if (econoMode) "ON" else "OFF"
        val setup = buildString {
            append("\u001B%-12345X@PJL\r\n")
            append("@PJL JOB NAME=\"").append(safeName).append("\"\r\n")
            append("@PJL SET RESOLUTION=").append(dpi).append("\r\n")
            append("@PJL SET ECONOMODE=").append(econoStr).append("\r\n")
            append("@PJL ENTER LANGUAGE=PCL\r\n")
            append("\u001BE")
            append("\u001B&u").append(dpi).append('D')
            append("\u001B&l").append(paperCode).append('A')
            append("\u001B&l0O")
            append("\u001B&l0E")
            append("\u001B&l1X")
        }
        out.write(setup.toByteArray(Charsets.US_ASCII))
    }

    override fun beginPage() {
        if (inPage) {
            endPage()
        }
        pendingBlankLines = 0
        rowsDone = 0
        inPage = true

        val pageSetup = "\u001B*t${dpi}R\u001B*p0x0Y\u001B*r1A\u001B*b2M"
        out.write(pageSetup.toByteArray(Charsets.US_ASCII))
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || rowsDone >= printableHeightPx) return
        require(offset >= 0) { "offset must be non-negative: $offset" }

        val srcCount = minOf(width, printableWidthPx, argb.size - offset).coerceAtLeast(0)
        if (srcCount == 0) {
            pendingBlankLines++
            rowsDone++
            return
        }

        val thresholds = BAYER_8X8_THRESHOLDS[rowsDone and 7]
        rowBuf.fill(0)
        var lastNonZeroByte = -1

        var x = 0
        while (x < srcCount) {
            val chunkEnd = minOf(x + 8, srcCount)
            var packed = 0
            var bit = 0
            while (x < chunkEnd) {
                if (isBlackDot(argb[offset + x], thresholds[bit])) {
                    packed = packed or (0x80 ushr bit)
                }
                x++
                bit++
            }
            if (packed != 0) {
                val byteIdx = (x - 1) ushr 3
                rowBuf[byteIdx] = packed.toByte()
                lastNonZeroByte = byteIdx
            }
        }

        if (lastNonZeroByte < 0) {
            pendingBlankLines++
            rowsDone++
            return
        }

        if (pendingBlankLines > 0) {
            writeEscBCommand(pendingBlankLines, 'Y')
            pendingBlankLines = 0
        }

        val trimmedLen = lastNonZeroByte + 1
        val compLen = PackBits.compress(rowBuf, trimmedLen, compBuf, 0)
        writeEscBCommand(compLen, 'W')
        out.write(compBuf, 0, compLen)
        rowsDone++
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val add = minOf(count, printableHeightPx - rowsDone)
        if (add <= 0) return
        pendingBlankLines += add
        rowsDone += add
    }

    override fun endPage() {
        if (!inPage) return
        inPage = false
        pendingBlankLines = 0
        out.write(END_PAGE_BYTES)
        out.flush()
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        out.write(END_JOB_BYTES)
        out.flush()
    }

    private fun isBlackDot(argb: Int, threshold: Int): Boolean {
        if (argb == WHITE_ARGB) return false
        if (argb == BLACK_ARGB) return true
        val darkness = pixelDarkness(argb)
        return darkness > 0 && darkness >= threshold
    }

    private fun pixelDarkness(argb: Int): Int {
        val alpha = (argb ushr 24) and 0xFF
        if (alpha == 0) return 0
        var r = (argb ushr 16) and 0xFF
        var g = (argb ushr 8) and 0xFF
        var b = argb and 0xFF
        if (alpha < 255) {
            val inv = 255 - alpha
            r = (r * alpha + 255 * inv) / 255
            g = (g * alpha + 255 * inv) / 255
            b = (b * alpha + 255 * inv) / 255
        }
        val luma = (77 * r + 150 * g + 29 * b) ushr 8
        return 255 - luma
    }

    private fun writeEscBCommand(value: Int, cmd: Char) {
        cmdBuf[0] = 0x1B
        cmdBuf[1] = '*'.code.toByte()
        cmdBuf[2] = 'b'.code.toByte()
        var v = value
        var digits = 0
        if (v == 0) {
            digitBuf[digits++] = '0'.code.toByte()
        } else {
            while (v > 0) {
                digitBuf[digits++] = ('0'.code + (v % 10)).toByte()
                v /= 10
            }
        }
        var pos = 3
        for (i in digits - 1 downTo 0) {
            cmdBuf[pos++] = digitBuf[i]
        }
        cmdBuf[pos++] = cmd.code.toByte()
        out.write(cmdBuf, 0, pos)
    }

    companion object {
        private const val DEFAULT_JOB_NAME = "PrintMe"
        private const val MAX_JOB_NAME_LEN = 79
        private const val WHITE_ARGB = -0x1
        private const val BLACK_ARGB = -0x1000000

        private val END_PAGE_BYTES = "\u001B*rC\u000C".toByteArray(Charsets.US_ASCII)
        private val END_JOB_BYTES = "\u001BE\u001B%-12345X@PJL EOJ\r\n\u001B%-12345X".toByteArray(Charsets.US_ASCII)

        // Standard 8x8 Bayer ordered-dithering matrix (values 0..63)
        private val BAYER_8X8 = arrayOf(
            intArrayOf(0, 32, 8, 40, 2, 34, 10, 42),
            intArrayOf(48, 16, 56, 24, 50, 18, 58, 26),
            intArrayOf(12, 44, 4, 36, 14, 46, 6, 38),
            intArrayOf(60, 28, 52, 20, 62, 30, 54, 22),
            intArrayOf(3, 35, 11, 43, 1, 33, 9, 41),
            intArrayOf(51, 19, 59, 27, 49, 17, 57, 25),
            intArrayOf(15, 47, 7, 39, 13, 45, 5, 37),
            intArrayOf(63, 31, 55, 23, 61, 29, 53, 21),
        )

        private val BAYER_8X8_THRESHOLDS = Array(8) { r ->
            IntArray(8) { c -> BAYER_8X8[r][c] * 4 + 2 }
        }

        internal fun pclPaperCode(paperSize: PaperSize): Int = when (paperSize) {
            PaperSize.A4 -> 26
            PaperSize.LETTER -> 2
            PaperSize.PHOTO_4X6 -> 24
        }

        internal fun sanitizeJobName(raw: String): String {
            val sb = StringBuilder(minOf(raw.length, MAX_JOB_NAME_LEN))
            for (ch in raw) {
                val mapped = when {
                    ch == '"' || ch == '\\' -> ' '
                    ch.code in 32..126 -> ch
                    else -> continue
                }
                if (sb.isEmpty() && mapped == ' ') continue
                sb.append(mapped)
                if (sb.length >= MAX_JOB_NAME_LEN) break
            }
            val cleaned = sb.toString().trimEnd()
            return cleaned.ifEmpty { DEFAULT_JOB_NAME }
        }
    }
}
