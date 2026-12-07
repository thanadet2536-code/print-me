// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class Pcl5eMonoEncoderTest {

    private data class ParsedPcl5ePage(
        val rasterDpi: Int,
        val rows: List<ByteArray>,
        val ySkips: List<Int>,
        val packBitsChunkLengths: List<Int>,
        val trimmedRowLengths: List<Int>,
    ) {
        fun rowAt(y: Int, rowBytes: Int): ByteArray =
            if (y < rows.size) rows[y] else ByteArray(rowBytes)
    }

    private data class ParsedPcl5eJob(
        val pjlLines: List<String>,
        val unitOfMeasureDpi: Int,
        val paperSizeCode: Int,
        val orientation: Int,
        val topMargin: Int,
        val copies: Int,
        val pages: List<ParsedPcl5ePage>,
    )

    private class Pcl5eStreamParser(
        private val data: ByteArray,
        private val rowBytes: Int,
    ) {
        private var pos = 0

        fun parse(): ParsedPcl5eJob {
            expectAscii("\u001B%-12345X@PJL\r\n")
            val pjlLines = mutableListOf<String>()
            while (true) {
                val line = readCrLfLine()
                pjlLines += line
                if (line == "@PJL ENTER LANGUAGE=PCL") break
            }

            expectAscii("\u001BE")
            expectAscii("\u001B&u")
            val unitDpi = readInt()
            expectChar('D')

            expectAscii("\u001B&l")
            val paperCode = readInt()
            expectChar('A')

            expectAscii("\u001B&l")
            val orientation = readInt()
            expectChar('O')

            expectAscii("\u001B&l")
            val topMargin = readInt()
            expectChar('E')

            expectAscii("\u001B&l")
            val copies = readInt()
            expectChar('X')

            val endJobPrefix = "\u001BE\u001B%-12345X"
            val pages = mutableListOf<ParsedPcl5ePage>()
            while (!startsWithAscii(endJobPrefix)) {
                expectAscii("\u001B*t")
                val rasterDpi = readInt()
                expectChar('R')
                expectAscii("\u001B*p0x0Y")
                expectAscii("\u001B*r1A")
                expectAscii("\u001B*b2M")

                val rows = mutableListOf<ByteArray>()
                val ySkips = mutableListOf<Int>()
                val packBitsChunkLengths = mutableListOf<Int>()
                val trimmedRowLengths = mutableListOf<Int>()

                while (!startsWithAscii("\u001B*rC\u000C")) {
                    expectAscii("\u001B*b")
                    val param = readInt()
                    if (pos >= data.size) {
                        throw AssertionError("Unexpected EOF after ESC *b$param at $pos")
                    }
                    when (val cmd = (data[pos++].toInt() and 0xFF).toChar()) {
                        'Y' -> {
                            assertTrue("Blank Y skip must be > 0, got $param", param > 0)
                            ySkips += param
                            repeat(param) { rows += ByteArray(rowBytes) }
                        }
                        'W' -> {
                            assertTrue(
                                "Compressed row length $param exceeds remaining stream (${data.size - pos})",
                                pos + param <= data.size,
                            )
                            val decoded = PackBits.decompress(data, pos, param)
                            pos += param
                            assertTrue(
                                "Decompressed row length ${decoded.size} must be in 1..$rowBytes",
                                decoded.size in 1..rowBytes,
                            )
                            assertTrue(
                                "Trailing 0x00 byte was not trimmed (len=${decoded.size})",
                                decoded.last() != 0.toByte(),
                            )
                            packBitsChunkLengths += param
                            trimmedRowLengths += decoded.size
                            val fullRow = ByteArray(rowBytes)
                            System.arraycopy(decoded, 0, fullRow, 0, decoded.size)
                            rows += fullRow
                        }
                        else -> throw AssertionError("Unexpected ESC *b command '$cmd' at offset ${pos - 1}")
                    }
                }
                expectAscii("\u001B*rC\u000C")
                pages += ParsedPcl5ePage(
                    rasterDpi = rasterDpi,
                    rows = rows,
                    ySkips = ySkips,
                    packBitsChunkLengths = packBitsChunkLengths,
                    trimmedRowLengths = trimmedRowLengths,
                )
            }

            expectAscii("\u001BE\u001B%-12345X@PJL EOJ\r\n\u001B%-12345X")
            assertEquals("Unexpected trailing bytes after PJL EOJ", data.size, pos)

            return ParsedPcl5eJob(
                pjlLines = pjlLines,
                unitOfMeasureDpi = unitDpi,
                paperSizeCode = paperCode,
                orientation = orientation,
                topMargin = topMargin,
                copies = copies,
                pages = pages,
            )
        }

        private fun startsWithAscii(s: String): Boolean {
            val bytes = s.toByteArray(Charsets.US_ASCII)
            if (pos + bytes.size > data.size) return false
            for (i in bytes.indices) {
                if (data[pos + i] != bytes[i]) return false
            }
            return true
        }

        private fun expectAscii(s: String) {
            val bytes = s.toByteArray(Charsets.US_ASCII)
            if (pos + bytes.size > data.size) {
                throw AssertionError("Expected '$s' at offset $pos, reached EOF (${data.size})")
            }
            for (i in bytes.indices) {
                if (data[pos + i] != bytes[i]) {
                    val actual = String(data, pos, minOf(32, data.size - pos), Charsets.US_ASCII)
                    throw AssertionError("Expected '$s' at offset $pos, found '$actual'")
                }
            }
            pos += bytes.size
        }

        private fun expectChar(ch: Char) {
            if (pos >= data.size || data[pos] != ch.code.toByte()) {
                val actual = if (pos < data.size) (data[pos].toInt() and 0xFF).toChar().toString() else "EOF"
                throw AssertionError("Expected '$ch' at offset $pos, found '$actual'")
            }
            pos++
        }

        private fun readCrLfLine(): String {
            val start = pos
            while (pos + 1 < data.size) {
                if (data[pos] == '\r'.code.toByte() && data[pos + 1] == '\n'.code.toByte()) {
                    val line = String(data, start, pos - start, Charsets.US_ASCII)
                    pos += 2
                    return line
                }
                pos++
            }
            throw AssertionError("Unterminated CRLF PJL line starting at $start")
        }

        private fun readInt(): Int {
            val start = pos
            while (pos < data.size && data[pos] in '0'.code.toByte()..'9'.code.toByte()) {
                pos++
            }
            if (pos == start) {
                throw AssertionError("Expected integer at offset $start")
            }
            return String(data, start, pos - start, Charsets.US_ASCII).toInt()
        }
    }

    @Test
    fun blankA4JobAt300And600DpiEmitsExactPjlAndCompactPclStream() {
        val out300 = ByteArrayOutputStream()
        val enc300 = Pcl5eMonoEncoder(out300, PaperSize.A4, PrintMode.FAST_300_MONO)
        assertTrue(enc300.econoMode)
        assertEquals(300, enc300.dpi)
        assertEquals(2392, enc300.printableWidthPx)
        assertEquals(0, enc300.printableWidthPx and 7)
        assertEquals(3408, enc300.printableHeightPx)

        enc300.startJob()
        enc300.beginPage()
        enc300.addBlankLines(enc300.printableHeightPx)
        enc300.endPage()
        enc300.endJob()

        val parsed300 = Pcl5eStreamParser(out300.toByteArray(), enc300.printableWidthPx ushr 3).parse()
        assertEquals(
            listOf(
                "@PJL JOB NAME=\"PrintMe\"",
                "@PJL SET RESOLUTION=300",
                "@PJL SET ECONOMODE=ON",
                "@PJL ENTER LANGUAGE=PCL",
            ),
            parsed300.pjlLines,
        )
        assertEquals(300, parsed300.unitOfMeasureDpi)
        assertEquals(26, parsed300.paperSizeCode)
        assertEquals(0, parsed300.orientation)
        assertEquals(0, parsed300.topMargin)
        assertEquals(1, parsed300.copies)
        assertEquals(1, parsed300.pages.size)
        val p300 = parsed300.pages[0]
        assertEquals(300, p300.rasterDpi)
        assertTrue(p300.rows.isEmpty())
        assertTrue(p300.ySkips.isEmpty())
        assertTrue(p300.packBitsChunkLengths.isEmpty())

        // Feeding explicit all-white lines must emit the exact same compact blank page stream
        val out300White = ByteArrayOutputStream()
        val enc300White = Pcl5eMonoEncoder(out300White, PaperSize.A4, PrintMode.FAST_300_COLOR)
        val whiteRow = IntArray(enc300White.printableWidthPx) { WHITE }
        enc300White.startJob()
        enc300White.beginPage()
        repeat(enc300White.printableHeightPx) { enc300White.addArgbLine(whiteRow) }
        enc300White.endPage()
        enc300White.endJob()
        assertArrayEquals(out300.toByteArray(), out300White.toByteArray())

        // 600 DPI A4
        val out600 = ByteArrayOutputStream()
        val enc600 = Pcl5eMonoEncoder(out600, PaperSize.A4, PrintMode.STANDARD_600_MONO)
        assertFalse(enc600.econoMode)
        assertEquals(600, enc600.dpi)
        assertEquals(4784, enc600.printableWidthPx)
        assertEquals(0, enc600.printableWidthPx and 7)
        assertEquals(6816, enc600.printableHeightPx)

        enc600.startJob()
        enc600.beginPage()
        enc600.endPage()
        enc600.endJob()

        val parsed600 = Pcl5eStreamParser(out600.toByteArray(), enc600.printableWidthPx ushr 3).parse()
        assertEquals(
            listOf(
                "@PJL JOB NAME=\"PrintMe\"",
                "@PJL SET RESOLUTION=600",
                "@PJL SET ECONOMODE=OFF",
                "@PJL ENTER LANGUAGE=PCL",
            ),
            parsed600.pjlLines,
        )
        assertEquals(600, parsed600.unitOfMeasureDpi)
        assertEquals(26, parsed600.paperSizeCode)
        assertEquals(1, parsed600.pages.size)
        assertEquals(600, parsed600.pages[0].rasterDpi)
        assertTrue(parsed600.pages[0].rows.isEmpty())
    }

    @Test
    fun letterAnd4x6GeometriesAndPaperCodesMatchPcl5eSpec() {
        data class Case(
            val paper: PaperSize,
            val mode: PrintMode,
            val expectedDpi: Int,
            val expectedCode: Int,
            val expectedW: Int,
            val expectedH: Int,
        )

        val cases = listOf(
            Case(PaperSize.LETTER, PrintMode.FAST_300_MONO, 300, 2, 2464, 3200),
            Case(PaperSize.LETTER, PrintMode.STANDARD_600_MONO, 600, 2, 4928, 6400),
            Case(PaperSize.PHOTO_4X6, PrintMode.FAST_300_MONO, 300, 24, 1112, 1700),
            Case(PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_COLOR, 600, 24, 2232, 3400),
        )

        for (c in cases) {
            val out = ByteArrayOutputStream()
            val enc = Pcl5eMonoEncoder(out, c.paper, c.mode)
            assertEquals(c.expectedDpi, enc.dpi)
            assertEquals(c.expectedW, enc.printableWidthPx)
            assertEquals(0, enc.printableWidthPx and 7)
            assertEquals(c.expectedH, enc.printableHeightPx)

            enc.startJob()
            enc.beginPage()
            val line = IntArray(enc.printableWidthPx) { x -> if (x == enc.printableWidthPx - 1) BLACK else WHITE }
            enc.addArgbLine(line)
            enc.endPage()
            enc.endJob()

            val rowBytes = enc.printableWidthPx ushr 3
            val parsed = Pcl5eStreamParser(out.toByteArray(), rowBytes).parse()
            assertEquals(c.expectedCode, parsed.paperSizeCode)
            assertEquals(c.expectedDpi, parsed.unitOfMeasureDpi)
            assertEquals(1, parsed.pages.size)
            assertEquals(c.expectedDpi, parsed.pages[0].rasterDpi)
            assertEquals(listOf(rowBytes), parsed.pages[0].trimmedRowLengths)
            val row0 = parsed.pages[0].rowAt(0, rowBytes)
            assertEquals(0x01.toByte(), row0[rowBytes - 1])
            for (b in 0 until rowBytes - 1) {
                assertEquals(0x00.toByte(), row0[b])
            }
        }
    }

    @Test
    fun solidBlackLinesPackBitsCompressAndReconstructBitExact() {
        val out = ByteArrayOutputStream()
        val enc = Pcl5eMonoEncoder(out, PaperSize.PHOTO_4X6, PrintMode.FAST_300_MONO)
        val rowBytes = enc.printableWidthPx ushr 3 // 139 bytes
        val blackRow = IntArray(enc.printableWidthPx) { BLACK }
        val rowCount = 64

        enc.startJob()
        enc.beginPage()
        repeat(rowCount) { enc.addArgbLine(blackRow) }
        enc.endPage()
        enc.endJob()

        val parsed = Pcl5eStreamParser(out.toByteArray(), rowBytes).parse()
        assertEquals(1, parsed.pages.size)
        val page = parsed.pages[0]
        assertEquals(rowCount, page.rows.size)
        assertTrue(page.ySkips.isEmpty())

        val expectedRow = ByteArray(rowBytes) { 0xFF.toByte() }
        for (y in 0 until rowCount) {
            // 139 identical bytes compress to [-127, 0xFF, -10, 0xFF] = 4 bytes
            assertTrue("Expected tight PackBits compression, got ${page.packBitsChunkLengths[y]}", page.packBitsChunkLengths[y] <= 4)
            assertEquals(rowBytes, page.trimmedRowLengths[y])
            assertArrayEquals("Mismatch at row $y", expectedRow, page.rows[y])
        }
    }

    @Test
    fun checkerboardIncompressiblePatternAndPartialSliceReconstructBitExact() {
        // 1) Checkerboard on 4x6 300 DPI
        val outCheck = ByteArrayOutputStream()
        val encCheck = Pcl5eMonoEncoder(outCheck, PaperSize.PHOTO_4X6, PrintMode.FAST_300_MONO)
        val checkRowBytes = encCheck.printableWidthPx ushr 3
        val evenRow = IntArray(encCheck.printableWidthPx) { x -> if ((x and 1) == 0) BLACK else WHITE }
        val oddRow = IntArray(encCheck.printableWidthPx) { x -> if ((x and 1) == 1) BLACK else WHITE }

        encCheck.startJob()
        encCheck.beginPage()
        for (y in 0 until 16) {
            encCheck.addArgbLine(if ((y and 1) == 0) evenRow else oddRow)
        }
        encCheck.endPage()
        encCheck.endJob()

        val parsedCheck = Pcl5eStreamParser(outCheck.toByteArray(), checkRowBytes).parse()
        val expectedEven = ByteArray(checkRowBytes) { 0xAA.toByte() }
        val expectedOdd = ByteArray(checkRowBytes) { 0x55.toByte() }
        for (y in 0 until 16) {
            assertArrayEquals(if ((y and 1) == 0) expectedEven else expectedOdd, parsedCheck.pages[0].rows[y])
        }

        // 2) Full-width incompressible row on Letter 600 DPI (616 bytes -> PackBits outputs > maxCompressedSize(616))
        val outDense = ByteArrayOutputStream()
        val encDense = Pcl5eMonoEncoder(outDense, PaperSize.LETTER, PrintMode.STANDARD_600_MONO)
        val denseRowBytes = encDense.printableWidthPx ushr 3 // 616 bytes
        val expectedDense = ByteArray(denseRowBytes) { idx -> ((idx * 37 + 1) and 0xFF).toByte() }
        val denseArgb = IntArray(encDense.printableWidthPx) { x ->
            val targetByte = expectedDense[x ushr 3].toInt() and 0xFF
            val bitMask = 0x80 ushr (x and 7)
            if ((targetByte and bitMask) != 0) BLACK else WHITE
        }

        encDense.startJob()
        encDense.beginPage()
        encDense.addArgbLine(denseArgb)
        encDense.endPage()
        encDense.endJob()

        val parsedDense = Pcl5eStreamParser(outDense.toByteArray(), denseRowBytes).parse()
        assertEquals(1, parsedDense.pages[0].rows.size)
        assertEquals(denseRowBytes, parsedDense.pages[0].trimmedRowLengths[0])
        assertArrayEquals(expectedDense, parsedDense.pages[0].rows[0])

        // 3) Partial slice with non-zero offset and width not divisible by 8
        val outSlice = ByteArrayOutputStream()
        val encSlice = Pcl5eMonoEncoder(outSlice, PaperSize.A4, PrintMode.FAST_300_MONO)
        val sliceRowBytes = encSlice.printableWidthPx ushr 3
        val paddedArgb = IntArray(20) { BLACK }
        // Bits 0..10 inside slice [offset=5, width=11]: 1,0,1,1,0,0,0,1, 0,1,1 -> bytes [0xB1, 0x60]
        val slicePattern = intArrayOf(
            BLACK, WHITE, BLACK, BLACK, WHITE, WHITE, WHITE, BLACK,
            WHITE, BLACK, BLACK,
        )
        for (i in slicePattern.indices) {
            paddedArgb[5 + i] = slicePattern[i]
        }

        encSlice.startJob()
        encSlice.beginPage()
        encSlice.addArgbLine(paddedArgb, offset = 5, width = 11)
        encSlice.endPage()
        encSlice.endJob()

        val parsedSlice = Pcl5eStreamParser(outSlice.toByteArray(), sliceRowBytes).parse()
        val slicePage = parsedSlice.pages[0]
        assertEquals(listOf(2), slicePage.trimmedRowLengths)
        assertEquals(0xB1.toByte(), slicePage.rows[0][0])
        assertEquals(0x60.toByte(), slicePage.rows[0][1])
        for (b in 2 until sliceRowBytes) {
            assertEquals(0x00.toByte(), slicePage.rows[0][b])
        }
    }

    @Test
    fun bayer8x8OrderedDitheringMatchesReferenceAndStaysPhaseAlignedAcrossBlankSkips() {
        val out = ByteArrayOutputStream()
        val enc = Pcl5eMonoEncoder(out, PaperSize.A4, PrintMode.FAST_300_MONO)
        val rowBytes = enc.printableWidthPx ushr 3

        val grayLevels = intArrayOf(
            WHITE,
            0x00000000, // transparent -> white
            0xFFFEFEFE.toInt(), // darkness = 1 (< min threshold 2) -> 0 dots
            0xFFC0C0C0.toInt(), // ~25% gray
            0xFF808080.toInt(), // 50% gray (darkness = 127 -> 32/64 dots)
            0xFF404040.toInt(), // ~75% gray
            0x80000000.toInt(), // 50% alpha black over white -> ~50% gray
            BLACK,
        )
        // Put 16 pixels (2 bytes = two 8x8 tiles) per gray level horizontally -> 8 * 16 = 128 px wide
        val argbRow = IntArray(128) { x -> grayLevels[x ushr 4] }

        enc.startJob()
        // Page 1: 16 rows continuously (y = 0..15)
        enc.beginPage()
        repeat(16) { enc.addArgbLine(argbRow, 0, argbRow.size) }
        enc.endPage()

        // Page 2: skip 3 blank rows via addBlankLines(3), then render row at y = 3
        enc.beginPage()
        enc.addBlankLines(3)
        enc.addArgbLine(argbRow, 0, argbRow.size)
        enc.endPage()
        enc.endJob()

        val parsed = Pcl5eStreamParser(out.toByteArray(), rowBytes).parse()
        assertEquals(2, parsed.pages.size)

        val page1 = parsed.pages[0]
        assertEquals(16, page1.rows.size)

        // Compute exact expected bytes for all 16 rows
        for (y in 0 until 16) {
            val expectedBytes = ByteArray(16)
            for (x in 0 until 128) {
                val px = argbRow[x]
                val bit = referenceDitherBit(px, x, y)
                if (bit == 1) {
                    val bi = x ushr 3
                    expectedBytes[bi] = (expectedBytes[bi].toInt() or (0x80 ushr (x and 7))).toByte()
                }
            }
            assertEquals(16, page1.trimmedRowLengths[y])
            assertArrayEquals(
                "Bayer mismatch on row $y",
                expectedBytes,
                page1.rows[y].copyOfRange(0, 16),
            )
        }

        // Verify dot counts per 8x8 tile on rows 0..7
        fun tileDots(tileIdx: Int): Int {
            var count = 0
            for (y in 0 until 8) {
                val byteVal = page1.rows[y][tileIdx].toInt() and 0xFF
                count += Integer.bitCount(byteVal)
            }
            return count
        }
        assertEquals(0, tileDots(0)) // WHITE
        assertEquals(0, tileDots(2)) // transparent
        assertEquals(0, tileDots(4)) // 0xFEFEFE
        assertEquals(32, tileDots(8)) // 0x808080 -> exact 32/64 dots
        assertEquals(64, tileDots(14)) // BLACK

        // Page 2 row at y=3 after addBlankLines(3) must match Page 1 row y=3 byte-for-byte
        val page2 = parsed.pages[1]
        assertEquals(listOf(3), page2.ySkips)
        assertArrayEquals(page1.rows[3], page2.rowAt(3, rowBytes))
    }

    @Test
    fun blankLineYSkipAndTrailingZeroTrimmingAndHeightClamping() {
        val out = ByteArrayOutputStream()
        val enc = Pcl5eMonoEncoder(out, PaperSize.A4, PrintMode.FAST_300_MONO)
        val rowBytes = enc.printableWidthPx ushr 3
        val nearWhiteRow = IntArray(enc.printableWidthPx) { 0xFFFEFEFE.toInt() }
        val whiteRow = IntArray(enc.printableWidthPx) { WHITE }
        val dotAtX1Row = IntArray(enc.printableWidthPx) { x -> if (x == 1) BLACK else WHITE }
        val twoDotsRow = IntArray(enc.printableWidthPx) { x -> if (x == 0 || x == 25) BLACK else WHITE }
        val blackRow = IntArray(enc.printableWidthPx) { BLACK }

        enc.startJob()
        enc.beginPage()
        enc.addBlankLines(17)
        enc.addArgbLine(nearWhiteRow) // dithers to all 0s -> +1 blank line (total 18)
        enc.addBlankLines(8) // total 26 blank lines
        enc.addArgbLine(dotAtX1Row) // y = 26 -> byte[0] = 0x40, trimmedLen = 1
        repeat(5) { enc.addArgbLine(whiteRow) } // y = 27..31 -> 5 blank lines
        enc.addArgbLine(twoDotsRow) // y = 32 -> bytes[0..3] = [0x80, 0x00, 0x00, 0x40], trimmedLen = 4
        enc.addBlankLines(10000) // clamped to printableHeightPx (trailing blank lines omitted)
        enc.addArgbLine(blackRow) // beyond printableHeightPx -> must be ignored
        enc.endPage()
        enc.endJob()

        val parsed = Pcl5eStreamParser(out.toByteArray(), rowBytes).parse()
        assertEquals(1, parsed.pages.size)
        val page = parsed.pages[0]

        assertEquals(listOf(26, 5), page.ySkips)
        assertEquals(listOf(1, 4), page.trimmedRowLengths)
        assertEquals(33, page.rows.size)

        val expectedRow26 = ByteArray(rowBytes)
        expectedRow26[0] = 0x40
        assertArrayEquals(expectedRow26, page.rowAt(26, rowBytes))

        val expectedRow32 = ByteArray(rowBytes)
        expectedRow32[0] = 0x80.toByte()
        expectedRow32[3] = 0x40
        assertArrayEquals(expectedRow32, page.rowAt(32, rowBytes))

        // Trailing rows beyond y=32 remain implicitly white
        assertArrayEquals(ByteArray(rowBytes), page.rowAt(33, rowBytes))
    }

    @Test
    fun multiPageJobAndLifecycleGuardsReconstructAllPages() {
        val out = ByteArrayOutputStream()
        val enc = Pcl5eMonoEncoder(out, PaperSize.A4, PrintMode.STANDARD_600_MONO)
        val rowBytes = enc.printableWidthPx ushr 3

        val rowP1 = IntArray(enc.printableWidthPx) { x -> if (x in 0..15) BLACK else WHITE }
        val rowP3 = IntArray(enc.printableWidthPx) { x -> if (x in 8..23) BLACK else WHITE }

        enc.startJob()

        // Page 1: 10 blank lines, then 16-pixel black bar, plus duplicate endPage() call
        enc.beginPage()
        enc.addBlankLines(10)
        enc.addArgbLine(rowP1)
        enc.endPage()
        enc.endPage() // idempotent

        // Page 2: blank page
        enc.beginPage()
        enc.endPage()

        // Page 3: 200 blank lines, then bar at bytes 1..2, then endJob() auto-closes open page
        enc.beginPage()
        enc.addBlankLines(200)
        enc.addArgbLine(rowP3)
        enc.endJob()

        val parsed = Pcl5eStreamParser(out.toByteArray(), rowBytes).parse()
        assertEquals(3, parsed.pages.size)

        // Page 1
        assertEquals(listOf(10), parsed.pages[0].ySkips)
        assertEquals(listOf(2), parsed.pages[0].trimmedRowLengths)
        assertEquals(0xFF.toByte(), parsed.pages[0].rowAt(10, rowBytes)[0])
        assertEquals(0xFF.toByte(), parsed.pages[0].rowAt(10, rowBytes)[1])

        // Page 2
        assertTrue(parsed.pages[1].rows.isEmpty())
        assertTrue(parsed.pages[1].ySkips.isEmpty())

        // Page 3
        assertEquals(listOf(200), parsed.pages[2].ySkips)
        assertEquals(listOf(3), parsed.pages[2].trimmedRowLengths)
        assertEquals(0x00.toByte(), parsed.pages[2].rowAt(200, rowBytes)[0])
        assertEquals(0xFF.toByte(), parsed.pages[2].rowAt(200, rowBytes)[1])
        assertEquals(0xFF.toByte(), parsed.pages[2].rowAt(200, rowBytes)[2])
    }

    @Test
    fun jobNameSanitizationHandlesQuotesBackslashesControlCharsUnicodeAndLengthLimit() {
        fun jobNameLineFor(raw: String): String {
            val out = ByteArrayOutputStream()
            val enc = Pcl5eMonoEncoder(out, PaperSize.A4, PrintMode.FAST_300_MONO, jobName = raw)
            enc.startJob()
            enc.endJob()
            val parsed = Pcl5eStreamParser(out.toByteArray(), enc.printableWidthPx ushr 3).parse()
            return parsed.pjlLines.first()
        }

        assertEquals("@PJL JOB NAME=\"PrintMe\"", jobNameLineFor(""))
        assertEquals("@PJL JOB NAME=\"PrintMe\"", jobNameLineFor("   "))
        assertEquals("@PJL JOB NAME=\"PrintMe\"", jobNameLineFor("\"\\\""))
        assertEquals("@PJL JOB NAME=\"PrintMe\"", jobNameLineFor("ทดสอบเอกสาร"))
        assertEquals(
            "@PJL JOB NAME=\"My  Report    2026\"",
            jobNameLineFor("My \"Report\" \\ 2026\n\t\u001B"),
        )
        assertEquals(
            "@PJL JOB NAME=\"${"X".repeat(79)}\"",
            jobNameLineFor("X".repeat(120)),
        )
    }

    private fun referenceDitherBit(argb: Int, x: Int, y: Int): Int {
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
        val darkness = 255 - luma
        val threshold = REF_BAYER_8X8[y and 7][x and 7] * 4 + 2
        return if (darkness >= threshold) 1 else 0
    }

    companion object {
        private const val WHITE = -0x1
        private const val BLACK = -0x1000000

        private val REF_BAYER_8X8 = arrayOf(
            intArrayOf(0, 32, 8, 40, 2, 34, 10, 42),
            intArrayOf(48, 16, 56, 24, 50, 18, 58, 26),
            intArrayOf(12, 44, 4, 36, 14, 46, 6, 38),
            intArrayOf(60, 28, 52, 20, 62, 30, 54, 22),
            intArrayOf(3, 35, 11, 43, 1, 33, 9, 41),
            intArrayOf(51, 19, 59, 27, 49, 17, 57, 25),
            intArrayOf(15, 47, 7, 39, 13, 45, 5, 37),
            intArrayOf(63, 31, 55, 23, 61, 29, 53, 21),
        )
    }
}
