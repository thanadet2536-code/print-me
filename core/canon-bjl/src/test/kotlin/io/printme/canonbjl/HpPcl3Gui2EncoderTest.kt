// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class HpPcl3Gui2EncoderTest {

    private data class Mode10Stats(
        var seedCopies: Int = 0,
        var literalCmds: Int = 0,
        var rleCmds: Int = 0,
        var newPixelSources: Int = 0,
        var wPixelSources: Int = 0,
        var nePixelSources: Int = 0,
        var cachedColorSources: Int = 0,
        var shortDeltaCount: Int = 0,
        var raw3ByteCount: Int = 0,
    )

    private data class DecodedRasterCommand(
        val type: Char, // 'Y' or 'W'
        val param: Int,
        val rowPixels: IntArray?,
    )

    private data class ParsedPage(
        val mediaType: Int,
        val pclPaperId: Int,
        val printQuality: Int,
        val mediaSubtype: Int,
        val crdBytes: ByteArray,
        val hasGrayscaleSeq: Boolean,
        val rasterWidth: Int,
        val ySkips: List<Int>,
        val rasterRows: Map<Int, IntArray>,
        val emptyRowMarkers: Int,
        val sawFormFeed: Boolean,
    )

    private data class ParsedJob(
        val jobNameHeader: String,
        val pages: List<ParsedPage>,
    )

    private fun signExtend5(v: Int): Int = if ((v and 0x10) != 0) v - 32 else v

    private fun decodeMode10Row(
        compressed: ByteArray,
        compLen: Int,
        seedRow: IntArray,
        width: Int,
        stats: Mode10Stats = Mode10Stats(),
    ): IntArray {
        val out = IntArray(width)
        var inPos = 0
        var col = 0
        var cachedColor = Pcl3Mode10.K_WHITE

        fun readUByte(): Int {
            assertTrue("Unexpected end of Mode 10 data at inPos=$inPos", inPos < compLen)
            return compressed[inPos++].toInt() and 0xFF
        }

        fun readVliConsecutive(): Int {
            var total = 0
            while (true) {
                val b = readUByte()
                total += b
                if (b != 255) break
            }
            return total
        }

        fun readPixel(seedPixel: Int): Int {
            val b0 = readUByte()
            return if ((b0 and 0x80) != 0) {
                val b1 = readUByte()
                val word = (b0 shl 8) or b1
                val dr = signExtend5((word ushr 10) and 0x1F)
                val dg = signExtend5((word ushr 5) and 0x1F)
                val db = signExtend5(word and 0x1F) shl 1
                val sr = (seedPixel ushr 16) and 0xFF
                val sg = (seedPixel ushr 8) and 0xFF
                val sb = seedPixel and 0xFF
                stats.shortDeltaCount++
                (((sr + dr) shl 16) or ((sg + dg) shl 8) or (sb + db)) and Pcl3Mode10.K_WHITE
            } else {
                val b1 = readUByte()
                val b2 = readUByte()
                val packed = (b0 shl 16) or (b1 shl 8) or b2
                stats.raw3ByteCount++
                (packed shl 1) and Pcl3Mode10.K_WHITE
            }
        }

        while (inPos < compLen) {
            val cmd = readUByte()
            val isRle = (cmd and 0x80) != 0
            val source = cmd and 0x60
            val seedSkipField = (cmd ushr 3) and 0x03
            val normCount = cmd and 0x07

            val seedCopyCount = if (seedSkipField == 3) {
                3 + readVliConsecutive()
            } else {
                seedSkipField
            }
            if (seedCopyCount > 0) {
                stats.seedCopies++
                for (i in 0 until seedCopyCount) {
                    assertTrue("Seed copy overflow: col=$col width=$width", col < width)
                    out[col] = seedRow[col]
                    col++
                }
            }

            fun resolveSourcePixel(): Int = when (source) {
                0x00 -> {
                    stats.newPixelSources++
                    val px = readPixel(seedRow[col])
                    cachedColor = px
                    px
                }
                0x20 -> {
                    stats.wPixelSources++
                    assertTrue("EE_W_PIXEL at col=0", col > 0)
                    out[col - 1]
                }
                0x40 -> {
                    stats.nePixelSources++
                    assertTrue("EE_NE_PIXEL out of bounds at col=$col", col + 1 < width)
                    seedRow[col + 1]
                }
                0x60 -> {
                    stats.cachedColorSources++
                    cachedColor
                }
                else -> error("Invalid pixel source $source")
            }

            if (isRle) {
                stats.rleCmds++
                val rleColor = resolveSourcePixel()
                val runLen = 2 + normCount + if (normCount == 7) readVliConsecutive() else 0
                for (i in 0 until runLen) {
                    assertTrue("RLE overflow: col=$col width=$width", col < width)
                    out[col++] = rleColor
                }
            } else {
                stats.literalCmds++
                val firstPx = resolveSourcePixel()
                assertTrue("Literal overflow at first pixel: col=$col width=$width", col < width)
                out[col++] = firstPx

                var upward = 1
                var remaining = normCount
                while (remaining > 0) {
                    upward++
                    assertTrue("Literal overflow at upward=$upward: col=$col width=$width", col < width)
                    out[col] = readPixel(seedRow[col])
                    col++
                    remaining--
                    if (upward >= 8 && (upward - 8) % 255 == 0) {
                        remaining += readUByte()
                    }
                }
            }
        }

        while (col < width) {
            out[col] = seedRow[col]
            col++
        }
        return out
    }

    private fun parseJob(bytes: ByteArray): ParsedJob {
        var pos = 0

        fun startsWith(needle: ByteArray): Boolean {
            if (pos + needle.size > bytes.size) return false
            for (i in needle.indices) {
                if (bytes[pos + i] != needle[i]) return false
            }
            return true
        }

        fun startsWithAscii(s: String): Boolean = startsWith(s.toByteArray(Charsets.US_ASCII))

        fun expectBytes(expected: ByteArray) {
            assertTrue("Truncated stream at $pos expecting ${expected.size} bytes", pos + expected.size <= bytes.size)
            for (i in expected.indices) {
                assertEquals("Byte mismatch at ${pos + i}", expected[i], bytes[pos + i])
            }
            pos += expected.size
        }

        fun expectAscii(expected: String) {
            val eb = expected.toByteArray(Charsets.US_ASCII)
            assertTrue(
                "Expected '$expected' at offset $pos, got '${String(bytes, pos, minOf(48, bytes.size - pos), Charsets.US_ASCII)}'",
                startsWith(eb),
            )
            pos += eb.size
        }

        fun readLine(): String {
            val start = pos
            while (pos < bytes.size && bytes[pos] != '\n'.code.toByte()) pos++
            assertTrue("Unterminated PJL line at $start", pos < bytes.size)
            val s = String(bytes, start, pos - start, Charsets.US_ASCII)
            pos++
            return s
        }

        fun readIntUntil(term: Char): Int {
            val start = pos
            while (pos < bytes.size && bytes[pos] != term.code.toByte()) pos++
            assertTrue("Unterminated integer before '$term' at $start", pos < bytes.size)
            val s = String(bytes, start, pos - start, Charsets.US_ASCII)
            pos++
            return s.toInt()
        }

        expectBytes(HpPcl3Gui2Commands.RESET)
        expectBytes(HpPcl3Gui2Commands.UEL)
        assertEquals("@PJL SET STRINGCODESET=UTF8", readLine())
        val jobNameLine = readLine()
        assertTrue(jobNameLine.startsWith("@PJL JOBNAME=\"") && jobNameLine.endsWith("\""))
        val setJobNameLine = readLine()
        assertTrue(setJobNameLine.startsWith("@PJL SET JOBNAME=\"") && setJobNameLine.endsWith("\""))
        assertEquals("@PJL ENTER LANGUAGE=PCL3GUI", readLine())

        val pages = mutableListOf<ParsedPage>()
        val endSeq = HpPcl3Gui2Commands.RESET + HpPcl3Gui2Commands.UEL

        while (!startsWith(endSeq)) {
            expectAscii("\u001B&l1H\u001B&l")
            val mediaType = readIntUntil('M')
            expectAscii("\u001B&l")
            val pclPaperId = readIntUntil('A')
            expectAscii("\u001B*o")
            val printQuality = readIntUntil('M')

            expectAscii("\u001B*o5W")
            assertEquals(0x0D.toByte(), bytes[pos++])
            assertEquals(0x03.toByte(), bytes[pos++])
            assertEquals(0x00.toByte(), bytes[pos++])
            val subHi = bytes[pos++].toInt() and 0xFF
            val subLo = bytes[pos++].toInt() and 0xFF
            val mediaSubtype = (subHi shl 8) or subLo

            expectAscii("\u001B*g12W")
            val crd = bytes.copyOfRange(pos, pos + 12)
            pos += 12

            val grayscaleSeq = byteArrayOf(
                0x1B, '*'.code.toByte(), 'o'.code.toByte(), '5'.code.toByte(), 'W'.code.toByte(),
                0x0B, 0x01, 0x00, 0x00, 0x02,
            )
            val hasGrayscaleSeq = startsWith(grayscaleSeq)
            if (hasGrayscaleSeq) {
                pos += grayscaleSeq.size
            }

            expectAscii("\u001B&u600D\u001B*t600R\u001B*r")
            val rasterWidth = readIntUntil('S')
            expectAscii("\u001B&l-2H\u001B*r1A\u001B*p0Y")

            val seedRow = IntArray(rasterWidth) { Pcl3Mode10.K_WHITE }
            val ySkips = mutableListOf<Int>()
            val rasterRows = linkedMapOf<Int, IntArray>()
            var emptyRowMarkers = 0
            var y = 0

            while (!startsWithAscii("\u001B*rC\u000C")) {
                expectAscii("\u001B*b")
                val startInt = pos
                while (pos < bytes.size && bytes[pos].toInt().toChar() in '0'..'9') pos++
                val param = String(bytes, startInt, pos - startInt, Charsets.US_ASCII).toInt()
                val cmd = (bytes[pos++].toInt() and 0xFF).toChar()
                when (cmd) {
                    'Y' -> {
                        seedRow.fill(Pcl3Mode10.K_WHITE)
                        ySkips += param
                        y += param
                    }
                    'W' -> {
                        if (param == 0 && startsWithAscii("\u001B*rC\u000C")) {
                            emptyRowMarkers++
                        } else {
                            val chunk = bytes.copyOfRange(pos, pos + param)
                            pos += param
                            val decoded = decodeMode10Row(chunk, chunk.size, seedRow, rasterWidth)
                            System.arraycopy(decoded, 0, seedRow, 0, rasterWidth)
                            rasterRows[y] = decoded
                            y++
                        }
                    }
                    else -> error("Unexpected ESC *b$param$cmd at $pos")
                }
            }
            expectAscii("\u001B*rC\u000C")
            pages += ParsedPage(
                mediaType = mediaType,
                pclPaperId = pclPaperId,
                printQuality = printQuality,
                mediaSubtype = mediaSubtype,
                crdBytes = crd,
                hasGrayscaleSeq = hasGrayscaleSeq,
                rasterWidth = rasterWidth,
                ySkips = ySkips,
                rasterRows = rasterRows,
                emptyRowMarkers = emptyRowMarkers,
                sawFormFeed = true,
            )
        }

        expectBytes(endSeq)
        assertEquals("Unexpected trailing bytes after endJob", bytes.size, pos)
        return ParsedJob(jobNameHeader = jobNameLine, pages = pages)
    }

    @Test
    fun blankAllWhitePageEmitsEmptyRasterMarkerAndFormFeed() {
        val out = ByteArrayOutputStream()
        val enc = HpPcl3Gui2Encoder(out, PaperSize.A4, PrintMode.STANDARD_600_COLOR, jobName = "Blank\"Test")
        enc.startJob()
        enc.beginPage()
        val whiteLine = IntArray(enc.printableWidthPx) { 0xFFFFFFFF.toInt() }
        enc.addArgbLine(whiteLine)
        enc.addBlankLines(120)
        enc.endPage()
        enc.endJob()

        val parsed = parseJob(out.toByteArray())
        assertEquals("@PJL JOBNAME=\"Blank Test\"", parsed.jobNameHeader)
        assertEquals(1, parsed.pages.size)
        val page = parsed.pages[0]
        assertTrue(page.rasterRows.isEmpty())
        assertTrue(page.ySkips.isEmpty())
        assertEquals(1, page.emptyRowMarkers)
        assertTrue(page.sawFormFeed)
    }

    @Test
    fun mode10GradientSolidsAndCheckerboardExerciseAllOpcodesAndRoundTripExact() {
        val width = 128
        val outBuf = ByteArray(width * 4 + 64)
        val stats = Mode10Stats()

        // Row 0 against initial white seed: solid + checkerboard + smooth gradient + random noise
        var seed = IntArray(width) { Pcl3Mode10.K_WHITE }
        val rows = listOf(
            // Solid red block + short delta off white + alternating checkerboard
            IntArray(width) { x ->
                when {
                    x in 0..9 -> 0x00FF0000
                    x in 10..29 -> 0x00F6F8F4 // within ShortDelta of K_WHITE (dr=-9, dg=-7, db=-10)
                    x in 30..49 -> if ((x and 1) == 0) 0x00102030 else 0x00C0D0E0
                    else -> 0x00204060
                }
            },
            // Row 1 uses EE_NE_PIXEL (matches seed[col+1]), EE_W_PIXEL, EE_CACHED_COLOR, and ShortDelta off row 0
            IntArray(width) { x ->
                when {
                    x == 0 -> seed[1] // triggers EE_NE_PIXEL when row1[0] == seed[1]
                    x in 1..2 -> 0x00204060 // triggers EE_CACHED_COLOR / NEW
                    x == 3 -> seed[3]
                    x == 4 -> 0x00204060 // triggers EE_W_PIXEL or CACHED
                    x in 5..9 -> (seed[x] - 0x00010204) and Pcl3Mode10.K_WHITE // ShortDelta off row 0 red -> near red
                    x in 10..49 -> (seed[x] + 0x00020202) and Pcl3Mode10.K_WHITE
                    else -> 0x00708090
                }
            },
            // Explicit test for EE_W_PIXEL on RLE after seed copy and EE_NE_PIXEL on RLE
            IntArray(width) { x ->
                when (x) {
                    in 0..19 -> 0x00446688
                    20 -> 0x00112232
                    in 21..25 -> seed[22] // if seed[22] == 0x00708090, triggers EE_NE_PIXEL or similar
                    in 26..30 -> 0x00123456
                    31 -> seed[31] // match seed at 31
                    in 32..36 -> 0x00123456 // EE_W_PIXEL or EE_CACHED_COLOR
                    else -> seed[x]
                }
            },
        )

        for ((idx, raw) in rows.withIndex()) {
            val cur = IntArray(width) { raw[it] and Pcl3Mode10.K_WHITE }
            val len = Pcl3Mode10.compressRow(cur.copyOf(), seed, width, outBuf)
            val decoded = decodeMode10Row(outBuf, len, seed, width, stats)
            assertArrayEquals("Row $idx round-trip mismatch", cur, decoded)
            seed = decoded
        }

        // Pseudo-random gradient + checkerboard stress (30 rows)
        val rng = Random(42)
        repeat(30) { r ->
            val cur = IntArray(width) { x ->
                val base = if ((x + r) % 3 == 0) seed[x] else ((rng.nextInt() and 0x00FFFFFF) and Pcl3Mode10.K_WHITE)
                base and Pcl3Mode10.K_WHITE
            }
            val len = Pcl3Mode10.compressRow(cur.copyOf(), seed, width, outBuf)
            val decoded = decodeMode10Row(outBuf, len, seed, width, stats)
            assertArrayEquals("Random row $r mismatch", cur, decoded)
            seed = decoded
        }

        assertTrue("Expected ShortDelta usage", stats.shortDeltaCount > 0)
        assertTrue("Expected 3-byte literal pixel usage", stats.raw3ByteCount > 0)
        assertTrue("Expected RLE command usage", stats.rleCmds > 0)
        assertTrue("Expected literal command usage", stats.literalCmds > 0)
        assertTrue("Expected EE_NEW_PIXEL source", stats.newPixelSources > 0)
        assertTrue("Expected EE_CACHED_COLOR source", stats.cachedColorSources > 0)

        // Explicit check for EE_W_PIXEL without cachedColor shadowing
        val wSeed = IntArray(16) { Pcl3Mode10.K_WHITE }
        wSeed[1] = 0x00224466
        val wCur = IntArray(16) { Pcl3Mode10.K_WHITE }
        wCur[0] = 0x00112232 // sets cachedColor = 0x00112232
        wCur[1] = 0x00224466 // matches wSeed[1] (seed copy 1)
        wCur[2] = 0x00224466 // matches wCur[1] (EE_W_PIXEL)
        val wStats = Mode10Stats()
        val wLen = Pcl3Mode10.compressRow(wCur.copyOf(), wSeed, 16, outBuf)
        val wDecoded = decodeMode10Row(outBuf, wLen, wSeed, 16, wStats)
        assertArrayEquals(wCur, wDecoded)
        assertTrue("Expected EE_W_PIXEL source", wStats.wPixelSources > 0)

        // Explicit check for EE_NE_PIXEL in isolated setup
        val neSeed = IntArray(16) { Pcl3Mode10.K_WHITE }
        neSeed[1] = 0x00123456
        val neCur = IntArray(16) { Pcl3Mode10.K_WHITE }
        neCur[0] = 0x00123456 // matches seed[1] -> EE_NE_PIXEL
        val neStats = Mode10Stats()
        val neLen = Pcl3Mode10.compressRow(neCur.copyOf(), neSeed, 16, outBuf)
        val neDecoded = decodeMode10Row(outBuf, neLen, neSeed, 16, neStats)
        assertArrayEquals(neCur, neDecoded)
        assertTrue("Expected EE_NE_PIXEL source", neStats.nePixelSources > 0)
    }

    @Test
    fun mode10LongLiteralVliSpillBoundariesRoundTripExact() {
        val widthsToTest = listOf(7, 8, 9, 262, 263, 264, 600)
        for (litLen in widthsToTest) {
            // Test with literal run right at start (EE_NEW_PIXEL) AND followed by trailer pixels
            val width = litLen + 16
            val seed = IntArray(width) { Pcl3Mode10.K_WHITE }
            val cur = IntArray(width) { x ->
                if (x < litLen) {
                    // Distinct adjacent non-white pixels so no RLE triggers and none equal seed
                    val r = (x * 37 + 10) and 0xFF
                    val g = (x * 73 + 20) and 0xFF
                    val b = (x * 19 + 4) and 0xFE
                    (r shl 16) or (g shl 8) or b
                } else {
                    Pcl3Mode10.K_WHITE
                }
            }
            val outBuf = ByteArray(width * 4 + 64)
            val len = Pcl3Mode10.compressRow(cur.copyOf(), seed, width, outBuf)
            val decoded = decodeMode10Row(outBuf, len, seed, width)
            assertArrayEquals("Literal len=$litLen failed", cur, decoded)

            // Also exact full-row literal of length litLen
            val exactCur = IntArray(litLen) { x ->
                val r = (x * 41 + 11) and 0xFF
                val g = (x * 89 + 21) and 0xFF
                val b = (x * 23 + 6) and 0xFE
                (r shl 16) or (g shl 8) or b
            }
            val exactSeed = IntArray(litLen) { Pcl3Mode10.K_WHITE }
            val exactLen = Pcl3Mode10.compressRow(exactCur.copyOf(), exactSeed, litLen, outBuf)
            val exactDecoded = decodeMode10Row(outBuf, exactLen, exactSeed, litLen)
            assertArrayEquals("Exact full-row literal len=$litLen failed", exactCur, exactDecoded)
        }
    }

    @Test
    fun mode10LongRleAndSeedSkipBoundariesRoundTripExact() {
        val rleLengths = listOf(2, 8, 9, 263, 264, 265, 600)
        for (rleLen in rleLengths) {
            val width = rleLen + 16
            val seed = IntArray(width) { Pcl3Mode10.K_WHITE }
            val cur = IntArray(width) { x ->
                if (x < rleLen) 0x001144AA else Pcl3Mode10.K_WHITE
            }
            val outBuf = ByteArray(width * 4 + 64)
            val len = Pcl3Mode10.compressRow(cur.copyOf(), seed, width, outBuf)
            val decoded = decodeMode10Row(outBuf, len, seed, width)
            assertArrayEquals("RLE len=$rleLen failed", cur, decoded)
        }

        val seedSkips = listOf(0, 1, 2, 3, 257, 258, 259, 600)
        for (skipLen in seedSkips) {
            val width = skipLen + 12
            val seed = IntArray(width) { x -> ((x * 13 + 7) shl 8) and Pcl3Mode10.K_WHITE }
            val cur = seed.copyOf()
            // Put an RLE run after the seed skip, plus an odd final pixel
            cur[skipLen] = 0x002288EE
            cur[skipLen + 1] = 0x002288EE
            cur[skipLen + 2] = 0x002288EE
            cur[width - 1] = 0x0055AA22

            val outBuf = ByteArray(width * 4 + 64)
            val len = Pcl3Mode10.compressRow(cur.copyOf(), seed, width, outBuf)
            val decoded = decodeMode10Row(outBuf, len, seed, width)
            assertArrayEquals("Seed skip len=$skipLen failed", cur, decoded)
        }
    }

    @Test
    fun mode10LastPixelSentinelAndSmallWidthsRoundTripExact() {
        val outBuf = ByteArray(128)

        // width = 1 identical and differing
        val s1 = intArrayOf(Pcl3Mode10.K_WHITE)
        assertEquals(0, Pcl3Mode10.compressRow(intArrayOf(Pcl3Mode10.K_WHITE), s1, 1, outBuf))
        val c1 = intArrayOf(0x00102030)
        val l1 = Pcl3Mode10.compressRow(c1.copyOf(), s1, 1, outBuf)
        assertArrayEquals(c1, decodeMode10Row(outBuf, l1, s1, 1))

        // width = 2 with sentinel collision scenarios (cur[last-1] == cur[last], seed[last] == cur[last], green=0xFF)
        val width2Cases = listOf(
            intArrayOf(0x0012FF00, 0x0012FF00) to intArrayOf(0x0012FF00, 0x0012FF00),
            intArrayOf(0x0012FF00, 0x0012FF00) to intArrayOf(0x00224466, 0x0012FF00),
            intArrayOf(0x00224466, 0x00FFFFFE) to intArrayOf(0x00FFFFFE, 0x00FFFFFE),
            intArrayOf(0x00224466, 0x0012FF00) to intArrayOf(0x00224466, 0x0012FF00),
            intArrayOf(0x0000FF00, 0x0000FF00) to intArrayOf(Pcl3Mode10.K_WHITE, 0x0000FF00),
        )
        for ((idx, pair) in width2Cases.withIndex()) {
            val (cur, seed) = pair
            val len = Pcl3Mode10.compressRow(cur.copyOf(), seed, 2, outBuf)
            assertArrayEquals("width=2 case $idx mismatch", cur, decodeMode10Row(outBuf, len, seed, 2))
        }

        // Larger width with trailing RLE ending at lastPixel AND seed matching up to lastPixel - 1 then green 0xFF differing
        val w = 16
        val greenSentinelSeed = IntArray(w) { 0x00334454 }
        greenSentinelSeed[w - 1] = 0x0000FF00
        val greenSentinelCur = greenSentinelSeed.copyOf()
        greenSentinelCur[w - 2] = 0x008899AA
        greenSentinelCur[w - 1] = 0x0000FF00
        val gsLen = Pcl3Mode10.compressRow(greenSentinelCur.copyOf(), greenSentinelSeed, w, outBuf)
        assertArrayEquals(greenSentinelCur, decodeMode10Row(outBuf, gsLen, greenSentinelSeed, w))

        val sameLastSeed = IntArray(w) { Pcl3Mode10.K_WHITE }
        sameLastSeed[w - 1] = 0x0012FF00
        val sameLastCur = IntArray(w) { Pcl3Mode10.K_WHITE }
        sameLastCur[w - 2] = 0x0012FF00
        sameLastCur[w - 1] = 0x0012FF00
        val slLen = Pcl3Mode10.compressRow(sameLastCur.copyOf(), sameLastSeed, w, outBuf)
        assertArrayEquals(sameLastCur, decodeMode10Row(outBuf, slLen, sameLastSeed, w))
    }

    @Test
    fun blankLineSkipResetsSeedRowAndMultiPageResetsSeedBetweenPages() {
        val out = ByteArrayOutputStream()
        val enc = HpPcl3Gui2Encoder(out, PaperSize.A4, PrintMode.STANDARD_600_COLOR, jobName = "MultiPage")
        val w = enc.printableWidthPx

        val patternRow1 = IntArray(w) { x ->
            if (x in 100..299) 0xFFAA2244.toInt() else 0xFFFFFFFF.toInt()
        }
        val expectedPattern1 = IntArray(w) { patternRow1[it] and Pcl3Mode10.K_WHITE }

        val patternRow2 = IntArray(w) { x ->
            if (x in 100..299) 0xFF2266CC.toInt() else 0xFFFFFFFF.toInt()
        }
        val expectedPattern2 = IntArray(w) { patternRow2[it] and Pcl3Mode10.K_WHITE }

        enc.startJob()
        // Page 1: non-white row 0, then 5 blank lines (emits ESC *b5Y + resets seedRow), then row 6, then blank tail
        enc.beginPage()
        enc.addArgbLine(patternRow1)
        enc.addBlankLines(5)
        enc.addArgbLine(patternRow1)
        enc.endPage()

        // Page 2: row 0 with patternRow2, confirm seedRow did not leak patternRow1 from page 1
        enc.beginPage()
        enc.addArgbLine(patternRow2)
        enc.endPage()
        enc.endJob()

        val parsed = parseJob(out.toByteArray())
        assertEquals(2, parsed.pages.size)

        val p1 = parsed.pages[0]
        assertEquals(listOf(5), p1.ySkips)
        assertArrayEquals(expectedPattern1, p1.rasterRows[0])
        assertArrayEquals(expectedPattern1, p1.rasterRows[6])

        val p2 = parsed.pages[1]
        assertTrue(p2.ySkips.isEmpty())
        assertArrayEquals(expectedPattern2, p2.rasterRows[0])
    }

    @Test
    fun paperGeometriesQualityColorMonoAndBt601GrayscaleAreExact() {
        data class SpecCase(
            val paper: PaperSize,
            val mode: PrintMode,
            val expectedPaperId: Int,
            val expectedW: Int,
            val expectedH: Int,
            val expectedMediaType: Int,
            val expectedMediaSubtype: Int,
            val expectedQuality: Int,
            val expectedGrayscale: Boolean,
        )

        val cases = listOf(
            SpecCase(PaperSize.A4, PrintMode.FAST_300_COLOR, 26, 4822, 6874, 0, 1084, 0, false),
            SpecCase(PaperSize.A4, PrintMode.STANDARD_600_COLOR, 26, 4822, 6874, 0, 1084, 1, false),
            SpecCase(PaperSize.LETTER, PrintMode.STANDARD_600_COLOR, 2, 4960, 6460, 0, 1084, 1, false),
            SpecCase(PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_MONO, 74, 2260, 3460, 5, 1069, 1, true),
        )

        val expectedCrd = byteArrayOf(
            0x06, 0x07, 0x00, 0x01, 0x02, 0x58, 0x02, 0x58, 0x0A, 0x01, 0x20, 0x01,
        )

        for (c in cases) {
            val out = ByteArrayOutputStream()
            val enc = HpPcl3Gui2Encoder(out, c.paper, c.mode, jobName = "SpecCheck")
            assertEquals(600, enc.dpi)
            assertEquals(c.expectedW, enc.printableWidthPx)
            assertEquals(c.expectedH, enc.printableHeightPx)

            enc.startJob()
            enc.beginPage()
            val row = IntArray(enc.printableWidthPx) { 0xFFFFFFFF.toInt() }
            // Red, green, blue, and 50% transparent black over white
            row[0] = 0xFFFF0000.toInt()
            row[1] = 0xFF00FF00.toInt()
            row[2] = 0xFF0000FF.toInt()
            row[3] = 0x80000000.toInt()
            enc.addArgbLine(row)
            enc.endPage()
            enc.endJob()

            val parsed = parseJob(out.toByteArray())
            assertEquals(1, parsed.pages.size)
            val p = parsed.pages[0]
            assertEquals(c.expectedMediaType, p.mediaType)
            assertEquals(c.expectedPaperId, p.pclPaperId)
            assertEquals(c.expectedQuality, p.printQuality)
            assertEquals(c.expectedMediaSubtype, p.mediaSubtype)
            assertArrayEquals(expectedCrd, p.crdBytes)
            assertEquals(c.expectedGrayscale, p.hasGrayscaleSeq)
            assertEquals(c.expectedW, p.rasterWidth)

            val decodedRow0 = p.rasterRows[0]!!
            if (!c.expectedGrayscale) {
                assertEquals(0x00FF0000, decodedRow0[0])
                assertEquals(0x0000FF00, decodedRow0[1])
                assertEquals(0x000000FE, decodedRow0[2])
            } else {
                // BT.601: (77*255 + 128) >> 8 = 77; (150*255 + 128) >> 8 = 149; (29*255 + 128) >> 8 = 29
                val expRed = ((77 shl 16) or (77 shl 8) or 77) and Pcl3Mode10.K_WHITE
                val expGreen = ((149 shl 16) or (149 shl 8) or 149) and Pcl3Mode10.K_WHITE
                val expBlue = ((29 shl 16) or (29 shl 8) or 29) and Pcl3Mode10.K_WHITE
                assertEquals(expRed, decodedRow0[0])
                assertEquals(expGreen, decodedRow0[1])
                assertEquals(expBlue, decodedRow0[2])
            }
            // Partial alpha 0x80 black blended on white: invA=127, 255*127/255 = 127
            assertEquals(0x007F7F7E, decodedRow0[3])
        }
    }

    @Test
    fun embeddedPmlCleanPayloadsAndCancelFlushMatchHplipExactStructure() {
        val flush = HpPcl3Gui2Commands.CANCEL_FLUSH
        assertEquals(4098, flush.size)
        for (i in 0 until 4087) {
            assertEquals("Expected NUL at $i", 0.toByte(), flush[i])
        }
        assertArrayEquals(HpPcl3Gui2Commands.UEL, flush.copyOfRange(4087, 4087 + 9))
        assertArrayEquals(HpPcl3Gui2Commands.RESET, flush.copyOfRange(4087 + 9, 4098))

        for ((level, expectedByte) in listOf(
            HpPcl3Gui2Commands.CLEAN_LEVEL_1 to 100.toByte(),
            HpPcl3Gui2Commands.CLEAN_LEVEL_2 to 200.toByte(),
        )) {
            val payload = HpPcl3Gui2Commands.buildEmbeddedPmlCleanPayload(level, jobName = "Clean\nJob\"Test")
            val text = String(payload, Charsets.ISO_8859_1)
            assertTrue(text.contains("@PJL JOB NAME=\"Clean Job Test\"\n"))
            assertTrue(text.contains("@PJL ENTER LANGUAGE=PCL3GUI\n"))
            assertTrue(text.contains("\u001B&b16W"))
            assertTrue(text.contains("@PJL EOJ\n"))
            assertTrue(text.endsWith("\u001BE\u001B%-12345X"))

            val expectedPml = byteArrayOf(
                'P'.code.toByte(), 'M'.code.toByte(), 'L'.code.toByte(), ' '.code.toByte(),
                0x04, 0x00, 0x06,
                0x01, 0x04, 0x01, 0x05, 0x01, 0x01,
                0x04, 0x01, expectedByte,
            )
            assertEquals(16, expectedPml.size)
            val marker = "\u001B&b16W".toByteArray(Charsets.US_ASCII)
            val idx = indexOfBytes(payload, marker)
            assertTrue("Expected ESC &b16W marker", idx >= 0)
            assertArrayEquals(
                expectedPml,
                payload.copyOfRange(idx + marker.size, idx + marker.size + expectedPml.size),
            )
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
