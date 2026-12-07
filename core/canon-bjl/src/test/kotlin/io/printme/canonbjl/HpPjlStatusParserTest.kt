// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HpPjlStatusParserTest {

    @Test
    fun parsesReadyBusyAndTonerLowStates() {
        assertNull(HpPjlStatusParser.parse("@PJL INFO STATUS\r\n"))

        val ready = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=10001\r\nDISPLAY=\"Ready\"\r\nONLINE=TRUE\r\n",
        )!!
        assertFalse(ready.isError)
        assertFalse(ready.isBusy)
        assertEquals("10001", ready.supportCode)
        assertTrue(ready.humanMessage.contains("พร้อมพิมพ์"))
        assertTrue(ready.inkStatuses.isEmpty())

        val busy = HpPjlStatusParser.parse(
            "@PJL USTATUS DEVICE\r\nCODE=10023\r\nDISPLAY=\"Processing Job\"\r\nONLINE=TRUE\r\n",
        )!!
        assertFalse(busy.isError)
        assertTrue(busy.isBusy)
        assertEquals("Busy", busy.state)

        val warming = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=10003\r\nDISPLAY=\"Warming Up\"\r\nONLINE=TRUE\r\n",
        )!!
        assertFalse(warming.isError)
        assertTrue(warming.isBusy)

        val tonerLow = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=10006\r\nDISPLAY=\"Toner Low\"\r\nONLINE=TRUE\r\n",
        )!!
        assertFalse(tonerLow.isError)
        assertTrue(tonerLow.isInkLowOrOut)
        assertEquals("ใกล้หมด", tonerLow.inkStatuses["TONER"])
        assertNotNull(tonerLow.recoveryHint)
    }

    @Test
    fun parsesErrorConditionsAndRecoveryHints() {
        val coverOpen = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40021\r\nDISPLAY=\"Door Open\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(coverOpen.isError)
        assertTrue(coverOpen.isCoverOpen)
        assertFalse(coverOpen.isPaperOut)
        assertNotNull(coverOpen.recoveryHint)

        val paperOut = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=41200\r\nDISPLAY=\"Load Tray 1 Plain A4\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(paperOut.isError)
        assertTrue(paperOut.isPaperOut)
        assertNotNull(paperOut.recoveryHint)

        val jam = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=42000\r\nDISPLAY=\"Jam in Cartridge Area\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(jam.isError)
        assertTrue(jam.isPaperJam)
        assertTrue(jam.recoveryHint!!.contains("79A"))

        val noCartridge = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40022\r\nDISPLAY=\"Install Black Cartridge\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(noCartridge.isError)
        assertTrue(noCartridge.isInkLowOrOut)
        assertEquals("ไม่พบตลับ", noCartridge.inkStatuses["TONER"])

        val fuserError = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=50002\r\nDISPLAY=\"50.2 Fuser Error\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(fuserError.isError)
        assertNotNull(fuserError.recoveryHint)
    }

    @Test
    fun parsesChunkedFeedAndUstatusJobPage() {
        val feed = HpPjlStatusFeed()
        val p1 = "@PJL INFO STATUS\r\nCODE=100".toByteArray(Charsets.US_ASCII)
        val p2 = "01\r\nDISPLAY=\"Ready\"\r\nONLINE=TRUE\r\n\u000C".toByteArray(Charsets.US_ASCII)
        assertTrue(feed.feed(p1).isEmpty())
        val st1 = feed.feed(p2)
        assertEquals(1, st1.size)
        assertEquals("10001", st1[0].supportCode)

        val jobStart = feed.feed("@PJL USTATUS JOB\r\nSTART\r\nNAME=\"Doc\"\r\n\u000C".toByteArray(Charsets.US_ASCII))
        assertEquals(1, jobStart.size)
        assertTrue(jobStart[0].isBusy)

        val page1 = feed.feed("@PJL USTATUS PAGE\r\nPAGES=1\r\n\u000C".toByteArray(Charsets.US_ASCII))
        assertEquals(1, page1.size)
        assertTrue(page1[0].isBusy)
        assertTrue(page1[0].humanMessage.contains("1"))

        val jobEnd = feed.feed("@PJL USTATUS JOB\r\nEND\r\nNAME=\"Doc\"\r\nPAGES=1\r\n\u000C".toByteArray(Charsets.US_ASCII))
        assertEquals(1, jobEnd.size)
        assertFalse(jobEnd[0].isBusy)
    }

    @Test
    fun parsesSleepAndPowerSaveStatesAsReadyNotError() {
        val p115bSleep = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40000\r\nDISPLAY=\"SLEEP           \"\r\nONLINE=TRUE\r\n",
        )!!
        assertFalse(p115bSleep.isError)
        assertFalse(p115bSleep.isBusy)
        assertEquals("Ready", p115bSleep.state)
        assertEquals("OK", p115bSleep.response)
        assertEquals("40000", p115bSleep.supportCode)
        assertEquals("SLEEP", p115bSleep.detail)
        assertNull(p115bSleep.recoveryHint)
        assertTrue(p115bSleep.humanMessage.contains("พร้อมพิมพ์"))

        val deepSleep = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40000\r\nDISPLAY=\"Deep Sleep\"\r\nONLINE=FALSE\r\n",
        )!!
        assertFalse(deepSleep.isError)
        assertEquals("Ready", deepSleep.state)

        val powerSave = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=10001\r\nDISPLAY=\"PowerSave On\"\r\nONLINE=TRUE\r\n",
        )!!
        assertFalse(powerSave.isError)
        assertEquals("Ready", powerSave.state)
        assertTrue(powerSave.humanMessage.contains("พักเครื่อง"))

        val sleepCodeOnline = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40000\r\nONLINE=TRUE\r\n",
        )!!
        assertFalse(sleepCodeOnline.isError)
        assertEquals("Ready", sleepCodeOnline.state)

        val fuser40000 = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40000\r\nDISPLAY=\"Fuser Error\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(fuser40000.isError)
        assertEquals("AttentionRequired", fuser40000.state)

        val offline40000NoDisplay = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40000\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(offline40000NoDisplay.isError)

        val serviceError40099 = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=40099\r\nDISPLAY=\"Service Error\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(serviceError40099.isError)

        val fatal50002 = HpPjlStatusParser.parse(
            "@PJL INFO STATUS\r\nCODE=50002\r\nDISPLAY=\"SLEEP\"\r\nONLINE=FALSE\r\n",
        )!!
        assertTrue(fatal50002.isError)
    }
}
