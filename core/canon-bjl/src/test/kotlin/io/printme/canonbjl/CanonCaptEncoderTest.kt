// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class CanonCaptEncoderTest {

    private data class DecompressResult(
        val data: ByteArray,
        val totalOutputBytes: Int,
        val consumedInputBytes: Int,
        val eobType: Int,
    )

    /**
     * Clean-room test port of `tests/hiscoa-decompress.c` from `suluoniu/captdriver-lbp2900`.
     */
    private class HiscoaDecompressor(
        private val input: ByteArray,
        private val lineSize: Int,
        private val expectedOutputSize: Int,
        params: HiscoaParams = HiscoaCompressor.defaultParams,
    ) {
        private val xorVal = 0x43
        private var bitpos = 0
        private val out = ByteArray(expectedOutputSize)
        private var outputPos = 0
        private var prefix = 0
        private val mru = byteArrayOf(
            0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte(),
            0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xFF.toByte(),
            0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte(),
            0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xFF.toByte(),
        )
        private var origin3 = params.origin3
        private var origin5 = params.origin5
        private var origin0 = params.origin0 + lineSize
        private var origin2 = params.origin2 + lineSize
        private var origin4 = params.origin4

        private fun readBit(): Boolean {
            if (bitpos / 8 >= input.size) return true
            val b = (input[bitpos / 8].toInt() and 0xFF) xor xorVal
            val ret = (b and (0x80 ushr (bitpos % 8))) != 0
            bitpos += 1
            return ret
        }

        private fun readN10(limit: Int): Int {
            var ret = 0
            while (ret < limit && readBit()) {
                ret += 1
            }
            return ret
        }

        private fun readNumber(bits: Int): Int {
            var ret = 0
            for (i in 0 until bits) {
                ret = (ret shl 1) or (if (readBit()) 1 else 0)
            }
            return ret
        }

        private fun readLongNumber(): Int {
            val order = readN10(6)
            if (order == 6) return 0
            if (order == 0) {
                if (!readBit()) return 1
                return if (readBit()) 2 else 3
            }
            return (1 shl (order + 2)) - 1 - readNumber(order + 1)
        }

        private fun readPrefix(): Int {
            val nbits = readNumber(2)
            val value = readNumber(nbits)
            return 128 * ((1 shl (nbits + 1)) - 1 - value)
        }

        private fun saveByte(byte: Byte): Byte {
            for (i in 15 downTo 1) {
                mru[i] = mru[i - 1]
            }
            mru[0] = byte
            return byte
        }

        private fun getByte(pos: Int): Byte {
            val ret = mru[pos]
            for (i in pos downTo 1) {
                mru[i] = mru[i - 1]
            }
            mru[0] = ret
            return ret
        }

        private fun outputByte(byte: Byte) {
            if (outputPos < out.size) {
                out[outputPos] = byte
            }
            outputPos += 1
        }

        private fun copyBlock(origin: Int) {
            val len = prefix + readLongNumber()
            for (i in 0 until len) {
                val byte = if (origin > 0 && outputPos >= origin && outputPos - origin < out.size) {
                    out[outputPos - origin]
                } else {
                    0xCC.toByte()
                }
                outputByte(byte)
            }
        }

        fun decompress(): DecompressResult {
            var eobType = -1
            var end = false
            while (!end && bitpos < 8 * input.size) {
                var noResetPrefix = false
                when (readN10(8)) {
                    0 -> copyBlock(origin0)
                    1 -> {
                        val n = readNumber(4)
                        outputByte(getByte(15 - n))
                    }
                    2 -> {
                        if (readBit()) {
                            val n = readNumber(8).toByte()
                            outputByte(saveByte(n))
                        } else {
                            copyBlock(origin2)
                            val tmp = origin2
                            origin2 = origin0
                            origin0 = tmp
                        }
                    }
                    3 -> copyBlock(origin3)
                    4 -> copyBlock(origin4)
                    5 -> {
                        copyBlock(origin5)
                        val tmp = origin5
                        origin5 = origin3
                        origin3 = tmp
                    }
                    6 -> {
                        if (readBit()) {
                            outputByte(saveByte(0))
                        } else {
                            prefix = readPrefix()
                            noResetPrefix = true
                        }
                    }
                    7 -> {
                        eobType = readNumber(2)
                        end = true
                    }
                    8 -> {
                        // Alignment NOP
                    }
                }
                if (!noResetPrefix) {
                    prefix = 0
                }
            }

            while (bitpos % 32 != 0) {
                readBit()
            }
            if (bitpos > 8 * input.size) {
                bitpos = 8 * input.size
            }
            var consumedBytes = bitpos / 8
            if (consumedBytes + 4 <= input.size &&
                input[consumedBytes] == 0xBC.toByte() &&
                input[consumedBytes + 1] == 0xBC.toByte() &&
                input[consumedBytes + 2] == 0xBC.toByte() &&
                input[consumedBytes + 3] == 0xBC.toByte()
            ) {
                consumedBytes += 4
            }
            return DecompressResult(
                data = out.copyOf(minOf(outputPos, out.size)),
                totalOutputBytes = outputPos,
                consumedInputBytes = consumedBytes,
                eobType = eobType,
            )
        }
    }

    private data class RecordedPacket(
        val isSendRecv: Boolean,
        val cmd: Int,
        val payload: ByteArray,
        val raw: ByteArray,
    )

    private data class CapturedPage(
        val subCommands: List<Pair<Int, ByteArray>>,
        val printDataChunks: List<ByteArray>,
        val compressedStream: ByteArray,
    )

    /**
     * Full stateful Canon CAPT printer simulator supporting cold UNINIT boot, BUFFERFULL backpressure,
     * out-of-paper errors, PRINTING->idle transitions, LBP3000 XSTATUS_CHNG escalation, and BCD replies.
     */
    private class SimulatedCaptPrinterChannel(
        private val variant: CanonCaptModelVariant,
        initiallyUninit: Boolean = false,
        private val bufferFullPrePagePolls: Int = 0,
        private val bufferFullAfter16ChunksPolls: Int = 0,
        private val outOfPaperOnPage: Int? = null,
        private val useNoPaper2Flag: Boolean = false,
        private val usePrintingTransitionWithoutPageOut: Boolean = false,
        private val useBcdStatusLength57: Boolean = false,
        private val busyPollsPerReadyCheck: Int = 0,
        private val cancelAfterPrintDataEnd: Boolean = false,
        private val assignedJobId: Int = 0x0042,
    ) : CaptPacketChannel {

        val packets = mutableListOf<RecordedPacket>()
        val sleepCalls = mutableListOf<Long>()
        val capturedPages = mutableListOf<CapturedPage>()

        private var uninit = initiallyUninit
        private var prePageBufferPollsRemaining = bufferFullPrePagePolls
        private var chunkBufferPollsRemaining = 0
        private var pendingBusyPolls = 0
        private var xstatusChanged = false
        private var cancelled = false

        private var pageDecoding = 0
        private var pagePrinting = 0
        private var pageOut = 0
        private var pageCompleted = 0
        private var pageReceived = 0

        private var currentSubCommands: List<Pair<Int, ByteArray>> = emptyList()
        private val currentChunks = mutableListOf<ByteArray>()
        private val currentStream = ByteArrayOutputStream()
        private var printingPhasePolls = 0
        private var pageReceivedLagPolls = 0

        override fun send(packet: ByteArray) {
            val cmd = CaptPackets.word(packet[0], packet[1])
            val payload = packet.copyOfRange(4, packet.size)
            packets.add(RecordedPacket(isSendRecv = false, cmd = cmd, payload = payload, raw = packet))

            when (cmd) {
                CaptPackets.SET_PARMS -> {
                    currentSubCommands = parseMulti(packet)
                    currentChunks.clear()
                    currentStream.reset()
                }
                CaptPackets.PRINT_DATA -> {
                    currentChunks.add(payload)
                    currentStream.write(payload)
                    if (currentChunks.size % 16 == 15 && bufferFullAfter16ChunksPolls > 0) {
                        chunkBufferPollsRemaining = bufferFullAfter16ChunksPolls
                    }
                }
                CaptPackets.PRINT_DATA_END -> {
                    capturedPages.add(
                        CapturedPage(
                            subCommands = currentSubCommands,
                            printDataChunks = currentChunks.toList(),
                            compressedStream = currentStream.toByteArray(),
                        ),
                    )
                    pageDecoding += 1
                    pageReceivedLagPolls = 1
                    xstatusChanged = true
                    if (cancelAfterPrintDataEnd) {
                        cancelled = true
                    }
                }
            }
        }

        override fun sendRecv(packet: ByteArray): ByteArray {
            val cmd = CaptPackets.word(packet[0], packet[1])
            val payload = packet.copyOfRange(4, packet.size)
            packets.add(RecordedPacket(isSendRecv = true, cmd = cmd, payload = payload, raw = packet))

            return when (cmd) {
                CaptPackets.JOB_BEGIN -> {
                    CaptPackets.encode(
                        CaptPackets.JOB_BEGIN,
                        byteArrayOf(0x00, 0x00, CaptPackets.lo(assignedJobId), CaptPackets.hi(assignedJobId)),
                    )
                }
                CaptPackets.UPLOAD_2 -> {
                    uninit = false
                    CaptPackets.encode(cmd, byteArrayOf(0x00, 0x00))
                }
                CaptPackets.FIRE -> {
                    val targetPage = pageDecoding
                    if (outOfPaperOnPage != null && targetPage == outOfPaperOnPage) {
                        // Do not advance pageOut/pageCompleted on paper-out
                    } else if (usePrintingTransitionWithoutPageOut) {
                        printingPhasePolls = 3
                    } else {
                        pagePrinting = targetPage
                        pageOut = targetPage
                        pageCompleted = targetPage
                    }
                    xstatusChanged = true
                    CaptPackets.encode(cmd, byteArrayOf(0x00, 0x00))
                }
                CaptPackets.CHKSTATUS -> {
                    buildStatusPacket(CaptPackets.CHKSTATUS, isExtended = false)
                }
                CaptPackets.CHKXSTATUS -> {
                    xstatusChanged = false
                    buildStatusPacket(CaptPackets.CHKXSTATUS, isExtended = true)
                }
                CaptPackets.START_0,
                CaptPackets.START_1,
                CaptPackets.START_2,
                CaptPackets.START_3,
                CaptPackets.LBP3000_SETUP_0,
                CaptPackets.LBP6000_SETUP_0,
                CaptPackets.GPIO,
                CaptPackets.JOB_SETUP,
                CaptPackets.JOB_END,
                -> {
                    if (cmd == CaptPackets.START_3 || cmd == CaptPackets.GPIO || cmd == CaptPackets.LBP6000_SETUP_0) {
                        pendingBusyPolls = busyPollsPerReadyCheck
                    }
                    CaptPackets.encode(cmd, byteArrayOf(0x00, 0x00))
                }
                else -> CaptPackets.encode(cmd, byteArrayOf(0x00, 0x00))
            }
        }

        override fun sleepMs(ms: Long) {
            sleepCalls.add(ms)
        }

        override fun isCancelled(): Boolean = cancelled

        private fun buildStatusPacket(cmd: Int, isExtended: Boolean): ByteArray {
            var s0 = 0x9000
            var s1 = 0

            if (pendingBusyPolls > 0) {
                pendingBusyPolls -= 1
                s0 = s0 or (CaptStatus.FL_BUSY and 0xFFFF)
            }
            if (uninit) {
                s0 = s0 or (CaptStatus.FL_UNINIT1 and 0xFFFF) or (CaptStatus.FL_UNINIT2 and 0xFFFF)
            }
            if (chunkBufferPollsRemaining > 0) {
                chunkBufferPollsRemaining -= 1
                s0 = s0 or (CaptStatus.FL_BUFFERFULL and 0xFFFF)
            } else if (!uninit && prePageBufferPollsRemaining > 0 && currentSubCommands.isEmpty()) {
                prePageBufferPollsRemaining -= 1
                s0 = s0 or (CaptStatus.FL_BUFFERFULL and 0xFFFF)
            }

            if (pageReceivedLagPolls > 0) {
                pageReceivedLagPolls -= 1
                if (pageReceivedLagPolls == 0) {
                    pageReceived = pageDecoding
                }
            }

            if (outOfPaperOnPage != null && pageDecoding == outOfPaperOnPage) {
                if (useNoPaper2Flag) {
                    s1 = s1 or (CaptStatus.FL_NOPAPER2 and 0xFFFF)
                } else {
                    s0 = s0 or (CaptStatus.FL_NOPAPER1 and 0xFFFF)
                }
            }

            if (printingPhasePolls > 0) {
                printingPhasePolls -= 1
                if (printingPhasePolls > 0) {
                    s1 = s1 or (CaptStatus.FL_PRINTING and 0xFFFF)
                }
            }

            if (variant == CanonCaptModelVariant.LBP3000 && !isExtended && xstatusChanged) {
                s0 = s0 or (CaptStatus.FL_XSTATUS_CHNG and 0xFFFF)
            }

            val payloadLen = if (isExtended && useBcdStatusLength57) 53 else 40
            val payload = ByteArray(payloadLen)
            payload[0] = CaptPackets.lo(s0)
            payload[1] = CaptPackets.hi(s0)
            payload[4] = 0x0F
            payload[8] = CaptPackets.lo(s1)
            payload[9] = CaptPackets.hi(s1)
            putLe16(payload, 14, pageDecoding)
            putLe16(payload, 16, pagePrinting)
            putLe16(payload, 18, pageOut)
            putLe16(payload, 20, pageCompleted)
            putLe16(payload, 34, pageReceived)

            val pkt = CaptPackets.encode(cmd, payload)
            if (isExtended && useBcdStatusLength57) {
                // Inject Canon's firmware BCD length bug: 57 encoded as 0x57 0x00 instead of 0x39 0x00
                pkt[2] = 0x57
                pkt[3] = 0x00
            }
            return pkt
        }

        private fun putLe16(dst: ByteArray, off: Int, value: Int) {
            dst[off] = CaptPackets.lo(value)
            dst[off + 1] = CaptPackets.hi(value)
        }

        private fun parseMulti(packet: ByteArray): List<Pair<Int, ByteArray>> {
            val totalSize = CaptPackets.word(packet[2], packet[3])
            assertEquals(packet.size, totalSize)
            val list = mutableListOf<Pair<Int, ByteArray>>()
            var pos = 4
            while (pos < packet.size) {
                val subCmd = CaptPackets.word(packet[pos], packet[pos + 1])
                val subSize = CaptPackets.word(packet[pos + 2], packet[pos + 3])
                assertTrue("Invalid subcommand size $subSize", subSize >= 4 && pos + subSize <= packet.size)
                list.add(subCmd to packet.copyOfRange(pos + 4, pos + subSize))
                pos += subSize
            }
            return list
        }
    }

    private fun parsePacketsFromStream(bytes: ByteArray): List<RecordedPacket> {
        val list = mutableListOf<RecordedPacket>()
        var pos = 0
        while (pos < bytes.size) {
            assertTrue("Truncated packet header at $pos", pos + 4 <= bytes.size)
            val cmd = CaptPackets.word(bytes[pos], bytes[pos + 1])
            val size = CaptPackets.word(bytes[pos + 2], bytes[pos + 3])
            assertTrue("Invalid packet size $size at $pos", size >= 4 && pos + size <= bytes.size)
            val raw = bytes.copyOfRange(pos, pos + size)
            val payload = raw.copyOfRange(4, raw.size)
            val isSend = cmd == CaptPackets.SET_PARMS ||
                cmd == CaptPackets.PRINT_DATA ||
                cmd == CaptPackets.PRINT_DATA_END
            list.add(RecordedPacket(isSendRecv = !isSend, cmd = cmd, payload = payload, raw = raw))
            pos += size
        }
        return list
    }

    private fun decodePageStream(
        compressedStream: ByteArray,
        lineSize: Int,
        totalLines: Int,
        bandSize: Int = CanonCaptEncoder.BAND_SIZE,
    ): ByteArray {
        val pageOut = ByteArray(lineSize * totalLines)
        var inPos = 0
        var line = 0
        while (line < totalLines) {
            val linesInBand = minOf(bandSize, totalLines - line)
            val expectedBandBytes = lineSize * linesInBand
            val slice = compressedStream.copyOfRange(inPos, compressedStream.size)
            val res = HiscoaDecompressor(slice, lineSize, expectedBandBytes).decompress()
            assertEquals("Unexpected band output size at line $line", expectedBandBytes, res.totalOutputBytes)
            assertEquals(HiscoaCompressor.HISCOA_EOB_NORMAL, res.eobType)
            System.arraycopy(res.data, 0, pageOut, line * lineSize, expectedBandBytes)
            inPos += res.consumedInputBytes
            line += linesInBand
        }
        assertEquals("Trailing compressed bytes left in page stream", compressedStream.size, inPos)
        return pageOut
    }

    private fun referenceBayer4x4Row(
        argb: IntArray,
        y: Int,
        widthPx: Int,
        lineSize: Int,
        shiftb: Int,
    ): ByteArray {
        val bayer = arrayOf(
            intArrayOf(0, 8, 2, 10),
            intArrayOf(12, 4, 14, 6),
            intArrayOf(3, 11, 1, 9),
            intArrayOf(15, 7, 13, 5),
        )
        val out = ByteArray(lineSize)
        val bRow = bayer[y and 3]
        for (x in 0 until widthPx) {
            val px = argb[x]
            val a = (px ushr 24) and 0xFF
            val isBlack = if (a == 0) {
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
                (255 - luma) >= bRow[x and 3] * 16 + 8
            }
            if (isBlack) {
                val byteIdx = shiftb + (x ushr 3)
                out[byteIdx] = (out[byteIdx].toInt() or (0x80 ushr (x and 7))).toByte()
            }
        }
        return out
    }

    @Test
    fun hiscoaRoundTripAllZeroCheckerboardRepeatingRandomMruSwapsPrefixAndPartialBands() {
        assertArrayEquals(
            byteArrayOf(0x01, 0x04, 0x01, 0x01, 0x00, 0xF9.toByte(), 0x00, 0x00),
            HiscoaCompressor.formatParams(),
        )

        fun assertRoundTrip(label: String, band: ByteArray, lineSize: Int, nlines: Int, eobType: Int = 0) {
            val compressed = HiscoaCompressor.compressBand(band, lineSize, nlines, eobType)
            assertTrue("$label: compressed size must be positive 4-byte multiple", compressed.size >= 4 && compressed.size % 4 == 0)
            val res = HiscoaDecompressor(compressed, lineSize, lineSize * nlines).decompress()
            assertEquals("$label: EOB type mismatch", eobType, res.eobType)
            assertEquals("$label: output byte count mismatch", lineSize * nlines, res.totalOutputBytes)
            assertEquals("$label: consumed input mismatch", compressed.size, res.consumedInputBytes)
            assertArrayEquals("$label: decompressed bytes differ", band.copyOf(lineSize * nlines), res.data)
        }

        // 1. All-zero full 70-line A4 band + partial 4-line trailing band (eobType=0 and eobType=1)
        assertRoundTrip("zero-a4-full", ByteArray(595 * 70), 595, 70, HiscoaCompressor.HISCOA_EOB_NORMAL)
        assertRoundTrip("zero-a4-tail-4", ByteArray(595 * 4), 595, 4, HiscoaCompressor.HISCOA_EOB_LAST)
        assertRoundTrip("zero-4x6-tail-18", ByteArray(288 * 18), 288, 18)

        // 2. Checkerboard / Bayer-dithered band (70 lines)
        val checker = ByteArray(595 * 70) { idx ->
            val y = idx / 595
            if ((y and 1) == 0) 0xAA.toByte() else 0x55.toByte()
        }
        assertRoundTrip("checkerboard", checker, 595, 70)

        // 3. Long repeating scanline (> 512 + 127 = 639 bytes) testing PREFIX + 128-prefix + line boundary
        val longLineSize = 800
        val longRepeat = ByteArray(longLineSize * 5)
        for (y in 0 until 5) {
            for (x in 0 until longLineSize) {
                longRepeat[y * longLineSize + x] = when {
                    x < 750 -> 0x3C.toByte()
                    else -> ((x + y) and 0xFF).toByte()
                }
            }
        }
        assertRoundTrip("long-repeat-800x5", longRepeat, longLineSize, 5)

        // 4. Explicit cmd 2 (lineSize - 7 <-> lineSize) and cmd 5 (4 <-> 1) origin swaps + 16-byte MRU + 128-prefix
        val lineSz = 300
        val swapBand = ByteArray(lineSz * 12)
        // Fill line 0 with 20 distinct non-zero bytes (evicts MRU >16) plus 4-byte period motif (triggers cmd 5 swap)
        for (x in 0 until 32) {
            swapBand[x] = (0x10 + x).toByte()
        }
        for (x in 32 until 200) {
            swapBand[x] = swapBand[32 + (x % 4)] // distance = 4 (cmd 5) -> swaps origin[5] and origin[3]
        }
        for (x in 200 until lineSz) {
            swapBand[x] = swapBand[x - 1] // distance = 1 (now at cmd 5 or 3)
        }
        // Line 1 copies from line 0 shifted by -7 (cmd 2) for >140 bytes (128-prefix + cmd 2 swap), then from line 0 (cmd 0)
        for (x in 7 until 160) {
            swapBand[lineSz + x] = swapBand[x - 7]
        }
        for (x in 160 until lineSz) {
            swapBand[lineSz + x] = swapBand[x]
        }
        // Lines 2..11: partially random + MRU hits + line-boundary identical edge byte
        var rng = 0x123456789ABCDEF0L
        for (y in 2 until 12) {
            for (x in 0 until lineSz) {
                rng = rng * 6364136223846793005L + 1442695040888963407L
                swapBand[y * lineSz + x] = when {
                    x % 17 == 0 -> ((rng ushr 56) and 0xFFL).toByte()
                    x % 5 == 0 -> 0x00
                    else -> swapBand[(y - 1) * lineSz + x]
                }
            }
            // Make last byte of line y equal byte 0 of line y+1 to verify line boundary guard
            swapBand[y * lineSz] = 0x77
            swapBand[y * lineSz + lineSz - 1] = 0x77
        }
        assertRoundTrip("mru-swaps-prefix-boundary", swapBand, lineSz, 12)

        // 5. High-entropy incompressible random band (including <70 trailing band size)
        val randomBand = ByteArray(288 * 18) {
            rng = rng * 6364136223846793005L + 1442695040888963407L
            ((rng ushr 48) and 0xFFL).toByte()
        }
        assertRoundTrip("random-18-lines", randomBand, 288, 18)

        // 6. Verify bitpos % 32 == 0 trailing 0xBC alignment word case deterministically and sweep 1..64
        val exact32Input = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x01)
        val exact32Comp = HiscoaCompressor.compressBand(exact32Input, exact32Input.size, 1)
        assertEquals(12, exact32Comp.size)
        for (i in 8 until 12) {
            assertEquals("Expected 0xBC padding byte at index $i", 0xBC.toByte(), exact32Comp[i])
        }
        val exact32Dec = HiscoaDecompressor(exact32Comp, exact32Input.size, exact32Input.size).decompress()
        assertEquals(exact32Comp.size, exact32Dec.consumedInputBytes)
        assertArrayEquals(exact32Input, exact32Dec.data)

        for (len in 1..64) {
            val probe = ByteArray(len) { ((it * 29 + 3) and 0xFF).toByte() }
            val comp = HiscoaCompressor.compressBand(probe, len, 1)
            val dec = HiscoaDecompressor(comp, len, len).decompress()
            assertEquals(len, dec.totalOutputBytes)
            assertEquals(comp.size, dec.consumedInputBytes)
            assertArrayEquals("Sweep len=$len mismatch", probe, dec.data)
        }
    }

    @Test
    fun captPacketsFramingMultiCommandAndBcdReplySizeHandling() {
        val single = CaptPackets.encode(CaptPackets.SET_PARM_1)
        assertArrayEquals(byteArrayOf(0xA1.toByte(), 0xD0.toByte(), 0x04, 0x00), single)

        val multi = CaptPackets.encodeMulti(
            outerCmd = CaptPackets.SET_PARMS,
            subCommands = listOf(
                CaptPackets.SET_PARM_1 to ByteArray(0),
                CaptPackets.SET_PARM_2 to ByteArray(0),
            ),
        )
        assertArrayEquals(
            byteArrayOf(
                0xA9.toByte(), 0xD0.toByte(), 0x0C, 0x00,
                0xA1.toByte(), 0xD0.toByte(), 0x04, 0x00,
                0xA2.toByte(), 0xD0.toByte(), 0x04, 0x00,
            ),
            multi,
        )

        // Standard LE16 length
        assertEquals(57, CaptPackets.parseExpectedReplySize(0x39, 0x00, 57))
        assertEquals(88, CaptPackets.parseExpectedReplySize(0x58, 0x00, 88))
        assertEquals(88, CaptPackets.parseExpectedReplySize(0x58, 0x00, 6))

        // Canon firmware BCD bug: 57 encoded as 0x57 0x00 instead of 0x39 0x00
        assertEquals(57, CaptPackets.parseExpectedReplySize(0x57, 0x00, 57))
        assertEquals(87, CaptPackets.parseExpectedReplySize(0x57, 0x00, 87))
        assertEquals(124, CaptPackets.parseExpectedReplySize(0x24, 0x01, 124))
        // Non-BCD hex nibbles (e.g. 0xAB) fall back cleanly to LE16
        assertEquals(0x00AB, CaptPackets.parseExpectedReplySize(0xAB.toByte(), 0x00, 6))
    }

    @Test
    fun canonCaptStatusParserHandlesShortFullBcdAndAllFlags() {
        // 2-byte short CHKSTATUS payload: BUSY + BUFFERFULL
        val shortStatus = CaptPackets.encode(CaptPackets.CHKSTATUS, byteArrayOf(0x84.toByte(), 0x00))
        val parsedShort = CanonCaptStatusParser.parse(shortStatus, CaptPackets.CHKSTATUS)
        assertTrue(parsedShort.isBusy)
        assertTrue(parsedShort.isBufferFull)
        assertFalse(parsedShort.isNoPaper)
        assertEquals(0, parsedShort.pageDecoding)

        // 10-byte payload: NOPAPER2 in status[1] (1 shl 14 -> 0x4000)
        val tenBytes = ByteArray(10)
        tenBytes[9] = 0x40
        val parsedTen = CanonCaptStatusParser.parse(tenBytes)
        assertTrue(parsedTen.isNoPaper)
        assertTrue(parsedTen.hasFlag(CanonCaptStatusParser.FL_NOPAPER2))
        val tenUi = parsedTen.toCanonPrinterStatus()
        assertTrue(tenUi.isError)
        assertTrue(tenUi.isPaperOut)
        assertTrue(tenUi.humanMessage.contains("กระดาษหมด"))
        assertEquals(mapOf("TONER" to "ตลับผงหมึก Canon 303 / 312 / 325"), tenUi.inkStatuses)

        // Full 53-byte payload inside BCD-buggy 57-byte 0xA0A8 packet (header size = 0x57 0x00)
        val fullPayload = ByteArray(53)
        fullPayload[0] = 0x31 // PROCESSING (0) | UNINIT2 (4) | UNINIT1 (5)
        fullPayload[1] = 0x90.toByte()
        fullPayload[8] = 0x25 // POWERUP (0) | PRINTING (2) | BUTTON (5)
        fullPayload[9] = 0x00
        fullPayload[10] = 0x80.toByte() // FL_nERROR (2, 1 shl 7)
        fullPayload[14] = 0x03 // pageDecoding = 3
        fullPayload[16] = 0x02 // pagePrinting = 2
        fullPayload[18] = 0x02 // pageOut = 2
        fullPayload[20] = 0x01 // pageCompleted = 1
        fullPayload[24] = 0x01 // FL_BUTTON_ON (4, 1 shl 0)
        fullPayload[30] = 0x55 // status[5]
        fullPayload[34] = 0x03 // pageReceived = 3
        fullPayload[38] = 0x77 // status[6]
        val bcdPacket = CaptPackets.encode(CaptPackets.CHKXSTATUS, fullPayload)
        bcdPacket[2] = 0x57
        bcdPacket[3] = 0x00

        val parsedFull = CanonCaptStatusParser.parse(bcdPacket, CaptPackets.CHKXSTATUS)
        assertTrue(parsedFull.isUninit)
        assertTrue(parsedFull.isProcessing)
        assertTrue(parsedFull.isPowerUp)
        assertTrue(parsedFull.isPrinting)
        assertTrue(parsedFull.hasFlag(CaptStatus.FL_BUTTON))
        assertTrue(parsedFull.isErrorFlag)
        assertTrue(parsedFull.hasFlag(CaptStatus.FL_BUTTON_ON))
        assertEquals(3, parsedFull.pageDecoding)
        assertEquals(2, parsedFull.pagePrinting)
        assertEquals(2, parsedFull.pageOut)
        assertEquals(1, parsedFull.pageCompleted)
        assertEquals(3, parsedFull.pageReceived)
        assertEquals(0x0055, parsedFull.status[5])
        assertEquals(0x0077, parsedFull.status[6])

        // Payload-only parse must produce identical result
        assertEquals(parsedFull, CanonCaptStatusParser.parse(fullPayload))

        val errorUi = CanonCaptStatusParser.parseToCanonPrinterStatus(bcdPacket)
        assertTrue(errorUi.isError)
        assertFalse(errorUi.isPaperOut)
        assertEquals("NG", errorUi.response)
        assertEquals("CAPT_ERROR", errorUi.supportCode)
        assertNotNull(errorUi.recoveryHint)
        assertEquals(mapOf("TONER" to "ตลับผงหมึก Canon 303 / 312 / 325"), errorUi.inkStatuses)

        // Ready state UI conversion
        val readyPayload = ByteArray(40)
        readyPayload[1] = 0x90.toByte()
        val readyUi = CanonCaptStatusParser.parse(readyPayload).toCanonPrinterStatus()
        assertFalse(readyUi.isError)
        assertFalse(readyUi.isBusy)
        assertEquals("OK", readyUi.response)
        assertEquals("Ready", readyUi.state)
        assertNull(readyUi.supportCode)
        assertTrue(readyUi.humanMessage.contains("พร้อมพิมพ์"))
        assertEquals(mapOf("TONER" to "ตลับผงหมึก Canon 303 / 312 / 325"), readyUi.inkStatuses)
    }

    @Test
    fun allFourVariantsEmitExactMultiPageProtocolSequencesAndDecodePixels() {
        for (variant in CanonCaptModelVariant.entries) {
            val sim = SimulatedCaptPrinterChannel(
                variant = variant,
                initiallyUninit = (variant == CanonCaptModelVariant.LBP2900),
                bufferFullPrePagePolls = if (variant == CanonCaptModelVariant.LBP3010) 2 else 0,
                usePrintingTransitionWithoutPageOut = (variant == CanonCaptModelVariant.LBP6000),
                useBcdStatusLength57 = (variant != CanonCaptModelVariant.LBP3000),
                busyPollsPerReadyCheck = 1,
                assignedJobId = 0x1234,
            )

            val statuses = mutableListOf<CanonPrinterStatus>()
            val enc = CanonCaptEncoder(
                channel = sim,
                paperSize = PaperSize.PHOTO_4X6,
                printMode = PrintMode.STANDARD_600_MONO,
                variant = variant,
                onStatus = { statuses.add(it) },
                pollIntervalMs = 1L,
            )
            assertEquals(600, enc.dpi)
            assertEquals(2072, enc.printableWidthPx)
            assertEquals(3378, enc.printableHeightPx)
            assertEquals(0, enc.tonerSave)

            // Page 1: 4x4 Bayer gradient + alpha compositing over 10 rows
            val page1Expected = ByteArray(enc.geom.lineSize * enc.printableHeightPx)
            val argbRow = IntArray(enc.printableWidthPx)
            enc.startJob()
            enc.beginPage()
            for (y in 0 until 10) {
                for (x in 0 until enc.printableWidthPx) {
                    argbRow[x] = when (x % 5) {
                        0 -> 0x00000000 // transparent -> white
                        1 -> 0x80000000.toInt() // 50% alpha black
                        2 -> 0xFF000000.toInt() // solid black
                        3 -> 0xFFFFFFFF.toInt() // solid white
                        else -> {
                            val g = (x * 255) / enc.printableWidthPx
                            (0xFF shl 24) or (g shl 16) or (g shl 8) or g
                        }
                    }
                }
                enc.addArgbLine(argbRow)
                val ref = referenceBayer4x4Row(argbRow, y, enc.printableWidthPx, enc.geom.lineSize, enc.geom.shiftb)
                System.arraycopy(ref, 0, page1Expected, y * enc.geom.lineSize, enc.geom.lineSize)
            }
            enc.endPage()

            // Page 2: blank page (testing multi-page counter progression + 18-line partial band)
            enc.beginPage()
            enc.endPage()
            enc.endJob()

            assertTrue("Expected status callbacks for $variant", statuses.isNotEmpty())
            assertEquals("Expected 150ms IDENT sleep", listOf(150L), sim.sleepCalls.take(1))

            // Verify job prologue commands per variant
            val cmds = sim.packets.map { it.cmd }
            val jobBeginIdx = cmds.indexOf(CaptPackets.JOB_BEGIN)
            assertTrue(jobBeginIdx > 0)
            assertEquals(CaptPackets.IDENT, cmds[0])
            assertEquals(CaptPackets.START_0, cmds[jobBeginIdx - 1])
            assertArrayEquals(CanonCaptEncoder.MAGICBUF_0, sim.packets[jobBeginIdx].payload)

            val firstSetParmsIdx = cmds.indexOf(CaptPackets.SET_PARMS)
            val prologueCmds = cmds.subList(jobBeginIdx + 1, firstSetParmsIdx)
            when (variant) {
                CanonCaptModelVariant.LBP2900 -> {
                    assertTrue(prologueCmds.contains(CaptPackets.GPIO))
                    assertTrue(prologueCmds.contains(CaptPackets.JOB_SETUP))
                    // Cold UNINIT triggers START_1 -> START_2 -> START_3 -> UPLOAD_2
                    assertTrue(prologueCmds.contains(CaptPackets.START_1))
                    assertTrue(prologueCmds.contains(CaptPackets.START_2))
                    assertTrue(prologueCmds.contains(CaptPackets.START_3))
                    val uploadIdx = prologueCmds.indexOf(CaptPackets.UPLOAD_2)
                    assertTrue(uploadIdx >= 0)
                    assertArrayEquals(
                        CanonCaptEncoder.MAGICBUF_2,
                        sim.packets[jobBeginIdx + 1 + uploadIdx].payload,
                    )
                }
                CanonCaptModelVariant.LBP3000 -> {
                    assertFalse("LBP3000 must not send GPIO in prologue", prologueCmds.contains(CaptPackets.GPIO))
                    assertTrue(prologueCmds.contains(CaptPackets.CHKSTATUS))
                    assertTrue(prologueCmds.contains(CaptPackets.LBP3000_SETUP_0))
                    val setupIdx = cmds.indexOf(CaptPackets.LBP3000_SETUP_0)
                    assertArrayEquals(CanonCaptEncoder.LBP3000_JOB_INIT, sim.packets[setupIdx].payload)
                }
                CanonCaptModelVariant.LBP3010 -> {
                    assertTrue(prologueCmds.contains(CaptPackets.GPIO))
                    val gpioIdx = cmds.indexOf(CaptPackets.GPIO)
                    assertArrayEquals(CanonCaptEncoder.LBP3010_GPIO_INIT, sim.packets[gpioIdx].payload)
                }
                CanonCaptModelVariant.LBP6000 -> {
                    assertTrue(prologueCmds.contains(CaptPackets.GPIO))
                    assertTrue(prologueCmds.contains(CaptPackets.LBP6000_SETUP_0))
                    val setupIdx = cmds.indexOf(CaptPackets.LBP6000_SETUP_0)
                    assertArrayEquals(CanonCaptEncoder.LBP6000_JOB_INIT, sim.packets[setupIdx].payload)
                }
            }

            // Verify 2 pages captured, SET_PARMS structure, and byte-for-byte decoded rasters
            assertEquals(2, sim.capturedPages.size)
            for (pIdx in 0..1) {
                val cap = sim.capturedPages[pIdx]
                assertEquals(4, cap.subCommands.size)
                assertEquals(CaptPackets.SET_PARM_PAGE, cap.subCommands[0].first)
                val pageParms = cap.subCommands[0].second
                assertEquals(40, pageParms.size)
                assertEquals(0x03.toByte(), pageParms[4]) // PHOTO_4X6 sz
                assertEquals(0x11.toByte(), pageParms[13]) // media_adapt 600 DPI
                assertEquals(0x00.toByte(), pageParms[19]) // tonerSave = 0
                assertEquals(CaptPackets.SET_PARM_HISCOA, cap.subCommands[1].first)
                assertArrayEquals(HiscoaCompressor.formatParams(), cap.subCommands[1].second)
                assertEquals(CaptPackets.SET_PARM_1, cap.subCommands[2].first)
                assertEquals(CaptPackets.SET_PARM_2, cap.subCommands[3].first)

                val decodedPage = decodePageStream(cap.compressedStream, enc.geom.lineSize, enc.printableHeightPx)
                val expected = if (pIdx == 0) page1Expected else ByteArray(page1Expected.size)
                assertArrayEquals("$variant page $pIdx raster mismatch", expected, decodedPage)
            }

            // Verify JOB_END with assigned jobId and JOB_SETUP fg=4
            assertEquals(CaptPackets.JOB_END, cmds.last())
            assertArrayEquals(byteArrayOf(0x34, 0x12), sim.packets.last().payload)
            val jobSetups = sim.packets.filter { it.cmd == CaptPackets.JOB_SETUP }
            assertEquals(6, jobSetups.size) // fg=1, (fg=2, fg=6) * 2 pages, fg=4
            assertEquals(1.toByte(), jobSetups[0].payload[16])
            assertEquals(2.toByte(), jobSetups[1].payload[16])
            assertEquals(6.toByte(), jobSetups[2].payload[16])
            assertEquals(4.toByte(), jobSetups[5].payload[16])
        }
    }

    @Test
    fun bufferFullFlowControlPollsEvery16PrintDataChunksAndRespectsMaxChunkSize() {
        val sim = SimulatedCaptPrinterChannel(
            variant = CanonCaptModelVariant.LBP2900,
            bufferFullAfter16ChunksPolls = 2,
        )
        val enc = CanonCaptEncoder(
            channel = sim,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
            pollIntervalMs = 1L,
        )

        // Generate incompressible random rows across the 4x6 page so compressed stream exceeds 16 * 0xFF00 bytes
        var rng = 0x4AFEBABE12345678L
        val row = IntArray(enc.printableWidthPx)
        enc.startJob()
        enc.beginPage()
        for (y in 0 until enc.printableHeightPx) {
            for (x in row.indices) {
                rng = rng * 6364136223846793005L + 1442695040888963407L
                row[x] = if (((rng ushr 63) and 1L) == 1L) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
            enc.addArgbLine(row)
        }
        enc.endPage()
        enc.endJob()

        val cap = sim.capturedPages.single()
        assertTrue("Expected >16 PRINT_DATA chunks, got ${cap.printDataChunks.size}", cap.printDataChunks.size > 16)
        for (chunk in cap.printDataChunks) {
            assertTrue("Chunk exceeds 0xFF00", chunk.size in 1..CanonCaptEncoder.MAX_PRINT_DATA_CHUNK)
        }

        // Verify status polling occurred right before chunk 16 (at isend == 16) with BUFFERFULL sleeps
        val printDataIndices = sim.packets.mapIndexedNotNull { idx, pkt ->
            if (pkt.cmd == CaptPackets.PRINT_DATA) idx else null
        }
        val pktBetween15And16 = sim.packets.subList(printDataIndices[14] + 1, printDataIndices[15])
        val statusPollsBetween = pktBetween15And16.count { it.cmd == CaptPackets.CHKXSTATUS }
        assertTrue("Expected >= 3 CHKXSTATUS polls before chunk 16 for BUFFERFULL, got $statusPollsBetween", statusPollsBetween >= 3)
        assertTrue("Expected BUFFERFULL sleep calls", sim.sleepCalls.count { it == 1L } >= 2)
    }

    @Test
    fun paperOutTriggersBlinkGpioAndThrowsClearThaiIoException() {
        for ((variant, useNp2, expectedBlink) in listOf(
            Triple(CanonCaptModelVariant.LBP2900, false, CanonCaptEncoder.LBP2900_GPIO_BLINK),
            Triple(CanonCaptModelVariant.LBP3010, true, CanonCaptEncoder.LBP3010_GPIO_BLINK),
        )) {
            val sim = SimulatedCaptPrinterChannel(
                variant = variant,
                outOfPaperOnPage = 1,
                useNoPaper2Flag = useNp2,
            )
            val seenStatuses = mutableListOf<CanonPrinterStatus>()
            val enc = CanonCaptEncoder(
                channel = sim,
                paperSize = PaperSize.A4,
                printMode = PrintMode.STANDARD_600_MONO,
                variant = variant,
                onStatus = { seenStatuses.add(it) },
                pollIntervalMs = 1L,
            )
            enc.startJob()
            enc.beginPage()
            try {
                enc.endPage()
                fail("Expected IOException for out-of-paper on $variant")
            } catch (e: IOException) {
                assertTrue("Expected Thai paper-out message, got: ${e.message}", e.message!!.contains("กระดาษหมด"))
            }

            val gpioPackets = sim.packets.filter { it.cmd == CaptPackets.GPIO }
            assertTrue(
                "Expected blink GPIO packet for $variant",
                gpioPackets.any { it.payload.contentEquals(expectedBlink) },
            )
            assertTrue(seenStatuses.any { it.isPaperOut && it.isError })

            // Clean cancel cleanup should still close job cleanly after paper-out error
            enc.sendCancelCleanup()
            assertEquals(CaptPackets.JOB_END, sim.packets.last().cmd)
        }
    }

    @Test
    fun fast300MonoSetsTonerSaveByteAndKeeps600DpiTimingAndA4LetterGeometries() {
        val a4Sim = SimulatedCaptPrinterChannel(CanonCaptModelVariant.LBP2900)
        val a4Enc = CanonCaptEncoder(
            channel = a4Sim,
            paperSize = PaperSize.A4,
            printMode = PrintMode.FAST_300_MONO,
            pollIntervalMs = 1L,
        )
        assertEquals(600, a4Enc.dpi)
        assertEquals(4736, a4Enc.printableWidthPx)
        assertEquals(6794, a4Enc.printableHeightPx)
        assertEquals(1, a4Enc.tonerSave)

        a4Enc.startJob()
        a4Enc.beginPage()
        a4Enc.endPage()
        a4Enc.endJob()

        val a4Parms = a4Sim.capturedPages.single().subCommands[0].second
        assertEquals(0x02.toByte(), a4Parms[4]) // A4
        assertEquals(0x11.toByte(), a4Parms[13]) // 600 DPI engine timing
        assertEquals(0x01.toByte(), a4Parms[19]) // tonerSave = 1
        assertEquals(13, CaptPackets.word(a4Parms[22], a4Parms[23]))
        assertEquals(13, CaptPackets.word(a4Parms[24], a4Parms[25]))
        assertEquals(595, CaptPackets.word(a4Parms[26], a4Parms[27]))
        assertEquals(6794, CaptPackets.word(a4Parms[28], a4Parms[29]))
        assertEquals(4736, CaptPackets.word(a4Parms[30], a4Parms[31]))
        assertEquals(6794, CaptPackets.word(a4Parms[32], a4Parms[33]))

        val letterSim = SimulatedCaptPrinterChannel(CanonCaptModelVariant.LBP3000)
        val letterEnc = CanonCaptEncoder(
            channel = letterSim,
            paperSize = PaperSize.LETTER,
            printMode = PrintMode.STANDARD_600_MONO,
            variant = CanonCaptModelVariant.LBP3000,
            pollIntervalMs = 1L,
        )
        assertEquals(600, letterEnc.dpi)
        assertEquals(4872, letterEnc.printableWidthPx)
        assertEquals(6378, letterEnc.printableHeightPx)
        assertEquals(0, letterEnc.tonerSave)

        letterEnc.startJob()
        letterEnc.beginPage()
        letterEnc.endPage()
        letterEnc.endJob()

        val letterParms = letterSim.capturedPages.single().subCommands[0].second
        assertEquals(0x0D.toByte(), letterParms[4]) // LETTER
        assertEquals(0x11.toByte(), letterParms[13])
        assertEquals(0x00.toByte(), letterParms[19]) // tonerSave = 0
        assertEquals(612, CaptPackets.word(letterParms[26], letterParms[27]))
        assertEquals(6378, CaptPackets.word(letterParms[28], letterParms[29]))
        assertEquals(4872, CaptPackets.word(letterParms[30], letterParms[31]))
        assertEquals(6378, CaptPackets.word(letterParms[32], letterParms[33]))
    }

    @Test
    fun outputStreamFallbackChannelSynthesizesValidJobAndDecodesPage() {
        val baos = ByteArrayOutputStream()
        val enc = CanonCaptEncoder(
            out = baos,
            paperSize = PaperSize.A4,
            printMode = PrintMode.STANDARD_600_MONO,
        )
        val blackLine = IntArray(enc.printableWidthPx) { 0xFF000000.toInt() }
        enc.startJob()
        enc.beginPage()
        repeat(72) { // 1 full 70-line band + 2 lines in next band + remaining blank lines (total 98 bands, 4-line tail)
            enc.addArgbLine(blackLine)
        }
        enc.endPage()
        enc.endJob()

        val packets = parsePacketsFromStream(baos.toByteArray())
        assertEquals(CaptPackets.IDENT, packets[0].cmd)
        assertEquals(CaptPackets.JOB_END, packets.last().cmd)
        assertArrayEquals(byteArrayOf(0x01, 0x00), packets.last().payload)

        val compressedPage = ByteArrayOutputStream()
        for (pkt in packets) {
            if (pkt.cmd == CaptPackets.PRINT_DATA) {
                compressedPage.write(pkt.payload)
            }
        }
        val decoded = decodePageStream(compressedPage.toByteArray(), enc.geom.lineSize, enc.printableHeightPx)
        // Check centered 592 bytes (shiftb = 1) are 0xFF on first 72 lines and margin bytes (0, 593, 594) are 0
        for (y in 0 until 72) {
            val base = y * 595
            assertEquals(0.toByte(), decoded[base])
            for (b in 1..592) {
                assertEquals(0xFF.toByte(), decoded[base + b])
            }
            assertEquals(0.toByte(), decoded[base + 593])
            assertEquals(0.toByte(), decoded[base + 594])
        }
        for (i in 72 * 595 until decoded.size) {
            assertEquals(0.toByte(), decoded[i])
        }
    }

    @Test
    fun cancellationRunsSendCancelCleanupAndThrows() {
        val sim = SimulatedCaptPrinterChannel(
            variant = CanonCaptModelVariant.LBP6000,
            cancelAfterPrintDataEnd = true,
        )
        val enc = CanonCaptEncoder(
            channel = sim,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
            variant = CanonCaptModelVariant.LBP6000,
            pollIntervalMs = 1L,
        )
        enc.startJob()
        enc.beginPage()
        try {
            enc.endPage()
            fail("Expected IOException on cancellation")
        } catch (_: IOException) {
            // Expected
        }
        assertEquals(CaptPackets.JOB_END, sim.packets.last().cmd)
        val cleanupGpio = sim.packets.last { it.cmd == CaptPackets.GPIO }
        assertArrayEquals(CanonCaptEncoder.LBP3010_GPIO_INIT, cleanupGpio.payload)
    }

    @Test
    fun partialWidthOffsetBlankLinesAndOutOfStateCallsBehaveSafely() {
        val sim = SimulatedCaptPrinterChannel(CanonCaptModelVariant.LBP2900)
        val enc = CanonCaptEncoder(
            channel = sim,
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintMode.STANDARD_600_MONO,
            pollIntervalMs = 1L,
        )
        val blackRow = IntArray(enc.printableWidthPx) { 0xFF000000.toInt() }
        val padded = IntArray(32) { 0xFFFFFFFF.toInt() }
        padded[4 + 0] = 0xFF000000.toInt()
        padded[4 + 15] = 0xFF000000.toInt()
        padded[4 + 16] = 0xFF000000.toInt() // beyond width=16 -> ignored

        enc.startJob()
        // Before beginPage: ignored
        enc.addArgbLine(blackRow)
        enc.addBlankLines(10)
        enc.endPage()

        enc.beginPage()
        enc.addBlankLines(5)
        enc.addArgbLine(padded, offset = 4, width = 16)
        enc.addArgbLine(blackRow, offset = -1, width = 10) // negative offset -> blank line
        enc.addBlankLines(enc.printableHeightPx) // fills exact remainder and ignores excess
        enc.addArgbLine(blackRow) // beyond printableHeightPx -> ignored
        enc.endPage()
        enc.endPage() // idempotent
        enc.endJob()
        enc.endJob() // idempotent

        val decoded = decodePageStream(
            sim.capturedPages.single().compressedStream,
            enc.geom.lineSize,
            enc.printableHeightPx,
        )
        val row5Base = 5 * enc.geom.lineSize
        assertEquals(0x80.toByte(), decoded[row5Base + enc.geom.shiftb])
        assertEquals(0x01.toByte(), decoded[row5Base + enc.geom.shiftb + 1])
        assertEquals(0x00.toByte(), decoded[row5Base + enc.geom.shiftb + 2])
        for (y in 0 until enc.printableHeightPx) {
            if (y == 5) continue
            val base = y * enc.geom.lineSize
            for (b in 0 until enc.geom.lineSize) {
                assertEquals("Row $y byte $b expected blank", 0.toByte(), decoded[base + b])
            }
        }
    }
}
