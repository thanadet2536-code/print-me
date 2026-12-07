// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.OutputStream

/**
 * Standard PWG Raster (PWG 5102.4 / CUPS Raster v2) 1796-byte big-endian page header.
 */
data class PwgPageHeader(
    val widthPx: Int,
    val heightPx: Int,
    val resolution: Int = 600,
    val gray: Boolean = false,
    val mediaType: String = DEFAULT_MEDIA_TYPE,
    val duplex: Boolean = false,
    val tumble: Boolean = false,
    val numCopies: Int = 1,
    val pageSizePtWidth: Int = 0,
    val pageSizePtHeight: Int = 0,
    val imagingBBoxPt: IntArray = IntArray(4),
    val imageBoxPx: IntArray = intArrayOf(0, 0, widthPx, heightPx),
    val totalPageCount: Int = 1,
    val alternatePrimary: Int = DEFAULT_ALTERNATE_PRIMARY,
    val renderingIntent: String = DEFAULT_RENDERING_INTENT,
    val pageSizeName: String = "",
    val hwResolutionX: Int = resolution,
    val hwResolutionY: Int = resolution,
    val mediaClass: String = DEFAULT_MEDIA_CLASS,
) {
    init {
        require(widthPx > 0) { "widthPx must be > 0, got $widthPx" }
        require(heightPx > 0) { "heightPx must be > 0, got $heightPx" }
        require(hwResolutionX > 0 && hwResolutionY > 0) {
            "hwResolution must be > 0, got ${hwResolutionX}x$hwResolutionY"
        }
        require(numCopies >= 0) { "numCopies must be >= 0, got $numCopies" }
        require(totalPageCount >= 0) { "totalPageCount must be >= 0, got $totalPageCount" }
        require(imagingBBoxPt.size == 4) { "imagingBBoxPt must have 4 elements" }
        require(imageBoxPx.size == 4) { "imageBoxPx must have 4 elements" }
    }

    val bitsPerColor: Int get() = 8
    val bitsPerPixel: Int get() = if (gray) 8 else 24
    val bytesPerLine: Int get() = widthPx * if (gray) 1 else 3
    val colorSpace: Int get() = if (gray) COLOR_SPACE_SGRAY else COLOR_SPACE_SRGB
    val numColors: Int get() = if (gray) 1 else 3

    fun toBytes(): ByteArray {
        val buf = ByteArray(HEADER_SIZE)
        putAsciiField(buf, OFF_MEDIA_CLASS, mediaClass)
        putAsciiField(buf, OFF_MEDIA_TYPE, mediaType)
        putBe32(buf, OFF_DUPLEX, if (duplex) 1 else 0)
        putBe32(buf, OFF_HW_RES_X, hwResolutionX)
        putBe32(buf, OFF_HW_RES_Y, hwResolutionY)
        for (i in 0 until 4) {
            putBe32(buf, OFF_IMAGING_BBOX_PT + i * 4, imagingBBoxPt[i])
        }
        putBe32(buf, OFF_NUM_COPIES, numCopies)
        putBe32(buf, OFF_PAGE_SIZE_PT_WIDTH, pageSizePtWidth)
        putBe32(buf, OFF_PAGE_SIZE_PT_HEIGHT, pageSizePtHeight)
        putBe32(buf, OFF_TUMBLE, if (tumble) 1 else 0)
        putBe32(buf, OFF_WIDTH_PX, widthPx)
        putBe32(buf, OFF_HEIGHT_PX, heightPx)
        putBe32(buf, OFF_BITS_PER_COLOR, bitsPerColor)
        putBe32(buf, OFF_BITS_PER_PIXEL, bitsPerPixel)
        putBe32(buf, OFF_BYTES_PER_LINE, bytesPerLine)
        putBe32(buf, OFF_COLOR_SPACE, colorSpace)
        putBe32(buf, OFF_NUM_COLORS, numColors)
        putBe32(buf, OFF_TOTAL_PAGE_COUNT, totalPageCount)
        for (i in 0 until 4) {
            putBe32(buf, OFF_IMAGE_BOX_PX + i * 4, imageBoxPx[i])
        }
        putBe32(buf, OFF_ALTERNATE_PRIMARY, alternatePrimary)
        putAsciiField(buf, OFF_RENDERING_INTENT, renderingIntent)
        putAsciiField(buf, OFF_PAGE_SIZE_NAME, pageSizeName)
        return buf
    }

    fun writeTo(out: OutputStream) {
        out.write(toBytes())
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PwgPageHeader) return false
        // `resolution` is only a constructor default for hwResolutionX/hwResolutionY and is not serialized separately.
        return widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            gray == other.gray &&
            mediaType == other.mediaType &&
            duplex == other.duplex &&
            tumble == other.tumble &&
            numCopies == other.numCopies &&
            pageSizePtWidth == other.pageSizePtWidth &&
            pageSizePtHeight == other.pageSizePtHeight &&
            imagingBBoxPt.contentEquals(other.imagingBBoxPt) &&
            imageBoxPx.contentEquals(other.imageBoxPx) &&
            totalPageCount == other.totalPageCount &&
            alternatePrimary == other.alternatePrimary &&
            renderingIntent == other.renderingIntent &&
            pageSizeName == other.pageSizeName &&
            hwResolutionX == other.hwResolutionX &&
            hwResolutionY == other.hwResolutionY &&
            mediaClass == other.mediaClass
    }

    override fun hashCode(): Int {
        var result = widthPx
        result = 31 * result + heightPx
        result = 31 * result + gray.hashCode()
        result = 31 * result + mediaType.hashCode()
        result = 31 * result + duplex.hashCode()
        result = 31 * result + tumble.hashCode()
        result = 31 * result + numCopies
        result = 31 * result + pageSizePtWidth
        result = 31 * result + pageSizePtHeight
        result = 31 * result + imagingBBoxPt.contentHashCode()
        result = 31 * result + imageBoxPx.contentHashCode()
        result = 31 * result + totalPageCount
        result = 31 * result + alternatePrimary
        result = 31 * result + renderingIntent.hashCode()
        result = 31 * result + pageSizeName.hashCode()
        result = 31 * result + hwResolutionX
        result = 31 * result + hwResolutionY
        result = 31 * result + mediaClass.hashCode()
        return result
    }

    companion object {
        const val HEADER_SIZE = 1796
        const val MAGIC = "RaS2"
        val MAGIC_BYTES = byteArrayOf('R'.code.toByte(), 'a'.code.toByte(), 'S'.code.toByte(), '2'.code.toByte())

        const val DEFAULT_MEDIA_CLASS = "PwgRaster"
        const val DEFAULT_MEDIA_TYPE = "stationery"
        const val DEFAULT_RENDERING_INTENT = "auto"
        const val DEFAULT_ALTERNATE_PRIMARY = 0x00FFFFFF

        const val COLOR_SPACE_SGRAY = 18
        const val COLOR_SPACE_SRGB = 19

        const val MAX_STRING_BYTES = 64
        const val MAX_STRING_CHARS = 63

        const val OFF_MEDIA_CLASS = 0
        const val OFF_MEDIA_TYPE = 128
        const val OFF_DUPLEX = 272
        const val OFF_HW_RES_X = 276
        const val OFF_HW_RES_Y = 280
        const val OFF_IMAGING_BBOX_PT = 284
        const val OFF_NUM_COPIES = 340
        const val OFF_PAGE_SIZE_PT_WIDTH = 352
        const val OFF_PAGE_SIZE_PT_HEIGHT = 356
        const val OFF_TUMBLE = 368
        const val OFF_WIDTH_PX = 372
        const val OFF_HEIGHT_PX = 376
        const val OFF_BITS_PER_COLOR = 384
        const val OFF_BITS_PER_PIXEL = 388
        const val OFF_BYTES_PER_LINE = 392
        const val OFF_COLOR_SPACE = 400
        const val OFF_NUM_COLORS = 420
        const val OFF_TOTAL_PAGE_COUNT = 452
        const val OFF_IMAGE_BOX_PX = 464
        const val OFF_ALTERNATE_PRIMARY = 480
        const val OFF_RENDERING_INTENT = 1668
        const val OFF_PAGE_SIZE_NAME = 1732

        fun fromBytes(bytes: ByteArray, offset: Int = 0): PwgPageHeader {
            require(offset >= 0 && offset + HEADER_SIZE <= bytes.size) {
                "Truncated PWG header: need $HEADER_SIZE bytes at offset $offset, have ${bytes.size}"
            }
            val mediaClass = readAsciiField(bytes, offset + OFF_MEDIA_CLASS)
            val mediaType = readAsciiField(bytes, offset + OFF_MEDIA_TYPE)
            val duplex = getBe32(bytes, offset + OFF_DUPLEX) != 0
            val hwResX = getBe32(bytes, offset + OFF_HW_RES_X)
            val hwResY = getBe32(bytes, offset + OFF_HW_RES_Y)
            val imagingBBoxPt = IntArray(4) { i -> getBe32(bytes, offset + OFF_IMAGING_BBOX_PT + i * 4) }
            val numCopies = getBe32(bytes, offset + OFF_NUM_COPIES)
            val pageSizePtWidth = getBe32(bytes, offset + OFF_PAGE_SIZE_PT_WIDTH)
            val pageSizePtHeight = getBe32(bytes, offset + OFF_PAGE_SIZE_PT_HEIGHT)
            val tumble = getBe32(bytes, offset + OFF_TUMBLE) != 0
            val widthPx = getBe32(bytes, offset + OFF_WIDTH_PX)
            val heightPx = getBe32(bytes, offset + OFF_HEIGHT_PX)
            val bitsPerColor = getBe32(bytes, offset + OFF_BITS_PER_COLOR)
            val bitsPerPixel = getBe32(bytes, offset + OFF_BITS_PER_PIXEL)
            val bytesPerLine = getBe32(bytes, offset + OFF_BYTES_PER_LINE)
            val colorSpace = getBe32(bytes, offset + OFF_COLOR_SPACE)
            val numColors = getBe32(bytes, offset + OFF_NUM_COLORS)
            val totalPageCount = getBe32(bytes, offset + OFF_TOTAL_PAGE_COUNT)
            val imageBoxPx = IntArray(4) { i -> getBe32(bytes, offset + OFF_IMAGE_BOX_PX + i * 4) }
            val alternatePrimary = getBe32(bytes, offset + OFF_ALTERNATE_PRIMARY)
            val renderingIntent = readAsciiField(bytes, offset + OFF_RENDERING_INTENT)
            val pageSizeName = readAsciiField(bytes, offset + OFF_PAGE_SIZE_NAME)

            require(bitsPerColor == 8) { "Unsupported bitsPerColor: $bitsPerColor" }
            require(colorSpace == COLOR_SPACE_SGRAY || colorSpace == COLOR_SPACE_SRGB) {
                "Unsupported PWG colorSpace: $colorSpace"
            }
            val gray = colorSpace == COLOR_SPACE_SGRAY
            require(bitsPerPixel == if (gray) 8 else 24) {
                "Inconsistent bitsPerPixel=$bitsPerPixel for colorSpace=$colorSpace"
            }
            require(numColors == if (gray) 1 else 3) {
                "Inconsistent numColors=$numColors for colorSpace=$colorSpace"
            }
            require(bytesPerLine == widthPx * numColors) {
                "Inconsistent bytesPerLine=$bytesPerLine for widthPx=$widthPx numColors=$numColors"
            }

            return PwgPageHeader(
                widthPx = widthPx,
                heightPx = heightPx,
                resolution = hwResX,
                gray = gray,
                mediaType = mediaType,
                duplex = duplex,
                tumble = tumble,
                numCopies = numCopies,
                pageSizePtWidth = pageSizePtWidth,
                pageSizePtHeight = pageSizePtHeight,
                imagingBBoxPt = imagingBBoxPt,
                imageBoxPx = imageBoxPx,
                totalPageCount = totalPageCount,
                alternatePrimary = alternatePrimary,
                renderingIntent = renderingIntent,
                pageSizeName = pageSizeName,
                hwResolutionX = hwResX,
                hwResolutionY = hwResY,
                mediaClass = mediaClass,
            )
        }

        private fun putAsciiField(dst: ByteArray, offset: Int, value: String) {
            val raw = value.toByteArray(Charsets.US_ASCII)
            val copyLen = minOf(raw.size, MAX_STRING_CHARS)
            if (copyLen > 0) {
                System.arraycopy(raw, 0, dst, offset, copyLen)
            }
        }

        private fun readAsciiField(src: ByteArray, offset: Int): String {
            var len = 0
            while (len < MAX_STRING_BYTES && src[offset + len] != 0.toByte()) {
                len++
            }
            return String(src, offset, len, Charsets.US_ASCII)
        }

        private fun putBe32(dst: ByteArray, off: Int, v: Int) {
            dst[off] = ((v ushr 24) and 0xFF).toByte()
            dst[off + 1] = ((v ushr 16) and 0xFF).toByte()
            dst[off + 2] = ((v ushr 8) and 0xFF).toByte()
            dst[off + 3] = (v and 0xFF).toByte()
        }

        private fun getBe32(src: ByteArray, off: Int): Int =
            ((src[off].toInt() and 0xFF) shl 24) or
                ((src[off + 1].toInt() and 0xFF) shl 16) or
                ((src[off + 2].toInt() and 0xFF) shl 8) or
                (src[off + 3].toInt() and 0xFF)
    }
}

/**
 * Streaming PWG 5102.4 page writer that emits optional `"RaS2"` magic, the 1796-byte page header,
 * and PackBits-like pixel-RLE scanlines grouped by consecutive line repeats up to [maxLineRepeat].
 */
class PwgPageStreamWriter(
    private val out: OutputStream,
    val header: PwgPageHeader,
    writeMagic: Boolean = true,
    private val maxLineRepeat: Int = DEFAULT_MAX_LINE_REPEAT,
) {
    private val bytesPerPixel = header.numColors
    private val bytesPerLine = header.bytesPerLine
    private val pendingRow = ByteArray(bytesPerLine)
    private val rowRleBuf = ByteArray(header.widthPx * (bytesPerPixel + 1) + 16)

    private var pendingCount = 0
    private var rowsWritten = 0
    private var finished = false

    init {
        require(maxLineRepeat in 1..DEFAULT_MAX_LINE_REPEAT) {
            "maxLineRepeat must be in 1..$DEFAULT_MAX_LINE_REPEAT, got $maxLineRepeat"
        }
        if (writeMagic) {
            out.write(PwgPageHeader.MAGIC_BYTES)
        }
        header.writeTo(out)
    }

    fun writeRgbRow(rgb: ByteArray, off: Int = 0) {
        require(!header.gray) { "Cannot write RGB row to a grayscale PwgPageStreamWriter" }
        writeTypedRow(rgb, off, "RGB")
    }

    fun writeGrayRow(gray: ByteArray, off: Int = 0) {
        require(header.gray) { "Cannot write grayscale row to an RGB PwgPageStreamWriter" }
        writeTypedRow(gray, off, "Gray")
    }

    private fun writeTypedRow(row: ByteArray, off: Int, label: String) {
        check(!finished) { "PwgPageStreamWriter is already finished" }
        require(rowsWritten < header.heightPx) {
            "Cannot write more than ${header.heightPx} rows"
        }
        require(off >= 0 && off + bytesPerLine <= row.size) {
            "$label row out of bounds: off=$off, len=$bytesPerLine, size=${row.size}"
        }
        acceptRow(row, off)
    }

    fun writeBlankRows(count: Int) {
        check(!finished) { "PwgPageStreamWriter is already finished" }
        if (count <= 0) return
        require(rowsWritten + count <= header.heightPx) {
            "Cannot write $count blank rows: $rowsWritten + $count > ${header.heightPx}"
        }

        var remaining = count
        if (pendingCount > 0) {
            if (isPendingAllWhite()) {
                val space = maxLineRepeat - pendingCount
                if (space > 0) {
                    val take = minOf(remaining, space)
                    pendingCount += take
                    rowsWritten += take
                    remaining -= take
                }
                if (pendingCount == maxLineRepeat) {
                    flushPendingRow()
                }
            } else {
                flushPendingRow()
            }
        }

        if (remaining > 0) {
            pendingRow.fill(0xFF.toByte())
            while (remaining > 0) {
                val take = minOf(remaining, maxLineRepeat)
                pendingCount = take
                rowsWritten += take
                remaining -= take
                if (pendingCount == maxLineRepeat) {
                    flushPendingRow()
                }
            }
        }
    }

    fun finish() {
        if (finished) return
        if (rowsWritten < header.heightPx) {
            writeBlankRows(header.heightPx - rowsWritten)
        }
        flushPendingRow()
        finished = true
        out.flush()
    }

    private fun acceptRow(src: ByteArray, off: Int) {
        if (pendingCount == 0) {
            System.arraycopy(src, off, pendingRow, 0, bytesPerLine)
            pendingCount = 1
        } else if (rowsEqual(pendingRow, src, off, bytesPerLine)) {
            pendingCount++
        } else {
            flushPendingRow()
            System.arraycopy(src, off, pendingRow, 0, bytesPerLine)
            pendingCount = 1
        }
        rowsWritten++
        if (pendingCount == maxLineRepeat) {
            flushPendingRow()
        }
    }

    private fun flushPendingRow() {
        if (pendingCount <= 0) return
        out.write((pendingCount - 1) and 0xFF)
        val encodedLen = encodeRleRow(pendingRow, 0, header.widthPx, bytesPerPixel, rowRleBuf)
        out.write(rowRleBuf, 0, encodedLen)
        pendingCount = 0
    }

    private fun isPendingAllWhite(): Boolean {
        val white = 0xFF.toByte()
        for (i in 0 until bytesPerLine) {
            if (pendingRow[i] != white) return false
        }
        return true
    }

    companion object {
        const val DEFAULT_MAX_LINE_REPEAT = 256
        const val MAX_PIXEL_RUN = 128

        /**
         * Encodes a single scanline using PWG 5102.4 PackBits-like pixel RLE.
         * - 1 literal pixel -> `0x00` + pixel
         * - 2..128 identical pixels -> `(n - 1)` (`0x01..0x7F`) + 1 pixel
         * - 2..128 distinct literal pixels -> `(257 - n)` (`0x81..0xFF`) + `n` pixels
         * Never emits `0x80`.
         */
        fun encodeRleRow(
            src: ByteArray,
            off: Int,
            widthPx: Int,
            bytesPerPixel: Int,
            dst: ByteArray,
            dstOff: Int = 0,
        ): Int {
            require(widthPx > 0) { "widthPx must be > 0" }
            require(bytesPerPixel == 1 || bytesPerPixel == 3) {
                "bytesPerPixel must be 1 or 3, got $bytesPerPixel"
            }
            var px = 0
            var outIdx = dstOff

            while (px < widthPx) {
                val p0 = off + px * bytesPerPixel
                if (px + 1 < widthPx && pixelEquals(src, p0, p0 + bytesPerPixel, bytesPerPixel)) {
                    var run = 2
                    while (run < MAX_PIXEL_RUN &&
                        px + run < widthPx &&
                        pixelEquals(src, p0, off + (px + run) * bytesPerPixel, bytesPerPixel)
                    ) {
                        run++
                    }
                    dst[outIdx++] = (run - 1).toByte()
                    copyPixel(src, p0, dst, outIdx, bytesPerPixel)
                    outIdx += bytesPerPixel
                    px += run
                } else {
                    var lit = 1
                    while (px + lit < widthPx && lit < MAX_PIXEL_RUN) {
                        val nextOff = off + (px + lit) * bytesPerPixel
                        if (px + lit + 1 < widthPx &&
                            pixelEquals(src, nextOff, nextOff + bytesPerPixel, bytesPerPixel)
                        ) {
                            break
                        }
                        lit++
                    }
                    if (lit == 1) {
                        dst[outIdx++] = 0x00
                        copyPixel(src, p0, dst, outIdx, bytesPerPixel)
                        outIdx += bytesPerPixel
                    } else {
                        dst[outIdx++] = (257 - lit).toByte()
                        val byteLen = lit * bytesPerPixel
                        System.arraycopy(src, p0, dst, outIdx, byteLen)
                        outIdx += byteLen
                    }
                    px += lit
                }
            }
            return outIdx - dstOff
        }

        private fun rowsEqual(a: ByteArray, b: ByteArray, bOff: Int, length: Int): Boolean {
            for (i in 0 until length) {
                if (a[i] != b[bOff + i]) return false
            }
            return true
        }

        private fun pixelEquals(buf: ByteArray, aOff: Int, bOff: Int, bpp: Int): Boolean =
            if (bpp == 1) {
                buf[aOff] == buf[bOff]
            } else {
                buf[aOff] == buf[bOff] &&
                    buf[aOff + 1] == buf[bOff + 1] &&
                    buf[aOff + 2] == buf[bOff + 2]
            }

        private fun copyPixel(src: ByteArray, srcOff: Int, dst: ByteArray, dstOff: Int, bpp: Int) {
            if (bpp == 1) {
                dst[dstOff] = src[srcOff]
            } else {
                dst[dstOff] = src[srcOff]
                dst[dstOff + 1] = src[srcOff + 1]
                dst[dstOff + 2] = src[srcOff + 2]
            }
        }
    }
}

data class DecodedPwgPage(
    val header: PwgPageHeader,
    val pixels: ByteArray,
    val lineRepeatCounts: List<Int>,
) {
    fun row(y: Int): ByteArray {
        require(y in 0 until header.heightPx) { "Row index $y out of 0 until ${header.heightPx}" }
        val start = y * header.bytesPerLine
        return pixels.copyOfRange(start, start + header.bytesPerLine)
    }

    fun pixelArgb(x: Int, y: Int): Int {
        require(x in 0 until header.widthPx && y in 0 until header.heightPx) {
            "Pixel ($x, $y) out of ${header.widthPx}x${header.heightPx}"
        }
        val bpp = header.numColors
        val off = y * header.bytesPerLine + x * bpp
        return if (bpp == 1) {
            val g = pixels[off].toInt() and 0xFF
            (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        } else {
            val r = pixels[off].toInt() and 0xFF
            val g = pixels[off + 1].toInt() and 0xFF
            val b = pixels[off + 2].toInt() and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedPwgPage) return false
        return header == other.header &&
            pixels.contentEquals(other.pixels) &&
            lineRepeatCounts == other.lineRepeatCounts
    }

    override fun hashCode(): Int {
        var result = header.hashCode()
        result = 31 * result + pixels.contentHashCode()
        result = 31 * result + lineRepeatCounts.hashCode()
        return result
    }
}

/**
 * PWG 5102.4 decoder parsing `"RaS2"` + one or more 1796-byte page headers + PackBits-like
 * scanlines into [DecodedPwgPage] entries for pixel-exact verification.
 */
object PwgRasterDecoder {
    fun decode(
        data: ByteArray,
        offset: Int = 0,
        length: Int = data.size - offset,
        expectMagic: Boolean = true,
    ): List<DecodedPwgPage> {
        require(offset >= 0 && length >= 0 && offset + length <= data.size) {
            "Slice out of bounds: offset=$offset, length=$length, size=${data.size}"
        }
        val end = offset + length
        var pos = offset

        if (expectMagic) {
            require(pos + 4 <= end) { "Missing RaS2 magic" }
            for (i in 0 until 4) {
                require(data[pos + i] == PwgPageHeader.MAGIC_BYTES[i]) {
                    "Invalid PWG magic at byte ${pos + i}"
                }
            }
            pos += 4
        }

        val pages = mutableListOf<DecodedPwgPage>()
        while (pos < end) {
            val header = PwgPageHeader.fromBytes(data, pos)
            pos += PwgPageHeader.HEADER_SIZE

            val bpp = header.numColors
            val rowBytes = header.bytesPerLine
            val pixels = ByteArray(header.heightPx * rowBytes)
            val lineRepeatCounts = mutableListOf<Int>()

            var y = 0
            while (y < header.heightPx) {
                require(pos < end) { "Truncated line-repeat byte at y=$y" }
                val lineRepeat = (data[pos++].toInt() and 0xFF) + 1
                lineRepeatCounts.add(lineRepeat)
                require(y + lineRepeat <= header.heightPx) {
                    "Line repeat $lineRepeat at y=$y exceeds height ${header.heightPx}"
                }

                val firstRowOff = y * rowBytes
                var x = 0
                while (x < header.widthPx) {
                    require(pos < end) { "Truncated RLE opcode at y=$y x=$x" }
                    val ctrl = data[pos++].toInt() and 0xFF
                    require(ctrl != 0x80) { "Illegal reserved PWG RLE opcode 0x80 at byte ${pos - 1}" }
                    if (ctrl <= 0x7F) {
                        val count = ctrl + 1
                        require(x + count <= header.widthPx) {
                            "RLE repeat run ($count) exceeds width ${header.widthPx} at y=$y x=$x"
                        }
                        require(pos + bpp <= end) { "Truncated RLE repeat pixel at y=$y x=$x" }
                        for (k in 0 until count) {
                            val dstOff = firstRowOff + (x + k) * bpp
                            for (c in 0 until bpp) {
                                pixels[dstOff + c] = data[pos + c]
                            }
                        }
                        pos += bpp
                        x += count
                    } else {
                        val count = 257 - ctrl
                        require(x + count <= header.widthPx) {
                            "RLE literal run ($count) exceeds width ${header.widthPx} at y=$y x=$x"
                        }
                        val byteLen = count * bpp
                        require(pos + byteLen <= end) { "Truncated RLE literal pixels at y=$y x=$x" }
                        System.arraycopy(data, pos, pixels, firstRowOff + x * bpp, byteLen)
                        pos += byteLen
                        x += count
                    }
                }

                for (r in 1 until lineRepeat) {
                    System.arraycopy(pixels, firstRowOff, pixels, (y + r) * rowBytes, rowBytes)
                }
                y += lineRepeat
            }

            pages.add(DecodedPwgPage(header = header, pixels = pixels, lineRepeatCounts = lineRepeatCounts))
        }

        require(pages.isNotEmpty()) { "PWG stream contained zero pages" }
        return pages
    }

    fun decodeSingle(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): DecodedPwgPage {
        val pages = decode(data, offset, length, expectMagic = true)
        require(pages.size == 1) { "Expected 1 PWG page, found ${pages.size}" }
        return pages[0]
    }
}
