// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class EpsonEscprEncoderTest {

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "").replace("\n", "").trim()
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int = 0): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        for (i in fromIndex..(haystack.size - needle.size)) {
            var match = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) return i
        }
        return -1
    }

    private val oracleTimestamp = EpsonTimestamp(1900, 1, 1, 1, 1, 1)

    @Test
    fun matchesEpsonEscprBinaryOracleForBlankA4Letter4x6AndMonoModes() {
        fun encodeBlank(paperSize: PaperSize, mode: PrintMode): ByteArray {
            val out = ByteArrayOutputStream()
            val enc = EpsonEscprEncoder(
                out = out,
                paperSize = paperSize,
                printMode = mode,
                quietMode = false,
                totalPagesHint = 1,
                timestamp = oracleTimestamp,
            )
            assertEquals(360, enc.dpi)
            enc.startJob()
            enc.beginPage()
            enc.addBlankLines(enc.printableHeightPx)
            enc.endPage()
            enc.endJob()
            return out.toByteArray()
        }

        // Oracle outputs from Seiko Epson GPL epson-escpr filter:
        val a4ColorNormalOracle = hexToBytes(
            "00 00 00 1b 01 40 45 4a 4c 20 31 32 38 34 2e 34 0a 40 45 4a 4c 20 20 20 20 20 0a " +
                "1b 40 " +
                "1b 28 52 08 00 00 52 45 4d 4f 54 45 31 " +
                "54 49 08 00 00 07 6c 01 01 01 01 01 " +
                "4a 53 04 00 00 00 00 00 " +
                "4a 48 0e 00 00 00 00 00 00 00 45 53 43 50 52 4c 69 62 " +
                "48 44 03 00 00 03 04 " +
                "50 50 03 00 00 01 ff " +
                "1b 00 00 00 " +
                "1b 28 52 06 00 00 45 53 43 50 52 " +
                "1b 71 09 00 00 00 73 65 74 71 00 01 00 00 00 00 00 00 00 " +
                "1b 6a 16 00 00 00 73 65 74 6a 00 00 0b a0 00 00 10 71 00 2a 00 2a 00 00 0b 4c 00 00 10 1d 00 00 " +
                "1b 70 00 00 00 00 73 74 74 70 " +
                "1b 70 01 00 00 00 73 65 74 6e 00 " +
                "1b 70 01 00 00 00 65 6e 64 70 00 " +
                "1b 6a 00 00 00 00 65 6e 64 6a " +
                "1b 40 " +
                "1b 28 52 08 00 00 52 45 4d 4f 54 45 31 4a 45 01 00 00 1b 00 00 00",
        )
        assertArrayEquals(a4ColorNormalOracle, encodeBlank(PaperSize.A4, PrintMode.FAST_300_COLOR))

        val a4MonoHighOracle = hexToBytes(
            "00 00 00 1b 01 40 45 4a 4c 20 31 32 38 34 2e 34 0a 40 45 4a 4c 20 20 20 20 20 0a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 54 49 08 00 00 07 6c 01 01 01 01 01 " +
                "4a 53 04 00 00 00 00 00 4a 48 0e 00 00 00 00 00 00 00 45 53 43 50 52 4c 69 62 " +
                "48 44 03 00 00 03 04 50 50 03 00 00 01 ff 1b 00 00 00 1b 28 52 06 00 00 45 53 43 50 52 " +
                "1b 71 09 00 00 00 73 65 74 71 00 02 01 00 00 00 00 00 00 " +
                "1b 6a 16 00 00 00 73 65 74 6a 00 00 0b a0 00 00 10 71 00 2a 00 2a 00 00 0b 4c 00 00 10 1d 00 00 " +
                "1b 70 00 00 00 00 73 74 74 70 1b 70 01 00 00 00 73 65 74 6e 00 " +
                "1b 70 01 00 00 00 65 6e 64 70 00 1b 6a 00 00 00 00 65 6e 64 6a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 4a 45 01 00 00 1b 00 00 00",
        )
        assertArrayEquals(a4MonoHighOracle, encodeBlank(PaperSize.A4, PrintMode.STANDARD_600_MONO))

        val letterColorNormalOracle = hexToBytes(
            "00 00 00 1b 01 40 45 4a 4c 20 31 32 38 34 2e 34 0a 40 45 4a 4c 20 20 20 20 20 0a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 54 49 08 00 00 07 6c 01 01 01 01 01 " +
                "4a 53 04 00 00 00 00 00 4a 48 0e 00 00 00 00 00 00 00 45 53 43 50 52 4c 69 62 " +
                "48 44 03 00 00 03 04 50 50 03 00 00 01 ff 1b 00 00 00 1b 28 52 06 00 00 45 53 43 50 52 " +
                "1b 71 09 00 00 00 73 65 74 71 00 01 00 00 00 00 00 00 00 " +
                "1b 6a 16 00 00 00 73 65 74 6a 00 00 0b f4 00 00 0f 78 00 2a 00 2a 00 00 0b a0 00 00 0f 24 00 00 " +
                "1b 70 00 00 00 00 73 74 74 70 1b 70 01 00 00 00 73 65 74 6e 00 " +
                "1b 70 01 00 00 00 65 6e 64 70 00 1b 6a 00 00 00 00 65 6e 64 6a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 4a 45 01 00 00 1b 00 00 00",
        )
        assertArrayEquals(letterColorNormalOracle, encodeBlank(PaperSize.LETTER, PrintMode.FAST_300_COLOR))

        val photo4x6HighOracle = hexToBytes(
            "00 00 00 1b 01 40 45 4a 4c 20 31 32 38 34 2e 34 0a 40 45 4a 4c 20 20 20 20 20 0a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 54 49 08 00 00 07 6c 01 01 01 01 01 " +
                "4a 53 04 00 00 00 00 00 4a 48 0e 00 00 00 00 00 00 00 45 53 43 50 52 4c 69 62 " +
                "48 44 03 00 00 03 04 50 50 03 00 00 01 ff 1b 00 00 00 1b 28 52 06 00 00 45 53 43 50 52 " +
                "1b 71 09 00 00 00 73 65 74 71 0b 02 00 00 00 00 00 00 00 " +
                "1b 6a 16 00 00 00 73 65 74 6a 00 00 05 a0 00 00 08 70 00 2a 00 2a 00 00 05 4c 00 00 08 1c 00 00 " +
                "1b 70 00 00 00 00 73 74 74 70 1b 70 01 00 00 00 73 65 74 6e 00 " +
                "1b 70 01 00 00 00 65 6e 64 70 00 1b 6a 00 00 00 00 65 6e 64 6a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 4a 45 01 00 00 1b 00 00 00",
        )
        assertArrayEquals(photo4x6HighOracle, encodeBlank(PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_COLOR))
    }

    @Test
    fun matchesEpsonEscprBinaryOracleOnMultiPageRasterWithWhiteSkippingAndRle() {
        val out = ByteArrayOutputStream()
        val enc = EpsonEscprEncoder(
            out = out,
            paperSize = PaperSize.A4,
            printMode = PrintMode.FAST_300_COLOR,
            quietMode = false,
            totalPagesHint = 2,
            timestamp = oracleTimestamp,
        )
        val w = enc.printableWidthPx
        val whiteRow = IntArray(w) { 0xFFFFFFFF.toInt() }
        val rowP1 = IntArray(w) { 0xFFFFFFFF.toInt() }
        for (i in 0 until 4) rowP1[i] = 0xFFFF0000.toInt() // 4 red pixels
        for (i in 4 until 7) rowP1[i] = 0xFF0000FF.toInt() // 3 blue pixels

        val rowP2 = IntArray(w) { 0xFFFFFFFF.toInt() }
        rowP2[0] = 0xFF112233.toInt()
        rowP2[1] = 0xFF445566.toInt()
        rowP2[2] = 0xFF778899.toInt()

        enc.startJob()
        // Page 1: 10 white rows then rowP1 then blank remainder
        enc.beginPage()
        repeat(10) { enc.addArgbLine(whiteRow) }
        enc.addArgbLine(rowP1)
        enc.addBlankLines(enc.printableHeightPx - 11)
        enc.endPage()

        // Page 2: 5 blank rows via addBlankLines then rowP2 then remainder via white rows
        enc.beginPage()
        enc.addBlankLines(5)
        enc.addArgbLine(rowP2)
        enc.addBlankLines(enc.printableHeightPx - 6)
        enc.endPage()
        enc.endJob()

        val twoPageOracle = hexToBytes(
            "00 00 00 1b 01 40 45 4a 4c 20 31 32 38 34 2e 34 0a 40 45 4a 4c 20 20 20 20 20 0a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 54 49 08 00 00 07 6c 01 01 01 01 01 " +
                "4a 53 04 00 00 00 00 00 4a 48 0e 00 00 00 00 00 00 00 45 53 43 50 52 4c 69 62 " +
                "48 44 03 00 00 03 04 50 50 03 00 00 01 ff 1b 00 00 00 1b 28 52 06 00 00 45 53 43 50 52 " +
                "1b 71 09 00 00 00 73 65 74 71 00 01 00 00 00 00 00 00 00 " +
                "1b 6a 16 00 00 00 73 65 74 6a 00 00 0b a0 00 00 10 71 00 2a 00 2a 00 00 0b 4c 00 00 10 1d 00 00 " +
                "1b 70 00 00 00 00 73 74 74 70 1b 70 01 00 00 00 73 65 74 6e 02 " +
                "1b 64 6b 00 00 00 64 73 6e 64 00 00 00 0a 01 00 64 fd ff 00 00 fe 00 00 ff " +
                "80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff " +
                "80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff " +
                "80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff " +
                "80 ff ff ff d2 ff ff ff " +
                "1b 70 01 00 00 00 65 6e 64 70 00 " +
                "1b 70 00 00 00 00 73 74 74 70 1b 70 01 00 00 00 73 65 74 6e 01 " +
                "1b 64 6d 00 00 00 64 73 6e 64 00 00 00 05 01 00 66 02 11 22 33 44 55 66 77 88 99 " +
                "80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff " +
                "80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff " +
                "80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff 80 ff ff ff " +
                "80 ff ff ff ce ff ff ff " +
                "1b 70 01 00 00 00 65 6e 64 70 00 " +
                "1b 6a 00 00 00 00 65 6e 64 6a " +
                "1b 40 1b 28 52 08 00 00 52 45 4d 4f 54 45 31 4a 45 01 00 00 1b 00 00 00",
        )
        assertArrayEquals(twoPageOracle, out.toByteArray())
    }

    @Test
    fun rleHandlesMaxRepeatRunLiteralRunAndIncompressibleFallback() {
        // 1) Repeat run of 130 identical pixels splits into 129 (0x80 + px) + trailing literal (0x00 + px)
        val rep130 = ByteArray(130 * 3) { i -> ((i % 3) + 10).toByte() }
        val dst130 = ByteArray(rep130.size + 16)
        val len130 = EpsonEscprEncoder.encodePackBitsRgb3(rep130, 130, dst130)
        assertEquals(8, len130)
        assertEquals(0x80.toByte(), dst130[0])
        assertEquals(10.toByte(), dst130[1])
        assertEquals(0x00.toByte(), dst130[4])

        // 2) Literal run of 128 distinct pixels fits in one literal chunk (0x7F + 384 bytes), incompressible vs raw?
        // Actually 1 + 128*3 = 385 > 384 -> triggers -1 fallback! Test 260 distinct pixels where 128 + 128 + 4 > 780 too,
        // so test mixed 260 pixels: 130 distinct + 130 identical -> 128 literal (385) + 2 literal (7) + 129 repeat (4) + 1 lit (4) = 400 <= 780!
        val mixed = ByteArray(260 * 3)
        for (px in 0 until 130) {
            mixed[px * 3] = px.toByte()
            mixed[px * 3 + 1] = (px * 2).toByte()
            mixed[px * 3 + 2] = 0x55
        }
        for (px in 130 until 260) {
            mixed[px * 3] = 0x01
            mixed[px * 3 + 1] = 0x02
            mixed[px * 3 + 2] = 0x03
        }
        val dstMixed = ByteArray(mixed.size + 16)
        val lenMixed = EpsonEscprEncoder.encodePackBitsRgb3(mixed, 260, dstMixed)
        assertTrue(lenMixed > 0)
        assertEquals(0x7F.toByte(), dstMixed[0]) // max literal count = 128 -> control byte 127 (0x7F)

        // 3) All-distinct small row falls back to -1 (uncompressed) inside encoder as compMode = 0x00
        val distinctRow = IntArray(40) { i -> (0xFF shl 24) or ((i * 5) shl 16) or ((i * 7) shl 8) or i }
        val raw = ByteArray(40 * 3)
        for (i in 0 until 40) {
            raw[i * 3] = (i * 5).toByte()
            raw[i * 3 + 1] = (i * 7).toByte()
            raw[i * 3 + 2] = i.toByte()
        }
        assertEquals(-1, EpsonEscprEncoder.encodePackBitsRgb3(raw, 40, ByteArray(256)))

        // End-to-end check in EpsonEscprEncoder for quietMode + mono + uncompressed noise row
        val out = ByteArrayOutputStream()
        val enc = EpsonEscprEncoder(
            out = out,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
            quietMode = true,
            totalPagesHint = 1,
            timestamp = oracleTimestamp,
        )
        val noisyLine = IntArray(enc.printableWidthPx) { i ->
            (0xFF shl 24) or (((i * 37) and 0xFF) shl 16) or (((i * 53) and 0xFF) shl 8) or ((i * 71) and 0xFF)
        }
        enc.startJob()
        enc.beginPage()
        enc.addArgbLine(noisyLine)
        enc.endPage()
        enc.endJob()

        val bytes = out.toByteArray()
        assertTrue(indexOfBytes(bytes, EpsonEscprEncoder.REMOTE_QM1_ON) >= 0)
        assertTrue(indexOfBytes(bytes, EpsonEscprEncoder.REMOTE_QM2_ON) >= 0)
        // Find dsnd and verify compMode == 0x00 (uncompressed)
        val dsndIdx = indexOfBytes(bytes, "dsnd".toByteArray(Charsets.US_ASCII))
        assertTrue(dsndIdx >= 0)
        assertEquals(0x00.toByte(), bytes[dsndIdx + 8])
        val uncompressedBytes = enc.printableWidthPx * 3
        assertEquals((uncompressedBytes ushr 8) and 0xFF, bytes[dsndIdx + 9].toInt() and 0xFF)
        assertEquals(uncompressedBytes and 0xFF, bytes[dsndIdx + 10].toInt() and 0xFF)
        // Verify grayscale luminance triple r == g == b on first pixel
        assertEquals(bytes[dsndIdx + 11], bytes[dsndIdx + 12])
        assertEquals(bytes[dsndIdx + 12], bytes[dsndIdx + 13])

        // Without quiet mode, QM1/QM2 must be absent
        val outNormal = ByteArrayOutputStream()
        val encNormal = EpsonEscprEncoder(outNormal, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_MONO, quietMode = false, timestamp = oracleTimestamp)
        encNormal.startJob()
        encNormal.endJob()
        assertFalse(indexOfBytes(outNormal.toByteArray(), EpsonEscprEncoder.REMOTE_QM1_ON) >= 0)
        assertEquals(40, distinctRow.size)
    }
}
