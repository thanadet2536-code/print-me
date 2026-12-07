// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class BrLaserEncoderTest {

    private data class DecodedBlock(
        val payloadBytes: Int,
        val lineCount: Int,
        val encodedLineFirstBytes: List<Int>,
    )

    private data class DecodedPage(
        val rows: List<ByteArray>,
        val blocks: List<DecodedBlock>,
    )

    private data class DecodedJob(
        val jobName: String,
        val setupHeader: String,
        val pages: List<DecodedPage>,
        val eojName: String,
    )

    private data class PaperCase(
        val paper: PaperSize,
        val pjlPaper: String,
        val width600: Int,
        val height600: Int,
        val bytesPerLine: Int,
        val expectedBlocks: Int,
        val lastBlockLines: Int,
    )

    private fun indexOfAscii(haystack: ByteArray, needle: String, fromIndex: Int = 0): Int {
        val target = needle.toByteArray(Charsets.US_ASCII)
        if (target.isEmpty() || haystack.size < target.size) return -1
        outer@ for (i in fromIndex..(haystack.size - target.size)) {
            for (j in target.indices) {
                if (haystack[i + j] != target[j]) continue@outer
            }
            return i
        }
        return -1
    }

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

    private fun decodeBrLaserStream(wire: ByteArray, bytesPerLine: Int): DecodedJob {
        assertTrue("Stream too short for 128-byte zero wakeup", wire.size > 128)
        for (i in 0 until 128) {
            assertEquals("Expected zero wakeup byte at index $i", 0.toByte(), wire[i])
        }

        var pos = 128
        fun expectAscii(literal: String) {
            val expected = literal.toByteArray(Charsets.US_ASCII)
            assertTrue(
                "Unexpected EOF expecting '$literal' at $pos (size=${wire.size})",
                pos + expected.size <= wire.size,
            )
            val actual = wire.copyOfRange(pos, pos + expected.size)
            assertArrayEquals("Mismatch expecting '$literal' at $pos", expected, actual)
            pos += expected.size
        }

        fun readLineLf(): String {
            val start = pos
            while (pos < wire.size && wire[pos] != '\n'.code.toByte()) {
                pos++
            }
            assertTrue("Unterminated PJL line at $start", pos < wire.size)
            val line = String(wire, start, pos - start, Charsets.US_ASCII)
            pos++ // consume '\n'
            return line
        }

        expectAscii("\u001B%-12345X@PJL\n")
        val jobLine = readLineLf()
        assertTrue("Expected @PJL JOB NAME=..., got '$jobLine'", jobLine.startsWith("@PJL JOB NAME=\"") && jobLine.endsWith("\""))
        val jobName = jobLine.removePrefix("@PJL JOB NAME=\"").removeSuffix("\"")

        // Page 1 PJL + PCL setup header (must precede first ESC*b1030m)
        val firstRasterPos = indexOfAscii(wire, "\u001B*b1030m", pos)
        assertTrue("Missing \\u001B*b1030m raster mode command", firstRasterPos > pos)
        val setupHeader = String(wire, pos, firstRasterPos - pos, Charsets.US_ASCII)
        pos = firstRasterPos

        val pages = mutableListOf<DecodedPage>()
        val pageEndBytes = "1030M\u000C".toByteArray(Charsets.US_ASCII)

        while (pos < wire.size) {
            if (pos + 2 <= wire.size && wire[pos] == 0x1B.toByte() && wire[pos + 1] == '%'.code.toByte()) {
                break // reached EOJ UEL
            }
            expectAscii("\u001B*b1030m")

            val pageRows = mutableListOf<ByteArray>()
            val pageBlocks = mutableListOf<DecodedBlock>()

            while (true) {
                val isPageEnd = pos + pageEndBytes.size <= wire.size &&
                    pageEndBytes.indices.all { wire[pos + it] == pageEndBytes[it] }
                if (isPageEnd) {
                    pos += pageEndBytes.size
                    break
                }

                // Parse ASCII "{len}w"
                val lenStart = pos
                while (pos < wire.size && (wire[pos].toInt() and 0xFF) in '0'.code..'9'.code) {
                    pos++
                }
                assertTrue("Expected block length digits at $lenStart", pos > lenStart && pos < wire.size)
                assertEquals("Expected 'w' terminator for block length at $pos", 'w'.code.toByte(), wire[pos])
                val blockPayloadLen = String(wire, lenStart, pos - lenStart, Charsets.US_ASCII).toInt()
                pos++ // consume 'w'
                assertTrue(
                    "Invalid Mode 1030m block payload length $blockPayloadLen",
                    blockPayloadLen in 2..(BrLaserEncoder.MAX_BLOCK_SIZE + 1),
                )

                val blockEnd = pos + blockPayloadLen
                assertTrue("Truncated block at $pos (need $blockEnd, size ${wire.size})", blockEnd <= wire.size)
                assertEquals("Expected 0x00 block subheader byte", 0x00.toByte(), wire[pos])
                val lineCount = wire[pos + 1].toInt() and 0xFF
                assertTrue("Invalid lineCount $lineCount in block", lineCount in 1..BrLaserEncoder.LINES_PER_BAND)
                pos += 2

                // Poison prevRow at the start of every block to prove line 0 never depends on prior block state
                var prevRow = ByteArray(bytesPerLine) { 0x5A.toByte() }
                val firstBytes = mutableListOf<Int>()

                fun readU8(): Int {
                    assertTrue("Read past blockEnd $blockEnd at $pos", pos < blockEnd)
                    return wire[pos++].toInt() and 0xFF
                }

                fun readOverflow(initial: Int, maxInline: Int): Int {
                    var total = initial
                    if (initial == maxInline) {
                        while (true) {
                            val ext = readU8()
                            total += ext
                            if (ext < 255) break
                        }
                    }
                    return total
                }

                for (lineIdx in 0 until lineCount) {
                    val numEdits = readU8()
                    firstBytes.add(numEdits)
                    val row: ByteArray
                    if (numEdits == 0xFF) {
                        row = ByteArray(bytesPerLine)
                    } else {
                        assertTrue("numEdits $numEdits out of range 0..254", numEdits in 0..BrLaserEncoder.MAX_EDITS)
                        row = prevRow.copyOf()
                        var col = 0
                        repeat(numEdits) {
                            val cmd = readU8()
                            if ((cmd and 0x80) == 0) {
                                val rawOff = (cmd ushr 3) and 0x0F
                                val rawCnt = cmd and 0x07
                                val offset = readOverflow(rawOff, 15)
                                val count = readOverflow(rawCnt, 7) + 1
                                col += offset
                                assertTrue("Substitute overrun: col=$col count=$count > $bytesPerLine", col + count <= bytesPerLine)
                                assertTrue("Substitute bytes past blockEnd", pos + count <= blockEnd)
                                System.arraycopy(wire, pos, row, col, count)
                                pos += count
                                col += count
                            } else {
                                val rawOff = (cmd ushr 5) and 0x03
                                val rawCnt = cmd and 0x1F
                                val offset = readOverflow(rawOff, 3)
                                val count = readOverflow(rawCnt, 31) + 2
                                col += offset
                                assertTrue("Repeat overrun: col=$col count=$count > $bytesPerLine", col + count <= bytesPerLine)
                                val repByte = readU8().toByte()
                                row.fill(repByte, col, col + count)
                                col += count
                            }
                        }
                    }
                    pageRows.add(row)
                    prevRow = row
                }

                assertEquals("Block byte consumption mismatch (pos=$pos vs blockEnd=$blockEnd)", blockEnd, pos)
                pageBlocks.add(DecodedBlock(blockPayloadLen, lineCount, firstBytes))
            }

            pages.add(DecodedPage(pageRows, pageBlocks))
        }

        expectAscii("\u001B%-12345X@PJL\n")
        val eojLine = readLineLf()
        assertTrue("Expected @PJL EOJ NAME=..., got '$eojLine'", eojLine.startsWith("@PJL EOJ NAME=\"") && eojLine.endsWith("\""))
        val eojName = eojLine.removePrefix("@PJL EOJ NAME=\"").removeSuffix("\"")
        expectAscii("\u001B%-12345X\n")
        assertEquals("Unexpected trailing bytes after EOJ", wire.size, pos)

        return DecodedJob(
            jobName = jobName,
            setupHeader = setupHeader,
            pages = pages,
            eojName = eojName,
        )
    }

    private fun bytesToArgbRow(bytes: ByteArray): IntArray {
        val argb = IntArray(bytes.size * 8)
        for (b in bytes.indices) {
            val v = bytes[b].toInt() and 0xFF
            for (bit in 0 until 8) {
                val isBlack = ((v ushr (7 - bit)) and 1) != 0
                argb[b * 8 + bit] = if (isBlack) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return argb
    }

    private fun referenceDitherRow(argb: IntArray, y: Int, widthPx: Int, bytesPerLine: Int, is300Dpi: Boolean): ByteArray {
        val bayer = arrayOf(
            intArrayOf(0, 32, 8, 40, 2, 34, 10, 42),
            intArrayOf(48, 16, 56, 24, 50, 18, 58, 26),
            intArrayOf(12, 44, 4, 36, 14, 46, 6, 38),
            intArrayOf(60, 28, 52, 20, 62, 30, 54, 22),
            intArrayOf(3, 35, 11, 43, 1, 33, 9, 41),
            intArrayOf(51, 19, 59, 27, 49, 17, 57, 25),
            intArrayOf(15, 47, 7, 39, 13, 45, 5, 37),
            intArrayOf(63, 31, 55, 23, 61, 29, 53, 21),
        )
        val out = ByteArray(bytesPerLine)
        val bRow = bayer[y and 7]
        for (x in 0 until widthPx) {
            val px = argb[x]
            val a = (px ushr 24) and 0xFF
            val black = if (a == 0) {
                false
            } else {
                var r = (px ushr 16) and 0xFF
                var g = (px ushr 8) and 0xFF
                var b = px and 0xFF
                if (a < 255) {
                    val inv = 255 - a
                    r = (r * a + 255 * inv) / 255
                    g = (g * a + 255 * inv) / 255
                    b = (b * a + 255 * inv) / 255
                }
                val luma = (77 * r + 150 * g + 29 * b) ushr 8
                (255 - luma) >= bRow[x and 7] * 4 + 2
            }
            if (black) {
                if (is300Dpi) {
                    val idx = x ushr 2
                    out[idx] = (out[idx].toInt() or (0xC0 ushr ((x and 3) shl 1))).toByte()
                } else {
                    val idx = x ushr 3
                    out[idx] = (out[idx].toInt() or (0x80 ushr (x and 7))).toByte()
                }
            }
        }
        return out
    }

    @Test
    fun blankPagesA4LetterAnd4x6MatchExactWireHeaderAndRasterGeometry() {
        val cases = listOf(
            PaperCase(PaperSize.A4, "A4", 4824, 6816, 603, 107, 32),
            PaperCase(PaperSize.LETTER, "LETTER", 4968, 6400, 621, 100, 64),
            PaperCase(PaperSize.PHOTO_4X6, "A6", 2264, 3400, 283, 54, 8),
        )

        for (c in cases) {
            val baos = ByteArrayOutputStream()
            val enc = BrLaserEncoder(baos, c.paper, PrintMode.STANDARD_600_MONO)
            assertEquals(600, enc.dpi)
            assertFalse(enc.isDraft300)
            assertFalse(enc.econoMode)
            assertEquals(c.width600, enc.printableWidthPx)
            assertEquals(c.height600, enc.printableHeightPx)

            enc.startJob()
            enc.beginPage()
            enc.endPage()
            enc.endJob()

            val decoded = decodeBrLaserStream(baos.toByteArray(), c.bytesPerLine)
            assertEquals("PrintMe", decoded.jobName)
            assertEquals("PrintMe", decoded.eojName)

            val expectedHeader = "\u001B%-12345X@PJL\n" +
                "@PJL SET RAS1200MODE = FALSE\n" +
                "@PJL SET RESOLUTION = 600\n" +
                "@PJL SET ECONOMODE = OFF\n" +
                "@PJL SET SOURCETRAY = AUTO\n" +
                "@PJL SET MEDIATYPE = PLAIN\n" +
                "@PJL SET DENSITY=0\n" +
                "@PJL SET DEVBIASADJUST=0\n" +
                "@PJL SET PAPER = ${c.pjlPaper}\n" +
                "@PJL SET PAGEPROTECT = AUTO\n" +
                "@PJL SET ORIENTATION = PORTRAIT\n" +
                "@PJL ENTER LANGUAGE = PCL\n" +
                "\u001BE\u001B&l1X\u001B&u600D\u001B*t600R\u001B&l0S"
            assertEquals(expectedHeader, decoded.setupHeader)

            assertEquals(1, decoded.pages.size)
            val page = decoded.pages[0]
            assertEquals(c.height600, page.rows.size)
            assertEquals(c.expectedBlocks, page.blocks.size)
            assertEquals(c.lastBlockLines, page.blocks.last().lineCount)
            for (b in 0 until page.blocks.size - 1) {
                assertEquals(64, page.blocks[b].lineCount)
                assertEquals(66, page.blocks[b].payloadBytes) // 2 + 64 * 0xFF
            }
            val zeroRow = ByteArray(c.bytesPerLine)
            for (row in page.rows) {
                assertArrayEquals(zeroRow, row)
            }
        }
    }

    @Test
    fun jobNameSanitizationHandlesSpecialCharsNonAsciiAndTruncation() {
        fun encodeAndGetNames(rawName: String): Pair<String, String> {
            val out = ByteArrayOutputStream()
            val enc = BrLaserEncoder(out, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_MONO, jobName = rawName)
            enc.startJob()
            enc.beginPage()
            enc.endPage()
            enc.endJob()
            val decoded = decodeBrLaserStream(out.toByteArray(), 283)
            return decoded.jobName to decoded.eojName
        }

        assertEquals("PrintMe" to "PrintMe", encodeAndGetNames(""))
        assertEquals("PrintMe" to "PrintMe", encodeAndGetNames("\u0E1E\u0E34\u0E21\u0E1E\u0E4C\n\t\r"))
        assertEquals("Doc  1  Test " to "Doc  1  Test ", encodeAndGetNames("Doc \"1\"\\Test\n"))

        val longName = "A".repeat(120)
        val expectedTrunc = "A".repeat(79)
        assertEquals(expectedTrunc to expectedTrunc, encodeAndGetNames(longName))
    }

    @Test
    fun solidBlackLinesAndAutoPaddingDecodeByteForByte() {
        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_MONO)
        val bytesPerLine = 283
        val blackRow = IntArray(enc.printableWidthPx) { 0xFF000000.toInt() }

        enc.startJob()
        enc.beginPage()
        repeat(130) {
            enc.addArgbLine(blackRow)
        }
        enc.endPage() // pads remaining 3270 lines as blank
        enc.endJob()

        val decoded = decodeBrLaserStream(baos.toByteArray(), bytesPerLine)
        val page = decoded.pages[0]
        assertEquals(3400, page.rows.size)

        val expectedBlack = ByteArray(bytesPerLine) { 0xFF.toByte() }
        val expectedBlank = ByteArray(bytesPerLine)
        for (y in 0 until 3400) {
            val expected = if (y < 130) expectedBlack else expectedBlank
            assertArrayEquals("Row $y mismatch", expected, page.rows[y])
        }

        // Row 0 of block 0 and block 1 (row 64) and block 2 (row 128) must be FULL lines (numEdits == 1)
        assertEquals(1, page.blocks[0].encodedLineFirstBytes[0])
        assertEquals(0, page.blocks[0].encodedLineFirstBytes[1]) // identical non-zero delta = 0 edits
        assertEquals(1, page.blocks[1].encodedLineFirstBytes[0])
        assertEquals(1, page.blocks[2].encodedLineFirstBytes[0])
        assertEquals(0xFF, page.blocks[2].encodedLineFirstBytes[2]) // row 130 blank line
    }

    @Test
    fun checkerboardAndSinglePixelsVerifyMsbFirstBitOrderAndPartialLineOffset() {
        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_MONO)
        val bytesPerLine = 283
        val w = enc.printableWidthPx

        enc.startJob()
        enc.beginPage()

        val expectedRows = mutableListOf<ByteArray>()
        // 16 checkerboard rows
        for (y in 0 until 16) {
            val row = IntArray(w) { x ->
                if (((x + y) and 1) == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
            enc.addArgbLine(row)
            val fillByte = if ((y and 1) == 0) 0xAA.toByte() else 0x55.toByte()
            expectedRows.add(ByteArray(bytesPerLine) { fillByte })
        }

        // Row 16: single pixels at x=0 (MSB -> 0x80) and x=15 (LSB of byte 1 -> 0x01), passed via offset & short width
        val padded = IntArray(32) { 0xFFFFFFFF.toInt() }
        val offset = 5
        padded[offset + 0] = 0xFF000000.toInt()
        padded[offset + 15] = 0xFF000000.toInt()
        padded[offset + 16] = 0xFF000000.toInt() // beyond width=16, must be ignored!
        enc.addArgbLine(padded, offset = offset, width = 16)
        val row16 = ByteArray(bytesPerLine)
        row16[0] = 0x80.toByte()
        row16[1] = 0x01.toByte()
        expectedRows.add(row16)

        enc.endPage()
        enc.endJob()

        val decoded = decodeBrLaserStream(baos.toByteArray(), bytesPerLine)
        val page = decoded.pages[0]
        assertEquals(3400, page.rows.size)
        for (y in expectedRows.indices) {
            assertArrayEquals("Checkerboard/pixel row $y mismatch", expectedRows[y], page.rows[y])
        }
        val blank = ByteArray(bytesPerLine)
        for (y in expectedRows.size until 3400) {
            assertArrayEquals("Trailing padded row $y should be blank", blank, page.rows[y])
        }
    }

    @Test
    fun eightByEightBayerGradientAndAlphaMatchReferenceDithererAcrossBandBoundary() {
        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_MONO)
        val bytesPerLine = 283
        val w = enc.printableWidthPx

        enc.startJob()
        enc.beginPage()

        val expectedRows = mutableListOf<ByteArray>()
        val argb = IntArray(w)
        for (y in 0 until 72) { // crosses band boundary at 64
            for (x in 0 until w) {
                argb[x] = when {
                    y < 32 -> {
                        val gray = (x * 255) / (w - 1)
                        (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
                    }
                    y < 56 -> {
                        // Semi-transparent and chromatic colors
                        when (x % 5) {
                            0 -> 0x00000000 // fully transparent -> white
                            1 -> 0x80000000.toInt() // 50% alpha black
                            2 -> 0xFF00AEEF.toInt() // cyan
                            3 -> 0xFFEC008C.toInt() // magenta
                            else -> 0xFFFFF200.toInt() // yellow
                        }
                    }
                    else -> {
                        val gray = ((x + y * 7) * 255) / (w + 72 * 7)
                        (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
                    }
                }
            }
            enc.addArgbLine(argb)
            expectedRows.add(referenceDitherRow(argb, y, w, bytesPerLine, is300Dpi = false))
        }

        enc.endPage()
        enc.endJob()

        val decoded = decodeBrLaserStream(baos.toByteArray(), bytesPerLine)
        val page = decoded.pages[0]
        for (y in expectedRows.indices) {
            assertArrayEquals("Bayer gradient row $y mismatch", expectedRows[y], page.rows[y])
        }
    }

    @Test
    fun longOverflowsRepeatSubstitutesOffsetsAndMaxEdits254DecodeExact() {
        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.LETTER, PrintMode.STANDARD_600_MONO)
        val bytesPerLine = 621

        val testRows = mutableListOf<ByteArray>()
        // Row 0: blank
        testRows.add(ByteArray(bytesPerLine))
        // Row 1: >260 byte unrepeated substitute (no 3 consecutive equal bytes)
        testRows.add(ByteArray(bytesPerLine) { x -> ((x * 37 + 13) and 0xFF).toByte() })
        // Row 2: 10 distinct bytes + 580 repeated 0x5A bytes + 31 distinct bytes (>260 repeat count overflow)
        testRows.add(
            ByteArray(bytesPerLine) { x ->
                when {
                    x < 10 -> ((x * 19 + 5) and 0xFF).toByte()
                    x < 590 -> 0x5A.toByte()
                    else -> ((x * 23 + 7) and 0xFF).toByte()
                }
            },
        )
        // Row 3: identical to Row 2 except last 21 bytes changed -> offset = 600 (>260 substitute offset overflow)
        testRows.add(
            testRows.last().copyOf().also { r ->
                for (x in 600 until bytesPerLine) {
                    r[x] = (r[x].toInt() xor 0xFF).toByte()
                }
            },
        )
        // Row 4: identical to Row 3 except 10 repeated 0x33 bytes starting at 590 -> offset = 590 (>260 repeat offset overflow)
        testRows.add(
            testRows.last().copyOf().also { r ->
                for (x in 590 until 600) {
                    r[x] = 0x33.toByte()
                }
            },
        )
        // Row 5: blank reset
        testRows.add(ByteArray(bytesPerLine))
        // Row 6: triggers MAX_EDITS = 254 via repeating 4-byte motif [0x01, 0x02, 0x02, 0x02]
        testRows.add(
            ByteArray(bytesPerLine) { x ->
                if (x % 4 == 0) 0x01.toByte() else 0x02.toByte()
            },
        )
        // Row 7: identical non-zero row (0 edits)
        testRows.add(testRows.last().copyOf())
        // Row 8: exact boundary offsets & counts (15/16 substitute offset, 8/9 sub count, 3/4 rep offset, 33/34 rep count)
        testRows.add(
            testRows.last().copyOf().also { r ->
                // Leave bytes 0..14 identical (offset = 15), put 8 distinct bytes (15..22),
                // leave 23..25 identical (offset = 3), put 33 repeated 0x7E (26..58),
                // leave 59..74 identical (offset = 16), put 263 distinct bytes (75..337)
                for (x in 15 until 23) r[x] = (0xA0 + x).toByte()
                for (x in 26 until 59) r[x] = 0x7E.toByte()
                for (x in 75 until 338) r[x] = ((x * 41 + 3) and 0xFF).toByte()
            },
        )
        // Row 9: all zero after non-zero (0xFF marker)
        testRows.add(ByteArray(bytesPerLine))

        enc.startJob()
        enc.beginPage()
        for (r in testRows) {
            enc.addArgbLine(bytesToArgbRow(r))
        }
        enc.endPage()
        enc.endJob()

        val decoded = decodeBrLaserStream(baos.toByteArray(), bytesPerLine)
        val page = decoded.pages[0]
        assertEquals(6400, page.rows.size)
        for (y in testRows.indices) {
            assertArrayEquals("Overflow/MaxEdits row $y mismatch", testRows[y], page.rows[y])
        }
        // Verify row 6 hit the MAX_EDITS == 254 cap, row 7 encoded as 0-edit delta, row 8 had 3 edits, and row 9 was 0xFF
        assertEquals(254, page.blocks[0].encodedLineFirstBytes[6])
        assertEquals(0, page.blocks[0].encodedLineFirstBytes[7])
        assertEquals(3, page.blocks[0].encodedLineFirstBytes[8])
        assertEquals(0xFF, page.blocks[0].encodedLineFirstBytes[9])
    }

    @Test
    fun denseHighEntropyRowsSplitBlockAt16350BytesAndResetReferencePerBlock() {
        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.LETTER, PrintMode.STANDARD_600_MONO)
        val bytesPerLine = 621

        val expectedRows = mutableListOf<ByteArray>()
        var rng = 0x135724689ABCDEF0L
        for (y in 0 until 140) {
            val r = ByteArray(bytesPerLine) {
                rng = rng * 6364136223846793005L + 1442695040888963407L
                ((rng ushr 56) and 0xFFL).toByte()
            }
            expectedRows.add(r)
        }

        enc.startJob()
        enc.beginPage()
        for (r in expectedRows) {
            enc.addArgbLine(bytesToArgbRow(r))
        }
        enc.endPage()
        enc.endJob()

        val decoded = decodeBrLaserStream(baos.toByteArray(), bytesPerLine)
        val page = decoded.pages[0]
        assertEquals(6400, page.rows.size)
        for (y in expectedRows.indices) {
            assertArrayEquals("Dense row $y mismatch", expectedRows[y], page.rows[y])
        }

        // First 64 rows (~625 bytes/row -> ~40,000 bytes) cannot fit in one 16350-byte block and must split early
        assertTrue("Expected early block split (<64 lines) in first band", page.blocks[0].lineCount < 64)
        assertTrue("Expected block payload < 16352", page.blocks[0].payloadBytes < 16352)
        // Line 0 of the split continuation block must be a FULL line (numEdits == 1)
        assertEquals(1, page.blocks[1].encodedLineFirstBytes[0])
    }

    @Test
    fun multiPageJobEmitsPageSetupHeaderOnceAndAutoEndsOpenPage() {
        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.A4, PrintMode.STANDARD_600_MONO, jobName = "MultiPage")
        val bytesPerLine = 603
        val w = enc.printableWidthPx

        val p1Row = IntArray(w) { if (it % 16 < 8) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val p3Row = IntArray(w) { if (it % 32 < 16) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }

        enc.startJob()
        // Page 1: 20 patterned rows + explicit endPage
        enc.beginPage()
        repeat(20) { enc.addArgbLine(p1Row) }
        enc.endPage()

        // Page 2: completely blank
        enc.beginPage()
        enc.endPage()

        // Page 3: 10 patterned rows, rely on endJob() auto-closing the open page
        enc.beginPage()
        repeat(10) { enc.addArgbLine(p3Row) }
        enc.endJob()

        val wire = baos.toByteArray()
        assertEquals(1, countOccurrences(wire, "@PJL SET RAS1200MODE = FALSE"))
        assertEquals(1, countOccurrences(wire, "@PJL ENTER LANGUAGE = PCL"))
        assertEquals(3, countOccurrences(wire, "\u001B*b1030m"))
        assertEquals(3, countOccurrences(wire, "1030M\u000C"))

        val decoded = decodeBrLaserStream(wire, bytesPerLine)
        assertEquals("MultiPage", decoded.jobName)
        assertEquals("MultiPage", decoded.eojName)
        assertEquals(3, decoded.pages.size)

        val p1Expected = ByteArray(bytesPerLine) { idx -> if ((idx and 1) == 0) 0xFF.toByte() else 0x00.toByte() }
        val p3Expected = ByteArray(bytesPerLine) { idx -> if ((idx and 2) == 0) 0xFF.toByte() else 0x00.toByte() }
        val blank = ByteArray(bytesPerLine)

        for (y in 0 until 6816) {
            assertArrayEquals("Page 1 row $y", if (y < 20) p1Expected else blank, decoded.pages[0].rows[y])
            assertArrayEquals("Page 2 row $y", blank, decoded.pages[1].rows[y])
            assertArrayEquals("Page 3 row $y", if (y < 10) p3Expected else blank, decoded.pages[2].rows[y])
        }
    }

    @Test
    fun draft300DpiEnablesEconoModeSends600DpiWireAndUpscales2x2() {
        // Verify FAST_300_COLOR also triggers 300 DPI EconoMode
        val a4Out = ByteArrayOutputStream()
        val a4Enc = BrLaserEncoder(a4Out, PaperSize.A4, PrintMode.FAST_300_COLOR)
        assertTrue(a4Enc.isDraft300)
        assertTrue(a4Enc.econoMode)
        assertEquals(300, a4Enc.dpi)
        assertEquals(2412, a4Enc.printableWidthPx)
        assertEquals(3408, a4Enc.printableHeightPx)

        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.PHOTO_4X6, PrintMode.FAST_300_MONO)
        assertTrue(enc.isDraft300)
        assertTrue(enc.econoMode)
        assertEquals(300, enc.dpi)
        assertEquals(1132, enc.printableWidthPx)
        assertEquals(1700, enc.printableHeightPx)

        val bytesPerLine = 283
        val w = enc.printableWidthPx
        val expected600Rows = mutableListOf<ByteArray>()

        enc.startJob()
        enc.beginPage()
        for (y in 0 until 12) {
            val row = IntArray(w) { x ->
                when {
                    y < 4 -> if ((x and 1) == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() // 1100_1100 = 0xCC
                    else -> {
                        val gray = (x * 255) / (w - 1)
                        (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
                    }
                }
            }
            enc.addArgbLine(row)
            val refRow = referenceDitherRow(row, y, w, bytesPerLine, is300Dpi = true)
            expected600Rows.add(refRow)
            expected600Rows.add(refRow)
        }
        enc.endPage()
        enc.endJob()

        val wire = baos.toByteArray()
        val decoded = decodeBrLaserStream(wire, bytesPerLine)
        assertTrue(decoded.setupHeader.contains("@PJL SET RESOLUTION = 600\n"))
        assertTrue(decoded.setupHeader.contains("@PJL SET ECONOMODE = ON\n"))
        assertFalse(decoded.setupHeader.contains("RESOLUTION = 300"))
        assertFalse(decoded.setupHeader.contains("ECONOMODE = OFF"))

        val page = decoded.pages[0]
        assertEquals(3400, page.rows.size)
        for (y in expected600Rows.indices) {
            assertArrayEquals("300 DPI upscaled row $y mismatch", expected600Rows[y], page.rows[y])
        }
        // Check first 8 rows (from 4 input alternating rows) equal 0xCC across all bytes
        val expectedChecker = ByteArray(bytesPerLine) { 0xCC.toByte() }
        for (y in 0 until 8) {
            assertArrayEquals(expectedChecker, page.rows[y])
        }
        val blank = ByteArray(bytesPerLine)
        for (y in expected600Rows.size until 3400) {
            assertArrayEquals(blank, page.rows[y])
        }
    }

    @Test
    fun outOfStateAndOverflowLineCallsAreSafelyIgnored() {
        val baos = ByteArrayOutputStream()
        val enc = BrLaserEncoder(baos, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_COLOR)
        assertFalse(enc.isDraft300)
        assertFalse(enc.econoMode)
        assertEquals(600, enc.dpi)

        val black = IntArray(enc.printableWidthPx) { 0xFF000000.toInt() }
        val white = IntArray(enc.printableWidthPx) { 0xFFFFFFFF.toInt() }

        enc.startJob()
        // Before beginPage: must be ignored
        enc.addArgbLine(black)
        enc.addBlankLines(10)
        enc.endPage()

        enc.beginPage()
        // Fill entire page with white, then attempt extra black line past printableHeightPx
        enc.addBlankLines(enc.printableHeightPx)
        enc.addArgbLine(black)
        enc.addBlankLines(5)
        enc.endPage()
        enc.endPage() // idempotent
        // After endPage: must be ignored
        enc.addArgbLine(black)
        enc.addArgbLine(white, offset = -1, width = 0)
        enc.endJob()

        val decoded = decodeBrLaserStream(baos.toByteArray(), 283)
        assertEquals(1, decoded.pages.size)
        assertEquals(3400, decoded.pages[0].rows.size)
        val blank = ByteArray(283)
        for (row in decoded.pages[0].rows) {
            assertArrayEquals(blank, row)
        }
    }
}
