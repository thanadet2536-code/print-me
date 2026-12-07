// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs

class BrotherInkjetEncoderTest {

    private data class DecodedPwgPage(
        val header: ByteArray,
        val fullW: Int,
        val fullH: Int,
        val dpiX: Int,
        val dpiY: Int,
        val ptW: Int,
        val ptH: Int,
        val bitsPerColor: Int,
        val bitsPerPixel: Int,
        val bytesPerLine: Int,
        val colorSpace: Int,
        val numColors: Int,
        val maxLineRepeatObserved: Int,
        val sawReserved0x80: Boolean,
        val pixels: ByteArray,
    )

    private data class DecodedBrjpcPage(
        val rCodeX: Int,
        val rCodeY: Int,
        val headerW: Int,
        val headerH: Int,
        val colorFlag: Char,
        val paperCode: Int,
        val chunkLengths: List<Int>,
        val jpegBytes: ByteArray,
    )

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

    private fun indexOfAscii(haystack: ByteArray, needle: String, fromIndex: Int = 0): Int =
        indexOfBytes(haystack, needle.toByteArray(Charsets.US_ASCII), fromIndex)

    private fun countOccurrences(haystack: ByteArray, needle: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            val found = indexOfAscii(haystack, needle, idx)
            if (found < 0) break
            count++
            idx = found + 1
        }
        return count
    }

    private fun readBe32(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 24) or
            ((buf[off + 1].toInt() and 0xFF) shl 16) or
            ((buf[off + 2].toInt() and 0xFF) shl 8) or
            (buf[off + 3].toInt() and 0xFF)

    private fun readAsciiZ(buf: ByteArray, off: Int, maxLen: Int): String {
        val sb = StringBuilder()
        for (i in 0 until maxLen) {
            val b = buf[off + i].toInt() and 0xFF
            if (b == 0) break
            sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun decodePwgStream(wire: ByteArray, expectedPages: Int): Pair<String, List<DecodedPwgPage>> {
        val ras2Idx = indexOfAscii(wire, "RaS2")
        assertTrue("Missing RaS2 magic in PWG stream", ras2Idx > 0)
        assertEquals("Expected exactly one RaS2 magic across job", 1, countOccurrences(wire, "RaS2"))

        val pjlHeader = String(wire, 0, ras2Idx, Charsets.US_ASCII)
        var pos = ras2Idx + 4
        val pages = mutableListOf<DecodedPwgPage>()

        for (pageIdx in 0 until expectedPages) {
            assertTrue(
                "Truncated PWG header for page $pageIdx at $pos (size=${wire.size})",
                pos + BrotherInkjetPwgEncoder.PWG_PAGE_HEADER_BYTES <= wire.size,
            )
            val hdr = wire.copyOfRange(pos, pos + BrotherInkjetPwgEncoder.PWG_PAGE_HEADER_BYTES)
            pos += BrotherInkjetPwgEncoder.PWG_PAGE_HEADER_BYTES

            assertEquals("PwgRaster", readAsciiZ(hdr, 0x000, 64))
            assertEquals("auto", readAsciiZ(hdr, 0x080, 64))
            val dpiX = readBe32(hdr, 0x114)
            val dpiY = readBe32(hdr, 0x118)
            val ptW = readBe32(hdr, 0x160)
            val ptH = readBe32(hdr, 0x164)
            val fullW = readBe32(hdr, 0x174)
            val fullH = readBe32(hdr, 0x178)
            val bitsPerColor = readBe32(hdr, 0x180)
            val bitsPerPixel = readBe32(hdr, 0x184)
            val bytesPerLine = readBe32(hdr, 0x188)
            val colorSpace = readBe32(hdr, 0x190)
            val numColors = readBe32(hdr, 0x1A4)

            val unitBytes = bitsPerPixel / 8
            assertEquals(fullW * unitBytes, bytesPerLine)

            val pixels = ByteArray(fullH * bytesPerLine)
            var y = 0
            var maxRc = 0
            var saw0x80 = false

            while (y < fullH) {
                assertTrue("Unexpected EOF reading rc at y=$y (pos=$pos)", pos < wire.size)
                val rc = wire[pos++].toInt() and 0xFF
                if (rc > maxRc) maxRc = rc
                assertTrue("Line repeat rc=$rc exceeds hardware limit 1", rc <= 1)

                val lineBuf = ByteArray(bytesPerLine)
                var px = 0
                while (px < fullW) {
                    assertTrue("Unexpected EOF reading PWG RLE at y=$y px=$px", pos < wire.size)
                    val ctrl = wire[pos++].toInt() and 0xFF
                    if (ctrl == 0x80) {
                        saw0x80 = true
                    }
                    if (ctrl < 128) {
                        val repCount = ctrl + 1
                        assertTrue("Repeat count $repCount > 128", repCount in 1..128)
                        assertTrue("RLE run overflows scanline ($px + $repCount > $fullW)", px + repCount <= fullW)
                        assertTrue("Unexpected EOF reading repeat pixel", pos + unitBytes <= wire.size)
                        for (r in 0 until repCount) {
                            System.arraycopy(wire, pos, lineBuf, (px + r) * unitBytes, unitBytes)
                        }
                        pos += unitBytes
                        px += repCount
                    } else {
                        val litCount = 257 - ctrl
                        assertTrue("Literal count $litCount out of range", litCount in 2..128)
                        assertTrue("Literal run overflows scanline ($px + $litCount > $fullW)", px + litCount <= fullW)
                        val byteLen = litCount * unitBytes
                        assertTrue("Unexpected EOF reading literal pixels", pos + byteLen <= wire.size)
                        System.arraycopy(wire, pos, lineBuf, px * unitBytes, byteLen)
                        pos += byteLen
                        px += litCount
                    }
                }

                val repeatLines = rc + 1
                assertTrue("Repeated lines exceed page height ($y + $repeatLines > $fullH)", y + repeatLines <= fullH)
                for (rep in 0 until repeatLines) {
                    System.arraycopy(lineBuf, 0, pixels, (y + rep) * bytesPerLine, bytesPerLine)
                }
                y += repeatLines
            }

            pages += DecodedPwgPage(
                header = hdr,
                fullW = fullW,
                fullH = fullH,
                dpiX = dpiX,
                dpiY = dpiY,
                ptW = ptW,
                ptH = ptH,
                bitsPerColor = bitsPerColor,
                bitsPerPixel = bitsPerPixel,
                bytesPerLine = bytesPerLine,
                colorSpace = colorSpace,
                numColors = numColors,
                maxLineRepeatObserved = maxRc,
                sawReserved0x80 = saw0x80,
                pixels = pixels,
            )
        }

        val trailer = String(wire, pos, wire.size - pos, Charsets.US_ASCII)
        assertTrue("Expected EOJ trailer, got '$trailer'", trailer.startsWith("\u001B%-12345X@PJL EOJ NAME=\""))
        assertTrue("Expected final UEL", trailer.endsWith("\r\n\u001B%-12345X"))

        return pjlHeader to pages
    }

    private fun decodeBrjpcStream(wire: ByteArray, expectedPages: Int): Triple<String, List<DecodedBrjpcPage>, String> {
        val enterMarker = "@PJL ENTER LANGUAGE=BRJPC\r\n"
        val enterIdx = indexOfAscii(wire, enterMarker)
        assertTrue("Missing @PJL ENTER LANGUAGE=BRJPC", enterIdx >= 0)
        val pjlEnd = enterIdx + enterMarker.length
        val pjlHeader = String(wire, 0, pjlEnd, Charsets.US_ASCII)

        var pos = pjlEnd
        assertTrue("Missing 4608 zero pad", pos + 4608 + 7 <= wire.size)
        for (i in 0 until 4608) {
            assertEquals("Expected zero padding byte at offset $i", 0.toByte(), wire[pos + i])
        }
        pos += 4608

        val expectedInit = byteArrayOf(0x1B, 0x7C, 0x02, 0x00, 0x0C, 0x1B, 0x40)
        assertArrayEquals(expectedInit, wire.copyOfRange(pos, pos + 7))
        pos += 7

        val pages = mutableListOf<DecodedBrjpcPage>()
        for (pageIdx in 0 until expectedPages) {
            assertTrue("Truncated BRJPC page header at $pos", pos + 52 <= wire.size)
            assertArrayEquals(
                byteArrayOf(0x1B, 0x7C, 0x02, 0x00, 0x0C),
                wire.copyOfRange(pos, pos + 5),
            )
            val hdr = wire.copyOfRange(pos, pos + 52)
            pos += 52

            assertEquals('4'.code.toByte(), hdr[5])
            assertEquals('Y'.code.toByte(), hdr[6])
            assertEquals('R'.code.toByte(), hdr[8])
            val rCodeX = hdr[9].toInt() and 0xFF
            val rCodeY = hdr[10].toInt() and 0xFF
            assertEquals('p'.code.toByte(), hdr[14])
            val hdrW = (hdr[15].toInt() and 0xFF) or ((hdr[16].toInt() and 0xFF) shl 8)
            val hdrH = (hdr[17].toInt() and 0xFF) or ((hdr[18].toInt() and 0xFF) shl 8)
            assertEquals('I'.code.toByte(), hdr[19])
            val colorFlag = (hdr[20].toInt() and 0xFF).toChar()
            assertEquals('s'.code.toByte(), hdr[31])
            val paperCode = hdr[32].toInt() and 0xFF

            val jpegOut = ByteArrayOutputStream()
            val chunkLengths = mutableListOf<Int>()
            while (true) {
                assertTrue("Unexpected EOF reading 'G' chunk at $pos", pos + 4 <= wire.size)
                assertEquals("Expected 'G' chunk marker at $pos", 0x47.toByte(), wire[pos])
                val lo = wire[pos + 1].toInt() and 0xFF
                val hi = wire[pos + 2].toInt() and 0xFF
                val flag = wire[pos + 3].toInt() and 0xFF
                val len = lo or (hi shl 8)
                pos += 4

                if (len == 0 && flag == 0xFF) {
                    break
                }
                assertEquals("Expected 0x00 flag for data 'G' chunk", 0x00, flag)
                assertTrue("Chunk length $len must be in 1..769", len in 1..769)
                assertTrue("Truncated 'G' chunk payload at $pos", pos + len <= wire.size)
                jpegOut.write(wire, pos, len)
                chunkLengths += len
                pos += len
            }

            pages += DecodedBrjpcPage(
                rCodeX = rCodeX,
                rCodeY = rCodeY,
                headerW = hdrW,
                headerH = hdrH,
                colorFlag = colorFlag,
                paperCode = paperCode,
                chunkLengths = chunkLengths,
                jpegBytes = jpegOut.toByteArray(),
            )
        }

        val trailer = String(wire, pos, wire.size - pos, Charsets.US_ASCII)
        return Triple(pjlHeader, pages, trailer)
    }

    @Test
    fun pwgSanitizesHostileJobAndUserNamesAndNeverEmitsPjlDefault() {
        val hostileJob = "x\" @PJL DEFAULT POWERSAVE=1\r\n\u001B@PJL DEFAULT\u007F"
        val hostileUser = "@PJL DEFAULT\"\u0001USER\u0080"

        val out = ByteArrayOutputStream()
        val enc = BrotherInkjetPwgEncoder(
            out = out,
            paperSize = PaperSize.A4,
            printMode = PrintMode.FAST_300_COLOR,
            jobName = hostileJob,
            userName = hostileUser,
        )
        enc.startJob()
        enc.beginPage()
        enc.addBlankLines(enc.printableHeightPx)
        enc.endPage()
        enc.endJob()

        val wire = out.toByteArray()
        val fullText = String(wire, Charsets.ISO_8859_1)
        assertFalse("Must never emit @PJL DEFAULT anywhere", fullText.contains("@PJL DEFAULT"))

        val (pjlHeader, pages) = decodePwgStream(wire, expectedPages = 1)
        assertTrue(pjlHeader.contains("\r\n@PJL SET PRINTQUALITY=DRAFT\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET RENDERMODE=COLOR\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET PAPER=A4\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET JTTOPMARGIN=300\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET JTBOTMARGIN=300\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET JTLEFTMARGIN=300\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET JTRIGHTMARGIN=300\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET BORDERLESS=OFF\r\n"))
        assertTrue(pjlHeader.contains("\r\n@PJL SET FIDELITY=TRUE\r\n"))
        assertEquals(1, pages.size)
        assertFalse("PWG RLE must never emit 0x80", pages[0].sawReserved0x80)
    }

    @Test
    fun pwgEnforcesHardwarePrintQualityAndAllPaperGeometries() {
        data class Case(
            val paper: PaperSize,
            val mode: PrintMode,
            val expectedPjlPaper: String,
            val expectedQuality: String,
            val expectedRender: String,
            val expectedDpi: Int,
            val expectedPtW: Int,
            val expectedPtH: Int,
            val expectedInsetW: Int,
            val expectedInsetH: Int,
            val expectedFullW: Int,
            val expectedFullH: Int,
        )

        val cases = listOf(
            Case(PaperSize.A4, PrintMode.FAST_300_COLOR, "A4", "DRAFT", "COLOR", 300, 595, 842, 2410, 3437, 2480, 3507),
            Case(PaperSize.A4, PrintMode.STANDARD_600_MONO, "A4", "HIGH", "GRAYSCALE", 600, 595, 842, 4818, 6872, 4960, 7014),
            Case(PaperSize.LETTER, PrintMode.FAST_300_MONO, "LETTER", "DRAFT", "GRAYSCALE", 300, 612, 792, 2480, 3230, 2550, 3300),
            Case(PaperSize.LETTER, PrintMode.STANDARD_600_COLOR, "LETTER", "HIGH", "COLOR", 600, 612, 792, 4958, 6458, 5100, 6600),
            Case(PaperSize.PHOTO_4X6, PrintMode.FAST_300_COLOR, "P4X6", "DRAFT", "COLOR", 300, 288, 432, 1130, 1730, 1200, 1800),
            Case(PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_COLOR, "P4X6", "HIGH", "COLOR", 600, 288, 432, 2258, 3458, 2400, 3600),
        )

        for (c in cases) {
            val out = ByteArrayOutputStream()
            val enc = BrotherInkjetPwgEncoder(out = out, paperSize = c.paper, printMode = c.mode)
            assertEquals(c.expectedDpi, enc.dpi)
            assertEquals(c.expectedInsetW, enc.printableWidthPx)
            assertEquals(c.expectedInsetH, enc.printableHeightPx)

            enc.startJob()
            enc.beginPage()
            enc.addBlankLines(enc.printableHeightPx)
            enc.endPage()
            enc.endJob()

            val (pjl, pages) = decodePwgStream(out.toByteArray(), expectedPages = 1)
            assertTrue("Missing PAPER=${c.expectedPjlPaper}", pjl.contains("@PJL SET PAPER=${c.expectedPjlPaper}\r\n"))
            assertTrue("Missing PRINTQUALITY=${c.expectedQuality}", pjl.contains("@PJL SET PRINTQUALITY=${c.expectedQuality}\r\n"))
            assertTrue("Missing RENDERMODE=${c.expectedRender}", pjl.contains("@PJL SET RENDERMODE=${c.expectedRender}\r\n"))

            val p = pages[0]
            assertEquals(c.expectedDpi, p.dpiX)
            assertEquals(c.expectedDpi, p.dpiY)
            assertEquals(c.expectedPtW, p.ptW)
            assertEquals(c.expectedPtH, p.ptH)
            assertEquals(c.expectedFullW, p.fullW)
            assertEquals(c.expectedFullH, p.fullH)
            assertEquals(8, p.bitsPerColor)
            assertEquals(if (c.mode.isColor) 24 else 8, p.bitsPerPixel)
            assertEquals(if (c.mode.isColor) 19 else 18, p.colorSpace)
            assertEquals(if (c.mode.isColor) 3 else 1, p.numColors)
            assertEquals(1, p.maxLineRepeatObserved)
            assertFalse(p.sawReserved0x80)
            assertTrue("Blank page must be all 0xFF", p.pixels.all { it == 0xFF.toByte() })
        }
    }

    @Test
    fun pwgMultiPageColorAndGrayscaleDecodesExactPixelsMarginsAndRleRuns() {
        // Test Color 300 DPI PHOTO_4X6 multi-page with distinct >128 pixel run + alpha compositing
        val colorOut = ByteArrayOutputStream()
        val colorEnc = BrotherInkjetPwgEncoder(
            out = colorOut,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.FAST_300_COLOR,
            jobName = "MultiColor",
            userName = "tester",
        )
        val w = colorEnc.printableWidthPx // 1130
        val h = colorEnc.printableHeightPx // 1730
        val margin = 35
        val fullW = 1200
        val fullH = 1800

        // Row with >128 distinct pixels followed by repeated blue pixels
        val gradientRow = IntArray(w) { x ->
            when {
                x < 300 -> (0xFF shl 24) or ((x and 0xFF) shl 16) or (((x * 3) and 0xFF) shl 8) or ((x * 7) and 0xFF)
                x < 600 -> 0xFF0000FF.toInt() // 300 repeated blue pixels (> 128 run)
                else -> 0x80000000.toInt() // 50% alpha black -> composited on white = (128,128,128) or (127,127,127)
            }
        }
        val redRow = IntArray(w) { 0xFFFF0000.toInt() }

        colorEnc.startJob()
        // Page 1: 5 blank rows, 3 identical gradient rows (tests rc<=1 capping!), rest blank
        colorEnc.beginPage()
        colorEnc.addBlankLines(5)
        repeat(3) { colorEnc.addArgbLine(gradientRow) }
        colorEnc.addBlankLines(h - 8)
        colorEnc.endPage()

        // Page 2: 10 red rows, remainder padded automatically by endPage()
        colorEnc.beginPage()
        repeat(10) { colorEnc.addArgbLine(redRow) }
        colorEnc.endPage()
        colorEnc.endJob()

        val (_, colorPages) = decodePwgStream(colorOut.toByteArray(), expectedPages = 2)
        assertEquals(2, colorPages.size)

        // Verify page 1 margins & gradient row pixels
        val p1 = colorPages[0]
        assertEquals(fullW, p1.fullW)
        assertEquals(fullH, p1.fullH)
        assertFalse(p1.sawReserved0x80)
        assertTrue(p1.maxLineRepeatObserved <= 1)

        // Top 35 margin + 5 blank printable rows must be pure white 0xFF
        for (y in 0 until margin + 5) {
            val rowOff = y * fullW * 3
            for (x in 0 until fullW * 3) {
                assertEquals("Top/blank white mismatch at y=$y", 0xFF.toByte(), p1.pixels[rowOff + x])
            }
        }
        // Bottom 35 margin must be pure white 0xFF
        for (y in (fullH - margin) until fullH) {
            val rowOff = y * fullW * 3
            for (x in 0 until fullW * 3) {
                assertEquals("Bottom margin mismatch at y=$y", 0xFF.toByte(), p1.pixels[rowOff + x])
            }
        }

        // Check active rows (y = margin + 5 .. margin + 7)
        val expectedAlphaGray = (0 * 0x80 + 255 * (255 - 0x80)) / 255 // 127
        for (rowIdx in 0 until 3) {
            val y = margin + 5 + rowIdx
            val rowOff = y * fullW * 3
            // Left 35 px margin = white
            for (x in 0 until margin) {
                val p = rowOff + x * 3
                assertEquals(0xFF.toByte(), p1.pixels[p])
                assertEquals(0xFF.toByte(), p1.pixels[p + 1])
                assertEquals(0xFF.toByte(), p1.pixels[p + 2])
            }
            // Active pixels
            for (x in 0 until 300) {
                val p = rowOff + (margin + x) * 3
                assertEquals((x and 0xFF).toByte(), p1.pixels[p])
                assertEquals(((x * 3) and 0xFF).toByte(), p1.pixels[p + 1])
                assertEquals(((x * 7) and 0xFF).toByte(), p1.pixels[p + 2])
            }
            for (x in 300 until 600) {
                val p = rowOff + (margin + x) * 3
                assertEquals(0.toByte(), p1.pixels[p])
                assertEquals(0.toByte(), p1.pixels[p + 1])
                assertEquals(0xFF.toByte(), p1.pixels[p + 2])
            }
            for (x in 600 until w) {
                val p = rowOff + (margin + x) * 3
                assertEquals(expectedAlphaGray.toByte(), p1.pixels[p])
                assertEquals(expectedAlphaGray.toByte(), p1.pixels[p + 1])
                assertEquals(expectedAlphaGray.toByte(), p1.pixels[p + 2])
            }
            // Right 35 px margin = white
            for (x in (margin + w) until fullW) {
                val p = rowOff + x * 3
                assertEquals(0xFF.toByte(), p1.pixels[p])
                assertEquals(0xFF.toByte(), p1.pixels[p + 1])
                assertEquals(0xFF.toByte(), p1.pixels[p + 2])
            }
        }

        // Verify page 2 red rows
        val p2 = colorPages[1]
        for (rowIdx in 0 until 10) {
            val y = margin + rowIdx
            val rowOff = y * fullW * 3
            for (x in 0 until w) {
                val p = rowOff + (margin + x) * 3
                assertEquals(0xFF.toByte(), p2.pixels[p])
                assertEquals(0.toByte(), p2.pixels[p + 1])
                assertEquals(0.toByte(), p2.pixels[p + 2])
            }
        }

        // Test Grayscale formula (30*r + 59*g + 11*b)/100
        val grayOut = ByteArrayOutputStream()
        val grayEnc = BrotherInkjetPwgEncoder(
            out = grayOut,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.FAST_300_MONO,
        )
        val grayRow = IntArray(grayEnc.printableWidthPx) { x ->
            when (x) {
                0 -> 0xFFFF0000.toInt() // (30*255)/100 = 76
                1 -> 0xFF00FF00.toInt() // (59*255)/100 = 150
                2 -> 0xFF0000FF.toInt() // (11*255)/100 = 28
                else -> 0xFFFFFFFF.toInt()
            }
        }
        grayEnc.startJob()
        grayEnc.beginPage()
        grayEnc.addArgbLine(grayRow)
        grayEnc.endPage()
        grayEnc.endJob()

        val (_, grayPages) = decodePwgStream(grayOut.toByteArray(), expectedPages = 1)
        val gp = grayPages[0]
        assertEquals(1, gp.numColors)
        assertEquals(8, gp.bitsPerPixel)
        assertEquals(18, gp.colorSpace)
        val activeOff = margin * fullW + margin
        assertEquals(76.toByte(), gp.pixels[activeOff])
        assertEquals(150.toByte(), gp.pixels[activeOff + 1])
        assertEquals(28.toByte(), gp.pixels[activeOff + 2])
        assertEquals(0xFF.toByte(), gp.pixels[activeOff + 3])
        assertEquals(0xFF.toByte(), gp.pixels[margin * fullW + margin - 1])
    }

    @Test
    fun brjpcA4300DpiMultiPageDecodesViaImageIoWithExactDimensionsAndUpscaledColors() {
        val out = ByteArrayOutputStream()
        val enc = BrotherBrjpcEncoder(
            out = out,
            paperSize = PaperSize.A4,
            printMode = PrintMode.FAST_300_COLOR,
        )
        assertEquals(300, enc.dpi)
        assertEquals(2411, enc.printableWidthPx)
        assertEquals(3438, enc.printableHeightPx)

        val w = enc.printableWidthPx
        // Page 1: Colored top band (32 rows at 300 DPI = 64 rows at 600 DPI) + bottom edge colored row!
        val colorBandRow = IntArray(w) { x ->
            when {
                x < 800 -> 0xFFFF0000.toInt() // Red
                x < 1600 -> 0xFF00FF00.toInt() // Green
                else -> 0xFF0000FF.toInt() // Blue (extends to rightmost pixel 2410 -> 4820..4821)
            }
        }
        val lastRow300 = IntArray(w) { 0xFF000000.toInt() } // Black bottom row tests odd jpegH=6877 repeat!

        // Page 2: Blank white page with mid-page magenta stripe
        val magentaRow = IntArray(w) { 0xFFFF00FF.toInt() }

        enc.startJob()
        enc.beginPage()
        repeat(32) { enc.addArgbLine(colorBandRow) }
        enc.addBlankLines(enc.printableHeightPx - 33)
        enc.addArgbLine(lastRow300)
        enc.endPage()

        enc.beginPage()
        enc.addBlankLines(100)
        repeat(16) { enc.addArgbLine(magentaRow) }
        enc.endPage()
        enc.endJob()

        val (pjl, pages, trailer) = decodeBrjpcStream(out.toByteArray(), expectedPages = 2)
        assertTrue(pjl.startsWith("\u001B%-12345X@PJL \r\n@PJL JOB\r\n"))
        assertTrue(pjl.contains("@PJL SET RESOLUTION=600\r\n"))
        assertTrue(pjl.contains("@PJL SET RENDERMODE=COLOR\r\n"))
        assertTrue(pjl.contains("@PJL SET PAPER=A4\r\n"))
        assertTrue(pjl.endsWith("@PJL ENTER LANGUAGE=BRJPC\r\n"))
        assertEquals("\u001B@\u001B%-12345X@PJL EOJ\r\n\u001B%-12345X\r\n", trailer)
        assertEquals(2, pages.size)

        val p1 = pages[0]
        assertEquals(0x02, p1.rCodeX)
        assertEquals(0x02, p1.rCodeY)
        assertEquals(4822, p1.headerW)
        assertEquals(6877, p1.headerH)
        assertEquals('1', p1.colorFlag)
        assertEquals(0x01, p1.paperCode)
        assertTrue(p1.chunkLengths.all { it in 1..769 })

        val jpegHeaderStr = String(p1.jpegBytes, 0, minOf(128, p1.jpegBytes.size), Charsets.ISO_8859_1)
        assertTrue(jpegHeaderStr.contains("Compressed by Brother Ind.,Ltd."))
        assertEquals(0xFF.toByte(), p1.jpegBytes[0])
        assertEquals(0xD8.toByte(), p1.jpegBytes[1])
        assertEquals(0xFF.toByte(), p1.jpegBytes[p1.jpegBytes.size - 2])
        assertEquals(0xD9.toByte(), p1.jpegBytes[p1.jpegBytes.size - 1])

        val img1 = ImageIO.read(ByteArrayInputStream(p1.jpegBytes))
        assertNotNull("ImageIO failed to decode page 1 BRJPC JPEG", img1)
        assertEquals(4822, img1.width)
        assertEquals(6877, img1.height)

        // Check red, green, blue upscaled 2x centers away from block edge ringing
        fun rgbAt(img: java.awt.image.BufferedImage, x: Int, y: Int): Triple<Int, Int, Int> {
            val rgb = img.getRGB(x, y)
            return Triple((rgb ushr 16) and 0xFF, (rgb ushr 8) and 0xFF, rgb and 0xFF)
        }
        val redPx = rgbAt(img1, 400, 32)
        assertTrue("Expected red at (400,32), got $redPx", redPx.first > 220 && redPx.second < 35 && redPx.third < 35)
        val greenPx = rgbAt(img1, 2000, 32)
        assertTrue("Expected green at (2000,32), got $greenPx", greenPx.first < 35 && greenPx.second > 220 && greenPx.third < 35)
        val bluePx = rgbAt(img1, 4800, 32)
        assertTrue("Expected blue near right edge (4800,32), got $bluePx", bluePx.first < 35 && bluePx.second < 35 && bluePx.third > 220)
        // Check white middle
        val whitePx = rgbAt(img1, 2400, 3000)
        assertTrue("Expected white at (2400,3000), got $whitePx", whitePx.first > 245 && whitePx.second > 245 && whitePx.third > 245)
        // Check bottom black row (repeated into 6874..6876)
        val bottomPx = rgbAt(img1, 2400, 6876)
        assertTrue("Expected dark bottom row at y=6876, got $bottomPx", bottomPx.first < 80 && bottomPx.second < 80 && bottomPx.third < 80)

        // Page 2 check
        val img2 = ImageIO.read(ByteArrayInputStream(pages[1].jpegBytes))
        assertNotNull("ImageIO failed to decode page 2 BRJPC JPEG", img2)
        assertEquals(4822, img2.width)
        assertEquals(6877, img2.height)
        val magPx = rgbAt(img2, 1000, 216) // 100*2 .. 116*2 -> y=200..231
        assertTrue("Expected magenta at (1000,216), got $magPx", magPx.first > 220 && magPx.second < 35 && magPx.third > 220)
    }

    @Test
    fun brjpc4x6AndLetter600DpiMonoAndOmittedPaperPjlDecodeCleanly() {
        // 4x6 600 DPI Grayscale: must omit @PJL SET PAPER= and emit 2262x3462 JPEG with neutral Cb=Cr=0
        val out4x6 = ByteArrayOutputStream()
        val enc4x6 = BrotherBrjpcEncoder(
            out = out4x6,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
        )
        assertEquals(600, enc4x6.dpi)
        assertEquals(2262, enc4x6.printableWidthPx)
        assertEquals(3462, enc4x6.printableHeightPx)

        val stripeRow = IntArray(enc4x6.printableWidthPx) { x ->
            if (x < 1000) 0xFFFF0000.toInt() // Pure red -> gray ~76
            else 0xFFFFFFFF.toInt()
        }
        enc4x6.startJob()
        enc4x6.beginPage()
        repeat(64) { enc4x6.addArgbLine(stripeRow) }
        enc4x6.endPage()
        enc4x6.endJob()

        val (pjl4x6, pages4x6, _) = decodeBrjpcStream(out4x6.toByteArray(), expectedPages = 1)
        assertFalse("4x6 must OMIT @PJL SET PAPER=", pjl4x6.contains("@PJL SET PAPER="))
        assertTrue(pjl4x6.contains("@PJL SET RENDERMODE=GRAYSCALE\r\n"))

        val p4x6 = pages4x6[0]
        assertEquals(0x03, p4x6.rCodeX)
        assertEquals(0x03, p4x6.rCodeY)
        assertEquals(2262, p4x6.headerW)
        assertEquals(3462, p4x6.headerH)
        assertEquals('0', p4x6.colorFlag)
        assertEquals(0x14, p4x6.paperCode)
        assertTrue(p4x6.chunkLengths.all { it in 1..769 })

        val img4x6 = ImageIO.read(ByteArrayInputStream(p4x6.jpegBytes))
        assertNotNull("ImageIO failed to decode 4x6 600 DPI grayscale JPEG", img4x6)
        assertEquals(2262, img4x6.width)
        assertEquals(3462, img4x6.height)

        // Verify grayscale rendering (R == G == B within 1 LSB, luminance ~ 76)
        val graySample = img4x6.getRGB(500, 32)
        val gr = (graySample ushr 16) and 0xFF
        val gg = (graySample ushr 8) and 0xFF
        val gb = graySample and 0xFF
        assertTrue("Expected neutral gray for red in mono mode, got ($gr,$gg,$gb)", abs(gr - gg) <= 2 && abs(gg - gb) <= 2)
        assertTrue("Expected luma ~76 for pure red, got $gr", gr in 60..92)

        val whiteSample = img4x6.getRGB(1500, 32)
        assertTrue(((whiteSample ushr 16) and 0xFF) > 245)

        // Letter 600 DPI Color check
        val outLetter = ByteArrayOutputStream()
        val encLetter = BrotherBrjpcEncoder(
            out = outLetter,
            paperSize = PaperSize.LETTER,
            printMode = PrintMode.STANDARD_600_COLOR,
        )
        assertEquals(4962, encLetter.printableWidthPx)
        assertEquals(6462, encLetter.printableHeightPx)
        encLetter.startJob()
        encLetter.beginPage()
        encLetter.addBlankLines(encLetter.printableHeightPx)
        encLetter.endPage()
        encLetter.endJob()

        val (pjlLetter, pagesLetter, _) = decodeBrjpcStream(outLetter.toByteArray(), expectedPages = 1)
        assertTrue(pjlLetter.contains("@PJL SET PAPER=LETTER\r\n"))
        assertEquals(0x00, pagesLetter[0].paperCode)
        val imgLetter = ImageIO.read(ByteArrayInputStream(pagesLetter[0].jpegBytes))
        assertNotNull(imgLetter)
        assertEquals(4962, imgLetter.width)
        assertEquals(6462, imgLetter.height)
    }
}
