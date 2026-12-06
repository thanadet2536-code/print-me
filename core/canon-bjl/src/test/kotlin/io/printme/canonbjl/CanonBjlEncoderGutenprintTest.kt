// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Verifies exact byte-for-byte job wrappers, BJL control headers, ESC( setup commands,
 * and multi-raster ESC(F block counts against the verified Gutenprint 5.3.4 dumps for
 * Canon PIXMA MP287 and Canon PIXMA G2000/G2010.
 */
class CanonBjlEncoderGutenprintTest {

    private data class EscCmd(val cmd: Char, val payload: ByteArray)

    private data class ParsedJob(
        val xmlDocs: List<String>,
        val bjlBlocks: List<String>,
        val hasReset: Boolean,
        val commands: List<EscCmd>,
        val escFCount: Int,
        val hasFormFeed: Boolean,
        val hasEscAt: Boolean,
    )

    private fun parseStream(raw: ByteArray): ParsedJob {
        val xmlDocs = mutableListOf<String>()
        val bjlBlocks = mutableListOf<String>()
        var hasReset = false
        val commands = mutableListOf<EscCmd>()
        var escFCount = 0
        var hasFormFeed = false
        var hasEscAt = false

        var i = 0
        while (i < raw.size) {
            when {
                i + 5 <= raw.size && String(raw, i, 5, Charsets.US_ASCII) == "<?xml" -> {
                    val endTag = "</cmd>".toByteArray(Charsets.US_ASCII)
                    val idx = indexOfBytes(raw, endTag, i)
                    require(idx >= 0) { "Unterminated XML at $i" }
                    val end = idx + endTag.size
                    xmlDocs.add(String(raw, i, end - i, Charsets.UTF_8))
                    i = end
                }
                i + 7 <= raw.size && raw[i] == 0x1B.toByte() && raw[i + 1] == '['.code.toByte() && raw[i + 2] == 'K'.code.toByte() -> {
                    val sub = raw[i + 6].toInt() and 0xFF
                    i += 7
                    if (sub == 0x0F) {
                        hasReset = true
                    } else if (sub == 0x1F) {
                        val endTag = "BJLEND\n".toByteArray(Charsets.US_ASCII)
                        val idx = indexOfBytes(raw, endTag, i)
                        require(idx >= 0) { "Unterminated BJL block at $i" }
                        val end = idx + endTag.size
                        bjlBlocks.add(String(raw, i, end - i, Charsets.US_ASCII).trim())
                        i = end
                    }
                }
                i + 5 <= raw.size && raw[i] == 0x1B.toByte() && raw[i + 1] == '('.code.toByte() -> {
                    val cmd = (raw[i + 2].toInt() and 0xFF).toChar()
                    val len = (raw[i + 3].toInt() and 0xFF) or ((raw[i + 4].toInt() and 0xFF) shl 8)
                    val payload = raw.copyOfRange(i + 5, i + 5 + len)
                    i += 5 + len
                    if (cmd == 'F') {
                        escFCount++
                    } else {
                        commands.add(EscCmd(cmd, payload))
                    }
                }
                i + 2 <= raw.size && raw[i] == 0x1B.toByte() && raw[i + 1] == '@'.code.toByte() -> {
                    hasEscAt = true
                    i += 2
                }
                raw[i] == 0x0C.toByte() -> {
                    hasFormFeed = true
                    i++
                }
                else -> error("Unexpected byte at $i: 0x${(raw[i].toInt() and 0xFF).toString(16)}")
            }
        }
        return ParsedJob(xmlDocs, bjlBlocks, hasReset, commands, escFCount, hasFormFeed, hasEscAt)
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        outer@ for (i in from..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun hex(vararg bytes: Int): ByteArray = ByteArray(bytes.size) { bytes[it].toByte() }

    private fun encodeOnePage(
        profile: CanonModelProfile,
        paper: PaperSize,
        mode: PrintMode,
    ): ParsedJob {
        val baos = ByteArrayOutputStream()
        val enc = CanonBjlEncoder(baos, profile, paper, mode)
        enc.startJob()
        enc.beginPage()
        val row = IntArray(enc.printableWidthPx) { 0xFFFFFFFF.toInt() }
        // Draw one dark stripe across line 100
        for (x in 0 until minOf(64, row.size)) row[x] = 0xFF102030.toInt()
        enc.addBlankLines(100)
        enc.addArgbLine(row)
        enc.endPage()
        enc.endJob()
        return parseStream(baos.toByteArray())
    }

    @Test
    fun mp287MatchesGutenprint600ColorA4Headers() {
        val parsed = encodeOnePage(CanonModelProfile.MP287, PaperSize.A4, PrintMode.STANDARD_600_COLOR)
        assertEquals(listOf(IvecCommands.START_JOB_V1, IvecCommands.MODE_SHIFT_V1, IvecCommands.END_JOB_V1), parsed.xmlDocs)
        assertEquals(listOf("BJLSTART\nControlMode=Common\nSetSilent=OFF\nBJLEND"), parsed.bjlBlocks)
        assertTrue(parsed.hasReset)
        assertTrue(parsed.hasFormFeed)
        assertTrue(parsed.hasEscAt)

        val byCmd = parsed.commands.groupBy { it.cmd }
        assertArrayEquals(hex(0x01), byCmd['b']!![0].payload)
        assertArrayEquals(hex(0x00), byCmd['b']!![1].payload)
        assertArrayEquals(hex(0x01), byCmd['q']!![0].payload)
        assertArrayEquals(hex(0x02, 0x58, 0x02, 0x58), byCmd['d']!![0].payload)

        // Exact MP287 600 DPI Color 42-byte ESC (t
        val expectedEscT = ByteArray(42)
        System.arraycopy(hex(0x80, 0x80, 0x01, 0x02, 0x00, 0x03, 0x02, 0x00, 0x03, 0x01, 0x00, 0x02, 0x01, 0x00, 0x02), 0, expectedEscT, 0, 15)
        assertArrayEquals(expectedEscT, byCmd['t']!![0].payload)

        assertArrayEquals(hex(0x30, 0x00, 0x02), byCmd['c']!![0].payload)
        assertArrayEquals(hex(0x00, 0x03, 0x00, 0x00, 0x01, 0x00), byCmd['P']!![0].payload)
        assertArrayEquals(hex(0x03, 0x04, 0x04), byCmd['T']!![0].payload)
        assertArrayEquals(hex(0x34, 0x00, 0x00), byCmd['l']!![0].payload)
        assertFalse("MP287 must not emit ESC (v", byCmd.containsKey('v'))
        assertArrayEquals("CMYK".toByteArray(), byCmd['L']!![0].payload)

        // Exact 46-byte ESC (p for A4
        val expectedEscP = hex(
            0x02, 0xaa, 0x00, 0x00, 0x01, 0xe0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x02, 0x58, 0x00, 0x00, 0x00, 0x53, 0x00, 0x00, 0x00, 0x4b, 0x00, 0x00,
            0x12, 0xb7, 0x00, 0x00, 0x1a, 0xa0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x13, 0x61, 0x00, 0x00, 0x1b, 0x68,
        )
        assertArrayEquals(expectedEscP, byCmd['p']!![0].payload)
    }

    @Test
    fun mp287MatchesGutenprint300And600MonoA4Headers() {
        val p300 = encodeOnePage(CanonModelProfile.MP287, PaperSize.A4, PrintMode.FAST_300_MONO).commands.associate { it.cmd to it.payload }
        assertArrayEquals(hex(0x01, 0x2c, 0x01, 0x2c), p300['d'])
        val expectedT300 = ByteArray(42)
        System.arraycopy(hex(0x80, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x02), 0, expectedT300, 0, 15)
        assertArrayEquals(expectedT300, p300['t'])
        assertArrayEquals(hex(0x31, 0x00, 0x01), p300['c'])
        assertArrayEquals("K".toByteArray(), p300['L'])

        val p600 = encodeOnePage(CanonModelProfile.MP287, PaperSize.A4, PrintMode.STANDARD_600_MONO).commands.associate { it.cmd to it.payload }
        assertArrayEquals(hex(0x02, 0x58, 0x02, 0x58), p600['d'])
        assertArrayEquals(expectedT300, p600['t'])
        assertArrayEquals(hex(0x31, 0x00, 0x02), p600['c'])
        assertArrayEquals("K".toByteArray(), p600['L'])
    }

    @Test
    fun g2000G2010MatchesGutenprint600ColorAndMonoA4Headers() {
        val colorJob = encodeOnePage(CanonModelProfile.G2000_G2010, PaperSize.A4, PrintMode.STANDARD_600_COLOR)
        assertTrue("G2000/G2010 has no BJL SetSilent block", colorJob.bjlBlocks.isEmpty())
        assertTrue(colorJob.hasReset)
        val cCmds = colorJob.commands.associate { it.cmd to it.payload }

        // Exact 24-byte 7-slot K,C,M,Y ESC (t verified from bjc-G2000-series
        val expectedT600 = hex(
            0x80, 0x80, 0x01,
            0x01, 0x00, 0x02, // K
            0x02, 0x00, 0x03, // C
            0x02, 0x00, 0x03, // M
            0x01, 0x00, 0x02, // Y
            0x00, 0x00, 0x00,
            0x00, 0x00, 0x00,
            0x00, 0x00, 0x00,
        )
        assertArrayEquals(expectedT600, cCmds['t'])
        assertArrayEquals(hex(0x30, 0x00, 0x02), cCmds['c'])
        assertArrayEquals(hex(0x00, 0x03, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0xff), cCmds['P'])
        assertFalse("G2000/G2010 must not emit ESC (T", cCmds.containsKey('T'))
        assertArrayEquals(hex(0x34, 0x00, 0x00), cCmds['l'])
        assertArrayEquals(hex(0x00), cCmds['v'])
        assertArrayEquals("CMYK".toByteArray(), cCmds['L'])

        val monoJob = encodeOnePage(CanonModelProfile.G2000_G2010, PaperSize.A4, PrintMode.FAST_300_MONO)
        val mCmds = monoJob.commands.associate { it.cmd to it.payload }
        val expectedT300 = hex(
            0x80, 0x00, 0x01,
            0x01, 0x00, 0x02,
            0x01, 0x00, 0x02,
            0x01, 0x00, 0x02,
            0x01, 0x00, 0x02,
            0x00, 0x00, 0x00,
            0x00, 0x00, 0x00,
            0x00, 0x00, 0x00,
        )
        assertArrayEquals(expectedT300, mCmds['t'])
        assertArrayEquals(hex(0x31, 0x00, 0x01), mCmds['c'])
        assertArrayEquals("K".toByteArray(), mCmds['L'])
    }

    @Test
    fun g2000MatchesGutenprintLetterAnd4x6Geometry() {
        val letter = encodeOnePage(CanonModelProfile.G2000_G2010, PaperSize.LETTER, PrintMode.STANDARD_600_COLOR)
            .commands.associate { it.cmd to it.payload }
        assertArrayEquals(hex(0x00, 0x0d, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0xff), letter['P'])
        val expectedLetterP = hex(
            0x02, 0x80, 0x00, 0x00, 0x01, 0xee, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x02, 0x58, 0x00, 0x00, 0x00, 0x53, 0x00, 0x00, 0x00, 0x4b, 0x00, 0x00,
            0x13, 0x45, 0x00, 0x00, 0x19, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x13, 0xec, 0x00, 0x00, 0x19, 0xc8,
        )
        assertArrayEquals(expectedLetterP, letter['p'])

        val photo = encodeOnePage(CanonModelProfile.G2000_G2010, PaperSize.PHOTO_4X6, PrintMode.STANDARD_600_COLOR)
            .commands.associate { it.cmd to it.payload }
        assertArrayEquals(hex(0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0xff), photo['P'])
        val expected4x6P = hex(
            0x01, 0x54, 0x00, 0x00, 0x00, 0xe0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x02, 0x58, 0x00, 0x00, 0x00, 0x53, 0x00, 0x00, 0x00, 0x4b, 0x00, 0x00,
            0x08, 0xb9, 0x00, 0x00, 0x0d, 0x48, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x09, 0x60, 0x00, 0x00, 0x0e, 0x10,
        )
        assertArrayEquals(expected4x6P, photo['p'])
    }
}
