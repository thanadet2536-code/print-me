// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class CanonIvecPwgEncoderTest {

    private data class IvecPageFrame(
        val vendorCmdXml: String,
        val sendDataXml: String,
        val pwgBytes: ByteArray,
        val decoded: DecodedPwgPage,
    )

    private data class ParsedIvecJob(
        val setupXmls: List<String>,
        val pages: List<IvecPageFrame>,
        val endJobXml: String,
    )

    private fun parseIvecStream(wire: ByteArray): ParsedIvecJob {
        val endTag = "</cmd>".toByteArray(Charsets.UTF_8)
        val datasizeRegex = Regex("""<ivec:datasize>(\d+)</ivec:datasize>""")
        val opRegex = Regex("""<ivec:operation>([^<]+)</ivec:operation>""")

        val setupXmls = mutableListOf<String>()
        val pages = mutableListOf<IvecPageFrame>()
        var pendingVendorXml: String? = null
        var endJobXml: String? = null

        var pos = 0
        while (pos < wire.size) {
            val endIdx = indexOfBytes(wire, endTag, pos)
            assertTrue("Unterminated XML frame at byte $pos", endIdx >= 0)
            val xmlEnd = endIdx + endTag.size
            val xml = String(wire, pos, xmlEnd - pos, Charsets.UTF_8)
            pos = xmlEnd

            val op = opRegex.find(xml)?.groupValues?.get(1) ?: ""
            when (op) {
                "VendorCmd" -> {
                    assertTrue("Unexpected consecutive VendorCmd without SendData", pendingVendorXml == null)
                    pendingVendorXml = xml
                }
                "SendData" -> {
                    val vendorXml = requireNotNull(pendingVendorXml) { "SendData without preceding VendorCmd" }
                    pendingVendorXml = null
                    val sizeMatch = datasizeRegex.find(xml)
                    assertTrue("Missing <ivec:datasize> in SendData: $xml", sizeMatch != null)
                    val dataSize = sizeMatch!!.groupValues[1].toInt()
                    assertTrue(
                        "Truncated PWGRaster payload: need $dataSize bytes at $pos, total=${wire.size}",
                        pos + dataSize <= wire.size,
                    )
                    val pwgBytes = wire.copyOfRange(pos, pos + dataSize)
                    pos += dataSize
                    val decoded = PwgRasterDecoder.decodeSingle(pwgBytes)
                    pages.add(IvecPageFrame(vendorXml, xml, pwgBytes, decoded))
                }
                "EndJob" -> {
                    assertTrue("Dangling VendorCmd before EndJob", pendingVendorXml == null)
                    assertTrue("Duplicate EndJob", endJobXml == null)
                    endJobXml = xml
                }
                else -> {
                    setupXmls.add(xml)
                }
            }
        }

        assertTrue("Expected EndJob frame at end of stream", endJobXml != null)
        return ParsedIvecJob(setupXmls = setupXmls, pages = pages, endJobXml = endJobXml!!)
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int = 0): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in fromIndex..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readBe32(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)

    private fun readCString(buf: ByteArray, offset: Int, maxLen: Int = 64): String {
        var len = 0
        while (len < maxLen && buf[offset + len] != 0.toByte()) {
            len++
        }
        return String(buf, offset, len, Charsets.US_ASCII)
    }

    private fun collectRleOpcodes(
        pwgStream: ByteArray,
        expectMagic: Boolean = true,
    ): List<Int> {
        val opcodes = mutableListOf<Int>()
        var pos = if (expectMagic) 4 else 0
        while (pos < pwgStream.size) {
            val header = PwgPageHeader.fromBytes(pwgStream, pos)
            pos += PwgPageHeader.HEADER_SIZE
            val bpp = header.numColors
            var y = 0
            while (y < header.heightPx) {
                val lineRepeat = (pwgStream[pos++].toInt() and 0xFF) + 1
                var x = 0
                while (x < header.widthPx) {
                    val ctrl = pwgStream[pos++].toInt() and 0xFF
                    opcodes.add(ctrl)
                    if (ctrl <= 0x7F) {
                        pos += bpp
                        x += ctrl + 1
                    } else {
                        val count = 257 - ctrl
                        pos += count * bpp
                        x += count
                    }
                }
                y += lineRepeat
            }
        }
        return opcodes
    }

    @Test
    fun pwgPageHeaderEncodesExact1796BigEndianOffsetsAndRoundTrips() {
        val colorHeader = PwgPageHeader(
            widthPx = 2400,
            heightPx = 3413,
            hwResolutionX = 300,
            hwResolutionY = 600,
            gray = false,
            mediaType = "plain",
            duplex = true,
            tumble = true,
            numCopies = 3,
            pageSizePtWidth = 595,
            pageSizePtHeight = 842,
            imagingBBoxPt = intArrayOf(10, 14, 586, 834),
            imageBoxPx = intArrayOf(40, 59, 2440, 3472),
            totalPageCount = 4,
            alternatePrimary = 0x00FFFFFF,
            renderingIntent = "auto",
            pageSizeName = "A4",
        )

        val raw = colorHeader.toBytes()
        assertEquals(1796, raw.size)

        assertEquals("PwgRaster", readCString(raw, 0))
        for (i in 9 until 64) assertEquals(0.toByte(), raw[i])
        assertEquals("plain", readCString(raw, 128))
        for (i in (128 + 5) until 192) assertEquals(0.toByte(), raw[i])

        assertEquals(1, readBe32(raw, 272))
        assertEquals(300, readBe32(raw, 276))
        assertEquals(600, readBe32(raw, 280))
        assertEquals(10, readBe32(raw, 284))
        assertEquals(14, readBe32(raw, 288))
        assertEquals(586, readBe32(raw, 292))
        assertEquals(834, readBe32(raw, 296))
        assertEquals(3, readBe32(raw, 340))
        assertEquals(595, readBe32(raw, 352))
        assertEquals(842, readBe32(raw, 356))
        assertEquals(1, readBe32(raw, 368))
        assertEquals(2400, readBe32(raw, 372))
        assertEquals(3413, readBe32(raw, 376))
        assertEquals(8, readBe32(raw, 384))
        assertEquals(24, readBe32(raw, 388))
        assertEquals(2400 * 3, readBe32(raw, 392))
        assertEquals(19, readBe32(raw, 400))
        assertEquals(3, readBe32(raw, 420))
        assertEquals(4, readBe32(raw, 452))
        assertEquals(40, readBe32(raw, 464))
        assertEquals(59, readBe32(raw, 468))
        assertEquals(2440, readBe32(raw, 472))
        assertEquals(3472, readBe32(raw, 476))
        assertEquals(0x00FFFFFF, readBe32(raw, 480))
        assertEquals("auto", readCString(raw, 1668))
        assertEquals("A4", readCString(raw, 1732))

        assertEquals(colorHeader, PwgPageHeader.fromBytes(raw))

        // Verify grayscale header fields and max 63-char ASCII field NUL-termination
        val overlong = "X".repeat(80)
        val grayHeader = PwgPageHeader(
            widthPx = 1119,
            heightPx = 1705,
            resolution = 300,
            gray = true,
            mediaType = overlong,
            duplex = false,
            tumble = false,
            pageSizeName = "4x6",
        )
        val grayRaw = grayHeader.toBytes()
        assertEquals(0, readBe32(grayRaw, 272))
        assertEquals(0, readBe32(grayRaw, 368))
        assertEquals(8, readBe32(grayRaw, 384))
        assertEquals(8, readBe32(grayRaw, 388))
        assertEquals(1119, readBe32(grayRaw, 392))
        assertEquals(18, readBe32(grayRaw, 400))
        assertEquals(1, readBe32(grayRaw, 420))
        assertEquals(63, readCString(grayRaw, 128).length)
        assertEquals(0.toByte(), grayRaw[128 + 63])
        assertEquals("4x6", readCString(grayRaw, 1732))
    }

    @Test
    fun pwgRleEncodesBoundaryCasesWithoutEmitting0x80Opcode() {
        fun encodeAndVerifySingleRow(pixels: ByteArray, widthPx: Int, gray: Boolean): ByteArray {
            val header = PwgPageHeader(widthPx = widthPx, heightPx = 1, resolution = 300, gray = gray)
            val baos = ByteArrayOutputStream()
            val writer = PwgPageStreamWriter(baos, header, writeMagic = true)
            if (gray) writer.writeGrayRow(pixels) else writer.writeRgbRow(pixels)
            writer.finish()

            val stream = baos.toByteArray()
            val opcodes = collectRleOpcodes(stream, expectMagic = true)
            assertFalse("Illegal 0x80 opcode emitted for width=$widthPx gray=$gray", opcodes.contains(0x80))

            val decoded = PwgRasterDecoder.decodeSingle(stream)
            assertEquals(header, decoded.header)
            assertArrayEquals(pixels, decoded.pixels)
            return stream.copyOfRange(4 + PwgPageHeader.HEADER_SIZE + 1, stream.size)
        }

        // 1) 1-px literal -> 0x00 + pixel (both gray & RGB)
        val gray1 = encodeAndVerifySingleRow(byteArrayOf(0x42), 1, gray = true)
        assertArrayEquals(byteArrayOf(0x00, 0x42), gray1)

        val rgb1 = encodeAndVerifySingleRow(byteArrayOf(0x11, 0x22, 0x33), 1, gray = false)
        assertArrayEquals(byteArrayOf(0x00, 0x11, 0x22, 0x33), rgb1)

        // 2) 2-px literal -> 0xFF (257 - 2) + 2 pixels
        val gray2Lit = encodeAndVerifySingleRow(byteArrayOf(0x01, 0x02), 2, gray = true)
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0x01, 0x02), gray2Lit)

        // 3) 128-px repeat -> 0x7F (127) + 1 pixel
        val rgb128Rep = ByteArray(128 * 3) { i ->
            when (i % 3) {
                0 -> 0xAA.toByte()
                1 -> 0xBB.toByte()
                else -> 0xCC.toByte()
            }
        }
        val enc128Rep = encodeAndVerifySingleRow(rgb128Rep, 128, gray = false)
        assertArrayEquals(byteArrayOf(0x7F, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte()), enc128Rep)

        // 4) 129-px repeat -> 128-px repeat (0x7F) + 1-px literal (0x00)
        val gray129Rep = ByteArray(129) { 0x55 }
        val enc129Rep = encodeAndVerifySingleRow(gray129Rep, 129, gray = true)
        assertArrayEquals(byteArrayOf(0x7F, 0x55, 0x00, 0x55), enc129Rep)

        // 5) 130-px repeat -> 128-px repeat (0x7F) + 2-px repeat (0x01)
        val gray130Rep = ByteArray(130) { 0x55 }
        val enc130Rep = encodeAndVerifySingleRow(gray130Rep, 130, gray = true)
        assertArrayEquals(byteArrayOf(0x7F, 0x55, 0x01, 0x55), enc130Rep)

        // 6) 128-px literal -> 0x81 (257 - 128 = 129) + 128 pixels, never 0x80
        val gray128Lit = ByteArray(128) { i -> i.toByte() }
        val enc128Lit = encodeAndVerifySingleRow(gray128Lit, 128, gray = true)
        assertEquals(129, enc128Lit.size)
        assertEquals(0x81.toByte(), enc128Lit[0])

        val rgb128Lit = ByteArray(128 * 3) { i -> (i and 0xFF).toByte() }
        val encRgb128Lit = encodeAndVerifySingleRow(rgb128Lit, 128, gray = false)
        assertEquals(1 + 128 * 3, encRgb128Lit.size)
        assertEquals(0x81.toByte(), encRgb128Lit[0])

        // 7) 129-px literal -> 0x81 + 128 px, then 0x00 + 1 px
        val gray129Lit = ByteArray(129) { i -> i.toByte() }
        val enc129Lit = encodeAndVerifySingleRow(gray129Lit, 129, gray = true)
        assertEquals(129 + 2, enc129Lit.size)
        assertEquals(0x81.toByte(), enc129Lit[0])
        assertEquals(0x00.toByte(), enc129Lit[129])
        assertEquals(128.toByte(), enc129Lit[130])

        // 8) Mixed literal + repeat transitions: [1, 2, 2], [1, 2, 3, 3], [127 distinct, 9, 9, 8]
        val encMixed1 = encodeAndVerifySingleRow(byteArrayOf(1, 2, 2), 3, gray = true)
        assertArrayEquals(byteArrayOf(0x00, 1, 0x01, 2), encMixed1)

        val encMixed2 = encodeAndVerifySingleRow(byteArrayOf(1, 2, 3, 3), 4, gray = true)
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 1, 2, 0x01, 3), encMixed2)

        val mixed3 = ByteArray(130) { i ->
            when {
                i < 127 -> i.toByte()
                i < 129 -> 0xAA.toByte()
                else -> 0xBB.toByte()
            }
        }
        val encMixed3 = encodeAndVerifySingleRow(mixed3, 130, gray = true)
        assertEquals((257 - 127).toByte(), encMixed3[0]) // 0x82
        assertEquals(0x01.toByte(), encMixed3[128])
        assertEquals(0xAA.toByte(), encMixed3[129])
        assertEquals(0x00.toByte(), encMixed3[130])
        assertEquals(0xBB.toByte(), encMixed3[131])
    }

    @Test
    fun pwgPageStreamWriterSplitsOver256LineRepeatsAndRoundTripsMultiPage() {
        val header = PwgPageHeader(
            widthPx = 8,
            heightPx = 600,
            resolution = 300,
            gray = false,
            pageSizeName = "A4",
        )
        val baos = ByteArrayOutputStream()
        val writer = PwgPageStreamWriter(baos, header, writeMagic = true, maxLineRepeat = 256)
        writer.writeBlankRows(600)
        writer.finish()

        val bytes = baos.toByteArray()
        assertEquals("RaS2", String(bytes, 0, 4, Charsets.US_ASCII))
        assertFalse(collectRleOpcodes(bytes, expectMagic = true).contains(0x80))

        val decoded = PwgRasterDecoder.decodeSingle(bytes)
        assertEquals(listOf(256, 256, 88), decoded.lineRepeatCounts)
        assertEquals(600 * 8 * 3, decoded.pixels.size)
        assertTrue(decoded.pixels.all { it == 0xFF.toByte() })

        // Verify merging white explicit row with writeBlankRows, plus multi-page stream (page 2 without magic)
        val multiBaos = ByteArrayOutputStream()
        val h1 = PwgPageHeader(widthPx = 4, heightPx = 300, resolution = 300, gray = false, totalPageCount = 2)
        val w1 = PwgPageStreamWriter(multiBaos, h1, writeMagic = true)
        val whiteRgb = ByteArray(4 * 3) { 0xFF.toByte() }
        val redRgb = ByteArray(4 * 3) { i -> if (i % 3 == 0) 0xFF.toByte() else 0x00 }
        w1.writeRgbRow(whiteRgb)
        w1.writeBlankRows(298)
        w1.writeRgbRow(redRgb)
        w1.finish()

        val h2 = PwgPageHeader(widthPx = 4, heightPx = 3, resolution = 300, gray = true, totalPageCount = 2)
        val w2 = PwgPageStreamWriter(multiBaos, h2, writeMagic = false)
        w2.writeGrayRow(byteArrayOf(10, 20, 30, 40))
        w2.writeBlankRows(2)
        w2.finish()

        val pages = PwgRasterDecoder.decode(multiBaos.toByteArray())
        assertEquals(2, pages.size)
        assertEquals(listOf(256, 43, 1), pages[0].lineRepeatCounts)
        assertArrayEquals(whiteRgb, pages[0].row(0))
        assertArrayEquals(whiteRgb, pages[0].row(298))
        assertArrayEquals(redRgb, pages[0].row(299))

        assertEquals(listOf(1, 2), pages[1].lineRepeatCounts)
        assertArrayEquals(byteArrayOf(10, 20, 30, 40), pages[1].row(0))
        assertArrayEquals(byteArrayOf(-1, -1, -1, -1), pages[1].row(1))
        assertArrayEquals(byteArrayOf(-1, -1, -1, -1), pages[1].row(2))
    }

    @Test
    fun canonIvecPwgGeometryAndPixelExactRoundTripAcrossAllPapersAndModes() {
        data class ExpectedGeom(
            val paper: PaperSize,
            val dpi: Int,
            val w: Int,
            val h: Int,
            val ptW: Int,
            val ptH: Int,
            val iaPt: IntArray,
            val imgBox: IntArray,
            val pwgPaper: String,
            val pageSizeName: String,
        )

        val cases = listOf(
            ExpectedGeom(
                PaperSize.A4, 600, 4800, 6826, 595, 842,
                intArrayOf(10, 14, 586, 834), intArrayOf(80, 119, 4880, 6945),
                "iso_a4_210x297mm", "A4",
            ),
            ExpectedGeom(
                PaperSize.A4, 300, 2400, 3413, 595, 842,
                intArrayOf(10, 14, 586, 834), intArrayOf(40, 59, 2440, 3472),
                "iso_a4_210x297mm", "A4",
            ),
            ExpectedGeom(
                PaperSize.LETTER, 600, 4800, 6411, 612, 792,
                intArrayOf(18, 14, 594, 784), intArrayOf(151, 118, 4951, 6529),
                "na_letter_8.5x11in", "Letter",
            ),
            ExpectedGeom(
                PaperSize.LETTER, 300, 2400, 3205, 612, 792,
                intArrayOf(18, 14, 594, 784), intArrayOf(75, 59, 2475, 3264),
                "na_letter_8.5x11in", "Letter",
            ),
            ExpectedGeom(
                PaperSize.PHOTO_4X6, 600, 2239, 3411, 288, 432,
                intArrayOf(10, 14, 278, 424), intArrayOf(80, 118, 2319, 3529),
                "na_index-4x6_4x6in", "4x6",
            ),
            ExpectedGeom(
                PaperSize.PHOTO_4X6, 300, 1119, 1705, 288, 432,
                intArrayOf(10, 14, 278, 424), intArrayOf(40, 59, 1159, 1764),
                "na_index-4x6_4x6in", "4x6",
            ),
        )

        val modesByDpi = mapOf(
            300 to listOf(PrintMode.FAST_300_COLOR, PrintMode.FAST_300_MONO),
            600 to listOf(PrintMode.STANDARD_600_COLOR, PrintMode.STANDARD_600_MONO),
        )

        for (spec in cases) {
            for (mode in modesByDpi.getValue(spec.dpi)) {
                val out = ByteArrayOutputStream()
                val enc = CanonIvecPwgEncoder(
                    out = out,
                    paperSize = spec.paper,
                    printMode = mode,
                    totalPagesHint = 1,
                    clock = { "20261207103542" },
                )
                assertEquals(spec.dpi, enc.dpi)
                assertEquals(spec.w, enc.printableWidthPx)
                assertEquals(spec.h, enc.printableHeightPx)

                val row0 = IntArray(spec.w) { x ->
                    when {
                        x == 0 -> 0xFFFF0000.toInt() // pure red
                        x == 1 -> 0xFF00FF00.toInt() // pure green
                        x == 2 -> 0xFF0000FF.toInt() // pure blue
                        x == 3 -> 0x80FF0000.toInt() // 50% alpha red over white -> (255, 127, 127)
                        x == 4 -> 0x00123456 // 0% alpha -> pure white (255, 255, 255)
                        x < 200 -> (0xFF shl 24) or ((x and 0xFF) shl 16) or (((x * 3) and 0xFF) shl 8) or ((x * 7) and 0xFF)
                        else -> 0xFFFFFFFF.toInt()
                    }
                }
                val midSlice = intArrayOf(0xFF102030.toInt(), 0xFF405060.toInt(), 0xFF708090.toInt())

                enc.startJob()
                enc.beginPage()
                enc.addArgbLine(row0)
                enc.addBlankLines(100)
                // Write a narrow slice starting at offset 1 -> [0x405060, 0x708090], padded with white
                enc.addArgbLine(midSlice, offset = 1, width = 2)
                enc.endPage()
                enc.endJob()

                val parsed = parseIvecStream(out.toByteArray())
                assertEquals(1, parsed.pages.size)
                val page = parsed.pages[0]
                val hdr = page.decoded.header

                // Canon NCCe optimization=false -> ALWAYS 24-bit sRGB PWG Raster
                assertFalse(hdr.gray)
                assertEquals(19, hdr.colorSpace)
                assertEquals(8, hdr.bitsPerColor)
                assertEquals(24, hdr.bitsPerPixel)
                assertEquals(3, hdr.numColors)
                assertEquals(spec.w * 3, hdr.bytesPerLine)
                assertEquals(1, hdr.totalPageCount)
                assertEquals(spec.dpi, hdr.hwResolutionX)
                assertEquals(spec.dpi, hdr.hwResolutionY)
                assertEquals(spec.w, hdr.widthPx)
                assertEquals(spec.h, hdr.heightPx)
                assertEquals(spec.ptW, hdr.pageSizePtWidth)
                assertEquals(spec.ptH, hdr.pageSizePtHeight)
                assertArrayEquals(spec.iaPt, hdr.imagingBBoxPt)
                assertArrayEquals(spec.imgBox, hdr.imageBoxPx)
                assertEquals(spec.pageSizeName, hdr.pageSizeName)
                assertEquals("stationery", hdr.mediaType)
                assertEquals("auto", hdr.renderingIntent)

                assertFalse(collectRleOpcodes(page.pwgBytes, expectMagic = true).contains(0x80))

                // Verify pixel-exact RGB or Rec.709 grayscale triple values on decoded page
                for (x in 0 until 205) {
                    val px = row0[x]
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
                    val expectedArgb = if (mode.isColor) {
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    } else {
                        val y = (2126 * r + 7152 * g + 722 * b) / 10000
                        (0xFF shl 24) or (y shl 16) or (y shl 8) or y
                    }
                    assertEquals(
                        "Pixel mismatch at (${spec.paper}, ${mode.id}) x=$x",
                        expectedArgb,
                        page.decoded.pixelArgb(x, 0),
                    )
                }

                // Check specific Rec.709 & alpha values
                if (mode.isColor) {
                    assertEquals(0xFFFF7F7F.toInt(), page.decoded.pixelArgb(3, 0))
                    assertEquals(0xFFFFFFFF.toInt(), page.decoded.pixelArgb(4, 0))
                    assertEquals(0xFF405060.toInt(), page.decoded.pixelArgb(0, 101))
                    assertEquals(0xFF708090.toInt(), page.decoded.pixelArgb(1, 101))
                    assertEquals(0xFFFFFFFF.toInt(), page.decoded.pixelArgb(2, 101))
                } else {
                    assertEquals(0xFF363636.toInt(), page.decoded.pixelArgb(0, 0)) // red -> Y=54 (0x36)
                    assertEquals(0xFFB6B6B6.toInt(), page.decoded.pixelArgb(1, 0)) // green -> Y=182 (0xB6)
                    assertEquals(0xFF121212.toInt(), page.decoded.pixelArgb(2, 0)) // blue -> Y=18 (0x12)
                    assertEquals(0xFF9A9A9A.toInt(), page.decoded.pixelArgb(3, 0)) // 50% red on white -> Y=154 (0x9A)
                    assertEquals(0xFFFFFFFF.toInt(), page.decoded.pixelArgb(4, 0))
                    val ySlice0 = (2126 * 0x40 + 7152 * 0x50 + 722 * 0x60) / 10000
                    assertEquals(
                        (0xFF shl 24) or (ySlice0 shl 16) or (ySlice0 shl 8) or ySlice0,
                        page.decoded.pixelArgb(0, 101),
                    )
                    assertEquals(0xFFFFFFFF.toInt(), page.decoded.pixelArgb(2, 101))
                }

                // Check SetConfiguration tags
                val setConfigXml = parsed.setupXmls.last()
                assertTrue(setConfigXml.contains("<ivec:papersize>${spec.pwgPaper}</ivec:papersize>"))
                val expectedPaperType = if (spec.paper == PaperSize.PHOTO_4X6) "photopaper" else "stationery"
                assertTrue(setConfigXml.contains("<ivec:papertype>$expectedPaperType</ivec:papertype>"))
                val expectedColor = if (mode.isColor) "color" else "monochrome"
                assertTrue(setConfigXml.contains("<ivec:printcolormode>$expectedColor</ivec:printcolormode>"))
                if (spec.dpi == 300 && spec.paper != PaperSize.PHOTO_4X6) {
                    assertTrue(setConfigXml.contains("<ivec:printquality>fast_draft</ivec:printquality>"))
                } else {
                    assertFalse(setConfigXml.contains("printquality"))
                }
            }
        }
    }

    @Test
    fun canonIvecPwgExactXmlDeclarationsTagsAndProtocolVersions() {
        val outV2 = ByteArrayOutputStream()
        val encV2 = CanonIvecPwgEncoder(
            out = outV2,
            paperSize = PaperSize.A4,
            printMode = PrintMode.FAST_300_MONO,
            protocolVersion = 2,
            hostEnv = "android",
            totalPagesHint = 1,
            clock = { "20261207103542" },
        )
        encV2.startJob()
        encV2.beginPage()
        encV2.addBlankLines(encV2.printableHeightPx)
        encV2.endPage()
        encV2.endJob()

        val parsedV2 = parseIvecStream(outV2.toByteArray())
        assertEquals(3, parsedV2.setupXmls.size)

        val expectedStartJobV2 =
            """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/" xmlns:vcn="http://www.canon.com/ns/cmd/2008/07/canon/"><ivec:contents><ivec:operation>StartJob</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000002</ivec:jobID><ivec:bidi>0</ivec:bidi><vcn:forcepmdetection>OFF</vcn:forcepmdetection><ivec:jobname/><ivec:username/><ivec:computername/><ivec:job_description><![CDATA[]]></ivec:job_description><vcn:host_environment>android</vcn:host_environment></ivec:param_set></ivec:contents></cmd>"""
        assertEquals(expectedStartJobV2, parsedV2.setupXmls[0])

        // SetJobConfiguration MUST have <?xml version="1.0" encoding="utf-8"?> WITHOUT space before ?>
        val expectedSetJobConfigV2 =
            """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>SetJobConfiguration</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000002</ivec:jobID><ivec:mismatch_mode>none</ivec:mismatch_mode><ivec:datetime>20261207103542</ivec:datetime></ivec:param_set></ivec:contents></cmd>"""
        assertEquals(expectedSetJobConfigV2, parsedV2.setupXmls[1])

        val expectedSetConfigV2 =
            """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>SetConfiguration</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000002</ivec:jobID><ivec:papersize>iso_a4_210x297mm</ivec:papersize><ivec:papertype>stationery</ivec:papertype><ivec:borderlessprint>OFF</ivec:borderlessprint><ivec:printcolormode>monochrome</ivec:printcolormode><ivec:duplexprint>OFF</ivec:duplexprint><ivec:printquality>fast_draft</ivec:printquality></ivec:param_set></ivec:contents></cmd>"""
        assertEquals(expectedSetConfigV2, parsedV2.setupXmls[2])

        val pageV2 = parsedV2.pages[0]
        val expectedVendorV2 =
            """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/" xmlns:vcn="http://www.canon.com/ns/cmd/2008/07/canon/"><ivec:contents><ivec:operation>VendorCmd</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000002</ivec:jobID><vcn:ijoperation>SetPageConfiguration</vcn:ijoperation><vcn:nextpage>OFF</vcn:nextpage></ivec:param_set></ivec:contents></cmd>"""
        assertEquals(expectedVendorV2, pageV2.vendorCmdXml)

        val expectedSendDataV2 =
            """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>SendData</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000002</ivec:jobID><ivec:format>PWGRaster</ivec:format><ivec:datasize>${pageV2.pwgBytes.size}</ivec:datasize></ivec:param_set></ivec:contents></cmd>"""
        assertEquals(expectedSendDataV2, pageV2.sendDataXml)

        val expectedEndJobV2 =
            """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>EndJob</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000002</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
        assertEquals(expectedEndJobV2, parsedV2.endJobXml)

        // Protocol version 1 omits SetJobConfiguration and uses jobID=00000001
        val outV1 = ByteArrayOutputStream()
        val encV1 = CanonIvecPwgEncoder(
            out = outV1,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.FAST_300_COLOR,
            protocolVersion = 1,
            hostEnv = "linux",
            totalPagesHint = 1,
        )
        encV1.startJob()
        encV1.beginPage()
        encV1.endPage()
        encV1.endJob()

        val parsedV1 = parseIvecStream(outV1.toByteArray())
        assertEquals(2, parsedV1.setupXmls.size)
        assertFalse(parsedV1.setupXmls.any { it.contains("SetJobConfiguration") })
        assertTrue(parsedV1.setupXmls[0].contains("<ivec:jobID>00000001</ivec:jobID>"))
        assertTrue(parsedV1.setupXmls[0].contains("<vcn:host_environment>linux</vcn:host_environment>"))
        assertTrue(parsedV1.setupXmls[1].contains("<ivec:papersize>na_index-4x6_4x6in</ivec:papersize>"))
        assertTrue(parsedV1.setupXmls[1].contains("<ivec:papertype>photopaper</ivec:papertype>"))
        assertFalse(parsedV1.setupXmls[1].contains("printquality"))
        assertEquals(IvecCommands.END_JOB_V1, parsedV1.endJobXml)
    }

    @Test
    fun canonIvecPwgMultiPageNextPageAndDatasizeWithAndWithoutHint() {
        fun encodeMultiPage(pageCount: Int, totalPagesHint: Int, checkStreamingFlush: Boolean = false): ParsedIvecJob {
            val out = ByteArrayOutputStream()
            val enc = CanonIvecPwgEncoder(
                out = out,
                paperSize = PaperSize.PHOTO_4X6,
                printMode = PrintMode.FAST_300_COLOR,
                totalPagesHint = totalPagesHint,
                clock = { "20261207103542" },
            )
            enc.startJob()
            var bytesAfterPage1 = 0
            for (p in 0 until pageCount) {
                enc.beginPage()
                val markerRow = IntArray(enc.printableWidthPx) { x ->
                    if (x == p) 0xFF112233.toInt() else 0xFFFFFFFF.toInt()
                }
                enc.addArgbLine(markerRow)
                enc.addBlankLines(enc.printableHeightPx - 1)
                enc.endPage()
                if (p == 0) {
                    bytesAfterPage1 = out.size()
                }
            }
            if (checkStreamingFlush && pageCount > 1 && totalPagesHint >= pageCount) {
                val streamedSoFar = String(out.toByteArray(), 0, bytesAfterPage1, Charsets.UTF_8)
                assertTrue(
                    "Expected page 1 to flush immediately when totalPagesHint=$totalPagesHint",
                    streamedSoFar.contains("<vcn:nextpage>ON</vcn:nextpage>"),
                )
            }
            enc.endJob()

            val parsed = parseIvecStream(out.toByteArray())
            assertEquals(pageCount, parsed.pages.size)
            for (p in 0 until pageCount) {
                val expectedNext = if (p < pageCount - 1) "ON" else "OFF"
                val frame = parsed.pages[p]
                assertTrue(
                    "Page ${p + 1}/$pageCount expected nextpage=$expectedNext",
                    frame.vendorCmdXml.contains("<vcn:nextpage>$expectedNext</vcn:nextpage>"),
                )
                assertTrue(
                    frame.sendDataXml.contains("<ivec:datasize>${frame.pwgBytes.size}</ivec:datasize>"),
                )
                assertEquals(0xFF112233.toInt(), frame.decoded.pixelArgb(p, 0))
                assertEquals(0xFFFFFFFF.toInt(), frame.decoded.pixelArgb(p + 1, 0))
            }
            return parsed
        }

        // Single-page with and without hint
        encodeMultiPage(pageCount = 1, totalPagesHint = 0)
        encodeMultiPage(pageCount = 1, totalPagesHint = 1)

        // Multi-page (3 pages) without hint (totalPagesHint = 0) -> ON, ON, OFF
        encodeMultiPage(pageCount = 3, totalPagesHint = 0)

        // Multi-page (3 pages) with exact hint (totalPagesHint = 3) -> ON, ON, OFF + immediate streaming
        encodeMultiPage(pageCount = 3, totalPagesHint = 3, checkStreamingFlush = true)

        // Multi-page (2 pages) with underestimated hint (totalPagesHint = 1) -> ON, OFF
        encodeMultiPage(pageCount = 2, totalPagesHint = 1)
    }
}
