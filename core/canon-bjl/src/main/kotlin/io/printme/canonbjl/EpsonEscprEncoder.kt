// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Calendar

data class EpsonTimestamp(
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int,
    val minute: Int,
    val second: Int,
) {
    companion object {
        fun now(): EpsonTimestamp {
            val cal = Calendar.getInstance()
            return EpsonTimestamp(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH),
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                second = cal.get(Calendar.SECOND),
            )
        }
    }
}

data class EpsonPaperGeometry(
    val paperWidthPx: Int,
    val paperHeightPx: Int,
    val topMarginPx: Int,
    val leftMarginPx: Int,
    val printableWidthPx: Int,
    val printableHeightPx: Int,
)

/**
 * Streaming Seiko Epson ESC/P-R raster encoder for EcoTank printers such as
 * L3210 / L3200 / L3250 / L3260 / L3110 / L3150 / L1210 / L5290.
 *
 * Implements the open-source ESC/P-R wire format (`ExitPacketMode`, `ESC @`,
 * `REMOTE1` job header, `ESC ( R ESCPR`, `setq`, `setj`, `sttp`, `setn`,
 * white-row skipping with PackBits-style RGB3 `dsnd`, `endp`, `endj`, and `JE`)
 * at 360 DPI input resolution matching Seiko Epson's GPL `epson-escpr` reference.
 */
class EpsonEscprEncoder(
    private val out: OutputStream,
    val paperSize: PaperSize = PaperSize.A4,
    val printMode: PrintMode = PrintMode.STANDARD_600_COLOR,
    val quietMode: Boolean = false,
    val totalPagesHint: Int = 0,
    val qualityOverride: Int? = null,
    val mediaTypeOverride: Int? = null,
    private val timestamp: EpsonTimestamp = EpsonTimestamp.now(),
) : PageRasterEncoder {

    private val geom: EpsonPaperGeometry = geometryFor360(paperSize)

    override val dpi: Int = 360
    override val printableWidthPx: Int = geom.printableWidthPx
    override val printableHeightPx: Int = geom.printableHeightPx

    private val rgbRow = ByteArray(printableWidthPx * 3)
    private val rleBuf = ByteArray(printableWidthPx * 3 + 16)
    private val headerScratch = ByteArray(64)

    private var pageOpen = false
    private var currentY = 0
    private var completedPages = 0

    override fun startJob() {
        val mediaType = mediaTypeOverride ?: defaultMediaType(paperSize, printMode)
        val quality = qualityOverride ?: if (printMode.dpi >= 600) QUALITY_HIGH else QUALITY_NORMAL
        val colorMode = if (printMode.isColor) COLOR_MODE_COLOR else COLOR_MODE_MONO

        val header = ByteArrayOutputStream(256)
        header.write(EXIT_PACKET_MODE)
        header.write(INIT_PRINTER)
        header.write(ENTER_REMOTE_MODE)
        writeRemoteTi(header, timestamp)
        header.write(REMOTE_JS)
        header.write(REMOTE_JH)
        header.write(REMOTE_HD)
        header.write(REMOTE_PP_AUTO)
        if (quietMode) {
            header.write(REMOTE_QM1_ON)
            header.write(REMOTE_QM2_ON)
        }
        header.write(EXIT_REMOTE_MODE)
        header.write(ESCPR_MODE)

        // setq (19 bytes)
        header.write(0x1B)
        header.write('q'.code)
        writeLe32(header, 9)
        header.write(CMD_SETQ)
        header.write(mediaType and 0xFF)
        header.write(quality and 0xFF)
        header.write(colorMode and 0xFF)
        header.write(0x00) // brightness
        header.write(0x00) // contrast
        header.write(0x00) // saturation
        header.write(0x00) // EPS_CP_FULLCOLOR
        header.write(0x00) // palette size high
        header.write(0x00) // palette size low

        // setj (32 bytes)
        header.write(0x1B)
        header.write('j'.code)
        writeLe32(header, 22)
        header.write(CMD_SETJ)
        writeBe32(header, geom.paperWidthPx)
        writeBe32(header, geom.paperHeightPx)
        writeBe16(header, geom.topMarginPx)
        writeBe16(header, geom.leftMarginPx)
        writeBe32(header, geom.printableWidthPx)
        writeBe32(header, geom.printableHeightPx)
        header.write(0x00) // 360x360 input resolution
        header.write(0x00) // bi-directional print direction

        out.write(header.toByteArray())
        out.flush()
    }

    override fun beginPage() {
        if (pageOpen) {
            endPage()
        }
        currentY = 0
        pageOpen = true

        val setnVal = if (totalPagesHint <= 1) {
            0
        } else {
            (totalPagesHint - completedPages).coerceIn(0, 99)
        }

        val buf = ByteArray(21)
        // sttp (10 bytes): 1B 'p' 00 00 00 00 "sttp"
        buf[0] = 0x1B
        buf[1] = 'p'.code.toByte()
        buf[2] = 0x00
        buf[3] = 0x00
        buf[4] = 0x00
        buf[5] = 0x00
        buf[6] = 's'.code.toByte()
        buf[7] = 't'.code.toByte()
        buf[8] = 't'.code.toByte()
        buf[9] = 'p'.code.toByte()

        // setn (11 bytes): 1B 'p' 01 00 00 00 "setn" <val>
        buf[10] = 0x1B
        buf[11] = 'p'.code.toByte()
        buf[12] = 0x01
        buf[13] = 0x00
        buf[14] = 0x00
        buf[15] = 0x00
        buf[16] = 's'.code.toByte()
        buf[17] = 'e'.code.toByte()
        buf[18] = 't'.code.toByte()
        buf[19] = 'n'.code.toByte()
        buf[20] = setnVal.toByte()

        out.write(buf)
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!pageOpen || currentY >= printableHeightPx) return
        val y = currentY
        currentY++

        val copyWidth = minOf(width, printableWidthPx, argb.size - offset).coerceAtLeast(0)
        val isColor = printMode.isColor
        var allWhite = true
        var dst = 0

        for (x in 0 until copyWidth) {
            val px = argb[offset + x]
            val a = (px ushr 24) and 0xFF
            var r = (px ushr 16) and 0xFF
            var g = (px ushr 8) and 0xFF
            var b = px and 0xFF
            if (a != 255) {
                val invA = 255 - a
                r = (r * a + 255 * invA) / 255
                g = (g * a + 255 * invA) / 255
                b = (b * a + 255 * invA) / 255
            }
            if (isColor) {
                if (r != 255 || g != 255 || b != 255) {
                    allWhite = false
                }
                rgbRow[dst] = r.toByte()
                rgbRow[dst + 1] = g.toByte()
                rgbRow[dst + 2] = b.toByte()
            } else {
                val lum = (77 * r + 150 * g + 29 * b) shr 8
                if (lum != 255) {
                    allWhite = false
                }
                val lumByte = lum.toByte()
                rgbRow[dst] = lumByte
                rgbRow[dst + 1] = lumByte
                rgbRow[dst + 2] = lumByte
            }
            dst += 3
        }

        val totalRgbBytes = printableWidthPx * 3
        if (allWhite) {
            return
        }
        while (dst < totalRgbBytes) {
            rgbRow[dst++] = 0xFF.toByte()
        }

        val compLen = encodePackBitsRgb3(rgbRow, printableWidthPx, rleBuf)
        val useRle = compLen > 0
        val payload = if (useRle) rleBuf else rgbRow
        val payloadLen = if (useRle) compLen else totalRgbBytes
        val paramSize = 7 + payloadLen

        // dsnd header (17 bytes): 1B 'd' LE32(paramSize) "dsnd" BE16(xOffset) BE16(yOffset) compMode BE16(payloadLen)
        headerScratch[0] = 0x1B
        headerScratch[1] = 'd'.code.toByte()
        headerScratch[2] = (paramSize and 0xFF).toByte()
        headerScratch[3] = ((paramSize ushr 8) and 0xFF).toByte()
        headerScratch[4] = ((paramSize ushr 16) and 0xFF).toByte()
        headerScratch[5] = ((paramSize ushr 24) and 0xFF).toByte()
        headerScratch[6] = 'd'.code.toByte()
        headerScratch[7] = 's'.code.toByte()
        headerScratch[8] = 'n'.code.toByte()
        headerScratch[9] = 'd'.code.toByte()
        headerScratch[10] = 0x00 // xOffset high
        headerScratch[11] = 0x00 // xOffset low
        headerScratch[12] = ((y ushr 8) and 0xFF).toByte()
        headerScratch[13] = (y and 0xFF).toByte()
        headerScratch[14] = if (useRle) 0x01 else 0x00
        headerScratch[15] = ((payloadLen ushr 8) and 0xFF).toByte()
        headerScratch[16] = (payloadLen and 0xFF).toByte()

        out.write(headerScratch, 0, 17)
        out.write(payload, 0, payloadLen)
    }

    override fun addBlankLines(count: Int) {
        if (!pageOpen || count <= 0) return
        currentY = (currentY + count).coerceAtMost(printableHeightPx)
    }

    override fun endPage() {
        if (!pageOpen) return
        out.write(END_PAGE)
        pageOpen = false
        completedPages++
        out.flush()
    }

    override fun endJob() {
        if (pageOpen) {
            endPage()
        }
        val trailer = ByteArrayOutputStream(36)
        trailer.write(END_JOB)
        trailer.write(INIT_PRINTER)
        trailer.write(ENTER_REMOTE_MODE)
        trailer.write(REMOTE_JE)
        trailer.write(EXIT_REMOTE_MODE)
        out.write(trailer.toByteArray())
        out.flush()
    }

    companion object {
        const val MEDIA_PLAIN = 0x00
        const val MEDIA_PGPHOTO = 0x0B

        const val QUALITY_DRAFT = 0x00
        const val QUALITY_NORMAL = 0x01
        const val QUALITY_HIGH = 0x02

        const val COLOR_MODE_COLOR = 0x00
        const val COLOR_MODE_MONO = 0x01

        val EXIT_PACKET_MODE: ByteArray = byteArrayOf(
            0x00, 0x00, 0x00, 0x1B, 0x01,
            '@'.code.toByte(), 'E'.code.toByte(), 'J'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(),
            '1'.code.toByte(), '2'.code.toByte(), '8'.code.toByte(), '4'.code.toByte(), '.'.code.toByte(),
            '4'.code.toByte(), 0x0A,
            '@'.code.toByte(), 'E'.code.toByte(), 'J'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(),
            ' '.code.toByte(), ' '.code.toByte(), ' '.code.toByte(), ' '.code.toByte(), 0x0A,
        )

        val INIT_PRINTER: ByteArray = byteArrayOf(0x1B, 0x40)

        val ENTER_REMOTE_MODE: ByteArray = byteArrayOf(
            0x1B, '('.code.toByte(), 'R'.code.toByte(), 0x08, 0x00, 0x00,
            'R'.code.toByte(), 'E'.code.toByte(), 'M'.code.toByte(), 'O'.code.toByte(),
            'T'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte(),
        )

        val EXIT_REMOTE_MODE: ByteArray = byteArrayOf(0x1B, 0x00, 0x00, 0x00)

        val REMOTE_JS: ByteArray = byteArrayOf(
            'J'.code.toByte(), 'S'.code.toByte(), 0x04, 0x00, 0x00, 0x00, 0x00, 0x00,
        )

        val REMOTE_JH: ByteArray = byteArrayOf(
            'J'.code.toByte(), 'H'.code.toByte(), 0x0E, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00,
            'E'.code.toByte(), 'S'.code.toByte(), 'C'.code.toByte(), 'P'.code.toByte(),
            'R'.code.toByte(), 'L'.code.toByte(), 'i'.code.toByte(), 'b'.code.toByte(),
        )

        val REMOTE_HD: ByteArray = byteArrayOf(
            'H'.code.toByte(), 'D'.code.toByte(), 0x03, 0x00, 0x00, 0x03, 0x04,
        )

        val REMOTE_PP_AUTO: ByteArray = byteArrayOf(
            'P'.code.toByte(), 'P'.code.toByte(), 0x03, 0x00, 0x00, 0x01, 0xFF.toByte(),
        )

        val REMOTE_QM1_ON: ByteArray = byteArrayOf(
            'U'.code.toByte(), 'S'.code.toByte(), 0x03, 0x00, 0x00, 0x05, 0x01,
        )

        val REMOTE_QM2_ON: ByteArray = byteArrayOf(
            'U'.code.toByte(), 'S'.code.toByte(), 0x03, 0x00, 0x00, 0x08, 0x01,
        )

        val REMOTE_JE: ByteArray = byteArrayOf(
            'J'.code.toByte(), 'E'.code.toByte(), 0x01, 0x00, 0x00,
        )

        val ESCPR_MODE: ByteArray = byteArrayOf(
            0x1B, '('.code.toByte(), 'R'.code.toByte(), 0x06, 0x00, 0x00,
            'E'.code.toByte(), 'S'.code.toByte(), 'C'.code.toByte(), 'P'.code.toByte(), 'R'.code.toByte(),
        )

        private val CMD_SETQ = byteArrayOf('s'.code.toByte(), 'e'.code.toByte(), 't'.code.toByte(), 'q'.code.toByte())
        private val CMD_SETJ = byteArrayOf('s'.code.toByte(), 'e'.code.toByte(), 't'.code.toByte(), 'j'.code.toByte())

        val END_PAGE: ByteArray = byteArrayOf(
            0x1B, 'p'.code.toByte(), 0x01, 0x00, 0x00, 0x00,
            'e'.code.toByte(), 'n'.code.toByte(), 'd'.code.toByte(), 'p'.code.toByte(),
            0x00,
        )

        val END_JOB: ByteArray = byteArrayOf(
            0x1B, 'j'.code.toByte(), 0x00, 0x00, 0x00, 0x00,
            'e'.code.toByte(), 'n'.code.toByte(), 'd'.code.toByte(), 'j'.code.toByte(),
        )

        fun geometryFor360(paperSize: PaperSize): EpsonPaperGeometry = when (paperSize) {
            PaperSize.A4 -> EpsonPaperGeometry(
                paperWidthPx = 2976,
                paperHeightPx = 4209,
                topMarginPx = 42,
                leftMarginPx = 42,
                printableWidthPx = 2892,
                printableHeightPx = 4125,
            )
            PaperSize.LETTER -> EpsonPaperGeometry(
                paperWidthPx = 3060,
                paperHeightPx = 3960,
                topMarginPx = 42,
                leftMarginPx = 42,
                printableWidthPx = 2976,
                printableHeightPx = 3876,
            )
            PaperSize.PHOTO_4X6 -> EpsonPaperGeometry(
                paperWidthPx = 1440,
                paperHeightPx = 2160,
                topMarginPx = 42,
                leftMarginPx = 42,
                printableWidthPx = 1356,
                printableHeightPx = 2076,
            )
        }

        fun defaultMediaType(paperSize: PaperSize, printMode: PrintMode): Int =
            if (paperSize == PaperSize.PHOTO_4X6 && printMode.isColor && printMode.dpi >= 600) {
                MEDIA_PGPHOTO
            } else {
                MEDIA_PLAIN
            }

        internal fun writeRemoteTi(out: ByteArrayOutputStream, ts: EpsonTimestamp) {
            out.write('T'.code)
            out.write('I'.code)
            out.write(0x08)
            out.write(0x00)
            out.write(0x00)
            out.write((ts.year ushr 8) and 0xFF)
            out.write(ts.year and 0xFF)
            out.write(ts.month and 0xFF)
            out.write(ts.day and 0xFF)
            out.write(ts.hour and 0xFF)
            out.write(ts.minute and 0xFF)
            out.write(ts.second and 0xFF)
        }

        /**
         * Encodes [pixelCount] 3-byte RGB pixels from [src] into [dst].
         * Returns the encoded byte length, or -1 if RLE would exceed `pixelCount * 3`
         * (caller should then send uncompressed raw RGB).
         */
        fun encodePackBitsRgb3(src: ByteArray, pixelCount: Int, dst: ByteArray): Int {
            val rawBytes = pixelCount * 3
            var srcPx = 0
            var dstIdx = 0

            while (srcPx < pixelCount) {
                val p0 = srcPx * 3
                if (srcPx + 1 < pixelCount && pixelsEqual(src, p0, p0 + 3)) {
                    var repCnt = 2
                    while (srcPx + repCnt < pixelCount &&
                        repCnt < 0x81 &&
                        pixelsEqual(src, p0 + (repCnt - 1) * 3, p0 + repCnt * 3)
                    ) {
                        repCnt++
                    }
                    if (dstIdx + 4 > rawBytes) {
                        return -1
                    }
                    dst[dstIdx++] = (257 - repCnt).toByte()
                    dst[dstIdx++] = src[p0]
                    dst[dstIdx++] = src[p0 + 1]
                    dst[dstIdx++] = src[p0 + 2]
                    srcPx += repCnt
                } else {
                    var litCnt = 1
                    while (srcPx + litCnt + 1 < pixelCount &&
                        litCnt < 0x80 &&
                        !pixelsEqual(src, (srcPx + litCnt) * 3, (srcPx + litCnt + 1) * 3)
                    ) {
                        litCnt++
                    }
                    val copyLen = litCnt * 3
                    if (dstIdx + 1 + copyLen > rawBytes) {
                        return -1
                    }
                    dst[dstIdx++] = (litCnt - 1).toByte()
                    System.arraycopy(src, p0, dst, dstIdx, copyLen)
                    dstIdx += copyLen
                    srcPx += litCnt
                }
            }
            return dstIdx
        }

        private fun pixelsEqual(buf: ByteArray, aOff: Int, bOff: Int): Boolean =
            buf[aOff] == buf[bOff] &&
                buf[aOff + 1] == buf[bOff + 1] &&
                buf[aOff + 2] == buf[bOff + 2]

        private fun writeBe16(out: ByteArrayOutputStream, v: Int) {
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }

        private fun writeBe32(out: ByteArrayOutputStream, v: Int) {
            out.write((v ushr 24) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write(v and 0xFF)
        }

        private fun writeLe32(out: ByteArrayOutputStream, v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
    }
}
