// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class SamsungQpdlEncoderTest {

    private data class ParsedBand(
        val bandNr: Int,
        val bandWidthPx: Int,
        val bandHeightPx: Int,
        val algo: Int,
        val compressedSize: Int,
        val checksum: Long,
        val decompressedBand: ByteArray,
    )

    private data class ParsedPage(
        val rawHeader: ByteArray,
        val yRes100: Int,
        val copies: Int,
        val paperCode: Int,
        val headerW300: Int,
        val headerH300: Int,
        val paperSource: Int,
        val duplex: Int,
        val tumble: Int,
        val version: Int,
        val docHeaderVal2: Int,
        val xRes100: Int,
        val bands: List<ParsedBand>,
    )

    private data class ParsedQpdlJob(
        val pjlPreamble: String,
        val pages: List<ParsedPage>,
        val trailer: ByteArray,
    )

    private fun readBe16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or
            (b[off + 1].toInt() and 0xFF)

    private fun readBe32Unsigned(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFFL) shl 24) or
            ((b[off + 1].toLong() and 0xFFL) shl 16) or
            ((b[off + 2].toLong() and 0xFFL) shl 8) or
            (b[off + 3].toLong() and 0xFFL)

    private fun readLe16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun readLe32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int = 0): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in from..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun decompressAlgo0x11(compressed: ByteArray, expectedSize: Int): ByteArray {
        assertTrue("Compressed payload too short: ${compressed.size}", compressed.size >= 4 + 128)
        val uncompSize = readLe32(compressed, 0)
        assertTrue(
            "Invalid uncompSize=$uncompSize for expectedSize=$expectedSize",
            uncompSize in 0..128 && uncompSize <= expectedSize,
        )
        val ptrArray = IntArray(64) { idx -> readLe16(compressed, 4 + idx * 2) }
        assertTrue("ptrArray must include offset 1", ptrArray.any { it == 1 })

        val headerTotal = 4 + 128 + uncompSize
        assertTrue("Truncated initial raw bytes", compressed.size >= headerTotal)

        val out = ByteArray(expectedSize)
        if (uncompSize > 0) {
            System.arraycopy(compressed, 4 + 128, out, 0, uncompSize)
        }

        var inPos = headerTotal
        var outPos = uncompSize
        while (inPos < compressed.size) {
            val b0 = compressed[inPos++].toInt() and 0xFF
            if ((b0 and 0x80) != 0) {
                assertTrue("Truncated match token at $inPos", inPos < compressed.size)
                val b1 = compressed[inPos++].toInt() and 0xFF
                val lenCode = ((b1 and 0xC0) shl 1) or (b0 and 0x7F)
                val length = lenCode + 3
                val ptrIdx = b1 and 0x3F
                val offset = ptrArray[ptrIdx]
                assertTrue("Invalid back-reference offset=$offset at outPos=$outPos", offset in 1..outPos)
                assertTrue(
                    "Decompressed match overflows expectedSize=$expectedSize (outPos=$outPos, len=$length)",
                    outPos + length <= expectedSize,
                )
                for (k in 0 until length) {
                    out[outPos] = out[outPos - offset]
                    outPos++
                }
            } else {
                val litLen = (b0 and 0x7F) + 1
                assertTrue("Truncated literal run at $inPos (need $litLen)", inPos + litLen <= compressed.size)
                assertTrue(
                    "Decompressed literal overflows expectedSize=$expectedSize (outPos=$outPos, litLen=$litLen)",
                    outPos + litLen <= expectedSize,
                )
                System.arraycopy(compressed, inPos, out, outPos, litLen)
                inPos += litLen
                outPos += litLen
            }
        }
        assertEquals("Decompressed byte count mismatch", expectedSize, outPos)
        return out
    }

    private fun parseQpdlJob(stream: ByteArray): ParsedQpdlJob {
        val enterMarker = "@PJL ENTER LANGUAGE = QPDL\n".toByteArray(Charsets.US_ASCII)
        val enterIdx = indexOfBytes(stream, enterMarker)
        assertTrue("Missing @PJL ENTER LANGUAGE = QPDL", enterIdx >= 0)
        val pjlEnd = enterIdx + enterMarker.size
        val pjlPreamble = String(stream, 0, pjlEnd, Charsets.US_ASCII)

        var pos = pjlEnd
        val pages = mutableListOf<ParsedPage>()
        while (pos < stream.size && stream[pos] != 0x09.toByte()) {
            assertTrue("Truncated 17-byte page header at $pos", pos + 17 <= stream.size)
            assertEquals("Expected page header tag 0x00 at $pos", 0x00.toByte(), stream[pos])
            val hdr = stream.copyOfRange(pos, pos + 17)
            pos += 17

            val bands = mutableListOf<ParsedBand>()
            while (pos < stream.size && stream[pos] == 0x0C.toByte()) {
                assertTrue("Truncated 11-byte band header at $pos", pos + 11 <= stream.size)
                val bandNr = stream[pos + 1].toInt() and 0xFF
                val bandWidthPx = readBe16(stream, pos + 2)
                val bandHeightPx = readBe16(stream, pos + 4)
                val algo = stream[pos + 6].toInt() and 0xFF
                val dataSizeLong = readBe32Unsigned(stream, pos + 7)
                assertEquals("Expected sequential bandNr", bands.size, bandNr)
                assertEquals("Expected Algo 0x11", 0x11, algo)
                assertEquals("Expected 8-aligned bandWidthPx", 0, bandWidthPx % 8)
                assertEquals("Expected bandHeightPx=128", 128, bandHeightPx)
                assertTrue(
                    "Invalid band dataSize=$dataSizeLong at $pos",
                    dataSizeLong >= 8L && pos + 11L + dataSizeLong <= stream.size.toLong(),
                )
                val dataSize = dataSizeLong.toInt()
                val payloadStart = pos + 11
                assertEquals(0xEF.toByte(), stream[payloadStart])
                assertEquals(0xCD.toByte(), stream[payloadStart + 1])
                assertEquals(0xAB.toByte(), stream[payloadStart + 2])
                assertEquals(0x09.toByte(), stream[payloadStart + 3])

                val compStart = payloadStart + 4
                val compEnd = payloadStart + dataSize - 4
                val compressed = stream.copyOfRange(compStart, compEnd)
                val recordedChecksum = readBe32Unsigned(stream, compEnd)

                var expectedChecksum = (0xEF + 0xCD + 0xAB + 0x09).toLong()
                for (b in compressed) {
                    expectedChecksum += (b.toInt() and 0xFF).toLong()
                }
                expectedChecksum = expectedChecksum and 0xFFFFFFFFL
                assertEquals("Band $bandNr checksum mismatch", expectedChecksum, recordedChecksum)

                val expectedRawBytes = (bandWidthPx / 8) * bandHeightPx
                val decompressed = decompressAlgo0x11(compressed, expectedRawBytes)
                bands.add(
                    ParsedBand(
                        bandNr = bandNr,
                        bandWidthPx = bandWidthPx,
                        bandHeightPx = bandHeightPx,
                        algo = algo,
                        compressedSize = compressed.size,
                        checksum = recordedChecksum,
                        decompressedBand = decompressed,
                    ),
                )
                pos += 11 + dataSize
            }

            assertTrue("Missing 3-byte page footer at $pos", pos + 3 <= stream.size)
            assertEquals(0x01.toByte(), stream[pos])
            assertEquals(0x00.toByte(), stream[pos + 1])
            assertEquals(0x01.toByte(), stream[pos + 2])
            pos += 3

            pages.add(
                ParsedPage(
                    rawHeader = hdr,
                    yRes100 = hdr[1].toInt() and 0xFF,
                    copies = readBe16(hdr, 2),
                    paperCode = hdr[4].toInt() and 0xFF,
                    headerW300 = readBe16(hdr, 5),
                    headerH300 = readBe16(hdr, 7),
                    paperSource = hdr[9].toInt() and 0xFF,
                    duplex = hdr[11].toInt() and 0xFF,
                    tumble = hdr[12].toInt() and 0xFF,
                    version = hdr[14].toInt() and 0xFF,
                    docHeaderVal2 = hdr[15].toInt() and 0xFF,
                    xRes100 = hdr[16].toInt() and 0xFF,
                    bands = bands,
                ),
            )
        }

        val trailer = stream.copyOfRange(pos, stream.size)
        return ParsedQpdlJob(pjlPreamble, pages, trailer)
    }

    private fun untransposePageRows(bands: List<ParsedBand>, bandWidthBytes: Int): Array<ByteArray> {
        val totalRows = bands.sumOf { it.bandHeightPx }
        val rows = Array(totalRows) { ByteArray(bandWidthBytes) }
        var rowBase = 0
        for (band in bands) {
            val h = band.bandHeightPx
            val raw = band.decompressedBand
            for (r in 0 until h) {
                val dstRow = rows[rowBase + r]
                for (colByte in 0 until bandWidthBytes) {
                    val wireByte = raw[colByte * h + r].toInt() and 0xFF
                    dstRow[colByte] = (wireByte.inv() and 0xFF).toByte()
                }
            }
            rowBase += h
        }
        return rows
    }

    private fun expectedBayerBit(argb: Int, x600: Int, y600: Int): Int {
        if (argb == -0x1) return 0
        if (argb == -0x1000000) return 1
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
        val threshold = TEST_BAYER_8X8[y600 and 7][x600 and 7] * 4 + 2
        return if (darkness >= threshold) 1 else 0
    }

    @Test
    fun a4600DpiBlankPageMatchesExactQpdlV2WireFormatAndRoundTrips() {
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        assertFalse(enc.isDraft300)
        assertFalse(enc.econoMode)
        assertEquals(600, enc.dpi)
        assertEquals(4864, enc.printableWidthPx)
        assertEquals(6784, enc.printableHeightPx)

        enc.startJob()
        enc.beginPage()
        enc.endPage()
        enc.endJob()

        val job = parseQpdlJob(baos.toByteArray())
        val expectedPjl = (
            "\u001B%-12345X@PJL DEFAULT SERVICEDATE=20261207\n" +
                "@PJL SET USERNAME=\"PrintMe\"\n" +
                "@PJL SET JOBNAME=\"PrintMe\"\n" +
                "@PJL SET ECONOMODE=OFF\n" +
                "@PJL SET JAMRECOVERY=OFF\n" +
                "@PJL SET DUPLEX=OFF\n" +
                "@PJL SET PAPERTYPE=OFF\n" +
                "@PJL SET ALTITUDE=LOW\n" +
                "@PJL SET DENSITY=3\n" +
                "@PJL SET RET=NORMAL\n" +
                "@PJL ENTER LANGUAGE = QPDL\n"
            )
        assertEquals(expectedPjl, job.pjlPreamble)

        val expectedTrailer = byteArrayOf(0x09) + "\u001B%-12345X".toByteArray(Charsets.US_ASCII)
        assertEquals(10, job.trailer.size)
        assertArrayEquals(expectedTrailer, job.trailer)

        assertEquals(1, job.pages.size)
        val page = job.pages[0]
        val expectedHeader = byteArrayOf(
            0x00,
            6,
            0x00, 0x01,
            2,
            0x09, 0xB0.toByte(), // 2480
            0x0D, 0xB4.toByte(), // 3508
            1,
            0x00,
            1,
            0x00,
            0x00,
            2,
            1,
            6,
        )
        assertArrayEquals(expectedHeader, page.rawHeader)

        // Never skip empty bands: A4 = 6784 / 128 = 53 sequential bands
        assertEquals(53, page.bands.size)
        val expectedWhiteBand = ByteArray(608 * 128) { 0xFF.toByte() }
        for (band in page.bands) {
            assertEquals(4864, band.bandWidthPx)
            assertEquals(128, band.bandHeightPx)
            assertArrayEquals(expectedWhiteBand, band.decompressedBand)
        }
    }

    @Test
    fun a4600DpiAllBlackPageRoundTripsByteForByte() {
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        enc.startJob()
        enc.beginPage()
        val blackLine = IntArray(enc.printableWidthPx) { 0xFF000000.toInt() }
        repeat(enc.printableHeightPx) {
            enc.addArgbLine(blackLine)
        }
        enc.endPage()
        enc.endJob()

        val job = parseQpdlJob(baos.toByteArray())
        assertEquals(1, job.pages.size)
        val bands = job.pages[0].bands
        assertEquals(53, bands.size)
        val expectedBlackBand = ByteArray(608 * 128) { 0x00 }
        for (band in bands) {
            assertArrayEquals(expectedBlackBand, band.decompressedBand)
        }

        val rows = untransposePageRows(bands, 608)
        assertEquals(6784, rows.size)
        val expectedBlackRow = ByteArray(608) { 0xFF.toByte() }
        for (y in rows.indices) {
            assertArrayEquals("Row $y mismatch", expectedBlackRow, rows[y])
        }
    }

    @Test
    fun checkerboardPatternRoundTripsExactPixelsAcrossBands() {
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        enc.startJob()
        enc.beginPage()

        val w = enc.printableWidthPx
        val evenRow = IntArray(w) { x -> if ((x and 1) == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val oddRow = IntArray(w) { x -> if ((x and 1) == 1) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val activeRows = 300 // spans band 0 (128), band 1 (128), and part of band 2 (44)
        for (y in 0 until activeRows) {
            enc.addArgbLine(if ((y and 1) == 0) evenRow else oddRow)
        }
        enc.endPage()
        enc.endJob()

        val job = parseQpdlJob(baos.toByteArray())
        val rows = untransposePageRows(job.pages[0].bands, 608)
        assertEquals(6784, rows.size)

        val expectedEvenBytes = ByteArray(608) { 0xAA.toByte() } // bits 7,5,3,1 = black (1)
        val expectedOddBytes = ByteArray(608) { 0x55.toByte() } // bits 6,4,2,0 = black (1)
        val expectedBlankBytes = ByteArray(608) { 0x00 }

        for (y in 0 until activeRows) {
            val expected = if ((y and 1) == 0) expectedEvenBytes else expectedOddBytes
            assertArrayEquals("Active checkerboard row $y mismatch", expected, rows[y])
        }
        for (y in activeRows until 6784) {
            assertArrayEquals("Padded blank row $y mismatch", expectedBlankBytes, rows[y])
        }
    }

    @Test
    fun bayer8x8GrayscaleGradientProducesOrderedDitherAndRoundTrips() {
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        val w = enc.printableWidthPx // 2432
        val bandWidthBytes = w / 8 // 304
        enc.startJob()
        enc.beginPage()

        val rampRows = 16
        val gradientRow = IntArray(w) { x ->
            val lum = 255 - (x * 255 / (w - 1))
            (0xFF shl 24) or (lum shl 16) or (lum shl 8) or lum
        }
        repeat(rampRows) {
            enc.addArgbLine(gradientRow)
        }
        enc.endPage()
        enc.endJob()

        val job = parseQpdlJob(baos.toByteArray())
        assertEquals(26, job.pages[0].bands.size)
        val rows = untransposePageRows(job.pages[0].bands, bandWidthBytes)

        for (y in 0 until rampRows) {
            val expectedRow = ByteArray(bandWidthBytes)
            for (x in 0 until w) {
                if (expectedBayerBit(gradientRow[x], x, y) == 1) {
                    expectedRow[x ushr 3] = (expectedRow[x ushr 3].toInt() or (0x80 ushr (x and 7))).toByte()
                }
            }
            assertArrayEquals("Bayer gradient row $y mismatch", expectedRow, rows[y])
        }

        // Verify monotonic black density across left (white), middle (50% gray), right (black)
        var leftBlack = 0
        var midBlack = 0
        var rightBlack = 0
        for (y in 0 until rampRows) {
            for (x in 0 until 256) {
                if (((rows[y][x ushr 3].toInt() ushr (7 - (x and 7))) and 1) == 1) leftBlack++
            }
            for (x in (w / 2 - 128) until (w / 2 + 128)) {
                if (((rows[y][x ushr 3].toInt() ushr (7 - (x and 7))) and 1) == 1) midBlack++
            }
            for (x in (w - 256) until w) {
                if (((rows[y][x ushr 3].toInt() ushr (7 - (x and 7))) and 1) == 1) rightBlack++
            }
        }
        assertTrue("Expected light<mid<dark black counts ($leftBlack, $midBlack, $rightBlack)", leftBlack < midBlack && midBlack < rightBlack)
        assertTrue("Expected ~50% black in center ($midBlack / ${rampRows * 256})", midBlack in (rampRows * 96)..(rampRows * 160))
    }

    @Test
    fun algo0x11RoundTripsIncompressibleHighEntropyAndEdgeCasesWithoutOverflow() {
        // 1. Direct Algo0x11 round-trip tests on boundary lengths & periodic/high-entropy patterns
        val edgeCases = mutableListOf<ByteArray>()
        edgeCases += ByteArray(0)
        edgeCases += byteArrayOf(0x42)
        edgeCases += byteArrayOf(0x00, 0xFF.toByte())
        edgeCases += byteArrayOf(0x11, 0x22, 0x33)
        edgeCases += ByteArray(64) { it.toByte() }
        edgeCases += ByteArray(128) { (it * 3).toByte() }
        edgeCases += ByteArray(129) { (it * 7).toByte() }
        // Periodic stride 4 gives 511 matching offsets in 1 until 0x800, so offset=1 is evicted and forced into ptrArray[63]
        edgeCases += ByteArray(16384) { (it and 3).toByte() }
        // Match lengths crossing 130/131 (9-bit lenCode bit 7) and 514/515 (MAX_COMPRESSED_BYTES)
        edgeCases += ByteArray(130) { 'A'.code.toByte() } +
            ByteArray(131) { 'B'.code.toByte() } +
            ByteArray(514) { 'C'.code.toByte() } +
            ByteArray(515) { 'D'.code.toByte() } +
            ByteArray(300) { ((it * 37) xor 0x5A).toByte() }

        // Incompressible pseudo-random 77,824-byte A4 band
        val randomBand = ByteArray(608 * 128)
        var rng = 0x5DEECE66DL
        for (i in randomBand.indices) {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            randomBand[i] = ((rng ushr 24) and 0xFFL).toByte()
        }
        edgeCases += randomBand

        for ((idx, raw) in edgeCases.withIndex()) {
            val comp = Algo0x11.compress(raw)
            val dec = decompressAlgo0x11(comp, raw.size)
            assertArrayEquals("Algo0x11 round-trip failed for edge case $idx (len=${raw.size})", raw, dec)
        }

        // Verify ptrArray[63] == 1 fallback triggered for stride-4 periodic input
        val stride4Comp = Algo0x11.compress(edgeCases[7])
        assertEquals(1, readLe16(stride4Comp, 4 + 63 * 2))

        // 2. Full encoder round-trip with a 128-row pseudo-random high-entropy band
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        enc.startJob()
        enc.beginPage()
        val expectedRows = Array(128) { ByteArray(608) }
        val argbRow = IntArray(enc.printableWidthPx)
        var pxRng = 0x4AFEBABE12345678L
        for (y in 0 until 128) {
            for (x in argbRow.indices) {
                pxRng = pxRng * 6364136223846793005L + 1442695040888963407L
                val isBlack = ((pxRng ushr 63) and 1L) == 1L
                argbRow[x] = if (isBlack) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                if (isBlack) {
                    expectedRows[y][x ushr 3] = (expectedRows[y][x ushr 3].toInt() or (0x80 ushr (x and 7))).toByte()
                }
            }
            enc.addArgbLine(argbRow)
        }
        enc.endPage()
        enc.endJob()

        val job = parseQpdlJob(baos.toByteArray())
        assertEquals(53, job.pages[0].bands.size)
        val decodedRows = untransposePageRows(job.pages[0].bands, 608)
        for (y in 0 until 128) {
            assertArrayEquals("High-entropy row $y mismatch", expectedRows[y], decodedRows[y])
        }
    }

    @Test
    fun letterAndPhoto4x6GeometriesEmitExactHeadersAndBandCounts() {
        val letterOut = ByteArrayOutputStream()
        val letterEnc = SamsungQpdlEncoder(
            out = letterOut,
            paperSize = PaperSize.LETTER,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        assertEquals(5120, letterEnc.printableWidthPx)
        assertEquals(6400, letterEnc.printableHeightPx)
        letterEnc.startJob()
        letterEnc.beginPage()
        letterEnc.endPage()
        letterEnc.endJob()

        val letterJob = parseQpdlJob(letterOut.toByteArray())
        val letterPage = letterJob.pages[0]
        assertEquals(0, letterPage.paperCode)
        assertEquals(2550, letterPage.headerW300)
        assertEquals(3300, letterPage.headerH300)
        assertEquals(6, letterPage.xRes100)
        assertEquals(6, letterPage.yRes100)
        assertEquals(2, letterPage.version)
        assertEquals(50, letterPage.bands.size)
        assertEquals(5120, letterPage.bands[0].bandWidthPx)
        assertEquals(640 * 128, letterPage.bands[0].decompressedBand.size)

        val a6Out = ByteArrayOutputStream()
        val a6Enc = SamsungQpdlEncoder(
            out = a6Out,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        assertEquals(2432, a6Enc.printableWidthPx)
        assertEquals(3328, a6Enc.printableHeightPx)
        a6Enc.startJob()
        a6Enc.beginPage()
        a6Enc.endPage()
        a6Enc.endJob()

        val a6Job = parseQpdlJob(a6Out.toByteArray())
        val a6Page = a6Job.pages[0]
        assertEquals(17, a6Page.paperCode)
        assertEquals(1200, a6Page.headerW300)
        assertEquals(1800, a6Page.headerH300)
        assertEquals(26, a6Page.bands.size)
        assertEquals(2432, a6Page.bands[0].bandWidthPx)
        assertEquals(304 * 128, a6Page.bands[0].decompressedBand.size)
    }

    @Test
    fun draft300DpiEnablesEconoModeAndUpscales2x2WithBayerDithering() {
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.FAST_300_MONO,
            serviceDateProvider = { "20261207" },
        )
        assertTrue(enc.isDraft300)
        assertTrue(enc.econoMode)
        assertEquals(300, enc.dpi)
        assertEquals(2432, enc.printableWidthPx)
        assertEquals(3392, enc.printableHeightPx)

        enc.startJob()
        enc.beginPage()

        val line0 = IntArray(enc.printableWidthPx) { x ->
            when {
                x == 0 -> 0xFF000000.toInt() // 2x2 solid black at x600=0..1
                x == 1 -> 0xFFFFFFFF.toInt() // 2x2 white at x600=2..3
                x in 4..11 -> 0xFF808080.toInt() // 50% gray Bayer dithered across 2x2
                else -> 0xFFFFFFFF.toInt()
            }
        }
        val partialLine = IntArray(16) { 0xFF000000.toInt() }

        enc.addArgbLine(line0) // y600 = 0..1
        enc.addBlankLines(2) // y600 = 2..5
        enc.addArgbLine(partialLine, offset = 0, width = 8) // y600 = 6..7, first 8x2 = 16px black then white
        enc.endPage()
        enc.endJob()

        val job = parseQpdlJob(baos.toByteArray())
        assertTrue(job.pjlPreamble.contains("@PJL SET ECONOMODE=ON\n"))
        assertFalse(job.pjlPreamble.contains("ECONOMODE=OFF"))

        val page = job.pages[0]
        // Hardware QPDL stream is always 600x600 DPI
        assertEquals(6, page.xRes100)
        assertEquals(6, page.yRes100)
        assertEquals(53, page.bands.size)
        assertEquals(4864, page.bands[0].bandWidthPx)

        val rows = untransposePageRows(page.bands, 608)
        assertEquals(6784, rows.size)

        // Verify y600 = 0 and y600 = 1 match 2x2 upscaled Bayer dithering of line0
        for (y600 in 0..1) {
            val expectedRow = ByteArray(608)
            for (x300 in line0.indices) {
                val px = line0[x300]
                for (dx in 0..1) {
                    val x600 = x300 * 2 + dx
                    if (expectedBayerBit(px, x600, y600) == 1) {
                        expectedRow[x600 ushr 3] = (expectedRow[x600 ushr 3].toInt() or (0x80 ushr (x600 and 7))).toByte()
                    }
                }
            }
            assertArrayEquals("300 DPI upscaled row y600=$y600 mismatch", expectedRow, rows[y600])
        }

        // Verify y600 = 2..5 are blank
        val blankRow = ByteArray(608)
        for (y600 in 2..5) {
            assertArrayEquals("Blank row y600=$y600 mismatch", blankRow, rows[y600])
        }

        // Verify y600 = 6..7 have first 16 pixels (2 bytes) black, rest white
        val expectedPartial = ByteArray(608)
        expectedPartial[0] = 0xFF.toByte()
        expectedPartial[1] = 0xFF.toByte()
        assertArrayEquals(expectedPartial, rows[6])
        assertArrayEquals(expectedPartial, rows[7])
    }

    @Test
    fun multiPageJobEmitsSequentialBandNumbersPerPageAndCleanFooter() {
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
            serviceDateProvider = { "20261207" },
        )
        val w = enc.printableWidthPx // 2432 -> 304 bytes/row
        enc.startJob()

        // Page 1: stripe across band 0 and band 1
        enc.beginPage()
        val stripeRow = IntArray(w) { x -> if (x % 8 < 4) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        enc.addBlankLines(120)
        repeat(16) { enc.addArgbLine(stripeRow) } // y=120..135 spans band 0..1
        enc.endPage()

        // Page 2: solid black band 0
        enc.beginPage()
        val blackRow = IntArray(w) { 0xFF000000.toInt() }
        repeat(128) { enc.addArgbLine(blackRow) }
        enc.endPage()

        enc.endJob()

        val job = parseQpdlJob(baos.toByteArray())
        assertEquals(2, job.pages.size)
        assertEquals(26, job.pages[0].bands.size)
        assertEquals(26, job.pages[1].bands.size)

        val p1Rows = untransposePageRows(job.pages[0].bands, 304)
        val expectedStripe = ByteArray(304) { 0xF0.toByte() }
        val blank = ByteArray(304)
        for (y in 0 until 120) assertArrayEquals(blank, p1Rows[y])
        for (y in 120 until 136) assertArrayEquals(expectedStripe, p1Rows[y])
        for (y in 136 until 3328) assertArrayEquals(blank, p1Rows[y])

        val p2Rows = untransposePageRows(job.pages[1].bands, 304)
        val expectedBlack = ByteArray(304) { 0xFF.toByte() }
        for (y in 0 until 128) assertArrayEquals(expectedBlack, p2Rows[y])
        for (y in 128 until 3328) assertArrayEquals(blank, p2Rows[y])
    }

    @Test
    fun guardClausesHandleExtraRowsZeroCountsAndEndJobAutoClose() {
        val baos = ByteArrayOutputStream()
        val enc = SamsungQpdlEncoder(
            out = baos,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
        )
        enc.startJob()
        enc.beginPage()
        enc.addBlankLines(0)
        enc.addBlankLines(-10)

        val blackRow = IntArray(enc.printableWidthPx) { 0xFF000000.toInt() }
        // Feed more rows than printableHeightPx; extra rows must be ignored safely
        repeat(enc.printableHeightPx + 25) {
            enc.addArgbLine(blackRow)
        }
        // Calling endJob directly while inPage must auto-close the page and write job trailer
        enc.endJob()
        // Calling addArgbLine after endJob/endPage must be a no-op
        enc.addArgbLine(blackRow)

        val job = parseQpdlJob(baos.toByteArray())
        assertTrue(Regex("""@PJL DEFAULT SERVICEDATE=\d{8}\n""").containsMatchIn(job.pjlPreamble))
        assertEquals(1, job.pages.size)
        assertEquals(26, job.pages[0].bands.size)
    }

    companion object {
        private val TEST_BAYER_8X8 = arrayOf(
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
