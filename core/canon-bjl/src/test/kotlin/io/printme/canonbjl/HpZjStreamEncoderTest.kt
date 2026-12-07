// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class HpZjStreamEncoderTest {

    private data class ZjsChunk(
        val type: Int,
        val items: Int,
        val reserved: Int,
        val payload: ByteArray,
    )

    private fun readBe32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun readBe16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or
            (b[off + 1].toInt() and 0xFF)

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

    private fun parseChunks(zjsStream: ByteArray): Triple<ByteArray, List<ZjsChunk>, ByteArray> {
        val magicPos = indexOfBytes(zjsStream, byteArrayOf('J'.code.toByte(), 'Z'.code.toByte(), 'J'.code.toByte(), 'Z'.code.toByte()))
        assertTrue("Missing JZJZ magic", magicPos > 0)
        val pjlPreamble = zjsStream.copyOfRange(0, magicPos)
        var pos = magicPos + 4
        val chunks = mutableListOf<ZjsChunk>()
        while (pos + 16 <= zjsStream.size) {
            val sig = readBe16(zjsStream, pos + 14)
            if (sig != 0x5A5A) break
            val totalSize = readBe32(zjsStream, pos)
            val type = readBe32(zjsStream, pos + 4)
            val items = readBe32(zjsStream, pos + 8)
            val reserved = readBe16(zjsStream, pos + 12)
            assertTrue("Invalid ZjStream chunk size $totalSize at $pos", totalSize >= 16 && pos + totalSize <= zjsStream.size)
            val payload = zjsStream.copyOfRange(pos + 16, pos + totalSize)
            chunks.add(ZjsChunk(type, items, reserved, payload))
            pos += totalSize
            if (type == 1) break // ZJT_END_DOC
        }
        val trailer = zjsStream.copyOfRange(pos, zjsStream.size)
        return Triple(pjlPreamble, chunks, trailer)
    }

    private fun parseItems(payload: ByteArray): List<Pair<Int, Int>> {
        assertEquals(0, payload.size % 12)
        val out = mutableListOf<Pair<Int, Int>>()
        var p = 0
        while (p < payload.size) {
            assertEquals(12, readBe32(payload, p))
            val itemId = readBe16(payload, p + 4)
            assertEquals(1, payload[p + 6].toInt() and 0xFF) // ZJIT_UINT32
            assertEquals(0, payload[p + 7].toInt() and 0xFF)
            val value = readBe32(payload, p + 8)
            out.add(itemId to value)
            p += 12
        }
        return out
    }

    @Test
    fun a4600DpiBlankStreamMatchesExactFoo2zjsZ2Format() {
        val baos = ByteArrayOutputStream()
        val enc = HpZjStreamEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.STANDARD_600_MONO,
            jobTimestampProvider = { "20261207041200" },
        )
        assertEquals(600, enc.dpi)
        assertEquals(4768, enc.printableWidthPx)
        assertEquals(6824, enc.printableHeightPx)

        enc.startJob()
        enc.beginPage()
        enc.endPage()
        enc.endJob()

        val bytes = baos.toByteArray()
        val (pjl, chunks, trailer) = parseChunks(bytes)

        val expectedPjl = (
            "\u001B%-12345X@PJL JOB\n" +
                "@PJL SET JAMRECOVERY=OFF\n" +
                "@PJL SET DENSITY=3\n" +
                "@PJL SET ECONOMODE=OFF\n" +
                "@PJL SET RET=MEDIUM\n" +
                "@PJL INFO STATUS\n" +
                "@PJL USTATUS DEVICE = ON\n" +
                "@PJL USTATUS JOB = ON\n" +
                "@PJL USTATUS PAGE = ON\n" +
                "@PJL USTATUS TIMED = 30\n" +
                "@PJL SET JOBATTR=\"JobAttr4=20261207041200\"\u0000\u001B%-12345X"
            ).toByteArray(Charsets.US_ASCII)
        assertArrayEquals(expectedPjl, pjl)

        val expectedTrailer = "\u001B%-12345X@PJL EOJ\n\u001B%-12345X".toByteArray(Charsets.US_ASCII)
        assertArrayEquals(expectedTrailer, trailer)

        assertEquals(listOf(0, 2, 4, 5, 6, 3, 1), chunks.map { it.type })

        // ZJT_START_DOC
        val docItems = parseItems(chunks[0].payload)
        assertEquals(listOf(1 to 0, 2 to 1), docItems)

        // ZJT_START_PAGE (13 items)
        assertEquals(13, chunks[1].items)
        assertEquals(13 * 12, chunks[1].reserved)
        val pageItems = parseItems(chunks[1].payload)
        assertEquals(
            listOf(
                17 to 4768, // ZJI_VIDEO_X
                18 to 6824, // ZJI_VIDEO_Y
                16 to 2, // ZJI_VIDEO_BPP
                12 to 9536, // ZJI_RASTER_X
                13 to 6824, // ZJI_RASTER_Y
                7 to 1, // ZJI_NBIE
                8 to 600, // ZJI_RESOLUTION_X
                9 to 600, // ZJI_RESOLUTION_Y
                22 to 1, // ZJI_RET
                5 to 7, // ZJI_DMDEFAULTSOURCE
                4 to 1, // ZJI_DMCOPIES
                3 to 9, // ZJI_DMPAPER = A4
                6 to 1, // ZJI_DMMEDIATYPE
            ),
            pageItems,
        )

        // ZJT_JBIG_BIH (20 bytes)
        val bih = chunks[2].payload
        assertEquals(20, bih.size)
        assertEquals(0, bih[0].toInt()) // DL
        assertEquals(0, bih[1].toInt()) // D
        assertEquals(1, bih[2].toInt()) // P
        assertEquals(0, bih[3].toInt())
        assertEquals(9600, readBe32(bih, 4)) // XD
        assertEquals(6824, readBe32(bih, 8)) // YD
        assertEquals(128, readBe32(bih, 12)) // L0
        assertEquals(0, bih[16].toInt()) // MX = 0
        assertEquals(0, bih[17].toInt()) // MY = 0
        assertEquals(0x03, bih[18].toInt() and 0xFF) // ILEAVE|SMID
        assertEquals(0x5C, bih[19].toInt() and 0xFF) // LRLTWO|TPDON|TPBON|DPON

        // ZJT_JBIG_BID for all-blank 54 stripes: 54 * 2 bytes (ff 02) = 108 bytes + 16 pad = 124 bytes
        val bid = chunks[3].payload
        assertEquals(124, bid.size)
        for (s in 0 until 54) {
            assertEquals(0xFF.toByte(), bid[s * 2])
            assertEquals(0x02.toByte(), bid[s * 2 + 1])
        }
        for (p in 108 until 124) {
            assertEquals(0x00.toByte(), bid[p])
        }
    }

    @Test
    fun a4300DpiEnablesEconoModeAndHalvesInputResolution() {
        val baos = ByteArrayOutputStream()
        val enc = HpZjStreamEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.FAST_300_MONO,
            jobTimestampProvider = { "20261207041200" },
        )
        assertTrue(enc.econoMode)
        assertEquals(300, enc.dpi)
        assertEquals(2384, enc.printableWidthPx)
        assertEquals(3412, enc.printableHeightPx)

        enc.startJob()
        enc.beginPage()
        val line = IntArray(enc.printableWidthPx) { if (it % 4 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        enc.addArgbLine(line)
        enc.endPage()
        enc.endJob()

        val (pjl, chunks, _) = parseChunks(baos.toByteArray())
        val pjlStr = String(pjl, Charsets.US_ASCII)
        assertTrue(pjlStr.contains("@PJL SET ECONOMODE=ON\n"))
        assertFalse(pjlStr.contains("ECONOMODE=OFF"))

        assertEquals(14, chunks[1].items)
        val pageItems = parseItems(chunks[1].payload)
        assertEquals(23 to 1, pageItems.first()) // ZJI_ECONOMODE = 1
        assertEquals(17 to 4768, pageItems[1]) // still outputs hardware 600x600x2
        assertEquals(16 to 2, pageItems[3])
    }

    @Test
    fun letterAndA6GeometriesMatchFoo2zjsOracle() {
        val letterOut = ByteArrayOutputStream()
        val letterEnc = HpZjStreamEncoder(letterOut, PaperSize.LETTER, PrintMode.STANDARD_600_MONO, { "20261207041200" })
        letterEnc.startJob()
        letterEnc.beginPage()
        letterEnc.endPage()
        letterEnc.endJob()

        val (_, lChunks, _) = parseChunks(letterOut.toByteArray())
        val lPage = parseItems(lChunks[1].payload).toMap()
        assertEquals(4908, lPage[17])
        assertEquals(6408, lPage[18])
        assertEquals(9816, lPage[12])
        assertEquals(1, lPage[3]) // Letter
        assertEquals(9856, readBe32(lChunks[2].payload, 4)) // XD
        assertEquals(6408, readBe32(lChunks[2].payload, 8)) // YD
        assertEquals(120, lChunks[3].payload.size) // 51 stripes * 2 = 102 + 2 align + 16 extra = 120

        val a6Out = ByteArrayOutputStream()
        val a6Enc = HpZjStreamEncoder(a6Out, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_MONO, { "20261207041200" })
        a6Enc.startJob()
        a6Enc.beginPage()
        a6Enc.endPage()
        a6Enc.endJob()

        val (_, aChunks, _) = parseChunks(a6Out.toByteArray())
        val aPage = parseItems(aChunks[1].payload).toMap()
        assertEquals(2304, aPage[17])
        assertEquals(3342, aPage[18])
        assertEquals(4608, aPage[12])
        assertEquals(70, aPage[3]) // A6
        assertEquals(4608, readBe32(aChunks[2].payload, 4)) // XD
        assertEquals(3342, readBe32(aChunks[2].payload, 8)) // YD
        assertEquals(72, aChunks[3].payload.size) // 27 stripes * 2 = 54 + 2 align + 16 extra = 72
    }

    @Test
    fun multiPageAndLargeDenseStreamSplitsBidAt65536Bytes() {
        val baos = ByteArrayOutputStream()
        val enc = HpZjStreamEncoder(baos, PaperSize.A4, PrintMode.STANDARD_600_MONO, { "20261207041200" })
        enc.startJob()

        // Page 1: pseudo-random dense noise (non-power-of-two modulus) so compressed JBIG1 > 65536 bytes
        enc.beginPage()
        val row = IntArray(enc.printableWidthPx)
        var rng = 0x13572468L
        for (y in 0 until 1500) {
            for (x in row.indices) {
                rng = (rng * 6364136223846793005L + 1442695040888963407L)
                row[x] = when (((rng ushr 30) and 3L).toInt()) {
                    0 -> 0xFF000000.toInt()
                    1 -> 0xFF555555.toInt()
                    2 -> 0xFFAAAAAA.toInt()
                    else -> 0xFFFFFFFF.toInt()
                }
            }
            enc.addArgbLine(row)
        }
        enc.endPage()

        // Page 2: blank page
        enc.beginPage()
        enc.endPage()
        enc.endJob()

        val (_, chunks, _) = parseChunks(baos.toByteArray())
        val docCount = chunks.count { it.type == 0 }
        val pageStartCount = chunks.count { it.type == 2 }
        val pageEndCount = chunks.count { it.type == 3 }
        val endDocCount = chunks.count { it.type == 1 }
        assertEquals(1, docCount)
        assertEquals(2, pageStartCount)
        assertEquals(2, pageEndCount)
        assertEquals(1, endDocCount)

        // Page 1 BID chunks before first ZJT_END_JBIG (type == 6)
        val firstEndJbig = chunks.indexOfFirst { it.type == 6 }
        val p1Bids = chunks.subList(0, firstEndJbig).filter { it.type == 5 }
        assertTrue("Expected >1 BID chunks for dense 1500-row stream, got ${p1Bids.size}", p1Bids.size > 1)
        for (i in 0 until p1Bids.size - 1) {
            assertEquals("Non-final BID chunk must be 65536 bytes", 65536, p1Bids[i].payload.size)
        }
        val lastBidLen = p1Bids.last().payload.size
        assertEquals("Final BID chunk must be 4-byte aligned", 0, lastBidLen % 4)
        assertTrue("Final BID chunk must include at least 16 zero pad bytes", lastBidLen >= 16)
    }

    @Test
    fun jbig1EncoderHandlesCheckerboardAndStripeCarryAcrossBoundaries() {
        val jbigBytes = ByteArrayOutputStream()
        val width = 128
        val height = 300 // crosses 3 stripes: 128 + 128 + 44
        val jbig = Jbig1Encoder(width, height) { buf, off, len ->
            jbigBytes.write(buf, off, len)
        }
        val row = ByteArray(jbig.bytesPerLine)
        for (y in 0 until height) {
            row.fill(0)
            if (y in 10..270) {
                val pattern = if ((y and 1) == 0) 0xAA.toByte() else 0x55.toByte()
                row.fill(pattern)
                // Diagonal accent
                val colByte = (y / 8) % jbig.bytesPerLine
                row[colByte] = (row[colByte].toInt() xor (0x80 ushr (y and 7))).toByte()
            }
            jbig.addRow(row)
        }
        jbig.finish()

        val encoded = jbigBytes.toByteArray()
        assertTrue(encoded.size > 20)
        // Must end with MARKER_ESC + MARKER_SDNORM (FF 02)
        assertEquals(0xFF.toByte(), encoded[encoded.size - 2])
        assertEquals(0x02.toByte(), encoded[encoded.size - 1])
    }
}
