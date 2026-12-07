// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HpPaperGeometry(
    val dmPaper: Int,
    val videoX: Int,
    val videoY: Int,
    val rasterX: Int,
    val jbigXd: Int,
)

/**
 * Streaming Zenographics ZjStream (`-z2 -P -L0`) encoder for HP LaserJet Pro M12a / M12w /
 * P1102 / P1102w / P1566 / P1606dn.
 *
 * Outputs exact HP Pro PJL framing, big-endian ZJ_HEADER/ZJ_ITEM_UINT32 records,
 * `1200x600` (`ResX=600, ResY=600, Bpp=2`, `MX=0`) JBIG1 stripes, and 65536-byte
 * `ZJT_JBIG_BID` chunks with `ExtraPad = 16` 4-byte aligned padding on the final chunk.
 */
class HpZjStreamEncoder(
    private val out: OutputStream,
    private val paperSize: PaperSize,
    private val printMode: PrintMode,
    private val jobTimestampProvider: () -> String = { defaultJobTimestamp() },
) : PageRasterEncoder {

    private val geom: HpPaperGeometry = geometryFor(paperSize)
    val isDraft300: Boolean = printMode.dpi < 600
    val econoMode: Boolean = isDraft300

    override val dpi: Int = if (isDraft300) 300 else 600
    override val printableWidthPx: Int = if (isDraft300) geom.videoX / 2 else geom.videoX
    override val printableHeightPx: Int = if (isDraft300) geom.videoY / 2 else geom.videoY

    private val jbigRowBytes = (geom.jbigXd + 7) ushr 3
    private val rowBuf = ByteArray(jbigRowBytes)
    private val bidBuf = ByteArray(BID_CHUNK_SIZE)
    private var bidLen = 0

    private var jbig: Jbig1Encoder? = null
    private var inputRowsDone = 0
    private var ditherRowIndex = 0
    private var inPage = false

    override fun startJob() {
        val ts = jobTimestampProvider()
        val econoStr = if (econoMode) "ON" else "OFF"
        val pjl = buildString {
            append("\u001B%-12345X@PJL JOB\n")
            append("@PJL SET JAMRECOVERY=OFF\n")
            append("@PJL SET DENSITY=3\n")
            append("@PJL SET ECONOMODE=").append(econoStr).append('\n')
            append("@PJL SET RET=MEDIUM\n")
            append("@PJL INFO STATUS\n")
            append("@PJL USTATUS DEVICE = ON\n")
            append("@PJL USTATUS JOB = ON\n")
            append("@PJL USTATUS PAGE = ON\n")
            append("@PJL USTATUS TIMED = 30\n")
            append("@PJL SET JOBATTR=\"JobAttr4=").append(ts).append('"')
        }
        out.write(pjl.toByteArray(Charsets.US_ASCII))
        out.write(0x00)
        out.write("\u001B%-12345X".toByteArray(Charsets.US_ASCII))
        out.write(ZJS_MAGIC)

        // ZJT_START_DOC: 2 items (ZJI_DMCOLLATE=0, ZJI_DMDUPLEX=1)
        writeChunkHeader(type = ZJT_START_DOC, items = 2, payloadLen = 2 * ITEM_SIZE, reserved = 2 * ITEM_SIZE)
        writeUint32Item(ZJI_DMCOLLATE, 0)
        writeUint32Item(ZJI_DMDUPLEX, 1)
    }

    override fun beginPage() {
        val items = if (econoMode) 14 else 13
        val payloadLen = items * ITEM_SIZE
        writeChunkHeader(type = ZJT_START_PAGE, items = items, payloadLen = payloadLen, reserved = payloadLen)
        if (econoMode) {
            writeUint32Item(ZJI_ECONOMODE, 1)
        }
        writeUint32Item(ZJI_VIDEO_X, geom.videoX)
        writeUint32Item(ZJI_VIDEO_Y, geom.videoY)
        writeUint32Item(ZJI_VIDEO_BPP, 2)
        writeUint32Item(ZJI_RASTER_X, geom.rasterX)
        writeUint32Item(ZJI_RASTER_Y, geom.videoY)
        writeUint32Item(ZJI_NBIE, 1)
        writeUint32Item(ZJI_RESOLUTION_X, 600)
        writeUint32Item(ZJI_RESOLUTION_Y, 600)
        writeUint32Item(ZJI_RET, 1)
        writeUint32Item(ZJI_DMDEFAULTSOURCE, 7) // auto
        writeUint32Item(ZJI_DMCOPIES, 1)
        writeUint32Item(ZJI_DMPAPER, geom.dmPaper)
        writeUint32Item(ZJI_DMMEDIATYPE, 1) // standard / plain

        val encoder = Jbig1Encoder(
            widthPx = geom.jbigXd,
            heightPx = geom.videoY,
            linesPerStripe = Jbig1Encoder.DEFAULT_LINES_PER_STRIPE,
            onBytes = ::appendBidBytes,
        )
        jbig = encoder
        bidLen = 0
        inputRowsDone = 0
        ditherRowIndex = 0
        inPage = true

        val bih = encoder.buildBih()
        writeChunkHeader(type = ZJT_JBIG_BIH, items = 0, payloadLen = bih.size, reserved = 0)
        out.write(bih)
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || inputRowsDone >= printableHeightPx) return
        val enc = jbig ?: return
        val srcCount = minOf(width, printableWidthPx, argb.size - offset).coerceAtLeast(0)
        val bayerRow = BAYER_8X8[ditherRowIndex and 7]
        rowBuf.fill(0)

        if (isDraft300) {
            var dstBit = 0
            for (x in 0 until srcCount) {
                val px = argb[offset + x]
                if (px == WHITE_ARGB) {
                    dstBit += 4
                    continue
                }
                if (px == BLACK_ARGB) {
                    setBitsRange(dstBit, 4)
                    dstBit += 4
                    continue
                }
                val darkness = pixelDarkness(px)
                if (darkness > 0) {
                    for (sub in 0 until 4) {
                        val threshold = bayerRow[(dstBit) and 7] * 4 + 2
                        if (darkness >= threshold) {
                            rowBuf[dstBit ushr 3] = (rowBuf[dstBit ushr 3].toInt() or (0x80 ushr (dstBit and 7))).toByte()
                        }
                        dstBit++
                    }
                } else {
                    dstBit += 4
                }
            }
            enc.addRow(rowBuf)
            enc.addRow(rowBuf)
            ditherRowIndex += 2
        } else {
            var dstBit = 0
            for (x in 0 until srcCount) {
                val px = argb[offset + x]
                if (px == WHITE_ARGB) {
                    dstBit += 2
                    continue
                }
                if (px == BLACK_ARGB) {
                    setBitsRange(dstBit, 2)
                    dstBit += 2
                    continue
                }
                val darkness = pixelDarkness(px)
                if (darkness > 0) {
                    val thresh0 = bayerRow[dstBit and 7] * 4 + 2
                    if (darkness >= thresh0) {
                        rowBuf[dstBit ushr 3] = (rowBuf[dstBit ushr 3].toInt() or (0x80 ushr (dstBit and 7))).toByte()
                    }
                    dstBit++
                    val thresh1 = bayerRow[dstBit and 7] * 4 + 2
                    if (darkness >= thresh1) {
                        rowBuf[dstBit ushr 3] = (rowBuf[dstBit ushr 3].toInt() or (0x80 ushr (dstBit and 7))).toByte()
                    }
                    dstBit++
                } else {
                    dstBit += 2
                }
            }
            enc.addRow(rowBuf)
            ditherRowIndex++
        }
        inputRowsDone++
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val enc = jbig ?: return
        val remaining = minOf(count, printableHeightPx - inputRowsDone)
        if (remaining <= 0) return
        rowBuf.fill(0)
        repeat(remaining) {
            if (isDraft300) {
                enc.addRow(rowBuf)
                enc.addRow(rowBuf)
                ditherRowIndex += 2
            } else {
                enc.addRow(rowBuf)
                ditherRowIndex++
            }
            inputRowsDone++
        }
    }

    override fun endPage() {
        if (!inPage) return
        if (inputRowsDone < printableHeightPx) {
            addBlankLines(printableHeightPx - inputRowsDone)
        }
        jbig?.finish()
        flushFinalBid()
        writeChunkHeader(type = ZJT_END_JBIG, items = 0, payloadLen = 0, reserved = 0)
        writeChunkHeader(type = ZJT_END_PAGE, items = 0, payloadLen = 0, reserved = 0)
        out.flush()
        jbig = null
        inPage = false
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        writeChunkHeader(type = ZJT_END_DOC, items = 0, payloadLen = 0, reserved = 0)
        out.write(HpPjlCommands.END_JOB.toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun setBitsRange(startBit: Int, count: Int) {
        var b = startBit
        repeat(count) {
            rowBuf[b ushr 3] = (rowBuf[b ushr 3].toInt() or (0x80 ushr (b and 7))).toByte()
            b++
        }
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

    private fun appendBidBytes(src: ByteArray, off: Int, len: Int) {
        var pos = off
        var rem = len
        while (rem > 0) {
            if (bidLen == BID_CHUNK_SIZE) {
                writeChunkHeader(type = ZJT_JBIG_BID, items = 0, payloadLen = BID_CHUNK_SIZE, reserved = 0)
                out.write(bidBuf, 0, BID_CHUNK_SIZE)
                bidLen = 0
            }
            val space = BID_CHUNK_SIZE - bidLen
            val take = minOf(rem, space)
            System.arraycopy(src, pos, bidBuf, bidLen, take)
            bidLen += take
            pos += take
            rem -= take
        }
    }

    private fun flushFinalBid() {
        val len = bidLen
        val padLen = EXTRA_PAD + ((4 - (len and 3)) and 3)
        writeChunkHeader(type = ZJT_JBIG_BID, items = 0, payloadLen = len + padLen, reserved = 0)
        if (len > 0) {
            out.write(bidBuf, 0, len)
        }
        out.write(ZERO_PAD_BUF, 0, padLen)
        bidLen = 0
    }

    private fun writeChunkHeader(type: Int, items: Int, payloadLen: Int, reserved: Int) {
        val totalSize = HEADER_SIZE + payloadLen
        putBe32(hdrBuf, 0, totalSize)
        putBe32(hdrBuf, 4, type)
        putBe32(hdrBuf, 8, items)
        putBe16(hdrBuf, 12, reserved)
        putBe16(hdrBuf, 14, ZJS_SIGNATURE)
        out.write(hdrBuf, 0, HEADER_SIZE)
    }

    private fun writeUint32Item(item: Int, value: Int) {
        putBe32(itemBuf, 0, ITEM_SIZE)
        putBe16(itemBuf, 4, item)
        itemBuf[6] = ZJIT_UINT32.toByte()
        itemBuf[7] = 0
        putBe32(itemBuf, 8, value)
        out.write(itemBuf, 0, ITEM_SIZE)
    }

    private val hdrBuf = ByteArray(HEADER_SIZE)
    private val itemBuf = ByteArray(ITEM_SIZE)

    companion object {
        private const val HEADER_SIZE = 16
        private const val ITEM_SIZE = 12
        private const val BID_CHUNK_SIZE = 65536
        private const val EXTRA_PAD = 16
        private const val ZJS_SIGNATURE = 0x5A5A
        private const val WHITE_ARGB = -0x1
        private const val BLACK_ARGB = -0x1000000

        private val ZJS_MAGIC = byteArrayOf('J'.code.toByte(), 'Z'.code.toByte(), 'J'.code.toByte(), 'Z'.code.toByte())
        private val ZERO_PAD_BUF = ByteArray(EXTRA_PAD + 4)

        // Chunk types
        private const val ZJT_START_DOC = 0
        private const val ZJT_END_DOC = 1
        private const val ZJT_START_PAGE = 2
        private const val ZJT_END_PAGE = 3
        private const val ZJT_JBIG_BIH = 4
        private const val ZJT_JBIG_BID = 5
        private const val ZJT_END_JBIG = 6

        // Item type
        private const val ZJIT_UINT32 = 1

        // Item IDs
        private const val ZJI_DMCOLLATE = 1
        private const val ZJI_DMDUPLEX = 2
        private const val ZJI_DMPAPER = 3
        private const val ZJI_DMCOPIES = 4
        private const val ZJI_DMDEFAULTSOURCE = 5
        private const val ZJI_DMMEDIATYPE = 6
        private const val ZJI_NBIE = 7
        private const val ZJI_RESOLUTION_X = 8
        private const val ZJI_RESOLUTION_Y = 9
        private const val ZJI_RASTER_X = 12
        private const val ZJI_RASTER_Y = 13
        private const val ZJI_VIDEO_BPP = 16
        private const val ZJI_VIDEO_X = 17
        private const val ZJI_VIDEO_Y = 18
        private const val ZJI_RET = 22
        private const val ZJI_ECONOMODE = 23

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

        fun geometryFor(paperSize: PaperSize): HpPaperGeometry = when (paperSize) {
            PaperSize.A4 -> HpPaperGeometry(
                dmPaper = 9,
                videoX = 4768,
                videoY = 6824,
                rasterX = 9536,
                jbigXd = 9600,
            )
            PaperSize.LETTER -> HpPaperGeometry(
                dmPaper = 1,
                videoX = 4908,
                videoY = 6408,
                rasterX = 9816,
                jbigXd = 9856,
            )
            PaperSize.PHOTO_4X6 -> HpPaperGeometry(
                dmPaper = 70, // A6
                videoX = 2304,
                videoY = 3342,
                rasterX = 4608,
                jbigXd = 4608,
            )
        }

        private fun defaultJobTimestamp(): String =
            SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date())

        private fun putBe16(dst: ByteArray, off: Int, v: Int) {
            dst[off] = ((v ushr 8) and 0xFF).toByte()
            dst[off + 1] = (v and 0xFF).toByte()
        }

        private fun putBe32(dst: ByteArray, off: Int, v: Int) {
            dst[off] = ((v ushr 24) and 0xFF).toByte()
            dst[off + 1] = ((v ushr 16) and 0xFF).toByte()
            dst[off + 2] = ((v ushr 8) and 0xFF).toByte()
            dst[off + 3] = (v and 0xFF).toByte()
        }
    }
}
