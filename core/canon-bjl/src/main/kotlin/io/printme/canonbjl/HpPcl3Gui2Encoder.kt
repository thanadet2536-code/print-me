// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * PCL3GUI2 / Embedded PML helpers for HP Ink Tank 315 / 310 / 415 / 115,
 * Smart Tank 500 / 510 / 515 / 530 / 610, and DeskJet GT 5810 / 5820 (`P15_CISS` / `Pyramid15`).
 */
object HpPcl3Gui2Commands {
    val RESET: ByteArray = byteArrayOf(0x1B, 'E'.code.toByte())
    val UEL: ByteArray = "\u001B%-12345X".toByteArray(Charsets.US_ASCII)

    /**
     * HPLIP Encapsulator::CancelJob flush sequence: 4087 NUL bytes + UEL + ESC E (4098 bytes)
     * so an interrupted Mode 10 `ESC *b{n}W` binary payload exits raster mode cleanly.
     */
    val CANCEL_FLUSH: ByteArray = ByteArray(4098).apply {
        System.arraycopy(UEL, 0, this, 4087, UEL.size)
        System.arraycopy(RESET, 0, this, 4087 + UEL.size, RESET.size)
    }

    const val CLEAN_LEVEL_1 = 100
    const val CLEAN_LEVEL_2 = 200

    private const val SET_REQUEST = 0x04
    private const val TYPE_OBJECT_IDENTIFIER = 0x00
    private const val TYPE_ENUMERATION = 0x04
    private val OID_CLEAN = byteArrayOf(0x01, 0x04, 0x01, 0x05, 0x01, 0x01)

    fun buildEmbeddedPmlCleanPayload(levelValue: Int, jobName: String = "PrintMe"): ByteArray {
        require(levelValue > 0) { "levelValue must be positive: $levelValue" }
        val valBytes = encodePositiveIntBytes(levelValue)
        val pmlBody = ByteArrayOutputStream(16 + valBytes.size)
        pmlBody.write("PML ".toByteArray(Charsets.US_ASCII))
        pmlBody.write(SET_REQUEST)
        pmlBody.write(TYPE_OBJECT_IDENTIFIER)
        pmlBody.write(OID_CLEAN.size)
        pmlBody.write(OID_CLEAN)
        pmlBody.write(TYPE_ENUMERATION)
        pmlBody.write(valBytes.size)
        pmlBody.write(valBytes)
        val bodyBytes = pmlBody.toByteArray()

        val safeName = sanitizeJobName(jobName)
        val out = ByteArrayOutputStream(128 + bodyBytes.size)
        out.write(RESET)
        out.write(UEL)
        out.write("@PJL JOB NAME=\"$safeName\"\n".toByteArray(Charsets.US_ASCII))
        out.write("@PJL ENTER LANGUAGE=PCL3GUI\n".toByteArray(Charsets.US_ASCII))
        out.write(RESET)
        out.write("\u001B&b${bodyBytes.size}W".toByteArray(Charsets.US_ASCII))
        out.write(bodyBytes)
        out.write(RESET)
        out.write("@PJL EOJ\n".toByteArray(Charsets.US_ASCII))
        out.write(RESET)
        out.write(UEL)
        return out.toByteArray()
    }

    private fun encodePositiveIntBytes(value: Int): ByteArray {
        val raw = byteArrayOf(
            ((value ushr 24) and 0xFF).toByte(),
            ((value ushr 16) and 0xFF).toByte(),
            ((value ushr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte(),
        )
        var start = 0
        while (start < raw.size - 1 && raw[start] == 0.toByte()) {
            start++
        }
        return raw.copyOfRange(start, raw.size)
    }

    internal fun sanitizeJobName(jobName: String): String {
        val cleaned = jobName.replace(Regex("[\\r\\n\"\\\\]"), " ").trim()
        return if (cleaned.isEmpty()) "PrintMe" else cleaned.take(64)
    }
}

/**
 * HP PCL3GUI2 Mode 10 (Bert) 24-bit RGB pixel-delta / RLE / literal compressor.
 *
 * Matches HPLIP `Mode10::Process` byte-for-byte with 24-bit `0x00RRGGBB & K_WHITE` pixels
 * (LSB of Blue cleared so 2-byte `ShortDelta` `db >> 1` and 3-byte `pix >>> 1` are lossless).
 */
internal object Pcl3Mode10 {
    const val K_WHITE = 0x00FFFFFE

    private const val E_LITERAL = 0x00
    private const val E_RLE = 0x80

    private const val EE_NEW_PIXEL = 0x00
    private const val EE_W_PIXEL = 0x20
    private const val EE_NE_PIXEL = 0x40
    private const val EE_CACHED_COLOR = 0x60

    fun shortDelta(curPixel: Int, seedPixel: Int): Int {
        val dr = ((curPixel ushr 16) and 0xFF) - ((seedPixel ushr 16) and 0xFF)
        val dg = ((curPixel ushr 8) and 0xFF) - ((seedPixel ushr 8) and 0xFF)
        val db = (curPixel and 0xFF) - (seedPixel and 0xFF)
        return if (dr in -16..15 && dg in -16..15 && db in -32..30) {
            ((dr shl 10) and 0x7C00) or ((dg shl 5) and 0x03E0) or ((db shr 1) and 0x001F) or 0x8000
        } else {
            0
        }
    }

    fun compressRow(curRow: IntArray, seedRow: IntArray, width: Int, outBuf: ByteArray): Int {
        if (width <= 0) return 0
        if (width == 1) {
            val c = curRow[0] and K_WHITE
            val s = seedRow[0] and K_WHITE
            if (c == s) return 0
            var pos = 0
            outBuf[pos++] = (E_LITERAL or EE_NEW_PIXEL).toByte()
            pos = writePixel(c, s, outBuf, pos)
            return pos
        }

        val lastPixel = width - 1
        val realLastPixel = curRow[lastPixel]
        var newLastPixel = realLastPixel
        while (curRow[lastPixel - 1] == newLastPixel || seedRow[lastPixel] == newLastPixel) {
            newLastPixel = (newLastPixel + 0x100) and K_WHITE
        }
        curRow[lastPixel] = newLastPixel

        var outPos = 0
        try {
            var curPixel = 0
            var cachedColor = K_WHITE

            while (curPixel <= lastPixel) {
                val copyStart = curPixel
                while (seedRow[curPixel] == curRow[curPixel]) {
                    curPixel++
                }
                val seedRowPixelCopyCount = curPixel - copyStart

                if (curPixel == lastPixel) {
                    curRow[lastPixel] = realLastPixel
                    if (seedRow[curPixel] == realLastPixel) {
                        break
                    }
                    val cmd = E_LITERAL or EE_NEW_PIXEL or (minOf(3, seedRowPixelCopyCount) shl 3)
                    outBuf[outPos++] = cmd.toByte()
                    if (seedRowPixelCopyCount >= 3) {
                        outPos = writeVliConsecutive(seedRowPixelCopyCount - 3, outBuf, outPos)
                    }
                    outPos = writePixel(realLastPixel, seedRow[curPixel], outBuf, outPos)
                    curPixel++
                    continue
                }

                val rleStart = curPixel
                val rleColor = curRow[curPixel]
                curPixel++
                while (rleColor == curRow[curPixel]) {
                    curPixel++
                }
                curPixel--
                var replacementCount = curPixel - rleStart

                var cmdByte: Int
                val pixelSource: Int
                if (replacementCount > 0) {
                    curPixel++
                    replacementCount++

                    if (curPixel == lastPixel && realLastPixel == rleColor) {
                        curRow[lastPixel] = realLastPixel
                        replacementCount++
                        curPixel++
                    }

                    val runStart = curPixel - replacementCount
                    pixelSource = when {
                        cachedColor == rleColor -> EE_CACHED_COLOR
                        seedRow[runStart + 1] == rleColor -> EE_NE_PIXEL
                        runStart > 0 && curRow[runStart - 1] == rleColor -> EE_W_PIXEL
                        else -> {
                            cachedColor = rleColor
                            EE_NEW_PIXEL
                        }
                    }
                    cmdByte = E_RLE
                } else {
                    val tempPixel = curRow[curPixel]
                    cmdByte = E_LITERAL
                    pixelSource = when {
                        cachedColor == tempPixel -> EE_CACHED_COLOR
                        seedRow[curPixel + 1] == tempPixel -> EE_NE_PIXEL
                        curPixel > 0 && curRow[curPixel - 1] == tempPixel -> EE_W_PIXEL
                        else -> {
                            cachedColor = tempPixel
                            EE_NEW_PIXEL
                        }
                    }

                    val litStart = curPixel
                    var nextPixel = curRow[curPixel + 1]
                    while (true) {
                        if (++curPixel == lastPixel) {
                            curRow[lastPixel] = realLastPixel
                            curPixel++
                            break
                        }
                        val cachePixel = nextPixel
                        nextPixel = curRow[curPixel + 1]
                        if (cachePixel == nextPixel || cachePixel == seedRow[curPixel]) {
                            break
                        }
                    }
                    replacementCount = curPixel - litStart
                }

                if (cmdByte == E_LITERAL) {
                    val normCount = replacementCount - 1
                    cmdByte = cmdByte or pixelSource or (minOf(3, seedRowPixelCopyCount) shl 3) or minOf(7, normCount)
                    outBuf[outPos++] = cmdByte.toByte()

                    if (seedRowPixelCopyCount >= 3) {
                        outPos = writeVliConsecutive(seedRowPixelCopyCount - 3, outBuf, outPos)
                    }

                    val totalReplacementCount = replacementCount
                    val runStart = curPixel - totalReplacementCount
                    var upwardPixelCount = if (pixelSource == EE_NEW_PIXEL) 1 else 2

                    while (upwardPixelCount <= totalReplacementCount) {
                        val col = runStart + upwardPixelCount - 1
                        outPos = writePixel(curRow[col], seedRow[col], outBuf, outPos)
                        if (upwardPixelCount >= 8 && (upwardPixelCount - 8) % 255 == 0) {
                            outBuf[outPos++] = minOf(255, totalReplacementCount - upwardPixelCount).toByte()
                        }
                        upwardPixelCount++
                    }
                } else {
                    val normCount = replacementCount - 2
                    cmdByte = cmdByte or pixelSource or (minOf(3, seedRowPixelCopyCount) shl 3) or minOf(7, normCount)
                    outBuf[outPos++] = cmdByte.toByte()

                    if (seedRowPixelCopyCount >= 3) {
                        outPos = writeVliConsecutive(seedRowPixelCopyCount - 3, outBuf, outPos)
                    }

                    if (pixelSource == EE_NEW_PIXEL) {
                        val runStart = curPixel - replacementCount
                        outPos = writePixel(curRow[runStart], seedRow[runStart], outBuf, outPos)
                    }

                    if (normCount >= 7) {
                        outPos = writeVliConsecutive(normCount - 7, outBuf, outPos)
                    }
                }
            }
        } finally {
            curRow[lastPixel] = realLastPixel
        }
        return outPos
    }

    private fun writePixel(curPixel: Int, seedPixel: Int, outBuf: ByteArray, pos: Int): Int {
        var p = pos
        val delta = shortDelta(curPixel, seedPixel)
        if (delta != 0) {
            outBuf[p++] = (delta ushr 8).toByte()
            outBuf[p++] = (delta and 0xFF).toByte()
        } else {
            val uncompressed = curPixel ushr 1
            outBuf[p++] = ((uncompressed ushr 16) and 0xFF).toByte()
            outBuf[p++] = ((uncompressed ushr 8) and 0xFF).toByte()
            outBuf[p++] = (uncompressed and 0xFF).toByte()
        }
        return p
    }

    private fun writeVliConsecutive(value: Int, outBuf: ByteArray, pos: Int): Int {
        var n = value
        var p = pos
        do {
            val chunk = minOf(n, 255)
            outBuf[p++] = chunk.toByte()
            if (n == 255) {
                outBuf[p++] = 0
            }
            n -= chunk
        } while (n > 0)
        return p
    }
}

/**
 * Streaming HP PCL3GUI2 (`P15_CISS` / `Pyramid15`) raster encoder for HP Ink Tank 315,
 * HP Ink Tank 310/410/110 series, HP Smart Tank 500/510/530/610, and HP DeskJet GT 5810/5820.
 *
 * Uses native 600 DPI sRGB Mode 10 (Bert) compression (`ESC *g12W` CRD format 6),
 * `ESC *b{n}Y` blank-row skipping (with seed row reset), `ESC *b{n}W` raster rows,
 * and `GrayscaleSeq` K-Only (`0x02`) when monochrome is selected.
 */
class HpPcl3Gui2Encoder(
    private val out: OutputStream,
    private val paperSize: PaperSize,
    private val printMode: PrintMode,
    private val jobName: String = "PrintMe",
) : PageRasterEncoder {

    private data class PaperSpec(
        val pclPaperId: Int,
        val printableWidthPx: Int,
        val printableHeightPx: Int,
        val mediaType: Int,
        val mediaSubtype: Int,
    )

    private val spec: PaperSpec = when (paperSize) {
        PaperSize.A4 -> PaperSpec(
            pclPaperId = 26,
            printableWidthPx = 4822,
            printableHeightPx = 6874,
            mediaType = 0,
            mediaSubtype = 1084,
        )
        PaperSize.LETTER -> PaperSpec(
            pclPaperId = 2,
            printableWidthPx = 4960,
            printableHeightPx = 6460,
            mediaType = 0,
            mediaSubtype = 1084,
        )
        PaperSize.PHOTO_4X6 -> PaperSpec(
            pclPaperId = 74,
            printableWidthPx = 2260,
            printableHeightPx = 3460,
            mediaType = 5,
            mediaSubtype = 1069,
        )
    }

    val printQuality: Int = if (printMode.dpi < 600) 0 else 1
    val isColor: Boolean = printMode.isColor

    override val dpi: Int = 600
    override val printableWidthPx: Int = spec.printableWidthPx
    override val printableHeightPx: Int = spec.printableHeightPx

    private val curRow = IntArray(printableWidthPx)
    private val seedRow = IntArray(printableWidthPx) { Pcl3Mode10.K_WHITE }
    private val compBuf = ByteArray(printableWidthPx * 4 + 64)

    private var pendingBlankLines = 0
    private var rowsDone = 0
    private var inPage = false
    private var hasDataSent = false

    override fun startJob() {
        pendingBlankLines = 0
        rowsDone = 0
        inPage = false
        hasDataSent = false
        seedRow.fill(Pcl3Mode10.K_WHITE)

        val safeName = HpPcl3Gui2Commands.sanitizeJobName(jobName)
        val header = ByteArrayOutputStream(160)
        header.write(HpPcl3Gui2Commands.RESET)
        header.write(HpPcl3Gui2Commands.UEL)
        header.write("@PJL SET STRINGCODESET=UTF8\n".toByteArray(Charsets.US_ASCII))
        header.write("@PJL JOBNAME=\"$safeName\"\n".toByteArray(Charsets.US_ASCII))
        header.write("@PJL SET JOBNAME=\"$safeName\"\n".toByteArray(Charsets.US_ASCII))
        header.write("@PJL ENTER LANGUAGE=PCL3GUI\n".toByteArray(Charsets.US_ASCII))
        out.write(header.toByteArray())
    }

    override fun beginPage() {
        if (inPage) {
            endPage()
        }
        pendingBlankLines = 0
        rowsDone = 0
        hasDataSent = false
        inPage = true
        seedRow.fill(Pcl3Mode10.K_WHITE)

        val pageHeader = ByteArrayOutputStream(128)
        pageHeader.write(
            "\u001B&l1H\u001B&l${spec.mediaType}M\u001B&l${spec.pclPaperId}A\u001B*o${printQuality}M"
                .toByteArray(Charsets.US_ASCII),
        )
        // MediaSubtypeSeq: ESC *o5W 0x0D 0x03 0x00 <subtypeHi> <subtypeLo>
        pageHeader.write(
            byteArrayOf(
                0x1B, '*'.code.toByte(), 'o'.code.toByte(), '5'.code.toByte(), 'W'.code.toByte(),
                0x0D, 0x03, 0x00,
                ((spec.mediaSubtype ushr 8) and 0xFF).toByte(),
                (spec.mediaSubtype and 0xFF).toByte(),
            ),
        )
        // CRD (Format 6, sRGB, 600x600 DPI, Compression 10 / Mode 10, 1 component, 32-bit padded RGB)
        pageHeader.write(CRD_SEQUENCE_COLOR)
        if (!isColor) {
            // GrayscaleSeq K-Only (cupsRowStep = 2)
            pageHeader.write(GRAYSCALE_K_ONLY_SEQ)
        }
        pageHeader.write(
            "\u001B&u600D\u001B*t600R\u001B*r${printableWidthPx}S\u001B&l-2H\u001B*r1A\u001B*p0Y"
                .toByteArray(Charsets.US_ASCII),
        )
        out.write(pageHeader.toByteArray())
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || rowsDone >= printableHeightPx) return
        require(offset >= 0) { "offset must be non-negative: $offset" }

        val srcCount = minOf(width, printableWidthPx, argb.size - offset).coerceAtLeast(0)
        var allWhite = true

        var x = 0
        while (x < srcCount) {
            val px = argb[offset + x]
            val a = (px ushr 24) and 0xFF
            var r = (px ushr 16) and 0xFF
            var g = (px ushr 8) and 0xFF
            var b = px and 0xFF

            if (a < 255) {
                if (a == 0) {
                    r = 255
                    g = 255
                    b = 255
                } else {
                    val invA = 255 - a
                    r = (r * a + 255 * invA) / 255
                    g = (g * a + 255 * invA) / 255
                    b = (b * a + 255 * invA) / 255
                }
            }

            if (!isColor) {
                val lum = (77 * r + 150 * g + 29 * b + 128) ushr 8
                r = lum
                g = lum
                b = lum
            }

            val masked = ((r shl 16) or (g shl 8) or b) and Pcl3Mode10.K_WHITE
            curRow[x] = masked
            if (masked != Pcl3Mode10.K_WHITE) {
                allWhite = false
            }
            x++
        }
        while (x < printableWidthPx) {
            curRow[x] = Pcl3Mode10.K_WHITE
            x++
        }

        if (allWhite) {
            pendingBlankLines++
            rowsDone++
            return
        }

        if (pendingBlankLines > 0) {
            seedRow.fill(Pcl3Mode10.K_WHITE)
            out.write("\u001B*b${pendingBlankLines}Y".toByteArray(Charsets.US_ASCII))
            pendingBlankLines = 0
        }

        val compLen = Pcl3Mode10.compressRow(curRow, seedRow, printableWidthPx, compBuf)
        System.arraycopy(curRow, 0, seedRow, 0, printableWidthPx)
        out.write("\u001B*b${compLen}W".toByteArray(Charsets.US_ASCII))
        if (compLen > 0) {
            out.write(compBuf, 0, compLen)
        }
        hasDataSent = true
        rowsDone++
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val remaining = (printableHeightPx - rowsDone).coerceAtLeast(0)
        val add = minOf(count, remaining)
        pendingBlankLines += add
        rowsDone += add
    }

    override fun endPage() {
        if (!inPage) return
        if (!hasDataSent && pendingBlankLines > 0) {
            out.write("\u001B*b0W".toByteArray(Charsets.US_ASCII))
        }
        out.write(FORM_FEED_SEQ)
        out.flush()
        inPage = false
        pendingBlankLines = 0
        rowsDone = 0
        hasDataSent = false
        seedRow.fill(Pcl3Mode10.K_WHITE)
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        out.write(HpPcl3Gui2Commands.RESET)
        out.write(HpPcl3Gui2Commands.UEL)
        out.flush()
    }

    companion object {
        private val CRD_SEQUENCE_COLOR = byteArrayOf(
            0x1B, '*'.code.toByte(), 'g'.code.toByte(), '1'.code.toByte(), '2'.code.toByte(), 'W'.code.toByte(),
            0x06, 0x07, 0x00, 0x01,
            0x02, 0x58, 0x02, 0x58,
            0x0A, 0x01, 0x20, 0x01,
        )
        private val GRAYSCALE_K_ONLY_SEQ = byteArrayOf(
            0x1B, '*'.code.toByte(), 'o'.code.toByte(), '5'.code.toByte(), 'W'.code.toByte(),
            0x0B, 0x01, 0x00, 0x00, 0x02,
        )
        private val FORM_FEED_SEQ = byteArrayOf(
            0x1B, '*'.code.toByte(), 'r'.code.toByte(), 'C'.code.toByte(), 0x0C,
        )
    }
}
