// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.OutputStream

data class BrotherPwgPaperGeometry(
    val pjlPaper: String,
    val widthPt: Int,
    val heightPt: Int,
    val fullWidthPx: Int,
    val fullHeightPx: Int,
    val marginPx: Int,
) {
    val printableWidthPx: Int get() = fullWidthPx - marginPx * 2
    val printableHeightPx: Int get() = fullHeightPx - marginPx * 2
}

data class BrotherBrjpcPaperGeometry(
    val paperCode: Int,
    val pjlPaper: String?,
    val jpegWidth600: Int,
    val jpegHeight600: Int,
)

/**
 * Clean-room GPL-3.0-or-later streaming PWG Raster encoder for 2nd/3rd-gen Brother InkTank
 * printers (DCP-T220 / T420W / T520W / T720DW / T820DW / T230 / T430W).
 *
 * Emits PJL job framing without `@PJL DEFAULT`, writes a single `RaS2` stream header per job,
 * pads the 3.0 mm physical margins with `0xFF` white pixels so the full-sheet PWG page matches
 * exact hardware dimensions, and streams scanlines row-by-row with PWG pixel RLE and
 * consecutive line repeats capped at `rc <= 1` (at most 2 identical lines per block).
 */
class BrotherInkjetPwgEncoder(
    private val out: OutputStream,
    private val paperSize: PaperSize = PaperSize.A4,
    private val printMode: PrintMode = PrintMode.STANDARD_600_COLOR,
    jobName: String = DEFAULT_JOB_NAME,
    userName: String = DEFAULT_USER_NAME,
) : PageRasterEncoder {

    private val isColor: Boolean = printMode.isColor
    override val dpi: Int = if (printMode.dpi >= 600) 600 else 300

    val geom: BrotherPwgPaperGeometry = geometryFor(paperSize, dpi)
    override val printableWidthPx: Int = geom.printableWidthPx
    override val printableHeightPx: Int = geom.printableHeightPx

    private val safeJobName: String = sanitizePjlField(jobName, DEFAULT_JOB_NAME)
    private val safeUserName: String = sanitizePjlField(userName, DEFAULT_USER_NAME)

    private val fullW: Int = geom.fullWidthPx
    private val fullH: Int = geom.fullHeightPx
    private val marginPx: Int = geom.marginPx
    private val unitBytes: Int = if (isColor) 3 else 1
    private val rowByteLen: Int = fullW * unitBytes

    private var curRow = ByteArray(rowByteLen)
    private var pendingRow = ByteArray(rowByteLen)
    private var hasPendingRow = false
    private var pendingRowIsWhite = false
    private val rleBuf = ByteArray(rowByteLen + fullW + 16)
    private val whiteRleBuf: ByteArray
    private val whiteRleLen: Int

    private var inPage = false
    private var inputRowsDone = 0

    init {
        val whiteRow = ByteArray(rowByteLen) { 0xFF.toByte() }
        whiteRleBuf = ByteArray(rowByteLen + fullW + 16)
        whiteRleLen = encodePwgPixelRle(whiteRow, fullW, unitBytes, whiteRleBuf)
    }

    override fun startJob() {
        inPage = false
        hasPendingRow = false
        val renderMode = if (isColor) "COLOR" else "GRAYSCALE"
        val printQuality = if (dpi >= 600) "HIGH" else "DRAFT"
        val header = buildString {
            append("\u001B%-12345X@PJL\r\n")
            append("@PJL JOB NAME=\"").append(safeJobName).append("\"\r\n")
            append("@PJL SET HOLD=OFF\r\n")
            append("@PJL SET JOBNAME=\"").append(safeJobName).append("\"\r\n")
            append("@PJL SET USERNAME=\"").append(safeUserName).append("\"\r\n")
            append("@PJL SET STRINGCODESET=UTF8\r\n")
            append("@PJL SET PAPER=").append(geom.pjlPaper).append("\r\n")
            append("@PJL SET BORDERLESS=OFF\r\n")
            append("@PJL SET JTTOPMARGIN=300\r\n")
            append("@PJL SET JTBOTMARGIN=300\r\n")
            append("@PJL SET JTLEFTMARGIN=300\r\n")
            append("@PJL SET JTRIGHTMARGIN=300\r\n")
            append("@PJL SET RENDERMODE=").append(renderMode).append("\r\n")
            append("@PJL SET PRINTQUALITY=").append(printQuality).append("\r\n")
            append("@PJL SET DUPLEX=OFF\r\n")
            append("@PJL SET MEDIATYPE=PLAIN\r\n")
            append("@PJL SET FIDELITY=TRUE\r\n")
            append("@PJL ENTER LANGUAGE=PWGRASTER\r\n")
            append("RaS2")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
    }

    override fun beginPage() {
        if (inPage) {
            endPage()
        }
        val pageHeader = buildPageHeader()
        out.write(pageHeader)

        inPage = true
        inputRowsDone = 0
        hasPendingRow = false
        pendingRowIsWhite = false
        emitWhiteFullRows(marginPx)
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || inputRowsDone >= printableHeightPx) return

        val safeOffset = offset.coerceAtLeast(0)
        val copyWidth = if (safeOffset >= argb.size || width <= 0) {
            0
        } else {
            minOf(width, printableWidthPx, argb.size - safeOffset)
        }

        val leftPadBytes = marginPx * unitBytes
        curRow.fill(0xFF.toByte(), 0, leftPadBytes)

        var dst = leftPadBytes
        var allWhite = true
        for (x in 0 until copyWidth) {
            val rgb = compositeArgbOnWhite(argb[safeOffset + x])
            val r = (rgb ushr 16) and 0xFF
            val g = (rgb ushr 8) and 0xFF
            val b = rgb and 0xFF
            if (isColor) {
                if (rgb != 0xFFFFFF) {
                    allWhite = false
                }
                curRow[dst] = r.toByte()
                curRow[dst + 1] = g.toByte()
                curRow[dst + 2] = b.toByte()
                dst += 3
            } else {
                val gray = (30 * r + 59 * g + 11 * b) / 100
                if (gray != 255) {
                    allWhite = false
                }
                curRow[dst++] = gray.toByte()
            }
        }

        if (dst < rowByteLen) {
            curRow.fill(0xFF.toByte(), dst, rowByteLen)
        }

        if (allWhite) {
            emitWhiteFullRows(1)
        } else {
            pushFullRow(isWhite = false)
        }
        inputRowsDone++
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val remaining = minOf(count, printableHeightPx - inputRowsDone)
        if (remaining <= 0) return
        emitWhiteFullRows(remaining)
        inputRowsDone += remaining
    }

    override fun endPage() {
        if (!inPage) return
        if (inputRowsDone < printableHeightPx) {
            addBlankLines(printableHeightPx - inputRowsDone)
        }
        emitWhiteFullRows(marginPx)
        flushPendingRow()
        out.flush()
        inPage = false
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        val trailer = "\u001B%-12345X@PJL EOJ NAME=\"$safeJobName\"\r\n\u001B%-12345X"
        out.write(trailer.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun pushFullRow(isWhite: Boolean) {
        if (!hasPendingRow) {
            val tmp = pendingRow
            pendingRow = curRow
            curRow = tmp
            hasPendingRow = true
            pendingRowIsWhite = isWhite
            return
        }
        if (rowsEqual(pendingRow, curRow, rowByteLen)) {
            writeRowBlock(pendingRow, rc = 1, isWhite = pendingRowIsWhite && isWhite)
            hasPendingRow = false
            pendingRowIsWhite = false
        } else {
            writeRowBlock(pendingRow, rc = 0, isWhite = pendingRowIsWhite)
            val tmp = pendingRow
            pendingRow = curRow
            curRow = tmp
            pendingRowIsWhite = isWhite
        }
    }

    private fun emitWhiteFullRows(count: Int) {
        if (count <= 0) return
        var rem = count
        if (hasPendingRow) {
            if (pendingRowIsWhite) {
                writeWhiteBlock(rc = 1)
                hasPendingRow = false
                pendingRowIsWhite = false
                rem--
            } else {
                writeRowBlock(pendingRow, rc = 0, isWhite = false)
                hasPendingRow = false
            }
        }
        while (rem >= 2) {
            writeWhiteBlock(rc = 1)
            rem -= 2
        }
        if (rem == 1) {
            pendingRow.fill(0xFF.toByte())
            hasPendingRow = true
            pendingRowIsWhite = true
        }
    }

    private fun flushPendingRow() {
        if (!hasPendingRow) return
        writeRowBlock(pendingRow, rc = 0, isWhite = pendingRowIsWhite)
        hasPendingRow = false
        pendingRowIsWhite = false
    }

    private fun writeWhiteBlock(rc: Int) {
        out.write(rc)
        out.write(whiteRleBuf, 0, whiteRleLen)
    }

    private fun writeRowBlock(row: ByteArray, rc: Int, isWhite: Boolean) {
        if (isWhite) {
            writeWhiteBlock(rc)
            return
        }
        val rleLen = encodePwgPixelRle(row, fullW, unitBytes, rleBuf)
        out.write(rc)
        out.write(rleBuf, 0, rleLen)
    }

    private fun buildPageHeader(): ByteArray {
        val hdr = ByteArray(PWG_PAGE_HEADER_BYTES)
        writeAscii(hdr, 0x000, "PwgRaster")
        writeAscii(hdr, 0x080, "auto")
        writeBe32(hdr, 0x114, dpi)
        writeBe32(hdr, 0x118, dpi)
        writeBe32(hdr, 0x160, geom.widthPt)
        writeBe32(hdr, 0x164, geom.heightPt)
        writeBe32(hdr, 0x174, fullW)
        writeBe32(hdr, 0x178, fullH)
        writeBe32(hdr, 0x180, 8)
        writeBe32(hdr, 0x184, if (isColor) 24 else 8)
        writeBe32(hdr, 0x188, rowByteLen)
        writeBe32(hdr, 0x190, if (isColor) 19 else 18)
        writeBe32(hdr, 0x1A4, if (isColor) 3 else 1)
        return hdr
    }

    companion object {
        const val PWG_PAGE_HEADER_BYTES = 1796
        const val DEFAULT_JOB_NAME = "PrintMe"
        const val DEFAULT_USER_NAME = "PrintMe"

        fun geometryFor(paperSize: PaperSize, dpi: Int): BrotherPwgPaperGeometry {
            val is600 = dpi >= 600
            val margin = if (is600) 71 else 35
            return when (paperSize) {
                PaperSize.A4 -> BrotherPwgPaperGeometry(
                    pjlPaper = "A4",
                    widthPt = 595,
                    heightPt = 842,
                    fullWidthPx = if (is600) 4960 else 2480,
                    fullHeightPx = if (is600) 7014 else 3507,
                    marginPx = margin,
                )
                PaperSize.LETTER -> BrotherPwgPaperGeometry(
                    pjlPaper = "LETTER",
                    widthPt = 612,
                    heightPt = 792,
                    fullWidthPx = if (is600) 5100 else 2550,
                    fullHeightPx = if (is600) 6600 else 3300,
                    marginPx = margin,
                )
                PaperSize.PHOTO_4X6 -> BrotherPwgPaperGeometry(
                    pjlPaper = "P4X6",
                    widthPt = 288,
                    heightPt = 432,
                    fullWidthPx = if (is600) 2400 else 1200,
                    fullHeightPx = if (is600) 3600 else 1800,
                    marginPx = margin,
                )
            }
        }

        /**
         * Strips `@`, `"`, `\r`, `\n`, `\u001B`, and all control/non-ASCII chars (`< 0x20` or `>= 0x7F`)
         * to prevent PJL injection (in particular `@PJL DEFAULT`).
         */
        fun sanitizePjlField(value: String, fallback: String = DEFAULT_JOB_NAME): String {
            val cleaned = buildString(value.length) {
                for (ch in value) {
                    val code = ch.code
                    if (code in 0x20..0x7E && ch != '@' && ch != '"') {
                        append(ch)
                    }
                }
            }.trim()
            return cleaned.ifEmpty { fallback }
        }

        /**
         * Encodes [pixelCount] pixels (`unitBytes` = 1 or 3) using PWG pixel RLE:
         * - `0x00..0x7F`: repeat next pixel `(c + 1)` times (`1..128` pixels)
         * - `0x81..0xFF`: literal `(257 - c)` pixels (`2..128` pixels)
         * Never emits `0x80`.
         */
        fun encodePwgPixelRle(src: ByteArray, pixelCount: Int, unitBytes: Int, dst: ByteArray): Int {
            var px = 0
            var outPos = 0
            while (px < pixelCount) {
                val p0 = px * unitBytes
                if (px + 1 < pixelCount && pixelsEqual(src, p0, p0 + unitBytes, unitBytes)) {
                    var rep = 2
                    while (px + rep < pixelCount &&
                        rep < 128 &&
                        pixelsEqual(src, p0, (px + rep) * unitBytes, unitBytes)
                    ) {
                        rep++
                    }
                    dst[outPos++] = (rep - 1).toByte()
                    for (b in 0 until unitBytes) {
                        dst[outPos++] = src[p0 + b]
                    }
                    px += rep
                } else {
                    var lit = 1
                    while (px + lit < pixelCount && lit < 128) {
                        if (px + lit + 1 < pixelCount &&
                            pixelsEqual(src, (px + lit) * unitBytes, (px + lit + 1) * unitBytes, unitBytes)
                        ) {
                            break
                        }
                        lit++
                    }
                    if (lit == 1) {
                        dst[outPos++] = 0x00
                    } else {
                        dst[outPos++] = (257 - lit).toByte()
                    }
                    val byteLen = lit * unitBytes
                    System.arraycopy(src, p0, dst, outPos, byteLen)
                    outPos += byteLen
                    px += lit
                }
            }
            return outPos
        }

        private fun pixelsEqual(buf: ByteArray, aOff: Int, bOff: Int, unitBytes: Int): Boolean {
            if (unitBytes == 1) {
                return buf[aOff] == buf[bOff]
            }
            return buf[aOff] == buf[bOff] &&
                buf[aOff + 1] == buf[bOff + 1] &&
                buf[aOff + 2] == buf[bOff + 2]
        }

        private fun rowsEqual(a: ByteArray, b: ByteArray, len: Int): Boolean {
            for (i in 0 until len) {
                if (a[i] != b[i]) return false
            }
            return true
        }

        private fun writeAscii(dst: ByteArray, offset: Int, text: String) {
            for (i in text.indices) {
                dst[offset + i] = text[i].code.toByte()
            }
        }

        private fun writeBe32(dst: ByteArray, offset: Int, value: Int) {
            dst[offset] = ((value ushr 24) and 0xFF).toByte()
            dst[offset + 1] = ((value ushr 16) and 0xFF).toByte()
            dst[offset + 2] = ((value ushr 8) and 0xFF).toByte()
            dst[offset + 3] = (value and 0xFF).toByte()
        }
    }
}

/**
 * Clean-room GPL-3.0-or-later streaming BRJPC encoder for 1st/1.5-gen Brother InkTank printers
 * (DCP-T500W / DCP-T300 / DCP-T700W / MFC-T800W / DCP-T310 / DCP-T510W / DCP-T710W).
 *
 * Always emits a 600 DPI baseline 4:2:2 JPEG (with 3 components even in grayscale mode)
 * chunked into `'G'` packets of at most 769 payload bytes. When `printMode.dpi == 300`, each
 * incoming 300 DPI scanline is upscaled 2x horizontally and 2x vertically into an 8-row 600 DPI
 * MCU strip buffer, keeping total instance memory well below 100 KB.
 */
class BrotherBrjpcEncoder(
    private val out: OutputStream,
    private val paperSize: PaperSize = PaperSize.A4,
    private val printMode: PrintMode = PrintMode.STANDARD_600_COLOR,
) : PageRasterEncoder {

    private val isColor: Boolean = printMode.isColor
    override val dpi: Int = if (printMode.dpi >= 600) 600 else 300

    val geom: BrotherBrjpcPaperGeometry = geometryFor(paperSize)
    val jpegWidth: Int = geom.jpegWidth600
    val jpegHeight: Int = geom.jpegHeight600

    override val printableWidthPx: Int = if (dpi == 300) jpegWidth / 2 else jpegWidth
    override val printableHeightPx: Int = if (dpi == 300) jpegHeight / 2 else jpegHeight

    private val mcuCols: Int = (jpegWidth + 15) / 16
    private val paddedW: Int = mcuCols * 16
    private val chromaW: Int = paddedW ushr 1

    // Streaming 8-row 600-DPI strip buffer (~80 KB for A4/Letter)
    private val yStrip = ByteArray(paddedW * 8)
    private val cbStrip = ByteArray(chromaW * 8)
    private val crStrip = ByteArray(chromaW * 8)

    private val dctBuf = IntArray(64)
    private val zzBuf = IntArray(64)
    private val gBuf = ByteArray(4 + MAX_G_CHUNK_BYTES)
    private var gLen = 0

    private var inPage = false
    private var inputRowsDone = 0
    private var emitted600Rows = 0
    private var stripRows = 0
    private var stripAllWhite = true
    private var lastRowIsWhite = true

    private var prevDcY = 0
    private var prevDcCb = 0
    private var prevDcCr = 0
    private var bitBuf = 0
    private var bitCount = 0

    override fun startJob() {
        inPage = false
        val renderMode = if (isColor) "COLOR" else "GRAYSCALE"
        val header = buildString {
            append("\u001B%-12345X@PJL \r\n")
            append("@PJL JOB\r\n")
            append("@PJL SET RESOLUTION=600\r\n")
            append("@PJL SET APTMODE=OFF\r\n")
            append("@PJL SET RENDERMODE=").append(renderMode).append("\r\n")
            append("@PJL SET COLORADAPT=AUTO\r\n")
            append("@PJL SET MEDIATYPE=REGULAR\r\n")
            append("@PJL SET SOURCETRAY=AUTO\r\n")
            if (geom.pjlPaper != null) {
                append("@PJL SET PAPER=").append(geom.pjlPaper).append("\r\n")
            }
            append("@PJL SET COPIES=1\r\n")
            append("@PJL SET ORIENTATION=PORTRAIT\r\n")
            append("@PJL SET DUPLEX=OFF\r\n")
            append("@PJL SET PRINTQUALITY=NORMAL\r\n")
            append("@PJL ENTER LANGUAGE=BRJPC\r\n")
        }
        out.write(header.toByteArray(Charsets.US_ASCII))
        writeZeroPad(JOB_WAKEUP_ZERO_BYTES)
        out.write(JOB_INIT_MAGIC)
    }

    override fun beginPage() {
        if (inPage) {
            endPage()
        }
        out.write(buildPageHeader())

        inPage = true
        inputRowsDone = 0
        emitted600Rows = 0
        stripRows = 0
        stripAllWhite = true
        lastRowIsWhite = true
        prevDcY = 0
        prevDcCb = 0
        prevDcCr = 0
        bitBuf = 0
        bitCount = 0
        gLen = 0

        val jpegHeader = buildJpegHeader(jpegWidth, jpegHeight)
        for (b in jpegHeader) {
            writeJpegByte(b.toInt() and 0xFF)
        }
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || inputRowsDone >= printableHeightPx) return

        val safeOffset = offset.coerceAtLeast(0)
        val copyWidth = if (safeOffset >= argb.size || width <= 0) {
            0
        } else {
            minOf(width, printableWidthPx, argb.size - safeOffset)
        }

        val rowIdx = stripRows
        val rowWhite = writeInputRowIntoStrip(rowIdx, argb, safeOffset, copyWidth)
        if (!rowWhite) {
            stripAllWhite = false
        }
        lastRowIsWhite = rowWhite
        stripRows++
        emitted600Rows++

        val completedStrip = stripRows == 8
        if (completedStrip) {
            flushMcuStrip()
        }

        if (dpi == 300) {
            val dupRowIdx = stripRows
            val srcRowIdx = if (completedStrip) 7 else rowIdx
            if (rowWhite) {
                fillStripRowWhite(dupRowIdx)
            } else {
                copyStripRow(srcRowIdx, dupRowIdx)
                stripAllWhite = false
            }
            stripRows++
            emitted600Rows++
            if (stripRows == 8) {
                flushMcuStrip()
            }
        }
        inputRowsDone++
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val remaining = minOf(count, printableHeightPx - inputRowsDone)
        if (remaining <= 0) return

        var rows600 = if (dpi == 300) remaining * 2 else remaining
        emitted600Rows += rows600
        inputRowsDone += remaining
        lastRowIsWhite = true

        if (stripRows > 0) {
            val fillTo8 = minOf(rows600, 8 - stripRows)
            for (r in 0 until fillTo8) {
                fillStripRowWhite(stripRows + r)
            }
            stripRows += fillTo8
            rows600 -= fillTo8
            if (stripRows == 8) {
                flushMcuStrip()
            }
        }

        while (rows600 >= 8) {
            encodeAllWhiteStrip()
            rows600 -= 8
        }

        if (rows600 > 0) {
            stripAllWhite = true
            for (r in 0 until rows600) {
                fillStripRowWhite(r)
            }
            stripRows = rows600
        }
    }

    override fun endPage() {
        if (!inPage) return
        if (inputRowsDone < printableHeightPx) {
            addBlankLines(printableHeightPx - inputRowsDone)
        }
        while (emitted600Rows < jpegHeight) {
            val dstRow = stripRows
            if (lastRowIsWhite) {
                fillStripRowWhite(dstRow)
            } else {
                val srcRow = if (stripRows > 0) stripRows - 1 else 7
                copyStripRow(srcRow, dstRow)
                stripAllWhite = false
            }
            stripRows++
            emitted600Rows++
            if (stripRows == 8) {
                flushMcuStrip()
            }
        }
        if (stripRows > 0) {
            val srcRow = stripRows - 1
            if (lastRowIsWhite && stripAllWhite) {
                stripRows = 8
                flushMcuStrip()
            } else {
                for (r in stripRows until 8) {
                    if (lastRowIsWhite) {
                        fillStripRowWhite(r)
                    } else {
                        copyStripRow(srcRow, r)
                    }
                }
                stripRows = 8
                flushMcuStrip()
            }
        }

        if (bitCount > 0) {
            val padLen = 8 - bitCount
            putBits((1 shl padLen) - 1, padLen)
        }
        writeJpegByte(0xFF)
        writeJpegByte(0xD9)
        flushGChunk()

        out.write(PAGE_END_G_MARKER)
        out.flush()
        inPage = false
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        val trailer = "\u001B@\u001B%-12345X@PJL EOJ\r\n\u001B%-12345X\r\n"
        out.write(trailer.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun writeInputRowIntoStrip(rowIdx: Int, argb: IntArray, offset: Int, copyWidth: Int): Boolean {
        val yBase = rowIdx * paddedW
        val cBase = rowIdx * chromaW
        var allWhite = true
        var lastY: Byte = 127
        var lastCb: Byte = 0
        var lastCr: Byte = 0

        if (dpi == 300) {
            var px600 = 0
            for (x in 0 until copyWidth) {
                val rgb = compositeArgbOnWhite(argb[offset + x])
                val r = (rgb ushr 16) and 0xFF
                val g = (rgb ushr 8) and 0xFF
                val b = rgb and 0xFF
                val yVal = (((19595 * r + 38470 * g + 7471 * b + 32768) shr 16) - 128).coerceIn(-128, 127)
                if (isColor) {
                    if (rgb != 0xFFFFFF) allWhite = false
                    val cbVal = ((-11059 * r - 21709 * g + 32768 * b + 32768) shr 16).coerceIn(-128, 127)
                    val crVal = ((32768 * r - 27439 * g - 5329 * b + 32768) shr 16).coerceIn(-128, 127)
                    lastY = yVal.toByte()
                    lastCb = cbVal.toByte()
                    lastCr = crVal.toByte()
                } else {
                    if (yVal != 127) allWhite = false
                    lastY = yVal.toByte()
                    lastCb = 0
                    lastCr = 0
                }
                yStrip[yBase + px600] = lastY
                yStrip[yBase + px600 + 1] = lastY
                cbStrip[cBase + x] = lastCb
                crStrip[cBase + x] = lastCr
                px600 += 2
            }
            if (copyWidth < printableWidthPx) {
                lastY = 127
                lastCb = 0
                lastCr = 0
                for (x in copyWidth until printableWidthPx) {
                    yStrip[yBase + px600] = 127
                    yStrip[yBase + px600 + 1] = 127
                    cbStrip[cBase + x] = 0
                    crStrip[cBase + x] = 0
                    px600 += 2
                }
            }
            // Pad remaining 600 DPI pixels to 16-pixel MCU boundary by repeating rightmost pixel
            for (x600 in jpegWidth until paddedW) {
                yStrip[yBase + x600] = lastY
            }
            val usedChroma = jpegWidth ushr 1
            for (cx in usedChroma until chromaW) {
                cbStrip[cBase + cx] = lastCb
                crStrip[cBase + cx] = lastCr
            }
        } else {
            var prevCb0 = 0
            var prevCr0 = 0
            for (x in 0 until copyWidth) {
                val rgb = compositeArgbOnWhite(argb[offset + x])
                val r = (rgb ushr 16) and 0xFF
                val g = (rgb ushr 8) and 0xFF
                val b = rgb and 0xFF
                val yVal = (((19595 * r + 38470 * g + 7471 * b + 32768) shr 16) - 128).coerceIn(-128, 127)
                lastY = yVal.toByte()
                yStrip[yBase + x] = lastY

                if (isColor) {
                    if (rgb != 0xFFFFFF) allWhite = false
                    val cbVal = ((-11059 * r - 21709 * g + 32768 * b + 32768) shr 16).coerceIn(-128, 127)
                    val crVal = ((32768 * r - 27439 * g - 5329 * b + 32768) shr 16).coerceIn(-128, 127)
                    if ((x and 1) == 0) {
                        prevCb0 = cbVal
                        prevCr0 = crVal
                        cbStrip[cBase + (x ushr 1)] = cbVal.toByte()
                        crStrip[cBase + (x ushr 1)] = crVal.toByte()
                    } else {
                        lastCb = ((prevCb0 + cbVal) / 2).toByte()
                        lastCr = ((prevCr0 + crVal) / 2).toByte()
                        cbStrip[cBase + (x ushr 1)] = lastCb
                        crStrip[cBase + (x ushr 1)] = lastCr
                    }
                } else {
                    if (yVal != 127) allWhite = false
                    if ((x and 1) == 0) {
                        cbStrip[cBase + (x ushr 1)] = 0
                        crStrip[cBase + (x ushr 1)] = 0
                    }
                    lastCb = 0
                    lastCr = 0
                }
            }
            if (copyWidth < jpegWidth) {
                if (isColor && (copyWidth and 1) == 1) {
                    cbStrip[cBase + (copyWidth ushr 1)] = (prevCb0 / 2).toByte()
                    crStrip[cBase + (copyWidth ushr 1)] = (prevCr0 / 2).toByte()
                }
                lastY = 127
                lastCb = 0
                lastCr = 0
                for (x in copyWidth until jpegWidth) {
                    yStrip[yBase + x] = 127
                    if ((x and 1) == 0) {
                        cbStrip[cBase + (x ushr 1)] = 0
                        crStrip[cBase + (x ushr 1)] = 0
                    }
                }
            }
            for (x in jpegWidth until paddedW) {
                yStrip[yBase + x] = lastY
            }
            val usedChroma = jpegWidth ushr 1
            for (cx in usedChroma until chromaW) {
                cbStrip[cBase + cx] = lastCb
                crStrip[cBase + cx] = lastCr
            }
        }
        return allWhite
    }

    private fun fillStripRowWhite(rowIdx: Int) {
        val yBase = rowIdx * paddedW
        yStrip.fill(127.toByte(), yBase, yBase + paddedW)
        val cBase = rowIdx * chromaW
        cbStrip.fill(0.toByte(), cBase, cBase + chromaW)
        crStrip.fill(0.toByte(), cBase, cBase + chromaW)
    }

    private fun copyStripRow(srcIdx: Int, dstIdx: Int) {
        if (srcIdx == dstIdx) return
        System.arraycopy(yStrip, srcIdx * paddedW, yStrip, dstIdx * paddedW, paddedW)
        System.arraycopy(cbStrip, srcIdx * chromaW, cbStrip, dstIdx * chromaW, chromaW)
        System.arraycopy(crStrip, srcIdx * chromaW, crStrip, dstIdx * chromaW, chromaW)
    }

    private fun flushMcuStrip() {
        if (stripAllWhite) {
            encodeAllWhiteStrip()
        } else {
            for (mcu in 0 until mcuCols) {
                val xPx = mcu shl 4
                val cPx = mcu shl 3
                prevDcY = encodeBlockFromStrip(yStrip, paddedW, xPx, prevDcY, isLum = true)
                prevDcY = encodeBlockFromStrip(yStrip, paddedW, xPx + 8, prevDcY, isLum = true)
                if (isColor) {
                    prevDcCb = encodeBlockFromStrip(cbStrip, chromaW, cPx, prevDcCb, isLum = false)
                    prevDcCr = encodeBlockFromStrip(crStrip, chromaW, cPx, prevDcCr, isLum = false)
                } else {
                    prevDcCb = encodeZeroBlock(prevDcCb, isLum = false)
                    prevDcCr = encodeZeroBlock(prevDcCr, isLum = false)
                }
            }
        }
        stripRows = 0
        stripAllWhite = true
    }

    private fun encodeAllWhiteStrip() {
        for (mcu in 0 until mcuCols) {
            prevDcY = encodeDcOnlyBlock(WHITE_QUANT_DC_Y, prevDcY, isLum = true)
            prevDcY = encodeDcOnlyBlock(WHITE_QUANT_DC_Y, prevDcY, isLum = true)
            prevDcCb = encodeZeroBlock(prevDcCb, isLum = false)
            prevDcCr = encodeZeroBlock(prevDcCr, isLum = false)
        }
    }

    private fun encodeZeroBlock(prevDc: Int, isLum: Boolean): Int =
        encodeDcOnlyBlock(0, prevDc, isLum)

    private fun encodeDcOnlyBlock(dc: Int, prevDc: Int, isLum: Boolean): Int {
        val dcCodes = if (isLum) Y_DC_CODES else UV_DC_CODES
        val dcSizes = if (isLum) Y_DC_SIZES else UV_DC_SIZES
        val acCodes = if (isLum) Y_AC_CODES else UV_AC_CODES
        val acSizes = if (isLum) Y_AC_SIZES else UV_AC_SIZES

        emitDcDiff(dc - prevDc, dcCodes, dcSizes)
        putBits(acCodes[0], acSizes[0]) // EOB
        return dc
    }

    private fun encodeBlockFromStrip(
        plane: ByteArray,
        stride: Int,
        xOff: Int,
        prevDc: Int,
        isLum: Boolean,
    ): Int {
        for (r in 0 until 8) {
            val srcBase = r * stride + xOff
            val dstBase = r shl 3
            for (c in 0 until 8) {
                dctBuf[dstBase + c] = plane[srcBase + c].toInt()
            }
        }
        fdctIslow(dctBuf)

        val qTable = if (isLum) Q_Y_NATURAL else Q_UV_NATURAL
        for (k in 0 until 64) {
            val natIdx = ZIGZAG[k]
            val v = dctBuf[natIdx]
            val q = qTable[natIdx]
            zzBuf[k] = if (v < 0) -((-v + (q ushr 1)) / q) else (v + (q ushr 1)) / q
        }

        val dcCodes = if (isLum) Y_DC_CODES else UV_DC_CODES
        val dcSizes = if (isLum) Y_DC_SIZES else UV_DC_SIZES
        val acCodes = if (isLum) Y_AC_CODES else UV_AC_CODES
        val acSizes = if (isLum) Y_AC_SIZES else UV_AC_SIZES

        val dc = zzBuf[0]
        emitDcDiff(dc - prevDc, dcCodes, dcSizes)

        var zeroRun = 0
        for (k in 1 until 64) {
            val ac = zzBuf[k]
            if (ac == 0) {
                zeroRun++
            } else {
                while (zeroRun >= 16) {
                    putBits(acCodes[0xF0], acSizes[0xF0])
                    zeroRun -= 16
                }
                val symPrefix = zeroRun shl 4
                emitCoeff(symPrefix, ac, acCodes, acSizes)
                zeroRun = 0
            }
        }
        if (zeroRun > 0) {
            putBits(acCodes[0x00], acSizes[0x00])
        }
        return dc
    }

    private fun emitDcDiff(diff: Int, dcCodes: IntArray, dcSizes: IntArray) {
        if (diff == 0) {
            putBits(dcCodes[0], dcSizes[0])
            return
        }
        emitCoeff(0, diff, dcCodes, dcSizes)
    }

    private fun emitCoeff(runPrefix: Int, value: Int, codes: IntArray, sizes: IntArray) {
        val mag = if (value < 0) -value else value
        val bitsVal = if (value < 0) value - 1 else value
        val nbits = 32 - Integer.numberOfLeadingZeros(mag)
        val sym = runPrefix or nbits
        putBits(codes[sym], sizes[sym])
        putBits(bitsVal and ((1 shl nbits) - 1), nbits)
    }

    private fun putBits(bits: Int, len: Int) {
        bitBuf = (bitBuf shl len) or (bits and ((1 shl len) - 1))
        bitCount += len
        while (bitCount >= 8) {
            bitCount -= 8
            val b = (bitBuf ushr bitCount) and 0xFF
            writeJpegByte(b)
            if (b == 0xFF) {
                writeJpegByte(0x00)
            }
        }
    }

    private fun writeJpegByte(b: Int) {
        gBuf[4 + gLen] = b.toByte()
        gLen++
        if (gLen == MAX_G_CHUNK_BYTES) {
            flushGChunk()
        }
    }

    private fun flushGChunk() {
        if (gLen <= 0) return
        gBuf[0] = 'G'.code.toByte()
        gBuf[1] = (gLen and 0xFF).toByte()
        gBuf[2] = ((gLen ushr 8) and 0xFF).toByte()
        gBuf[3] = 0x00
        out.write(gBuf, 0, 4 + gLen)
        gLen = 0
    }

    private fun writeZeroPad(count: Int) {
        val zeros = ByteArray(1024)
        var rem = count
        while (rem > 0) {
            val chunk = minOf(rem, zeros.size)
            out.write(zeros, 0, chunk)
            rem -= chunk
        }
    }

    private fun buildPageHeader(): ByteArray {
        val rCode = if (dpi >= 600) 0x03 else 0x02
        val colorChar = if (isColor) '1'.code else '0'.code
        return byteArrayOf(
            0x1B, 0x7C, 0x02, 0x00, 0x0C,
            '4'.code.toByte(), 'Y'.code.toByte(), 0x00,
            'R'.code.toByte(), rCode.toByte(), rCode.toByte(),
            'q'.code.toByte(), 0x02, 0x02,
            'p'.code.toByte(),
            (jpegWidth and 0xFF).toByte(), ((jpegWidth ushr 8) and 0xFF).toByte(),
            (jpegHeight and 0xFF).toByte(), ((jpegHeight ushr 8) and 0xFF).toByte(),
            'I'.code.toByte(), colorChar.toByte(),
            'D'.code.toByte(), 0xFF.toByte(),
            'N'.code.toByte(), 0x04, 0x00,
            'N'.code.toByte(), 0x05, 0x00,
            'T'.code.toByte(), 0x01,
            's'.code.toByte(), geom.paperCode.toByte(),
            'S'.code.toByte(),
            'F'.code.toByte(), 0x00,
            'F'.code.toByte(), 0x00,
            'F'.code.toByte(), 0x00,
            'F'.code.toByte(), 0x00,
            'h'.code.toByte(), 0x00,
            'y'.code.toByte(), 0x00,
            'Y'.code.toByte(), 0x00, 0x00,
            'X'.code.toByte(), 0x00, 0x00,
        )
    }

    companion object {
        const val MAX_G_CHUNK_BYTES = 769
        const val JOB_WAKEUP_ZERO_BYTES = 4608
        const val JPEG_HEADER_BYTES = 648

        // Pre-quantized DC for all-white 8x8 Y block: (8 * 127) / 8 = 127
        private const val WHITE_QUANT_DC_Y = 127

        private val JOB_INIT_MAGIC = byteArrayOf(
            0x1B, 0x7C, 0x02, 0x00, 0x0C, 0x1B, 0x40,
        )

        private val PAGE_END_G_MARKER = byteArrayOf(
            0x47, 0x00, 0x00, 0xFF.toByte(),
        )

        fun geometryFor(paperSize: PaperSize): BrotherBrjpcPaperGeometry = when (paperSize) {
            PaperSize.A4 -> BrotherBrjpcPaperGeometry(
                paperCode = 0x01,
                pjlPaper = "A4",
                jpegWidth600 = 4822,
                jpegHeight600 = 6877,
            )
            PaperSize.LETTER -> BrotherBrjpcPaperGeometry(
                paperCode = 0x00,
                pjlPaper = "LETTER",
                jpegWidth600 = 4962,
                jpegHeight600 = 6462,
            )
            PaperSize.PHOTO_4X6 -> BrotherBrjpcPaperGeometry(
                paperCode = 0x14,
                pjlPaper = null,
                jpegWidth600 = 2262,
                jpegHeight600 = 3462,
            )
        }

        private val ZIGZAG = intArrayOf(
            0, 1, 8, 16, 9, 2, 3, 10,
            17, 24, 32, 25, 18, 11, 4, 5,
            12, 19, 26, 33, 40, 48, 41, 34,
            27, 20, 13, 6, 7, 14, 21, 28,
            35, 42, 49, 56, 57, 50, 43, 36,
            29, 22, 15, 23, 30, 37, 44, 51,
            58, 59, 52, 45, 38, 31, 39, 46,
            53, 60, 61, 54, 47, 55, 62, 63,
        )

        // IJG Annex K standard quantization tables scaled for quality 75 (scaleFactor = 50)
        private val Q_Y_NATURAL = intArrayOf(
            8, 6, 5, 8, 12, 20, 26, 31,
            6, 6, 7, 10, 13, 29, 30, 28,
            7, 7, 8, 12, 20, 29, 35, 28,
            7, 9, 11, 15, 26, 44, 40, 31,
            9, 11, 19, 28, 34, 55, 52, 39,
            12, 18, 28, 32, 41, 52, 57, 46,
            25, 32, 39, 44, 52, 61, 60, 51,
            36, 46, 48, 49, 56, 50, 52, 50,
        )

        private val Q_UV_NATURAL = intArrayOf(
            9, 9, 12, 24, 50, 50, 50, 50,
            9, 11, 13, 33, 50, 50, 50, 50,
            12, 13, 28, 50, 50, 50, 50, 50,
            24, 33, 50, 50, 50, 50, 50, 50,
            50, 50, 50, 50, 50, 50, 50, 50,
            50, 50, 50, 50, 50, 50, 50, 50,
            50, 50, 50, 50, 50, 50, 50, 50,
            50, 50, 50, 50, 50, 50, 50, 50,
        )

        // Annex K standard Huffman tables
        private val STD_Y_DC_BITS = intArrayOf(0, 1, 5, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0)
        private val STD_Y_DC_VALS = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)

        private val STD_UV_DC_BITS = intArrayOf(0, 3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0)
        private val STD_UV_DC_VALS = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)

        private val STD_Y_AC_BITS = intArrayOf(0, 2, 1, 3, 3, 2, 4, 3, 5, 5, 4, 4, 0, 0, 1, 0x7D)
        private val STD_Y_AC_VALS = intArrayOf(
            0x01, 0x02, 0x03, 0x00, 0x04, 0x11, 0x05, 0x12,
            0x21, 0x31, 0x41, 0x06, 0x13, 0x51, 0x61, 0x07,
            0x22, 0x71, 0x14, 0x32, 0x81, 0x91, 0xA1, 0x08,
            0x23, 0x42, 0xB1, 0xC1, 0x15, 0x52, 0xD1, 0xF0,
            0x24, 0x33, 0x62, 0x72, 0x82, 0x09, 0x0A, 0x16,
            0x17, 0x18, 0x19, 0x1A, 0x25, 0x26, 0x27, 0x28,
            0x29, 0x2A, 0x34, 0x35, 0x36, 0x37, 0x38, 0x39,
            0x3A, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49,
            0x4A, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58, 0x59,
            0x5A, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68, 0x69,
            0x6A, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78, 0x79,
            0x7A, 0x83, 0x84, 0x85, 0x86, 0x87, 0x88, 0x89,
            0x8A, 0x92, 0x93, 0x94, 0x95, 0x96, 0x97, 0x98,
            0x99, 0x9A, 0xA2, 0xA3, 0xA4, 0xA5, 0xA6, 0xA7,
            0xA8, 0xA9, 0xAA, 0xB2, 0xB3, 0xB4, 0xB5, 0xB6,
            0xB7, 0xB8, 0xB9, 0xBA, 0xC2, 0xC3, 0xC4, 0xC5,
            0xC6, 0xC7, 0xC8, 0xC9, 0xCA, 0xD2, 0xD3, 0xD4,
            0xD5, 0xD6, 0xD7, 0xD8, 0xD9, 0xDA, 0xE1, 0xE2,
            0xE3, 0xE4, 0xE5, 0xE6, 0xE7, 0xE8, 0xE9, 0xEA,
            0xF1, 0xF2, 0xF3, 0xF4, 0xF5, 0xF6, 0xF7, 0xF8,
            0xF9, 0xFA,
        )

        private val STD_UV_AC_BITS = intArrayOf(0, 2, 1, 2, 4, 4, 3, 4, 7, 5, 4, 4, 0, 1, 2, 0x77)
        private val STD_UV_AC_VALS = intArrayOf(
            0x00, 0x01, 0x02, 0x03, 0x11, 0x04, 0x05, 0x21,
            0x31, 0x06, 0x12, 0x41, 0x51, 0x07, 0x61, 0x71,
            0x13, 0x22, 0x32, 0x81, 0x08, 0x14, 0x42, 0x91,
            0xA1, 0xB1, 0xC1, 0x09, 0x23, 0x33, 0x52, 0xF0,
            0x15, 0x62, 0x72, 0xD1, 0x0A, 0x16, 0x24, 0x34,
            0xE1, 0x25, 0xF1, 0x17, 0x18, 0x19, 0x1A, 0x26,
            0x27, 0x28, 0x29, 0x2A, 0x35, 0x36, 0x37, 0x38,
            0x39, 0x3A, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48,
            0x49, 0x4A, 0x53, 0x54, 0x55, 0x56, 0x57, 0x58,
            0x59, 0x5A, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68,
            0x69, 0x6A, 0x73, 0x74, 0x75, 0x76, 0x77, 0x78,
            0x79, 0x7A, 0x82, 0x83, 0x84, 0x85, 0x86, 0x87,
            0x88, 0x89, 0x8A, 0x92, 0x93, 0x94, 0x95, 0x96,
            0x97, 0x98, 0x99, 0x9A, 0xA2, 0xA3, 0xA4, 0xA5,
            0xA6, 0xA7, 0xA8, 0xA9, 0xAA, 0xB2, 0xB3, 0xB4,
            0xB5, 0xB6, 0xB7, 0xB8, 0xB9, 0xBA, 0xC2, 0xC3,
            0xC4, 0xC5, 0xC6, 0xC7, 0xC8, 0xC9, 0xCA, 0xD2,
            0xD3, 0xD4, 0xD5, 0xD6, 0xD7, 0xD8, 0xD9, 0xDA,
            0xE2, 0xE3, 0xE4, 0xE5, 0xE6, 0xE7, 0xE8, 0xE9,
            0xEA, 0xF2, 0xF3, 0xF4, 0xF5, 0xF6, 0xF7, 0xF8,
            0xF9, 0xFA,
        )

        private val Y_DC_CODES: IntArray
        private val Y_DC_SIZES: IntArray
        private val UV_DC_CODES: IntArray
        private val UV_DC_SIZES: IntArray
        private val Y_AC_CODES: IntArray
        private val Y_AC_SIZES: IntArray
        private val UV_AC_CODES: IntArray
        private val UV_AC_SIZES: IntArray

        private val BROTHER_JPEG_HEADER_TEMPLATE: ByteArray
        private const val SOF0_HEIGHT_OFFSET = 200 // 2 + 18 + 35 + 134 + 6 + 5
        private const val SOF0_WIDTH_OFFSET = 202

        init {
            val ydc = buildHuffTable(STD_Y_DC_BITS, STD_Y_DC_VALS)
            Y_DC_CODES = ydc.first
            Y_DC_SIZES = ydc.second

            val uvdc = buildHuffTable(STD_UV_DC_BITS, STD_UV_DC_VALS)
            UV_DC_CODES = uvdc.first
            UV_DC_SIZES = uvdc.second

            val yac = buildHuffTable(STD_Y_AC_BITS, STD_Y_AC_VALS)
            Y_AC_CODES = yac.first
            Y_AC_SIZES = yac.second

            val uvac = buildHuffTable(STD_UV_AC_BITS, STD_UV_AC_VALS)
            UV_AC_CODES = uvac.first
            UV_AC_SIZES = uvac.second

            BROTHER_JPEG_HEADER_TEMPLATE = assembleBrotherJpegHeaderTemplate()
        }

        private fun buildHuffTable(bits: IntArray, vals: IntArray): Pair<IntArray, IntArray> {
            val codes = IntArray(256)
            val sizes = IntArray(256)
            var code = 0
            var idx = 0
            for (len in 1..16) {
                val count = bits[len - 1]
                for (i in 0 until count) {
                    val sym = vals[idx++] and 0xFF
                    codes[sym] = code
                    sizes[sym] = len
                    code++
                }
                code = code shl 1
            }
            return codes to sizes
        }

        private fun assembleBrotherJpegHeaderTemplate(): ByteArray {
            val hdr = ByteArray(JPEG_HEADER_BYTES)
            var p = 0

            fun put(b: Int) {
                hdr[p++] = b.toByte()
            }

            fun putBe16(v: Int) {
                put((v ushr 8) and 0xFF)
                put(v and 0xFF)
            }

            fun putAscii(s: String) {
                for (ch in s) {
                    put(ch.code)
                }
            }

            // SOI (2 bytes)
            put(0xFF); put(0xD8)

            // APP0 JFIF 1.1 600x600 DPI (18 bytes)
            put(0xFF); put(0xE0); putBe16(16)
            putAscii("JFIF"); put(0x00)
            put(0x01); put(0x01) // JFIF 1.01
            put(0x01) // DPI units
            putBe16(600); putBe16(600)
            put(0x00); put(0x00) // no thumbnail

            // COM "Compressed by Brother Ind.,Ltd." (35 bytes)
            val comment = "Compressed by Brother Ind.,Ltd."
            put(0xFF); put(0xFE); putBe16(2 + comment.length)
            putAscii(comment)

            // DQT Y + CbCr quality 75 (134 bytes)
            put(0xFF); put(0xDB); putBe16(2 + 65 + 65)
            put(0x00)
            for (k in 0 until 64) {
                put(Q_Y_NATURAL[ZIGZAG[k]])
            }
            put(0x01)
            for (k in 0 until 64) {
                put(Q_UV_NATURAL[ZIGZAG[k]])
            }

            // DRI 0 (6 bytes)
            put(0xFF); put(0xDD); putBe16(4); putBe16(0)

            // SOF0 4:2:2 (19 bytes)
            put(0xFF); put(0xC0); putBe16(17)
            put(0x08) // 8-bit sample precision
            putBe16(0) // height placeholder at SOF0_HEIGHT_OFFSET
            putBe16(0) // width placeholder at SOF0_WIDTH_OFFSET
            put(0x03) // 3 components
            put(0x01); put(0x21); put(0x00) // Y: H=2, V=1, Q=0
            put(0x02); put(0x11); put(0x01) // Cb: H=1, V=1, Q=1
            put(0x03); put(0x11); put(0x01) // Cr: H=1, V=1, Q=1

            // DHT YDC / YAC / UVDC / UVAC (420 bytes)
            put(0xFF); put(0xC4); putBe16(2 + 29 + 179 + 29 + 179)
            fun putHuff(tableClassId: Int, bits: IntArray, vals: IntArray) {
                put(tableClassId)
                for (b in bits) put(b)
                for (v in vals) put(v)
            }
            putHuff(0x00, STD_Y_DC_BITS, STD_Y_DC_VALS)
            putHuff(0x10, STD_Y_AC_BITS, STD_Y_AC_VALS)
            putHuff(0x01, STD_UV_DC_BITS, STD_UV_DC_VALS)
            putHuff(0x11, STD_UV_AC_BITS, STD_UV_AC_VALS)

            // SOS (14 bytes)
            put(0xFF); put(0xDA); putBe16(12)
            put(0x03)
            put(0x01); put(0x00)
            put(0x02); put(0x11)
            put(0x03); put(0x11)
            put(0x00); put(0x3F); put(0x00)

            check(p == JPEG_HEADER_BYTES) { "Expected $JPEG_HEADER_BYTES JPEG header bytes, got $p" }
            return hdr
        }

        fun buildJpegHeader(width: Int, height: Int): ByteArray {
            val hdr = BROTHER_JPEG_HEADER_TEMPLATE.copyOf()
            hdr[SOF0_HEIGHT_OFFSET] = ((height ushr 8) and 0xFF).toByte()
            hdr[SOF0_HEIGHT_OFFSET + 1] = (height and 0xFF).toByte()
            hdr[SOF0_WIDTH_OFFSET] = ((width ushr 8) and 0xFF).toByte()
            hdr[SOF0_WIDTH_OFFSET + 1] = (width and 0xFF).toByte()
            return hdr
        }

        // Standard IJG jfdctint.c integer slow 8x8 FDCT (CONST_BITS = 13, PASS1_BITS = 2)
        private const val CONST_BITS = 13
        private const val PASS1_BITS = 2
        private const val FIX_0_298631336 = 2446
        private const val FIX_0_390180644 = 3196
        private const val FIX_0_541196100 = 4433
        private const val FIX_0_765366865 = 6270
        private const val FIX_0_899976223 = 7373
        private const val FIX_1_175875602 = 9633
        private const val FIX_1_501321110 = 12299
        private const val FIX_1_847759065 = 15137
        private const val FIX_1_961570560 = 16069
        private const val FIX_2_053119869 = 16819
        private const val FIX_2_562915447 = 20995
        private const val FIX_3_072711026 = 25172

        private fun descale(x: Int, n: Int): Int = (x + (1 shl (n - 1))) shr n

        private fun fdctIslow(data: IntArray) {
            for (r in 0 until 8) {
                fdct1D(data, start = r shl 3, stride = 1, isPass1 = true)
            }
            for (c in 0 until 8) {
                fdct1D(data, start = c, stride = 8, isPass1 = false)
            }
        }

        private fun fdct1D(data: IntArray, start: Int, stride: Int, isPass1: Boolean) {
            val i0 = start
            val i1 = start + stride
            val i2 = start + stride * 2
            val i3 = start + stride * 3
            val i4 = start + stride * 4
            val i5 = start + stride * 5
            val i6 = start + stride * 6
            val i7 = start + stride * 7

            val d0 = data[i0]; val d7 = data[i7]
            val d1 = data[i1]; val d6 = data[i6]
            val d2 = data[i2]; val d5 = data[i5]
            val d3 = data[i3]; val d4 = data[i4]

            val tmp0 = d0 + d7; val tmp7 = d0 - d7
            val tmp1 = d1 + d6; val tmp6 = d1 - d6
            val tmp2 = d2 + d5; val tmp5 = d2 - d5
            val tmp3 = d3 + d4; val tmp4 = d3 - d4

            val tmp10 = tmp0 + tmp3; val tmp13 = tmp0 - tmp3
            val tmp11 = tmp1 + tmp2; val tmp12 = tmp1 - tmp2

            data[i0] = if (isPass1) (tmp10 + tmp11) shl PASS1_BITS else descale(tmp10 + tmp11, PASS1_BITS + 3)
            data[i4] = if (isPass1) (tmp10 - tmp11) shl PASS1_BITS else descale(tmp10 - tmp11, PASS1_BITS + 3)

            val shift = if (isPass1) CONST_BITS - PASS1_BITS else CONST_BITS + PASS1_BITS + 3
            val z1e = (tmp12 + tmp13) * FIX_0_541196100
            data[i2] = descale(z1e + tmp13 * FIX_0_765366865, shift)
            data[i6] = descale(z1e + tmp12 * (-FIX_1_847759065), shift)

            var z1 = tmp4 + tmp7
            var z2 = tmp5 + tmp6
            var z3 = tmp4 + tmp6
            var z4 = tmp5 + tmp7
            val z5 = (z3 + z4) * FIX_1_175875602

            val t4 = tmp4 * FIX_0_298631336
            val t5 = tmp5 * FIX_2_053119869
            val t6 = tmp6 * FIX_3_072711026
            val t7 = tmp7 * FIX_1_501321110
            z1 *= -FIX_0_899976223
            z2 *= -FIX_2_562915447
            z3 *= -FIX_1_961570560
            z4 *= -FIX_0_390180644
            z3 += z5
            z4 += z5

            data[i7] = descale(t4 + z1 + z3, shift)
            data[i5] = descale(t5 + z2 + z4, shift)
            data[i3] = descale(t6 + z2 + z3, shift)
            data[i1] = descale(t7 + z1 + z4, shift)
        }
    }
}

internal fun compositeArgbOnWhite(argb: Int): Int {
    val a = (argb ushr 24) and 0xFF
    if (a == 255) return argb and 0xFFFFFF
    if (a == 0) return 0xFFFFFF
    val invA = 255 - a
    val r = (((argb ushr 16) and 0xFF) * a + 255 * invA) / 255
    val g = (((argb ushr 8) and 0xFF) * a + 255 * invA) / 255
    val b = ((argb and 0xFF) * a + 255 * invA) / 255
    return (r shl 16) or (g shl 8) or b
}
