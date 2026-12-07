// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class EpsonStatusParserTest {

    private fun buildSt2Frame(vararg tlvs: ByteArray): ByteArray {
        val payload = ByteArrayOutputStream()
        for (tlv in tlvs) {
            payload.write(tlv)
        }
        val pBytes = payload.toByteArray()
        val frame = ByteArrayOutputStream()
        frame.write("@BDC ST2\r\n".toByteArray(Charsets.US_ASCII))
        frame.write(pBytes.size and 0xFF)
        frame.write((pBytes.size ushr 8) and 0xFF)
        frame.write(pBytes)
        return frame.toByteArray()
    }

    @Test
    fun parsesBinarySt2IdleWithCmykLevels() {
        val stIdle = byteArrayOf(0x01, 0x01, 0x04)
        // INK TLV: blockSize=3, 4 cartridges (BK=85%, C=72%, M=40%, Y='i' normal)
        val inkTlv = byteArrayOf(
            0x0F, 0x0D, 0x03,
            0x40, 0x00, 85,
            0x41, 0x01, 72,
            0x42, 0x02, 40,
            0x43, 0x03, 0x69,
        )
        val status = EpsonStatusParser.parseBinarySt2(buildSt2Frame(stIdle, inkTlv))
        assertNotNull(status)
        assertFalse(status!!.isError)
        assertFalse(status.isBusy)
        assertFalse(status.isInkLowOrOut)
        assertEquals("Idle", status.state)
        assertEquals("พร้อมพิมพ์ (Ready)", status.humanMessage)
        assertEquals(mapOf("BK" to "85%", "C" to "72%", "M" to "40%", "Y" to "ปกติ"), status.inkStatuses)
    }

    @Test
    fun parsesBusyCleaningPaperOutJamCoverOpenInkLowAndAbsorberErrors() {
        val cleaning = EpsonStatusParser.parseBinarySt2(buildSt2Frame(byteArrayOf(0x01, 0x01, 0x07)))!!
        assertEquals("Cleaning", cleaning.state)
        assertTrue(cleaning.isBusy)
        assertFalse(cleaning.isError)

        val paperOut = EpsonStatusParser.parseBinarySt2(
            buildSt2Frame(byteArrayOf(0x01, 0x01, 0x00), byteArrayOf(0x02, 0x01, 0x06)),
        )!!
        assertTrue(paperOut.isError)
        assertTrue(paperOut.isPaperOut)
        assertNotNull(paperOut.recoveryHint)

        val paperJam = EpsonStatusParser.parseBinarySt2(
            buildSt2Frame(byteArrayOf(0x01, 0x01, 0x00), byteArrayOf(0x02, 0x01, 0x04)),
        )!!
        assertTrue(paperJam.isError)
        assertTrue(paperJam.isPaperJam)

        val doubleFeed = EpsonStatusParser.parseBinarySt2(
            buildSt2Frame(byteArrayOf(0x01, 0x01, 0x00), byteArrayOf(0x02, 0x01, 0x12)),
        )!!
        assertTrue(doubleFeed.isError)
        assertTrue(doubleFeed.isPaperJam)

        val coverOpen = EpsonStatusParser.parseBinarySt2(
            buildSt2Frame(byteArrayOf(0x01, 0x01, 0x00), byteArrayOf(0x02, 0x01, 0x37)),
        )!!
        assertTrue(coverOpen.isError)
        assertTrue(coverOpen.isCoverOpen)

        val absorberFull = EpsonStatusParser.parseBinarySt2(
            buildSt2Frame(byteArrayOf(0x01, 0x01, 0x00), byteArrayOf(0x02, 0x01, 0x10)),
        )!!
        assertTrue(absorberFull.isError)
        assertTrue(absorberFull.isAbsorberWarning)
        assertEquals("E-11", absorberFull.supportCode)

        val inkLowWarn = EpsonStatusParser.parseBinarySt2(
            buildSt2Frame(
                byteArrayOf(0x01, 0x01, 0x04),
                byteArrayOf(0x04, 0x01, 0x11), // slot 1 low
                byteArrayOf(0x0F, 0x0A, 0x03, 0x40, 0x00, 80, 0x41, 0x01, 60, 0x42, 0x02, 0),
            ),
        )!!
        assertTrue(inkLowWarn.isInkLowOrOut)
        assertEquals("ใกล้หมด", inkLowWarn.inkStatuses["C"])
        assertEquals("หมด", inkLowWarn.inkStatuses["M"])
    }

    @Test
    fun reassemblesFragmentedSt2ChunksAndAsciiStatus() {
        val frame = buildSt2Frame(byteArrayOf(0x01, 0x01, 0x02))
        val noisyFrame = byteArrayOf(0x00, 0xFF.toByte(), 0x1B) + frame
        val feed = EpsonStatusFeed()

        val part1 = noisyFrame.copyOfRange(0, 8)
        val part2 = noisyFrame.copyOfRange(8, 15)
        val part3 = noisyFrame.copyOfRange(15, noisyFrame.size)

        assertTrue(feed.feed(part1).isEmpty())
        assertTrue(feed.feed(part2).isEmpty())
        val emitted = feed.feed(part3)
        assertEquals(1, emitted.size)
        assertEquals("Busy", emitted[0].state)
        assertTrue(emitted[0].isBusy)

        val asciiBytes = "@BDC ST\r\nST:04;IQ:50403020;\r\n".toByteArray(Charsets.US_ASCII)
        val asciiEmitted = feed.feed(asciiBytes)
        assertEquals(1, asciiEmitted.size)
        assertEquals("Idle", asciiEmitted[0].state)
        assertEquals(mapOf("BK" to "80%", "C" to "64%", "M" to "48%", "Y" to "32%"), asciiEmitted[0].inkStatuses)
    }

    @Test
    fun buildsValidRemoteMaintenancePayloads() {
        val ts = EpsonTimestamp(2026, 12, 7, 10, 30, 0)
        val nozzle = EpsonRemoteCommands.buildNozzleCheckPayload(ts)
        val nozzleStr = String(nozzle, Charsets.ISO_8859_1)
        assertTrue(nozzleStr.contains("@EJL 1284.4"))
        assertTrue(nozzleStr.contains("REMOTE1"))
        assertTrue(nozzleStr.contains("NC\u0002\u0000\u0000"))
        assertTrue(nozzleStr.contains("JE\u0001\u0000\u0000"))

        val clean = EpsonRemoteCommands.buildHeadCleaningPayload(ts)
        val cleanStr = String(clean, Charsets.ISO_8859_1)
        assertTrue(cleanStr.contains("@EJL 1284.4"))
        assertTrue(cleanStr.contains("REMOTE1"))
        assertTrue(cleanStr.contains("CH\u0002\u0000\u0000"))
        assertTrue(cleanStr.contains("JE\u0001\u0000\u0000"))

        val queryStr = String(EpsonRemoteCommands.STATUS_QUERY, Charsets.ISO_8859_1)
        assertTrue(queryStr.contains("REMOTE1ST\u0002\u0000\u0000\u0001"))
    }
}
