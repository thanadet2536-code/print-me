// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.OutputStream

data class BrPaperGeometry(
    val pjlPaper: String,
    val width600: Int,
    val height600: Int,
) {
    val bytesPerLine: Int get() = width600 ushr 3
}

/**
 * Clean-room GPL-3.0-or-later Kotlin port of Owl-Maintain/brlaser (`job.cc`, `line.cc`, `block.h`)
 * for Brother / Fuji Xerox monochrome laser printers using PCL Mode `1030m` compression
 * (e.g., HL-1110 / HL-1112 / HL-1210W / DCP-1510 / DCP-1610W / DocuPrint P115b).
 *
 * Always configures `@PJL SET RESOLUTION = 600` on the wire because some HL-1110 / P115b engines
 * reject 300 DPI. Draft 300 DPI modes enable `@PJL SET ECONOMODE = ON` and upscale each 300 DPI
 * input scanline 2x horizontally across 2 identical 600 DPI raster rows.
 */
class BrLaserEncoder(
    private val out: OutputStream,
    private val paperSize: PaperSize,
    private val printMode: PrintMode,
    private val jobName: String = DEFAULT_JOB_NAME,
) : PageRasterEncoder {

    private val geom: BrPaperGeometry = geometryFor(paperSize)
    private val safeJobName: String = sanitizeJobName(jobName)

    val isDraft300: Boolean = printMode.dpi < 600
    val econoMode: Boolean = isDraft300

    override val dpi: Int = if (isDraft300) 300 else 600
    override val printableWidthPx: Int = if (isDraft300) geom.width600 / 2 else geom.width600
    override val printableHeightPx: Int = if (isDraft300) geom.height600 / 2 else geom.height600

    private val lineBytes: Int = geom.bytesPerLine
    private val rowBuf = ByteArray(lineBytes)
    private val prevRow600 = ByteArray(lineBytes)
    private val lineScratch = ByteArray(maxOf(2048, lineBytes * 4 + 64))
    private val blockBuf = ByteArray(MAX_BLOCK_SIZE)

    private var isFirstPage = true
    private var inPage = false
    private var inputRowsDone = 0
    private var rowInPage = 0
    private var blockLineBytes = 0
    private var blockLineCount = 0

    override fun startJob() {
        isFirstPage = true
        inPage = false
        out.write(ByteArray(JOB_WAKEUP_ZERO_BYTES))
        val pjl = "\u001B%-12345X@PJL\n@PJL JOB NAME=\"$safeJobName\"\n"
        out.write(pjl.toByteArray(Charsets.US_ASCII))
    }

    override fun beginPage() {
        if (isFirstPage) {
            isFirstPage = false
            val econoStr = if (econoMode) "ON" else "OFF"
            val setup = buildString {
                append("\u001B%-12345X@PJL\n")
                append("@PJL SET RAS1200MODE = FALSE\n")
                append("@PJL SET RESOLUTION = 600\n")
                append("@PJL SET ECONOMODE = ").append(econoStr).append('\n')
                append("@PJL SET SOURCETRAY = AUTO\n")
                append("@PJL SET MEDIATYPE = PLAIN\n")
                append("@PJL SET DENSITY=0\n")
                append("@PJL SET DEVBIASADJUST=0\n")
                append("@PJL SET PAPER = ").append(geom.pjlPaper).append('\n')
                append("@PJL SET PAGEPROTECT = AUTO\n")
                append("@PJL SET ORIENTATION = PORTRAIT\n")
                append("@PJL ENTER LANGUAGE = PCL\n")
                append("\u001BE\u001B&l1X\u001B&u600D\u001B*t600R\u001B&l0S")
            }
            out.write(setup.toByteArray(Charsets.US_ASCII))
        }

        out.write(START_RASTER_MODE)
        rowInPage = 0
        inputRowsDone = 0
        blockLineBytes = 0
        blockLineCount = 0
        prevRow600.fill(0)
        inPage = true
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || inputRowsDone >= printableHeightPx) return
        val safeOffset = offset.coerceAtLeast(0)
        val srcCount = if (safeOffset >= argb.size || width <= 0) {
            0
        } else {
            minOf(width, printableWidthPx, argb.size - safeOffset)
        }
        val bayerRow = BAYER_8X8[inputRowsDone and 7]
        rowBuf.fill(0)

        if (isDraft300) {
            for (x in 0 until srcCount) {
                if (isPixelBlack(argb[safeOffset + x], bayerRow[x and 7])) {
                    val byteIdx = x ushr 2
                    val mask = 0xC0 ushr ((x and 3) shl 1)
                    rowBuf[byteIdx] = (rowBuf[byteIdx].toInt() or mask).toByte()
                }
            }
            emitRow600(rowBuf)
            emitRow600(rowBuf)
        } else {
            for (x in 0 until srcCount) {
                if (isPixelBlack(argb[safeOffset + x], bayerRow[x and 7])) {
                    val byteIdx = x ushr 3
                    val mask = 0x80 ushr (x and 7)
                    rowBuf[byteIdx] = (rowBuf[byteIdx].toInt() or mask).toByte()
                }
            }
            emitRow600(rowBuf)
        }
        inputRowsDone++
    }

    private fun isPixelBlack(argb: Int, bayerValue: Int): Boolean {
        if (argb == WHITE_ARGB) return false
        if (argb == BLACK_ARGB) return true
        return pixelDarkness(argb) >= bayerValue * 4 + 2
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val remaining = minOf(count, printableHeightPx - inputRowsDone)
        if (remaining <= 0) return
        rowBuf.fill(0)
        val repeatFactor = if (isDraft300) 2 else 1
        repeat(remaining * repeatFactor) {
            emitRow600(rowBuf)
        }
        inputRowsDone += remaining
    }

    override fun endPage() {
        if (!inPage) return
        if (inputRowsDone < printableHeightPx) {
            addBlankLines(printableHeightPx - inputRowsDone)
        }
        flushBlock()
        out.write(END_RASTER_PAGE)
        out.flush()
        inPage = false
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        val trailer = buildString {
            append("\u001B%-12345X@PJL\n")
            append("@PJL EOJ NAME=\"").append(safeJobName).append("\"\n")
            append("\u001B%-12345X\n")
        }
        out.write(trailer.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun emitRow600(row: ByteArray) {
        val forceFull = (rowInPage % LINES_PER_BAND) == 0
        if (forceFull && blockLineCount > 0) {
            flushBlock()
        }

        var encodedLen = if (forceFull || blockLineCount == 0) {
            encodeFullLine(row, lineScratch)
        } else {
            encodeDeltaLine(row, prevRow600, lineScratch)
        }

        if (!blockFits(encodedLen)) {
            flushBlock()
            encodedLen = encodeFullLine(row, lineScratch)
        }

        System.arraycopy(lineScratch, 0, blockBuf, blockLineBytes, encodedLen)
        blockLineBytes += encodedLen
        blockLineCount++
        System.arraycopy(row, 0, prevRow600, 0, lineBytes)
        rowInPage++
    }

    private fun blockFits(encodedSize: Int): Boolean =
        blockLineBytes + encodedSize < MAX_BLOCK_SIZE && blockLineCount < LINES_PER_BAND

    private fun flushBlock() {
        if (blockLineCount <= 0) return
        out.write("${blockLineBytes + 2}w".toByteArray(Charsets.US_ASCII))
        out.write(0x00)
        out.write(blockLineCount)
        out.write(blockBuf, 0, blockLineBytes)
        blockLineBytes = 0
        blockLineCount = 0
    }

    private fun encodeFullLine(row: ByteArray, dst: ByteArray): Int {
        if (isAllZero(row)) {
            dst[0] = 0xFF.toByte()
            return 1
        }
        dst[0] = 0x01
        return writeSubstitute(dst, 1, offset = 0, src = row, start = 0, end = lineBytes)
    }

    private fun encodeDeltaLine(row: ByteArray, ref: ByteArray, dst: ByteArray): Int {
        if (isAllZero(row)) {
            dst[0] = 0xFF.toByte()
            return 1
        }
        var lineEnd = lineBytes
        while (lineEnd > 0 && row[lineEnd - 1] == ref[lineEnd - 1]) {
            lineEnd--
        }

        var outPos = 1
        var pos = 0
        var numEdits = 0
        while (pos < lineEnd) {
            val skipStart = pos
            while (pos < lineEnd && row[pos] == ref[pos]) {
                pos++
            }
            if (pos == lineEnd) {
                break
            }
            val offset = pos - skipStart
            numEdits++
            if (numEdits == MAX_EDITS) {
                outPos = writeSubstitute(dst, outPos, offset, row, pos, lineEnd)
                break
            }
            val s = substituteLength(row, ref, pos, lineEnd)
            if (s > 0) {
                outPos = writeSubstitute(dst, outPos, offset, row, pos, pos + s)
                pos += s
            } else {
                val r = repeatLength(row, pos, lineEnd)
                outPos = writeRepeat(dst, outPos, offset, r, row[pos])
                pos += r
            }
        }
        dst[0] = numEdits.toByte()
        return outPos
    }

    private fun substituteLength(row: ByteArray, ref: ByteArray, pos: Int, lineEnd: Int): Int {
        var i = pos
        while (i < lineEnd) {
            if (i + 1 < lineEnd && row[i] == ref[i] && row[i + 1] == ref[i + 1]) {
                return i - pos
            }
            if (i > pos && i + 1 < lineEnd && row[i] == row[i + 1] && row[i] == row[i - 1]) {
                return i - 1 - pos
            }
            i++
        }
        return lineEnd - pos
    }

    private fun repeatLength(row: ByteArray, pos: Int, lineEnd: Int): Int {
        val target = row[pos]
        var i = pos + 1
        while (i < lineEnd && row[i] == target) {
            i++
        }
        return i - pos
    }

    private fun writeSubstitute(
        dst: ByteArray,
        outStart: Int,
        offset: Int,
        src: ByteArray,
        start: Int,
        end: Int,
    ): Int {
        val count = end - start
        val countMinus1 = count - 1
        var p = outStart
        dst[p++] = ((minOf(offset, SUB_OFFSET_MAX) shl 3) or minOf(countMinus1, SUB_COUNT_MAX)).toByte()
        p = writeOverflow(dst, p, offset - SUB_OFFSET_MAX)
        p = writeOverflow(dst, p, countMinus1 - SUB_COUNT_MAX)
        System.arraycopy(src, start, dst, p, count)
        return p + count
    }

    private fun writeRepeat(
        dst: ByteArray,
        outStart: Int,
        offset: Int,
        count: Int,
        value: Byte,
    ): Int {
        val countMinus2 = count - 2
        var p = outStart
        dst[p++] = (0x80 or (minOf(offset, REP_OFFSET_MAX) shl 5) or minOf(countMinus2, REP_COUNT_MAX)).toByte()
        p = writeOverflow(dst, p, offset - REP_OFFSET_MAX)
        p = writeOverflow(dst, p, countMinus2 - REP_COUNT_MAX)
        dst[p++] = value
        return p
    }

    private fun writeOverflow(dst: ByteArray, outStart: Int, value: Int): Int {
        if (value < 0) return outStart
        var p = outStart
        var rem = value
        while (rem >= 255) {
            dst[p++] = 0xFF.toByte()
            rem -= 255
        }
        dst[p++] = rem.toByte()
        return p
    }

    private fun isAllZero(row: ByteArray): Boolean {
        for (i in 0 until lineBytes) {
            if (row[i] != 0.toByte()) return false
        }
        return true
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

    companion object {
        const val LINES_PER_BAND = 64
        const val MAX_BLOCK_SIZE = 16350
        const val MAX_EDITS = 254
        const val MAX_JOB_NAME_LEN = 79
        const val DEFAULT_JOB_NAME = "PrintMe"

        private const val JOB_WAKEUP_ZERO_BYTES = 128
        private const val SUB_OFFSET_MAX = 15
        private const val SUB_COUNT_MAX = 7
        private const val REP_OFFSET_MAX = 3
        private const val REP_COUNT_MAX = 31

        private const val WHITE_ARGB = -0x1
        private const val BLACK_ARGB = -0x1000000

        private val START_RASTER_MODE = "\u001B*b1030m".toByteArray(Charsets.US_ASCII)
        private val END_RASTER_PAGE = "1030M\u000C".toByteArray(Charsets.US_ASCII)

        // Standard 8x8 Bayer ordered-dithering matrix (values 0..63), matching HpZjStreamEncoder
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

        fun geometryFor(paperSize: PaperSize): BrPaperGeometry = when (paperSize) {
            PaperSize.A4 -> BrPaperGeometry(
                pjlPaper = "A4",
                width600 = 4824,
                height600 = 6816,
            )
            PaperSize.LETTER -> BrPaperGeometry(
                pjlPaper = "LETTER",
                width600 = 4968,
                height600 = 6400,
            )
            PaperSize.PHOTO_4X6 -> BrPaperGeometry(
                pjlPaper = "A6",
                width600 = 2264,
                height600 = 3400,
            )
        }

        fun sanitizeJobName(jobName: String): String {
            val cleaned = buildString(minOf(jobName.length, MAX_JOB_NAME_LEN)) {
                for (ch in jobName) {
                    if (length >= MAX_JOB_NAME_LEN) break
                    if (ch.code in 32..126 && ch != '"' && ch != '\\') {
                        append(ch)
                    } else {
                        append(' ')
                    }
                }
            }
            return if (cleaned.isBlank()) DEFAULT_JOB_NAME else cleaned
        }
    }
}
