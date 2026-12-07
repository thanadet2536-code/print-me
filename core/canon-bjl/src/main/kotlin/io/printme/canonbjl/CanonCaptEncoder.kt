// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.IOException
import java.io.OutputStream
import java.util.Calendar

/**
 * Hardware protocol variants supported by [CanonCaptEncoder], verified against
 * `suluoniu/captdriver-lbp2900` (`prn_lbp2900.c`).
 */
enum class CanonCaptModelVariant {
    /** Canon Laser Shot LBP2900 / LBP2900B (uses `CHKXSTATUS` polling and `LBP3010_GPIO_INIT`). */
    LBP2900,

    /** Canon Laser Shot LBP3000 (uses `CHKSTATUS` + `CHKXSTATUS` on change and `LBP3000_SETUP_0`). */
    LBP3000,

    /** Canon Laser Shot LBP3010 / LBP3018 / LBP3050 / LBP3100. */
    LBP3010,

    /** Canon Laser Shot LBP6000 / LBP6018 (uses `LBP6000_SETUP_0`). */
    LBP6000,
}

/**
 * Bidirectional packet transport for Canon CAPT USB / stream sessions.
 */
interface CaptPacketChannel {
    fun send(packet: ByteArray)
    fun sendRecv(packet: ByteArray): ByteArray
    fun sleepMs(ms: Long) = Thread.sleep(ms)
    fun isCancelled(): Boolean = false
}

/**
 * Fallback [CaptPacketChannel] writing outbound CAPT packets to [out] and synthesizing valid
 * Canon CAPT replies (including `0xA2A0` job ID assignment and `0xA0A8`/`0xE0A0` status replies
 * with advancing page counters and zero-delay [sleepMs]).
 */
class OutputStreamCaptChannel(
    private val out: OutputStream,
) : CaptPacketChannel {

    private var pageDecoding = 0
    private var pagePrinting = 0
    private var pageOut = 0
    private var pageCompleted = 0
    private var pageReceived = 0

    override fun send(packet: ByteArray) {
        out.write(packet)
        if (packet.size >= 2) {
            val cmd = CaptPackets.word(packet[0], packet[1])
            if (cmd == CaptPackets.PRINT_DATA_END) {
                pageDecoding += 1
                pageReceived = pageDecoding
            }
        }
    }

    override fun sendRecv(packet: ByteArray): ByteArray {
        out.write(packet)
        val cmd = if (packet.size >= 2) CaptPackets.word(packet[0], packet[1]) else CaptPackets.NOP
        return when (cmd) {
            CaptPackets.JOB_BEGIN -> {
                pageDecoding = 0
                pagePrinting = 0
                pageOut = 0
                pageCompleted = 0
                pageReceived = 0
                CaptPackets.encode(
                    CaptPackets.JOB_BEGIN,
                    byteArrayOf(0x00, 0x00, 0x01, 0x00),
                )
            }
            CaptPackets.FIRE -> {
                pagePrinting = pageDecoding
                pageOut = pageDecoding
                pageCompleted = pageDecoding
                CaptPackets.encode(CaptPackets.FIRE, byteArrayOf(0x00, 0x00))
            }
            CaptPackets.CHKXSTATUS,
            CaptPackets.CHKSTATUS,
            -> CaptPackets.encode(cmd, buildStatusPayload())
            else -> CaptPackets.encode(cmd, byteArrayOf(0x00, 0x00))
        }
    }

    override fun sleepMs(ms: Long) {
        // No-op in stream-only fallback mode so encoding completes without wall-clock delays.
    }

    fun flush() {
        out.flush()
    }

    private fun buildStatusPayload(): ByteArray {
        val payload = ByteArray(40)
        // status[0]: READY1 | READY2, all busy/uninit/bufferfull/nopaper flags cleared
        payload[0] = 0x00
        payload[1] = 0x90.toByte()
        // bytes 2..7 constant sequence 00 00 0F 00 00 00
        payload[4] = 0x0F
        putLe16(payload, 14, pageDecoding)
        putLe16(payload, 16, pagePrinting)
        putLe16(payload, 18, pageOut)
        putLe16(payload, 20, pageCompleted)
        putLe16(payload, 34, pageReceived)
        return payload
    }

    private fun putLe16(dst: ByteArray, offset: Int, value: Int) {
        dst[offset] = CaptPackets.lo(value)
        dst[offset + 1] = CaptPackets.hi(value)
    }
}

/**
 * Canon CAPT packet opcodes, framing encoders, and firmware BCD length workaround.
 */
object CaptPackets {
    const val NOP = 0xA0A0
    const val CHKJOBSTAT = 0xA0A1
    const val CHKXSTATUS = 0xA0A8
    const val IDENT = 0xA1A1
    const val JOB_BEGIN = 0xA2A0
    const val START_0 = 0xA3A2
    const val PRINT_DATA = 0xC0A0
    const val PRINT_DATA_END = 0xC0A4
    const val SET_PARM_PAGE = 0xD0A0
    const val SET_PARM_1 = 0xD0A1
    const val SET_PARM_2 = 0xD0A2
    const val SET_PARM_HISCOA = 0xD0A4
    const val SET_PARMS = 0xD0A9
    const val CHKSTATUS = 0xE0A0
    const val START_2 = 0xE0A2
    const val START_1 = 0xE0A3
    const val START_3 = 0xE0A4
    const val UPLOAD_2 = 0xE0A5
    const val LBP3000_SETUP_0 = 0xE0A6
    const val FIRE = 0xE0A7
    const val JOB_END = 0xE0A9
    const val LBP6000_SETUP_0 = 0xE0BA
    const val JOB_SETUP = 0xE1A1
    const val GPIO = 0xE1A2

    fun lo(value: Int): Byte = (value and 0xFF).toByte()

    fun hi(value: Int): Byte = ((value ushr 8) and 0xFF).toByte()

    fun word(loByte: Byte, hiByte: Byte): Int =
        ((hiByte.toInt() and 0xFF) shl 8) or (loByte.toInt() and 0xFF)

    /**
     * Encodes a single CAPT packet: `[LO(cmd), HI(cmd), LO(size), HI(size)] + payload`.
     */
    fun encode(cmd: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val totalSize = 4 + payload.size
        val out = ByteArray(totalSize)
        out[0] = lo(cmd)
        out[1] = hi(cmd)
        out[2] = lo(totalSize)
        out[3] = hi(totalSize)
        if (payload.isNotEmpty()) {
            System.arraycopy(payload, 0, out, 4, payload.size)
        }
        return out
    }

    /**
     * Encodes a multi-command CAPT packet (defaulting to [SET_PARMS] `0xD0A9`) containing a 4-byte
     * outer header with total byte length followed by concatenated subcommand packets.
     */
    fun encodeMulti(
        outerCmd: Int = SET_PARMS,
        subCommands: List<Pair<Int, ByteArray>>,
    ): ByteArray {
        var totalSize = 4
        for ((_, payload) in subCommands) {
            totalSize += 4 + payload.size
        }
        val out = ByteArray(totalSize)
        out[0] = lo(outerCmd)
        out[1] = hi(outerCmd)
        out[2] = lo(totalSize)
        out[3] = hi(totalSize)
        var pos = 4
        for ((subCmd, payload) in subCommands) {
            val subSize = 4 + payload.size
            out[pos] = lo(subCmd)
            out[pos + 1] = hi(subCmd)
            out[pos + 2] = lo(subSize)
            out[pos + 3] = hi(subSize)
            if (payload.isNotEmpty()) {
                System.arraycopy(payload, 0, out, pos + 4, payload.size)
            }
            pos += subSize
        }
        return out
    }

    /**
     * Resolves reply packet length supporting both standard little-endian 16-bit sizes and
     * Canon firmware's BCD encoding quirk (where e.g. 57 bytes is reported as `0x57 0x00`).
     */
    fun parseExpectedReplySize(lo: Byte, hi: Byte, actualRead: Int): Int {
        val le16 = word(lo, hi)
        if (le16 == actualRead) return le16
        val loInt = lo.toInt() and 0xFF
        val hiInt = hi.toInt() and 0xFF
        val a = (hiInt ushr 4) and 0x0F
        val b = hiInt and 0x0F
        val c = (loInt ushr 4) and 0x0F
        val d = loInt and 0x0F
        if (a <= 9 && b <= 9 && c <= 9 && d <= 9) {
            val bcd = a * 1000 + b * 100 + c * 10 + d
            if (bcd == actualRead) return bcd
        }
        return le16
    }

    /**
     * Strips the 4-byte CAPT packet header when [raw] represents a full reply packet for
     * [expectedCmd] (or known status/job commands), returning the payload `s` cleanly whether the
     * caller passed a full packet or payload-only bytes.
     */
    fun decodePacketOrPayload(raw: ByteArray, expectedCmd: Int? = null): ByteArray {
        if (raw.size < 4) return raw
        val cmd = word(raw[0], raw[1])
        val matchesCmd = if (expectedCmd != null) {
            cmd == expectedCmd
        } else {
            cmd == CHKXSTATUS || cmd == CHKSTATUS || cmd == JOB_BEGIN || cmd == CHKJOBSTAT
        }
        if (!matchesCmd) return raw
        val expectedSize = parseExpectedReplySize(raw[2], raw[3], raw.size)
        if (expectedSize == raw.size || (expectedSize >= 4 && raw.size >= expectedSize)) {
            return raw.copyOfRange(4, raw.size)
        }
        return raw
    }
}

/**
 * Decoded Canon CAPT status registers and page counters (`capt-status.c` / `capt-status.h`).
 */
data class CaptStatus(
    val status: IntArray = IntArray(7),
    val pageDecoding: Int = 0,
    val pagePrinting: Int = 0,
    val pageOut: Int = 0,
    val pageCompleted: Int = 0,
    val pageReceived: Int = 0,
) {
    fun hasFlag(flag: Int): Boolean {
        val wordIndex = flag ushr 16
        val mask = flag and 0xFFFF
        return wordIndex in status.indices && (status[wordIndex] and mask) != 0
    }

    fun hasFlag(wordIndex: Int, mask: Int): Boolean =
        wordIndex in status.indices && (status[wordIndex] and mask) != 0

    val isBusy: Boolean get() = hasFlag(FL_BUSY)
    val isUninit: Boolean get() = hasFlag(FL_UNINIT1) || hasFlag(FL_UNINIT2)
    val isBufferFull: Boolean get() = hasFlag(FL_BUFFERFULL)
    val isNoPaper: Boolean get() = hasFlag(FL_NOPAPER1) || hasFlag(FL_NOPAPER2)
    val isPrinting: Boolean get() = hasFlag(FL_PRINTING) || hasFlag(FL_PROCESSING1)
    val isProcessing: Boolean get() = hasFlag(FL_PROCESSING) || hasFlag(FL_PROCESSING1)
    val isPowerUp: Boolean get() = hasFlag(FL_POWERUP) || hasFlag(FL_POWERUP1)
    val isErrorFlag: Boolean get() = hasFlag(FL_nERROR)

    fun toCanonPrinterStatus(operation: String = "CHKXSTATUS"): CanonPrinterStatus =
        CanonCaptStatusParser.toCanonPrinterStatus(this, operation)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CaptStatus) return false
        return status.contentEquals(other.status) &&
            pageDecoding == other.pageDecoding &&
            pagePrinting == other.pagePrinting &&
            pageOut == other.pageOut &&
            pageCompleted == other.pageCompleted &&
            pageReceived == other.pageReceived
    }

    override fun hashCode(): Int {
        var result = status.contentHashCode()
        result = 31 * result + pageDecoding
        result = 31 * result + pagePrinting
        result = 31 * result + pageOut
        result = 31 * result + pageCompleted
        result = 31 * result + pageReceived
        return result
    }

    companion object {
        const val FL_READY1 = (0 shl 16) or (1 shl 15)
        const val FL_READY2 = (0 shl 16) or (1 shl 12)
        const val FL_JOBSTAT_CHNG = (0 shl 16) or (1 shl 9)
        const val FL_XSTATUS_CHNG = (0 shl 16) or (1 shl 8)
        const val FL_BUSY = (0 shl 16) or (1 shl 7)
        const val FL_UNINIT1 = (0 shl 16) or (1 shl 5)
        const val FL_UNINIT2 = (0 shl 16) or (1 shl 4)
        const val FL_BUFFERFULL = (0 shl 16) or (1 shl 2)
        const val FL_NOPAPER1 = (0 shl 16) or (1 shl 1)
        const val FL_PROCESSING = (0 shl 16) or (1 shl 0)

        const val FL_NOPAPER2 = (1 shl 16) or (1 shl 14)
        const val FL_PROCESSING1 = (1 shl 16) or (1 shl 7)
        const val FL_BUTTON = (1 shl 16) or (1 shl 5)
        const val FL_PRINTING = (1 shl 16) or (1 shl 2)
        const val FL_POWERUP = (1 shl 16) or (1 shl 0)

        const val FL_nERROR = (2 shl 16) or (1 shl 7)
        const val FL_BUTTON1 = (2 shl 16) or (1 shl 8)

        const val FL_POWERUP1 = (3 shl 16) or (1 shl 12)

        const val FL_BUTTON_ON = (4 shl 16) or (1 shl 0)
    }
}

/**
 * Parser for Canon CAPT `0xA0A8` (`CHKXSTATUS`) and `0xE0A0` (`CHKSTATUS`) responses, plus
 * translation into [CanonPrinterStatus] for the PrintMe UI.
 */
object CanonCaptStatusParser {
    const val FL_READY1 = CaptStatus.FL_READY1
    const val FL_READY2 = CaptStatus.FL_READY2
    const val FL_JOBSTAT_CHNG = CaptStatus.FL_JOBSTAT_CHNG
    const val FL_XSTATUS_CHNG = CaptStatus.FL_XSTATUS_CHNG
    const val FL_BUSY = CaptStatus.FL_BUSY
    const val FL_UNINIT1 = CaptStatus.FL_UNINIT1
    const val FL_UNINIT2 = CaptStatus.FL_UNINIT2
    const val FL_BUFFERFULL = CaptStatus.FL_BUFFERFULL
    const val FL_NOPAPER1 = CaptStatus.FL_NOPAPER1
    const val FL_PROCESSING = CaptStatus.FL_PROCESSING
    const val FL_NOPAPER2 = CaptStatus.FL_NOPAPER2
    const val FL_PROCESSING1 = CaptStatus.FL_PROCESSING1
    const val FL_BUTTON = CaptStatus.FL_BUTTON
    const val FL_PRINTING = CaptStatus.FL_PRINTING
    const val FL_POWERUP = CaptStatus.FL_POWERUP
    const val FL_nERROR = CaptStatus.FL_nERROR
    const val FL_BUTTON1 = CaptStatus.FL_BUTTON1
    const val FL_POWERUP1 = CaptStatus.FL_POWERUP1
    const val FL_BUTTON_ON = CaptStatus.FL_BUTTON_ON

    val DEFAULT_INK_STATUSES: Map<String, String> = mapOf(
        "TONER" to "ตลับผงหมึก Canon 303 / 312 / 325",
    )

    fun decodePacketOrPayload(raw: ByteArray, expectedCmd: Int? = null): ByteArray =
        CaptPackets.decodePacketOrPayload(raw, expectedCmd)

    fun parse(raw: ByteArray, expectedCmd: Int? = null): CaptStatus {
        val s = decodePacketOrPayload(raw, expectedCmd)
        val status = IntArray(7)
        if (s.size < 2) {
            return CaptStatus(status = status)
        }

        fun wordAt(index: Int): Int =
            if (index + 1 < s.size) CaptPackets.word(s[index], s[index + 1]) else 0

        status[0] = wordAt(0)
        if (s.size <= 2) {
            return CaptStatus(status = status)
        }

        status[1] = wordAt(8)
        if (s.size <= 10) {
            return CaptStatus(status = status)
        }

        status[2] = wordAt(10)
        status[3] = wordAt(12)
        val pageDecoding = wordAt(14)
        val pagePrinting = wordAt(16)
        val pageOut = wordAt(18)
        val pageCompleted = wordAt(20)
        status[4] = wordAt(24)
        status[5] = wordAt(30)
        val pageReceived = wordAt(34)
        status[6] = wordAt(38)

        return CaptStatus(
            status = status,
            pageDecoding = pageDecoding,
            pagePrinting = pagePrinting,
            pageOut = pageOut,
            pageCompleted = pageCompleted,
            pageReceived = pageReceived,
        )
    }

    fun toCanonPrinterStatus(
        capt: CaptStatus,
        operation: String = "CHKXSTATUS",
    ): CanonPrinterStatus {
        val isPaperOut = capt.isNoPaper
        val isError = isPaperOut || capt.isErrorFlag
        val isPrinting = capt.isPrinting
        val isBusy = capt.isBusy || isPrinting || capt.isProcessing || capt.isPowerUp || capt.isBufferFull

        val stateLabel = when {
            isError -> "AttentionRequired"
            isPrinting -> "Printing"
            isBusy || capt.isUninit -> "Busy"
            else -> "Ready"
        }
        val supportCode = when {
            isPaperOut -> "PAPER_OUT"
            capt.isErrorFlag -> "CAPT_ERROR"
            else -> null
        }
        val (humanMessage, recoveryHint) = when {
            isPaperOut -> (
                "กระดาษหมด — กรุณาใส่กระดาษ A4 ในถาดป้อนด้านหน้าแล้วกดปุ่มบนเครื่องพิมพ์"
            ) to "ใส่กระดาษขนาดที่ต้องการลงในถาดป้อนด้านหน้าและดันตัวกั้นกระดาษให้พอดี จากนั้นกดปุ่ม Paper / Resume บนตัวเครื่องพิมพ์"

            capt.isErrorFlag -> (
                "เครื่องพิมพ์ Canon CAPT แจ้งข้อผิดพลาด — ตรวจสอบฝาเครื่อง กระดาษติด หรือตลับผงหมึก"
            ) to "เปิดแล้วปิดฝาครอบด้านบนให้สนิท ตรวจดูว่าไม่มีกระดาษติดและใส่ตลับผงหมึก Canon 303 / 312 / 325 เข้าล็อกแน่น"

            capt.isBufferFull -> "บัฟเฟอร์เครื่องพิมพ์เต็ม กำลังรอเครื่องรับข้อมูลต่อ..." to null
            isPrinting -> {
                val pageNum = if (capt.pagePrinting > 0) capt.pagePrinting else capt.pageDecoding
                val suffix = if (pageNum > 0) "หน้า $pageNum" else "งาน"
                "กำลังพิมพ์$suffix..." to null
            }
            capt.isPowerUp -> "กำลังอุ่นชุดทำความร้อน (Warming Up)..." to null
            capt.isUninit -> "กำลังเตรียมเครื่องพิมพ์ (Initializing)..." to null
            isBusy -> "เครื่องพิมพ์กำลังประมวลผล (Busy)..." to null
            else -> "พร้อมพิมพ์ (Ready)" to null
        }

        val detail = "pages=${capt.pageDecoding}/${capt.pagePrinting}/${capt.pageOut}/${capt.pageCompleted} " +
            "recv=${capt.pageReceived}"
        val rawSummary = "CAPT s0=%04X s1=%04X s2=%04X s3=%04X s4=%04X".format(
            capt.status[0],
            capt.status[1],
            capt.status[2],
            capt.status[3],
            capt.status[4],
        )

        return CanonPrinterStatus(
            operation = operation,
            response = if (isError) "NG" else "OK",
            state = stateLabel,
            detail = detail,
            supportCode = supportCode,
            isError = isError,
            isPaperOut = isPaperOut,
            isCoverOpen = false,
            isPaperJam = false,
            isBusy = isBusy,
            humanMessage = humanMessage,
            rawXml = rawSummary,
            inkStatuses = DEFAULT_INK_STATUSES,
            recoveryHint = recoveryHint,
            isInkLowOrOut = false,
            isAbsorberWarning = false,
        )
    }

    fun parseToCanonPrinterStatus(
        raw: ByteArray,
        expectedCmd: Int? = null,
    ): CanonPrinterStatus {
        val op = when {
            expectedCmd == CaptPackets.CHKSTATUS -> "CHKSTATUS"
            expectedCmd == CaptPackets.CHKXSTATUS -> "CHKXSTATUS"
            raw.size >= 4 && CaptPackets.word(raw[0], raw[1]) == CaptPackets.CHKSTATUS -> "CHKSTATUS"
            else -> "CHKXSTATUS"
        }
        return toCanonPrinterStatus(parse(raw, expectedCmd), op)
    }
}

/**
 * Hi-SCoA LZ77 origin offsets (`hiscoa-common.h`).
 */
data class HiscoaParams(
    val origin3: Int = 1,
    val origin5: Int = 4,
    val origin0: Int = 0,
    val origin2: Int = -7,
    val origin4: Int = 0,
)

/**
 * Clean-room GPL-3.0-or-later Kotlin port of Canon Hi-SCoA raster band compression
 * (`hiscoa-compress.c` and `hiscoa-common.c` from `suluoniu/captdriver-lbp2900`).
 */
object HiscoaCompressor {
    const val HISCOA_EOB_NORMAL = 0
    const val HISCOA_EOB_LAST = 1
    private const val XOR_VAL = 0x43
    private const val MAX_MATCH = 512 + 127

    val defaultParams = HiscoaParams(
        origin3 = 1,
        origin5 = 4,
        origin0 = 0,
        origin2 = -7,
        origin4 = 0,
    )

    fun formatParams(params: HiscoaParams = defaultParams): ByteArray = byteArrayOf(
        params.origin3.toByte(),
        params.origin5.toByte(),
        0x01,
        0x01,
        params.origin0.toByte(),
        params.origin2.toByte(),
        CaptPackets.lo(params.origin4),
        CaptPackets.hi(params.origin4),
    )

    fun compressBand(
        band: ByteArray,
        lineSize: Int,
        nlines: Int,
        eobType: Int = HISCOA_EOB_NORMAL,
        params: HiscoaParams = defaultParams,
    ): ByteArray {
        val inputSize = if (lineSize > 0 && nlines > 0) {
            minOf(band.size, lineSize * nlines)
        } else {
            0
        }
        // Worst case is 12 bits per byte + 10 bits EOB + 32 bits alignment.
        val out = ByteArray(maxOf(64, inputSize * 2 + 16))
        val origins = intArrayOf(
            params.origin0 + lineSize,
            0,
            params.origin2 + lineSize,
            params.origin3,
            params.origin4,
            params.origin5,
        )
        val mru = ByteArray(16)
        var nbytes = 0
        var inputPos = 0
        var bitpos = 0

        fun pushBits(bits: Int, count: Int) {
            var rem = count
            while (rem > 0) {
                val word = bitpos ushr 3
                val spc = 8 - (bitpos and 7)
                val cnt = minOf(rem, spc)
                val mask = (0xFF ushr (8 - cnt)) shl (spc - cnt)
                val shifted = (bits ushr (rem - cnt)) shl (spc - cnt)
                var x = (out[word].toInt() and 0xFF) xor XOR_VAL
                x = x and mask.inv()
                x = x or (mask and shifted)
                x = x xor XOR_VAL
                out[word] = x.toByte()
                bitpos += cnt
                rem -= cnt
            }
        }

        fun tryMatch(diff: Int): Int {
            if (diff <= 0 || inputPos < diff) return 0
            var pos = inputPos
            while (band[pos] == band[pos - diff]) {
                pos++
                if (pos >= inputSize) break
                if (pos >= inputPos + MAX_MATCH) break
                if (pos % lineSize == 0) break
            }
            return pos - inputPos
        }

        fun tryWriteLongRepeat(): Boolean {
            var bestCmd = 0
            var bestLen = 0
            for (cmd in 0 until 6) {
                val diff = origins[cmd]
                if (diff > 0) {
                    val len = tryMatch(diff)
                    if (len > bestLen) {
                        bestCmd = cmd
                        bestLen = len
                    }
                }
            }
            if (bestLen <= 1) return false

            var len = bestLen
            if (len > 127) {
                val prefixUnits = len / 128
                val prefixBits = findMsb(prefixUnits) - 1
                pushBits(0xFC, 8)
                pushBits(prefixBits, 2)
                pushBits(prefixUnits.inv(), prefixBits)
                len %= 128
            }

            pushBits(-2 /* 0xFFFFFFFE */, bestCmd + 1)
            if (bestCmd == 2) {
                pushBits(0x0, 1)
            }

            when (len) {
                0 -> pushBits(0x3F, 6)
                1 -> pushBits(0x0, 2)
                2 -> pushBits(0x3, 3)
                3 -> pushBits(0x2, 3)
                else -> {
                    val nbits = findMsb(len) - 1
                    pushBits(-2 /* 0xFFFFFFFE */, nbits)
                    pushBits(len.inv(), nbits)
                }
            }

            if (bestCmd == 2) {
                val tmp = origins[2]
                origins[2] = origins[0]
                origins[0] = tmp
            }
            if (bestCmd == 5) {
                val tmp = origins[5]
                origins[5] = origins[3]
                origins[3] = tmp
            }

            inputPos += bestLen
            return true
        }

        fun tryWriteByteRepeat(): Boolean {
            val byte = band[inputPos]
            for (i in 0 until nbytes) {
                if (byte == mru[i]) {
                    for (j in i downTo 1) {
                        mru[j] = mru[j - 1]
                    }
                    mru[0] = byte
                    pushBits(0x20 or ((15 - i) and 0xF), 6)
                    inputPos += 1
                    return true
                }
            }
            return false
        }

        fun writeSimpleByte() {
            val byte = band[inputPos]
            if (nbytes < 16) nbytes += 1
            for (i in nbytes - 1 downTo 1) {
                mru[i] = mru[i - 1]
            }
            mru[0] = byte

            val unsignedByte = byte.toInt() and 0xFF
            if (unsignedByte == 0) {
                pushBits(0xFD, 8)
            } else {
                pushBits(0xD00 or unsignedByte, 12)
            }
            inputPos += 1
        }

        while (inputPos < inputSize) {
            if (tryWriteLongRepeat()) continue
            if (tryWriteByteRepeat()) continue
            writeSimpleByte()
        }

        pushBits(0xFE, 8)
        pushBits(eobType and 0x3, 2)
        // Unconditionally push alignment 1-bits matching hiscoa-compress.c (even when bitpos % 32 == 0).
        pushBits(-1 /* 0xFFFFFFFF */, 32 - (bitpos % 32))
        return out.copyOf(bitpos / 8)
    }

    private fun findMsb(value: Int): Int {
        if (value <= 0) return 0
        return 32 - Integer.numberOfLeadingZeros(value)
    }
}

/**
 * 600 DPI paper geometry for Canon CAPT raster streams.
 */
data class CaptPaperGeometry(
    val sz: Int,
    val lineSize: Int,
    val printableWidthPx: Int,
    val shiftb: Int,
    val printableHeightPx: Int,
    val margin: Int,
)

/**
 * Timestamp fields for Canon CAPT `JOB_SETUP` (`0xE1A1`), matching C `struct tm`.
 */
data class CaptDateTime(
    val yearSince1900: Int,
    val monthZeroBased: Int,
    val dayOfMonth: Int,
    val hour: Int,
    val minute: Int,
    val second: Int,
) {
    companion object {
        fun now(): CaptDateTime {
            val cal = Calendar.getInstance()
            return CaptDateTime(
                yearSince1900 = cal.get(Calendar.YEAR) - 1900,
                monthZeroBased = cal.get(Calendar.MONTH),
                dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                second = cal.get(Calendar.SECOND),
            )
        }
    }
}

/**
 * Clean-room GPL-3.0-or-later Kotlin implementation of the Canon CAPT (Hi-SCoA + bidirectional
 * packet state machine) protocol for Canon Laser Shot LBP2900 / LBP2900B / LBP3000 / LBP3010 /
 * LBP6000, verified against `suluoniu/captdriver-lbp2900` (`prn_lbp2900.c`, `generic-ops.c`,
 * `capt-command.c`, `capt-status.c`, `hiscoa-compress.c`).
 */
class CanonCaptEncoder(
    private val channel: CaptPacketChannel,
    val paperSize: PaperSize,
    val printMode: PrintMode,
    val variant: CanonCaptModelVariant = CanonCaptModelVariant.LBP2900,
    private val onStatus: ((CanonPrinterStatus) -> Unit)? = null,
    private val pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
    private val maxReadyPolls: Int = DEFAULT_MAX_READY_POLLS,
    private val maxPagePolls: Int = DEFAULT_MAX_PAGE_POLLS,
    private val maxJobPolls: Int = DEFAULT_MAX_JOB_POLLS,
    private val timeProvider: () -> CaptDateTime = { CaptDateTime.now() },
) : PageRasterEncoder {

    constructor(
        out: OutputStream,
        paperSize: PaperSize,
        printMode: PrintMode,
        variant: CanonCaptModelVariant = CanonCaptModelVariant.LBP2900,
        onStatus: ((CanonPrinterStatus) -> Unit)? = null,
    ) : this(
        channel = OutputStreamCaptChannel(out),
        paperSize = paperSize,
        printMode = printMode,
        variant = variant,
        onStatus = onStatus,
    )

    val geom: CaptPaperGeometry = geometryFor(paperSize)
    val tonerSave: Int = if (printMode == PrintMode.FAST_300_MONO) 1 else 0

    override val dpi: Int = HARDWARE_DPI
    override val printableWidthPx: Int = geom.printableWidthPx
    override val printableHeightPx: Int = geom.printableHeightPx

    private val bandBuf = ByteArray(geom.lineSize * BAND_SIZE)
    private val compressedBands = mutableListOf<ByteArray>()
    private var cachedBlankFullBand: ByteArray? = null

    private var inJob = false
    private var jobBegun = false
    private var inPage = false
    private var jobId = 0
    private var linesDone = 0
    private var rowInBand = 0

    private var baseReceived = 0
    private var baseOut = 0
    private var baseCompleted = 0

    override fun startJob() {
        inJob = true
        jobBegun = false
        inPage = false
        jobId = 0
        baseReceived = 0
        baseOut = 0
        baseCompleted = 0

        checkCancelled()
        channel.sendRecv(CaptPackets.encode(CaptPackets.IDENT))
        channel.sleepMs(150L)
        checkCancelled()
        getStatus()

        channel.sendRecv(CaptPackets.encode(CaptPackets.START_0))
        val jobReply = channel.sendRecv(CaptPackets.encode(CaptPackets.JOB_BEGIN, MAGICBUF_0))
        val jobPayload = CaptPackets.decodePacketOrPayload(jobReply, CaptPackets.JOB_BEGIN)
        jobId = if (jobPayload.size >= 4) CaptPackets.word(jobPayload[2], jobPayload[3]) else 0
        jobBegun = true

        when (variant) {
            CanonCaptModelVariant.LBP2900,
            CanonCaptModelVariant.LBP3010,
            -> {
                channel.sendRecv(CaptPackets.encode(CaptPackets.GPIO, LBP3010_GPIO_INIT))
                waitReady()
                sendJobStart(fg = 1, page = 0)
                waitReady()
            }
            CanonCaptModelVariant.LBP3000 -> {
                sendJobStart(fg = 1, page = 0)
                channel.sendRecv(CaptPackets.encode(CaptPackets.LBP3000_SETUP_0, LBP3000_JOB_INIT))
                waitReady()
            }
            CanonCaptModelVariant.LBP6000 -> {
                channel.sendRecv(CaptPackets.encode(CaptPackets.GPIO, LBP3010_GPIO_INIT))
                waitReady()
                channel.sendRecv(CaptPackets.encode(CaptPackets.LBP6000_SETUP_0, LBP6000_JOB_INIT))
                waitReady()
                sendJobStart(fg = 1, page = 0)
                waitReady()
            }
        }
    }

    override fun beginPage() {
        if (!inJob) {
            startJob()
        }
        if (inPage) {
            endPage()
        }
        compressedBands.clear()
        bandBuf.fill(0)
        linesDone = 0
        rowInBand = 0
        inPage = true
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || linesDone >= printableHeightPx) return
        val srcCount = if (offset < 0 || offset >= argb.size || width <= 0) {
            0
        } else {
            minOf(width, printableWidthPx, argb.size - offset)
        }
        val rowBase = rowInBand * geom.lineSize
        bandBuf.fill(0, rowBase, rowBase + geom.lineSize)
        val bayerRow = BAYER_4X4[linesDone and 3]
        val shiftBytes = geom.shiftb
        for (x in 0 until srcCount) {
            if (isPixelBlack(argb[offset + x], bayerRow[x and 3])) {
                val byteIdx = rowBase + shiftBytes + (x ushr 3)
                val mask = 0x80 ushr (x and 7)
                bandBuf[byteIdx] = (bandBuf[byteIdx].toInt() or mask).toByte()
            }
        }
        linesDone += 1
        rowInBand += 1
        if (rowInBand == BAND_SIZE) {
            flushFullBand()
        }
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        var remaining = minOf(count, printableHeightPx - linesDone)
        while (remaining > 0) {
            if (rowInBand == 0 && remaining >= BAND_SIZE) {
                compressedBands.add(blankFullBand())
                linesDone += BAND_SIZE
                remaining -= BAND_SIZE
            } else {
                val take = minOf(remaining, BAND_SIZE - rowInBand)
                rowInBand += take
                linesDone += take
                remaining -= take
                if (rowInBand == BAND_SIZE) {
                    flushFullBand()
                }
            }
        }
    }

    override fun endPage() {
        if (!inPage) return
        if (linesDone < printableHeightPx) {
            addBlankLines(printableHeightPx - linesDone)
        }
        if (rowInBand > 0) {
            compressedBands.add(
                HiscoaCompressor.compressBand(
                    band = bandBuf,
                    lineSize = geom.lineSize,
                    nlines = rowInBand,
                    eobType = HiscoaCompressor.HISCOA_EOB_NORMAL,
                ),
            )
            rowInBand = 0
            bandBuf.fill(0)
        }
        inPage = false

        try {
            checkCancelled()
            var status = getStatus()
            if (status.hasFlag(CaptStatus.FL_UNINIT1) || status.hasFlag(CaptStatus.FL_UNINIT2)) {
                checkCancelled()
                channel.sendRecv(CaptPackets.encode(CaptPackets.START_1))
                channel.sendRecv(CaptPackets.encode(CaptPackets.START_2))
                channel.sendRecv(CaptPackets.encode(CaptPackets.START_3))
                waitReady()
                channel.sendRecv(CaptPackets.encode(CaptPackets.UPLOAD_2, MAGICBUF_2))
                waitReady()
            }

            for (polls in 0..maxPagePolls) {
                checkCancelled()
                if (!getStatus().hasFlag(CaptStatus.FL_BUFFERFULL)) break
                if (polls == maxPagePolls) break
                channel.sleepMs(pollIntervalMs)
            }

            val setParms = CaptPackets.encodeMulti(
                outerCmd = CaptPackets.SET_PARMS,
                subCommands = listOf(
                    CaptPackets.SET_PARM_PAGE to buildPageParms(),
                    CaptPackets.SET_PARM_HISCOA to HiscoaCompressor.formatParams(),
                    CaptPackets.SET_PARM_1 to ByteArray(0),
                    CaptPackets.SET_PARM_2 to ByteArray(0),
                ),
            )
            channel.send(setParms)

            var isend = 0
            for (band in compressedBands) {
                var pos = 0
                while (pos < band.size) {
                    checkCancelled()
                    val chunkLen = minOf(MAX_PRINT_DATA_CHUNK, band.size - pos)
                    isend += 1
                    if (isend % POLL_CHUNK_INTERVAL == 0) {
                        waitReadyAndNotBufferFull()
                    }
                    val chunk = band.copyOfRange(pos, pos + chunkLen)
                    channel.send(CaptPackets.encode(CaptPackets.PRINT_DATA, chunk))
                    pos += chunkLen
                }
            }

            status = getStatus()
            baseReceived = status.pageReceived
            baseOut = status.pageOut
            baseCompleted = status.pageCompleted

            channel.send(CaptPackets.encode(CaptPackets.PRINT_DATA_END))

            for (polls in 0..maxPagePolls) {
                checkCancelled()
                status = getStatus()
                if (status.pageReceived > baseReceived ||
                    status.pageReceived == status.pageDecoding
                ) {
                    break
                }
                if (polls == maxPagePolls) break
                channel.sleepMs(pollIntervalMs)
            }

            sendJobStart(fg = 2, page = status.pageDecoding)
            waitReady()

            val firePayload = byteArrayOf(
                CaptPackets.lo(status.pageDecoding),
                CaptPackets.hi(status.pageDecoding),
            )
            channel.sendRecv(CaptPackets.encode(CaptPackets.FIRE, firePayload))
            waitReady()

            sendJobStart(fg = 6, page = status.pageDecoding)

            var blinking = false
            var seenPrinting = false
            for (polls in 0..maxPagePolls) {
                checkCancelled()
                status = getStatus()
                if (status.pageOut > baseOut) {
                    break
                }
                val isPrinting = status.hasFlag(CaptStatus.FL_PRINTING) ||
                    status.hasFlag(CaptStatus.FL_PROCESSING1)
                if (status.hasFlag(CaptStatus.FL_NOPAPER1) ||
                    status.hasFlag(CaptStatus.FL_NOPAPER2)
                ) {
                    if (!blinking) {
                        channel.sendRecv(CaptPackets.encode(CaptPackets.GPIO, gpioBlinkFor(variant)))
                        blinking = true
                    }
                    if (!isPrinting) {
                        throw IOException(
                            "กระดาษหมด (Canon CAPT ${variant.name}): กรุณาใส่กระดาษแล้วลองพิมพ์ใหม่อีกครั้ง",
                        )
                    }
                    seenPrinting = true
                    if (polls == maxPagePolls) break
                    channel.sleepMs(pollIntervalMs)
                    continue
                }
                if (isPrinting) {
                    seenPrinting = true
                } else if (seenPrinting) {
                    break
                }
                if (!seenPrinting && !isPrinting && status.pageOut == status.pageDecoding) {
                    break
                }
                if (polls == maxPagePolls) break
                channel.sleepMs(pollIntervalMs)
            }
            (channel as? OutputStreamCaptChannel)?.flush()
        } finally {
            compressedBands.clear()
        }
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        if (!inJob) return
        try {
            val jbuf = byteArrayOf(CaptPackets.lo(jobId), CaptPackets.hi(jobId))
            for (polls in 0..maxJobPolls) {
                checkCancelled()
                val status = getStatus()
                if (status.pageCompleted > baseCompleted ||
                    status.pageCompleted == status.pageDecoding
                ) {
                    sendJobStart(fg = 4, page = status.pageCompleted)
                    break
                }
                if (polls == maxJobPolls) {
                    sendJobStart(fg = 4, page = status.pageDecoding)
                    break
                }
                channel.sleepMs(pollIntervalMs)
            }
            channel.sendRecv(CaptPackets.encode(CaptPackets.JOB_END, jbuf))
            (channel as? OutputStreamCaptChannel)?.flush()
        } finally {
            inJob = false
            jobBegun = false
        }
    }

    /**
     * Sends Canon CAPT cancel cleanup sequence (`GPIO` reset, `JOB_SETUP(fg=4)`, `JOB_END`).
     */
    fun sendCancelCleanup() {
        if (!inJob && !jobBegun) return
        inPage = false
        inJob = false
        compressedBands.clear()
        if (!jobBegun) return
        jobBegun = false
        val status = getStatus()
        val jbuf = byteArrayOf(CaptPackets.lo(jobId), CaptPackets.hi(jobId))
        channel.sendRecv(CaptPackets.encode(CaptPackets.GPIO, gpioInitFor(variant)))
        sendJobStart(fg = 4, page = status.pageCompleted)
        channel.sendRecv(CaptPackets.encode(CaptPackets.JOB_END, jbuf))
        (channel as? OutputStreamCaptChannel)?.flush()
    }

    private fun flushFullBand() {
        compressedBands.add(
            HiscoaCompressor.compressBand(
                band = bandBuf,
                lineSize = geom.lineSize,
                nlines = BAND_SIZE,
                eobType = HiscoaCompressor.HISCOA_EOB_NORMAL,
            ),
        )
        rowInBand = 0
        bandBuf.fill(0)
    }

    private fun blankFullBand(): ByteArray {
        cachedBlankFullBand?.let { return it }
        val compressed = HiscoaCompressor.compressBand(
            band = ByteArray(geom.lineSize * BAND_SIZE),
            lineSize = geom.lineSize,
            nlines = BAND_SIZE,
            eobType = HiscoaCompressor.HISCOA_EOB_NORMAL,
        )
        cachedBlankFullBand = compressed
        return compressed
    }

    private fun buildPageParms(): ByteArray {
        val inkK = 7 shl 2 // 0x1C default black toner density
        val mediaType = 0x00 // Plain Paper
        val mediaAdapt = 0x11 // 600 DPI engine timing (used even for FAST_300_MONO)
        val air = 0x02 // Automatic Image Refinement
        val fm = 0x01 // Plain Paper fuser mode

        return byteArrayOf(
            // Bytes 0..21
            0x00, 0x00, 0x30, 0x2A, geom.sz.toByte(), 0x00, 0x00, 0x00,
            inkK.toByte(), 0x1C, 0x1C, 0x1C, mediaType.toByte(), mediaAdapt.toByte(), 0x04, 0x00,
            0x01, 0x01, air.toByte(), tonerSave.toByte(), 0x00, 0x00,
            // Bytes 22..33
            CaptPackets.lo(geom.margin), CaptPackets.hi(geom.margin),
            CaptPackets.lo(geom.margin), CaptPackets.hi(geom.margin),
            CaptPackets.lo(geom.lineSize), CaptPackets.hi(geom.lineSize),
            CaptPackets.lo(geom.printableHeightPx), CaptPackets.hi(geom.printableHeightPx),
            CaptPackets.lo(geom.printableWidthPx), CaptPackets.hi(geom.printableWidthPx),
            CaptPackets.lo(geom.printableHeightPx), CaptPackets.hi(geom.printableHeightPx),
            // Bytes 34..39
            0x00, 0x00, fm.toByte(), 0x00, 0x00, 0x00,
        )
    }

    private fun sendJobStart(fg: Int, page: Int) {
        val tm = timeProvider()
        val payload = ByteArray(72)
        payload[4] = CaptPackets.lo(page)
        payload[5] = CaptPackets.hi(page)
        payload[16] = fg.toByte()
        payload[17] = 0x01
        payload[18] = CaptPackets.lo(jobId)
        payload[19] = CaptPackets.hi(jobId)
        payload[20] = 0xC4.toByte() // -60
        payload[21] = 0xFF.toByte()
        payload[22] = 0x88.toByte() // -120
        payload[23] = 0xFF.toByte()
        payload[24] = CaptPackets.lo(tm.yearSince1900)
        payload[25] = CaptPackets.hi(tm.yearSince1900)
        payload[26] = tm.monthZeroBased.toByte()
        payload[27] = tm.dayOfMonth.toByte()
        payload[28] = tm.hour.toByte()
        payload[29] = tm.minute.toByte()
        payload[30] = tm.second.toByte()
        payload[31] = 0x01
        channel.sendRecv(CaptPackets.encode(CaptPackets.JOB_SETUP, payload))
    }

    private fun getStatus(): CaptStatus {
        val (status, op) = if (variant == CanonCaptModelVariant.LBP3000) {
            val basicReply = channel.sendRecv(CaptPackets.encode(CaptPackets.CHKSTATUS))
            val basic = CanonCaptStatusParser.parse(basicReply, CaptPackets.CHKSTATUS)
            if (basic.hasFlag(CaptStatus.FL_XSTATUS_CHNG)) {
                val extReply = channel.sendRecv(CaptPackets.encode(CaptPackets.CHKXSTATUS))
                CanonCaptStatusParser.parse(extReply, CaptPackets.CHKXSTATUS) to "CHKXSTATUS"
            } else {
                basic to "CHKSTATUS"
            }
        } else {
            val extReply = channel.sendRecv(CaptPackets.encode(CaptPackets.CHKXSTATUS))
            CanonCaptStatusParser.parse(extReply, CaptPackets.CHKXSTATUS) to "CHKXSTATUS"
        }
        onStatus?.invoke(status.toCanonPrinterStatus(op))
        return status
    }

    private fun waitReady() {
        val statusCmd = if (variant == CanonCaptModelVariant.LBP3000) {
            CaptPackets.CHKSTATUS
        } else {
            CaptPackets.CHKXSTATUS
        }
        val op = if (statusCmd == CaptPackets.CHKSTATUS) "CHKSTATUS" else "CHKXSTATUS"
        for (polls in 0..maxReadyPolls) {
            checkCancelled()
            val reply = channel.sendRecv(CaptPackets.encode(statusCmd))
            val status = CanonCaptStatusParser.parse(reply, statusCmd)
            onStatus?.invoke(status.toCanonPrinterStatus(op))
            if (!status.hasFlag(CaptStatus.FL_BUSY)) return
            if (polls == maxReadyPolls) return
            channel.sleepMs(pollIntervalMs)
        }
    }

    private fun waitReadyAndNotBufferFull() {
        for (polls in 0..maxPagePolls) {
            checkCancelled()
            val status = getStatus()
            if (!status.hasFlag(CaptStatus.FL_BUSY) && !status.hasFlag(CaptStatus.FL_BUFFERFULL)) {
                return
            }
            if (polls == maxPagePolls) return
            channel.sleepMs(pollIntervalMs)
        }
    }

    private fun checkCancelled() {
        if (channel.isCancelled()) {
            sendCancelCleanup()
            throw IOException("ยกเลิกงานพิมพ์ Canon CAPT แล้ว")
        }
    }

    private fun isPixelBlack(argb: Int, bayerValue: Int): Boolean {
        if (argb == WHITE_ARGB) return false
        if (argb == BLACK_ARGB) return true
        val darkness = pixelDarkness(argb)
        return darkness > 0 && darkness >= bayerValue * 16 + 8
    }

    private fun pixelDarkness(argb: Int): Int {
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
        return 255 - luma
    }

    companion object {
        const val HARDWARE_DPI = 600
        const val BAND_SIZE = 70
        const val MAX_PRINT_DATA_CHUNK = 0xFF00
        const val POLL_CHUNK_INTERVAL = 16

        const val DEFAULT_POLL_INTERVAL_MS = 100L
        const val DEFAULT_MAX_READY_POLLS = 100
        const val DEFAULT_MAX_PAGE_POLLS = 120
        const val DEFAULT_MAX_JOB_POLLS = 40

        private const val WHITE_ARGB = -0x1
        private const val BLACK_ARGB = -0x1000000

        val MAGICBUF_0 = byteArrayOf(
            0x00, 0x00, 0x1E, 0x00, 0x00, 0x00, 0x00, 0x00,
        )

        val MAGICBUF_2 = byteArrayOf(
            0xEE.toByte(), 0xDB.toByte(), 0xEA.toByte(), 0xAD.toByte(),
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
        )

        val LBP2900_GPIO_BLINK = byteArrayOf(
            0x00, 0x00, 0x01, 0x02, 0x01, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x01, 0x00,
        )

        val LBP2900_GPIO_INIT = ByteArray(12)

        val LBP3000_JOB_INIT = byteArrayOf(0x00, 0x00)

        val LBP3010_GPIO_BLINK = byteArrayOf(
            0x31, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )

        val LBP3010_GPIO_INIT = byteArrayOf(
            0x13, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )

        val LBP6000_JOB_INIT = byteArrayOf(0x01, 0x00)

        private val BAYER_4X4 = arrayOf(
            intArrayOf(0, 8, 2, 10),
            intArrayOf(12, 4, 14, 6),
            intArrayOf(3, 11, 1, 9),
            intArrayOf(15, 7, 13, 5),
        )

        fun geometryFor(paperSize: PaperSize): CaptPaperGeometry = when (paperSize) {
            PaperSize.A4 -> CaptPaperGeometry(
                sz = 0x02,
                lineSize = 595,
                printableWidthPx = 4736,
                shiftb = 1,
                printableHeightPx = 6794,
                margin = 13,
            )
            PaperSize.LETTER -> CaptPaperGeometry(
                sz = 0x0D,
                lineSize = 612,
                printableWidthPx = 4872,
                shiftb = 1,
                printableHeightPx = 6378,
                margin = 13,
            )
            PaperSize.PHOTO_4X6 -> CaptPaperGeometry(
                sz = 0x03,
                lineSize = 288,
                printableWidthPx = 2072,
                shiftb = 14,
                printableHeightPx = 3378,
                margin = 13,
            )
        }

        fun gpioInitFor(variant: CanonCaptModelVariant): ByteArray = when (variant) {
            CanonCaptModelVariant.LBP2900,
            CanonCaptModelVariant.LBP3000,
            -> LBP2900_GPIO_INIT
            CanonCaptModelVariant.LBP3010,
            CanonCaptModelVariant.LBP6000,
            -> LBP3010_GPIO_INIT
        }

        fun gpioBlinkFor(variant: CanonCaptModelVariant): ByteArray = when (variant) {
            CanonCaptModelVariant.LBP2900,
            CanonCaptModelVariant.LBP3000,
            -> LBP2900_GPIO_BLINK
            CanonCaptModelVariant.LBP3010,
            CanonCaptModelVariant.LBP6000,
            -> LBP3010_GPIO_BLINK
        }
    }
}
