// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class QpdlPaperGeometry(
    val paperCode: Int,
    val headerW300: Int,
    val headerH300: Int,
    val bandWidthBytes: Int,
    val bandWidthPx: Int,
    val pageHeight600: Int,
)

/**
 * Clean-room GPL-3.0-or-later Kotlin port of SpliX Compression Algorithm `0x11`
 * (`splix/src/algo0x11.cpp`) for Samsung/HP QPDL v2 raster bands.
 */
object Algo0x11 {
    const val COMPRESS_SAMPLE_RATE = 0x800
    const val TABLE_PTR_SIZE = 64
    const val MAX_UNCOMPRESSED_BYTES = 128
    const val MAX_COMPRESSED_BYTES = 514 // 0x202
    const val MIN_COMPRESSED_BYTES = 2
    const val COMPRESSION_FLAG = 0x80

    fun compress(data: ByteArray): ByteArray {
        val sampleLimit = COMPRESS_SAMPLE_RATE - 1
        val counts = IntArray(sampleLimit)
        var i = COMPRESS_SAMPLE_RATE
        while (i < data.size) {
            val cur = data[i]
            for (j in 1 until COMPRESS_SAMPLE_RATE) {
                if (data[i - j] == cur) {
                    counts[j - 1]++
                }
            }
            i += COMPRESS_SAMPLE_RATE
        }

        val used = BooleanArray(sampleLimit)
        val ptrArray = IntArray(TABLE_PTR_SIZE)
        var hasOne = false
        for (slot in 0 until TABLE_PTR_SIZE) {
            var bestIdx = -1
            var bestCount = -1
            for (k in 0 until sampleLimit) {
                if (!used[k] && counts[k] > bestCount) {
                    bestCount = counts[k]
                    bestIdx = k
                }
            }
            used[bestIdx] = true
            val offset = bestIdx + 1
            ptrArray[slot] = offset
            if (offset == 1) {
                hasOne = true
            }
        }
        if (!hasOne) {
            ptrArray[TABLE_PTR_SIZE - 1] = 1
        }

        var maxPtr = 0
        for (slot in 0 until TABLE_PTR_SIZE) {
            if (ptrArray[slot] > maxPtr) {
                maxPtr = ptrArray[slot]
            }
        }
        val uncompSize = minOf(maxPtr, MAX_UNCOMPRESSED_BYTES, data.size)

        val out = ByteArray(4 + 128 + data.size + (data.size / 128) + 64)
        out[0] = (uncompSize and 0xFF).toByte()
        out[1] = ((uncompSize ushr 8) and 0xFF).toByte()
        out[2] = ((uncompSize ushr 16) and 0xFF).toByte()
        out[3] = ((uncompSize ushr 24) and 0xFF).toByte()

        var w = 4
        for (slot in 0 until TABLE_PTR_SIZE) {
            val ptr = ptrArray[slot]
            out[w++] = (ptr and 0xFF).toByte()
            out[w++] = ((ptr ushr 8) and 0xFF).toByte()
        }

        if (uncompSize > 0) {
            System.arraycopy(data, 0, out, w, uncompSize)
            w += uncompSize
        }

        var r = uncompSize
        var rawCount = 0
        var rawPtr = 0
        while (r < data.size) {
            val maxMatch = minOf(MAX_COMPRESSED_BYTES, data.size - r)
            var bestLen = MIN_COMPRESSED_BYTES
            var bestPtr = 0

            if (maxMatch > MIN_COMPRESSED_BYTES) {
                for (ptrIdx in 0 until TABLE_PTR_SIZE) {
                    val ptr = ptrArray[ptrIdx]
                    if (ptr > r) continue
                    val src = r - ptr
                    if (data[src + bestLen] != data[r + bestLen]) continue
                    var k = 0
                    while (k < maxMatch && data[src + k] == data[r + k]) {
                        k++
                    }
                    if (k > bestLen) {
                        bestLen = k
                        bestPtr = ptrIdx
                        if (bestLen == maxMatch) break
                    }
                }
            }

            if (bestLen > MIN_COMPRESSED_BYTES) {
                if (rawCount > 0) {
                    out[rawPtr] = (rawCount - 1).toByte()
                    rawCount = 0
                }
                val lenCode = bestLen - 3
                out[w++] = (COMPRESSION_FLAG or (lenCode and 0x7F)).toByte()
                out[w++] = (((lenCode ushr 1) and 0xC0) or (bestPtr and 0x3F)).toByte()
                r += bestLen
            } else {
                if (rawCount == 0) {
                    rawPtr = w++
                }
                out[w++] = data[r++]
                rawCount++
                if (rawCount == MAX_UNCOMPRESSED_BYTES) {
                    out[rawPtr] = (rawCount - 1).toByte()
                    rawCount = 0
                }
            }
        }
        if (rawCount > 0) {
            out[rawPtr] = (rawCount - 1).toByte()
        }

        return out.copyOf(w)
    }
}

/**
 * Streaming SpliX QPDL v2 + Compression Algorithm `0x11` encoder for HP Laser 107a / 107w /
 * MFP 135a / 135w & Samsung ML-2165 / Xpress M2020 / M2070 / ML-1660 / ML-1670 / ML-1865 /
 * SCX-3405.
 *
 * Uses constant RAM (a single column-major 128-row band buffer) and emits all sequential bands
 * `0, 1, 2, ...` without skipping blank bands.
 */
class SamsungQpdlEncoder(
    private val out: OutputStream,
    private val paperSize: PaperSize,
    private val printMode: PrintMode,
    private val serviceDateProvider: () -> String = { defaultServiceDate() },
) : PageRasterEncoder {

    private val geom: QpdlPaperGeometry = geometryFor(paperSize)
    val isDraft300: Boolean = printMode.dpi < 600
    val econoMode: Boolean = isDraft300

    override val dpi: Int = if (isDraft300) 300 else 600
    override val printableWidthPx: Int = if (isDraft300) geom.bandWidthPx / 2 else geom.bandWidthPx
    override val printableHeightPx: Int = if (isDraft300) geom.pageHeight600 / 2 else geom.pageHeight600

    private val bandBuf = ByteArray(geom.bandWidthBytes * BAND_HEIGHT)
    private val rowBuf0 = ByteArray(geom.bandWidthBytes)
    private val rowBuf1 = ByteArray(geom.bandWidthBytes)
    private val pageHeaderBuf = ByteArray(PAGE_HEADER_SIZE)
    private val bandHeaderBuf = ByteArray(BAND_HEADER_SIZE)
    private val checksumBuf = ByteArray(4)

    private var bandNr = 0
    private var rowInBand = 0
    private var rowsDone600 = 0
    private var inputRowsDone = 0
    private var inPage = false

    override fun startJob() {
        val date = serviceDateProvider()
        val econoStr = if (econoMode) "ON" else "OFF"
        val pjl = buildString {
            append("\u001B%-12345X@PJL DEFAULT SERVICEDATE=").append(date).append('\n')
            append("@PJL SET USERNAME=\"PrintMe\"\n")
            append("@PJL SET JOBNAME=\"PrintMe\"\n")
            append("@PJL SET ECONOMODE=").append(econoStr).append('\n')
            append("@PJL SET JAMRECOVERY=OFF\n")
            append("@PJL SET DUPLEX=OFF\n")
            append("@PJL SET PAPERTYPE=OFF\n")
            append("@PJL SET ALTITUDE=LOW\n")
            append("@PJL SET DENSITY=3\n")
            append("@PJL SET RET=NORMAL\n")
            append("@PJL ENTER LANGUAGE = QPDL\n")
        }
        out.write(pjl.toByteArray(Charsets.US_ASCII))
    }

    override fun beginPage() {
        if (inPage) {
            endPage()
        }
        pageHeaderBuf[0] = 0x00
        pageHeaderBuf[1] = (Y_RES / 100).toByte()
        putBe16(pageHeaderBuf, 2, 1) // copies = 1
        pageHeaderBuf[4] = geom.paperCode.toByte()
        putBe16(pageHeaderBuf, 5, geom.headerW300)
        putBe16(pageHeaderBuf, 7, geom.headerH300)
        pageHeaderBuf[9] = 1 // paper source AUTO
        pageHeaderBuf[10] = 0x00
        pageHeaderBuf[11] = 1 // simplex for algo 0x11
        pageHeaderBuf[12] = 0x00 // tumble
        pageHeaderBuf[13] = 0x00
        pageHeaderBuf[14] = QPDL_VERSION_2
        pageHeaderBuf[15] = 1 // DocHeaderValues byte 2
        pageHeaderBuf[16] = (X_RES / 100).toByte()
        out.write(pageHeaderBuf, 0, PAGE_HEADER_SIZE)

        bandNr = 0
        rowInBand = 0
        rowsDone600 = 0
        inputRowsDone = 0
        bandBuf.fill(0xFF.toByte())
        inPage = true
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || inputRowsDone >= printableHeightPx) return
        val srcCount = if (offset < 0 || offset >= argb.size) {
            0
        } else {
            minOf(width, printableWidthPx, argb.size - offset).coerceAtLeast(0)
        }

        if (isDraft300) {
            val bayerRow0 = BAYER_8X8[rowsDone600 and 7]
            val bayerRow1 = BAYER_8X8[(rowsDone600 + 1) and 7]
            rowBuf0.fill(0)
            rowBuf1.fill(0)
            for (x in 0 until srcCount) {
                val px = argb[offset + x]
                if (px == WHITE_ARGB) continue
                val x600 = x shl 1
                val byteIdx = x600 ushr 3
                val shift = x600 and 7
                if (px == BLACK_ARGB) {
                    val mask = 0xC0 ushr shift
                    rowBuf0[byteIdx] = (rowBuf0[byteIdx].toInt() or mask).toByte()
                    rowBuf1[byteIdx] = (rowBuf1[byteIdx].toInt() or mask).toByte()
                    continue
                }
                val darkness = pixelDarkness(px)
                if (darkness > 0) {
                    val bit0 = 0x80 ushr shift
                    val bit1 = 0x40 ushr shift
                    var mask0 = 0
                    if (darkness >= bayerRow0[shift] * 4 + 2) mask0 = mask0 or bit0
                    if (darkness >= bayerRow0[shift + 1] * 4 + 2) mask0 = mask0 or bit1
                    if (mask0 != 0) {
                        rowBuf0[byteIdx] = (rowBuf0[byteIdx].toInt() or mask0).toByte()
                    }
                    var mask1 = 0
                    if (darkness >= bayerRow1[shift] * 4 + 2) mask1 = mask1 or bit0
                    if (darkness >= bayerRow1[shift + 1] * 4 + 2) mask1 = mask1 or bit1
                    if (mask1 != 0) {
                        rowBuf1[byteIdx] = (rowBuf1[byteIdx].toInt() or mask1).toByte()
                    }
                }
            }
            emitRow600(rowBuf0)
            emitRow600(rowBuf1)
        } else {
            val bayerRow = BAYER_8X8[rowsDone600 and 7]
            rowBuf0.fill(0)
            for (x in 0 until srcCount) {
                val px = argb[offset + x]
                if (px == WHITE_ARGB) continue
                val byteIdx = x ushr 3
                val bitMask = 0x80 ushr (x and 7)
                if (px == BLACK_ARGB) {
                    rowBuf0[byteIdx] = (rowBuf0[byteIdx].toInt() or bitMask).toByte()
                    continue
                }
                val darkness = pixelDarkness(px)
                if (darkness > 0 && darkness >= bayerRow[x and 7] * 4 + 2) {
                    rowBuf0[byteIdx] = (rowBuf0[byteIdx].toInt() or bitMask).toByte()
                }
            }
            emitRow600(rowBuf0)
        }
        inputRowsDone++
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val remaining = minOf(count, printableHeightPx - inputRowsDone)
        if (remaining <= 0) return
        val blankRows600 = if (isDraft300) remaining shl 1 else remaining
        emitBlank600Rows(blankRows600)
        inputRowsDone += remaining
    }

    override fun endPage() {
        if (!inPage) return
        if (inputRowsDone < printableHeightPx) {
            addBlankLines(printableHeightPx - inputRowsDone)
        }
        if (rowInBand > 0) {
            flushBand()
        }
        out.write(PAGE_FOOTER)
        out.flush()
        inPage = false
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        out.write(JOB_FOOTER)
        out.flush()
    }

    private fun emitRow600(row: ByteArray) {
        val r = rowInBand
        var colOffset = r
        for (colByte in 0 until geom.bandWidthBytes) {
            bandBuf[colOffset] = (row[colByte].toInt().inv() and 0xFF).toByte()
            colOffset += BAND_HEIGHT
        }
        rowInBand = r + 1
        rowsDone600++
        if (rowInBand == BAND_HEIGHT) {
            flushBand()
        }
    }

    private fun emitBlank600Rows(count600: Int) {
        var rem = count600
        while (rem > 0) {
            val take = minOf(rem, BAND_HEIGHT - rowInBand)
            rowInBand += take
            rowsDone600 += take
            rem -= take
            if (rowInBand == BAND_HEIGHT) {
                flushBand()
            }
        }
    }

    private fun flushBand() {
        val compressed = Algo0x11.compress(bandBuf)
        val dataSize = 4 + compressed.size + 4

        bandHeaderBuf[0] = CMD_BAND_HEADER
        bandHeaderBuf[1] = (bandNr and 0xFF).toByte()
        putBe16(bandHeaderBuf, 2, geom.bandWidthPx)
        putBe16(bandHeaderBuf, 4, BAND_HEIGHT)
        bandHeaderBuf[6] = ALGO_0X11
        putBe32(bandHeaderBuf, 7, dataSize)
        out.write(bandHeaderBuf, 0, BAND_HEADER_SIZE)

        out.write(BAND_SUBHEADER, 0, 4)
        out.write(compressed)

        var checksum = SUBHEADER_CHECKSUM
        for (b in compressed) {
            checksum += (b.toInt() and 0xFF).toLong()
        }
        putBe32(checksumBuf, 0, checksum.toInt())
        out.write(checksumBuf, 0, 4)

        bandNr++
        rowInBand = 0
        bandBuf.fill(0xFF.toByte())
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
        const val X_RES = 600
        const val Y_RES = 600
        const val BAND_HEIGHT = 128
        const val QPDL_VERSION_2: Byte = 2
        const val ALGO_0X11: Byte = 0x11

        private const val PAGE_HEADER_SIZE = 17
        private const val BAND_HEADER_SIZE = 11
        private const val CMD_BAND_HEADER: Byte = 0x0C
        private const val WHITE_ARGB = -0x1
        private const val BLACK_ARGB = -0x1000000
        private const val SUBHEADER_CHECKSUM = 0xEFL + 0xCDL + 0xABL + 0x09L

        private val BAND_SUBHEADER = byteArrayOf(
            0xEF.toByte(),
            0xCD.toByte(),
            0xAB.toByte(),
            0x09,
        )
        private val PAGE_FOOTER = byteArrayOf(0x01, 0x00, 0x01)
        private val JOB_FOOTER = byteArrayOf(0x09) + "\u001B%-12345X".toByteArray(Charsets.US_ASCII)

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

        fun geometryFor(paperSize: PaperSize): QpdlPaperGeometry = when (paperSize) {
            PaperSize.A4 -> QpdlPaperGeometry(
                paperCode = 2,
                headerW300 = 2480,
                headerH300 = 3508,
                bandWidthBytes = 608,
                bandWidthPx = 4864,
                pageHeight600 = 6784,
            )
            PaperSize.LETTER -> QpdlPaperGeometry(
                paperCode = 0,
                headerW300 = 2550,
                headerH300 = 3300,
                bandWidthBytes = 640,
                bandWidthPx = 5120,
                pageHeight600 = 6400,
            )
            PaperSize.PHOTO_4X6 -> QpdlPaperGeometry(
                paperCode = 17,
                headerW300 = 1200,
                headerH300 = 1800,
                bandWidthBytes = 304,
                bandWidthPx = 2432,
                pageHeight600 = 3328,
            )
        }

        private fun defaultServiceDate(): String =
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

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
