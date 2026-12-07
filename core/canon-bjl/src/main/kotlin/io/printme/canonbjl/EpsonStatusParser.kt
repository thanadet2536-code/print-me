// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.ByteArrayOutputStream

/**
 * Seiko Epson Remote Mode (`REMOTE1`) maintenance, status query, and cancel/reset sequences
 * for Epson EcoTank L3210 / L3200 / L3250 / L3260 / L3110 / L3150 / L1210 / L5290 printers.
 */
object EpsonRemoteCommands {
    val EXIT_PACKET_MODE: ByteArray = EpsonEscprEncoder.EXIT_PACKET_MODE

    private val REMOTE_ST_QUERY: ByteArray = byteArrayOf(
        'S'.code.toByte(), 'T'.code.toByte(), 0x02, 0x00, 0x00, 0x01,
    )

    private val REMOTE_PP_MAINT: ByteArray = byteArrayOf(
        'P'.code.toByte(), 'P'.code.toByte(), 0x03, 0x00, 0x00, 0x01, 0xFE.toByte(),
    )

    private val REMOTE_EX33: ByteArray = byteArrayOf(
        'E'.code.toByte(), 'X'.code.toByte(), 0x08, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x33, 0xFF.toByte(), 0x01, 0x00,
    )

    private val REMOTE_NC: ByteArray = byteArrayOf(
        'N'.code.toByte(), 'C'.code.toByte(), 0x02, 0x00, 0x00, 0x00,
    )

    private val REMOTE_CH: ByteArray = byteArrayOf(
        'C'.code.toByte(), 'H'.code.toByte(), 0x02, 0x00, 0x00, 0x00,
    )

    private val REMOTE_VI: ByteArray = byteArrayOf(
        'V'.code.toByte(), 'I'.code.toByte(), 0x02, 0x00, 0x00, 0x00,
    )

    private val REMOTE_LD: ByteArray = byteArrayOf(
        'L'.code.toByte(), 'D'.code.toByte(), 0x00, 0x00,
    )

    val STATUS_QUERY: ByteArray = ByteArrayOutputStream(64).apply {
        write(EXIT_PACKET_MODE)
        write(EpsonEscprEncoder.INIT_PRINTER)
        write(EpsonEscprEncoder.ENTER_REMOTE_MODE)
        write(REMOTE_ST_QUERY)
        write(EpsonEscprEncoder.EXIT_REMOTE_MODE)
    }.toByteArray()

    val CANCEL_RESET: ByteArray = ByteArrayOutputStream(768).apply {
        write(ByteArray(640))
        write(EXIT_PACKET_MODE)
        write(EpsonEscprEncoder.END_PAGE)
        write(EpsonEscprEncoder.END_JOB)
        write(EpsonEscprEncoder.INIT_PRINTER)
        write(EpsonEscprEncoder.INIT_PRINTER)
        write(EpsonEscprEncoder.ENTER_REMOTE_MODE)
        write(REMOTE_LD)
        write(EpsonEscprEncoder.REMOTE_JE)
        write(EpsonEscprEncoder.EXIT_REMOTE_MODE)
    }.toByteArray()

    fun buildNozzleCheckPayload(timestamp: EpsonTimestamp = EpsonTimestamp.now()): ByteArray =
        ByteArrayOutputStream(192).apply {
            write(EXIT_PACKET_MODE)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.ENTER_REMOTE_MODE)
            EpsonEscprEncoder.writeRemoteTi(this, timestamp)
            write(EpsonEscprEncoder.REMOTE_JS)
            write(REMOTE_PP_MAINT)
            write(REMOTE_EX33)
            write(REMOTE_NC)
            write(EpsonEscprEncoder.EXIT_REMOTE_MODE)
            write(0x0D)
            write(0x0A)
            write(0x0D)
            write(0x0A)
            write(EpsonEscprEncoder.ENTER_REMOTE_MODE)
            write(REMOTE_VI)
            write(REMOTE_LD)
            write(EpsonEscprEncoder.EXIT_REMOTE_MODE)
            write(0x0C)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.ENTER_REMOTE_MODE)
            write(EpsonEscprEncoder.REMOTE_JE)
            write(EpsonEscprEncoder.EXIT_REMOTE_MODE)
        }.toByteArray()

    fun buildHeadCleaningPayload(timestamp: EpsonTimestamp = EpsonTimestamp.now()): ByteArray =
        ByteArrayOutputStream(128).apply {
            write(EXIT_PACKET_MODE)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.ENTER_REMOTE_MODE)
            EpsonEscprEncoder.writeRemoteTi(this, timestamp)
            write(REMOTE_CH)
            write(EpsonEscprEncoder.EXIT_REMOTE_MODE)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.INIT_PRINTER)
            write(EpsonEscprEncoder.ENTER_REMOTE_MODE)
            write(EpsonEscprEncoder.REMOTE_JE)
            write(EpsonEscprEncoder.EXIT_REMOTE_MODE)
        }.toByteArray()
}

/**
 * Reassembles chunked USB bulk-IN `@BDC ST2\r\n` binary status frames and
 * legacy `@BDC ST\r\n` ASCII status responses from Epson printers.
 */
class EpsonStatusFeed {
    private val buf = ByteArrayOutputStream()

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<CanonPrinterStatus> {
        if (length <= 0) return emptyList()
        buf.write(bytes, 0, length.coerceAtMost(bytes.size))
        if (buf.size() > 65536) {
            buf.reset()
            return emptyList()
        }

        var data = buf.toByteArray()
        val out = mutableListOf<CanonPrinterStatus>()

        while (true) {
            val idx2 = indexOfSubarray(data, HEADER_ST2)
            val idxAscii = indexOfSubarray(data, HEADER_ST_ASCII)
            val start = when {
                idx2 >= 0 && idxAscii >= 0 -> minOf(idx2, idxAscii)
                idx2 >= 0 -> idx2
                idxAscii >= 0 -> idxAscii
                else -> {
                    // Preserve potential partial prefix up to HEADER_ST2.size - 1 bytes
                    val keep = minOf(data.size, HEADER_ST2.size - 1)
                    buf.reset()
                    if (keep > 0) {
                        buf.write(data, data.size - keep, keep)
                    }
                    return out
                }
            }

            if (start > 0) {
                data = data.copyOfRange(start, data.size)
            }

            if (startsWith(data, HEADER_ST2)) {
                if (data.size < 12) break
                val payloadLen = (data[10].toInt() and 0xFF) or ((data[11].toInt() and 0xFF) shl 8)
                val frameLen = 12 + payloadLen
                if (payloadLen > 32768) {
                    // Corrupt frame length; skip past header
                    data = data.copyOfRange(HEADER_ST2.size, data.size)
                    continue
                }
                if (data.size < frameLen) break
                val frame = data.copyOfRange(0, frameLen)
                data = data.copyOfRange(frameLen, data.size)
                EpsonStatusParser.parseBinarySt2(frame)?.let(out::add)
            } else {
                val endIdx = findAsciiFrameEnd(data)
                if (endIdx < 0) break
                val frameText = String(data, 0, endIdx, Charsets.ISO_8859_1)
                data = data.copyOfRange(endIdx, data.size)
                EpsonStatusParser.parseAsciiSt(frameText)?.let(out::add)
            }
        }

        buf.reset()
        if (data.isNotEmpty()) {
            buf.write(data)
        }
        return out
    }

    fun reset() {
        buf.reset()
    }

    companion object {
        internal val HEADER_ST2 = "@BDC ST2\r\n".toByteArray(Charsets.US_ASCII)
        internal val HEADER_ST_ASCII = "@BDC ST\r\n".toByteArray(Charsets.US_ASCII)

        private fun findAsciiFrameEnd(data: ByteArray): Int {
            var i = HEADER_ST_ASCII.size
            while (i + 1 < data.size) {
                // Terminated by "\r\n" followed by "\r\n" or ";\r\n" / ";\n" or single line ending after ";"
                if (data[i] == ';'.code.toByte() && (data[i + 1] == '\r'.code.toByte() || data[i + 1] == '\n'.code.toByte())) {
                    return if (i + 2 < data.size && data[i + 1] == '\r'.code.toByte() && data[i + 2] == '\n'.code.toByte()) {
                        i + 3
                    } else {
                        i + 2
                    }
                }
                if (i + 3 < data.size &&
                    data[i] == '\r'.code.toByte() && data[i + 1] == '\n'.code.toByte() &&
                    data[i + 2] == '\r'.code.toByte() && data[i + 3] == '\n'.code.toByte()
                ) {
                    return i + 4
                }
                i++
            }
            return -1
        }

        private fun startsWith(data: ByteArray, prefix: ByteArray): Boolean {
            if (data.size < prefix.size) return false
            for (i in prefix.indices) {
                if (data[i] != prefix[i]) return false
            }
            return true
        }

        internal fun indexOfSubarray(haystack: ByteArray, needle: ByteArray): Int {
            if (needle.isEmpty() || haystack.size < needle.size) return -1
            val limit = haystack.size - needle.size
            outer@ for (i in 0..limit) {
                for (j in needle.indices) {
                    if (haystack[i + j] != needle[j]) continue@outer
                }
                return i
            }
            return -1
        }
    }
}

object EpsonStatusParser {

    fun parseBinarySt2(frame: ByteArray): CanonPrinterStatus? {
        val hdrIdx = EpsonStatusFeed.indexOfSubarray(frame, EpsonStatusFeed.HEADER_ST2)
        if (hdrIdx < 0 || hdrIdx + 12 > frame.size) return null

        val payloadLen = (frame[hdrIdx + 10].toInt() and 0xFF) or
            ((frame[hdrIdx + 11].toInt() and 0xFF) shl 8)
        val start = hdrIdx + 12
        val end = minOf(frame.size, start + payloadLen)

        var stCode: Int? = null
        var erCode: Int? = null
        val lowWarnSlots = mutableSetOf<Int>()
        var cancelRequested = false
        val inkEntries = mutableListOf<ParsedInkEntry>()

        var pos = start
        while (pos + 2 <= end) {
            val type = frame[pos].toInt() and 0xFF
            val len = frame[pos + 1].toInt() and 0xFF
            val pStart = pos + 2
            val pEnd = minOf(end, pStart + len)
            pos = pStart + len

            if (pStart >= pEnd) continue
            when (type) {
                0x01 -> stCode = frame[pStart].toInt() and 0xFF
                0x02 -> erCode = frame[pStart].toInt() and 0xFF
                0x04 -> {
                    for (i in pStart until pEnd) {
                        val w = frame[i].toInt() and 0xFF
                        when (w) {
                            in 0x10..0x1A -> lowWarnSlots.add(w - 0x10)
                            in 0x51..0x5A -> lowWarnSlots.add(w - 0x51)
                            in 0x71..0x7A -> lowWarnSlots.add(w - 0x71)
                        }
                    }
                }
                0x0F -> {
                    val blockSize = frame[pStart].toInt() and 0xFF
                    if (blockSize >= 3) {
                        val available = pEnd - (pStart + 1)
                        val count = minOf(available / blockSize, 20)
                        for (i in 0 until count) {
                            val off = pStart + 1 + i * blockSize
                            val cartRaw = frame[off].toInt() and 0xFF
                            val colorRaw = frame[off + 1].toInt() and 0xFF
                            val levelRaw = frame[off + 2].toInt() and 0xFF
                            inkEntries.add(
                                ParsedInkEntry(
                                    slotIndex = i,
                                    cartCode = cartRaw,
                                    colorCode = colorRaw,
                                    levelRaw = levelRaw,
                                ),
                            )
                        }
                    }
                }
                0x13 -> {
                    if ((frame[pStart].toInt() and 0xFF) == 0x81) {
                        cancelRequested = true
                    }
                }
            }
        }

        val inkMap = linkedMapOf<String, String>()
        var hasLowOrOutInk = lowWarnSlots.isNotEmpty() || erCode in setOf(0x05, 0x47, 0x56)
        var warnIdx = 0
        var prevCart = Int.MIN_VALUE

        for ((idx, entry) in inkEntries.withIndex()) {
            val channel = mapEpsonColorCode(entry.cartCode, entry.colorCode)
            if (idx > 0 && entry.cartCode != prevCart) {
                warnIdx++
            }
            prevCart = entry.cartCode
            val hasWarn = (entry.slotIndex in lowWarnSlots) || (warnIdx in lowWarnSlots)

            val levelText = when (entry.levelRaw) {
                0 -> {
                    hasLowOrOutInk = true
                    "หมด"
                }
                0x6E -> {
                    hasLowOrOutInk = true
                    "ไม่พบตลับ"
                }
                0x77, 0x72, 0x67 -> "ไม่ทราบ"
                0x69 -> if (hasWarn) "ใกล้หมด" else "ปกติ"
                in 1..100 -> {
                    if (entry.levelRaw <= 15) hasLowOrOutInk = true
                    if (hasWarn && entry.levelRaw > 15) "ใกล้หมด" else "${entry.levelRaw}%"
                }
                else -> if (hasWarn) "ใกล้หมด" else "ปกติ"
            }
            inkMap[channel] = levelText
        }

        return buildStatus(
            stCode = stCode,
            erCode = erCode,
            cancelRequested = cancelRequested,
            hasLowOrOutInk = hasLowOrOutInk,
            inkMap = inkMap,
            rawHex = frame.copyOfRange(hdrIdx, end).joinToString(" ") { "%02X".format(it) },
        )
    }

    fun parseAsciiSt(rawText: String): CanonPrinterStatus? {
        if (!rawText.contains("@BDC ST", ignoreCase = true)) return null
        val stHex = Regex("""ST:([0-9A-Fa-f]{2})""").find(rawText)?.groupValues?.get(1)?.toIntOrNull(16)
        val erHex = Regex("""ER:([0-9A-Fa-f]{2})""").find(rawText)?.groupValues?.get(1)?.toIntOrNull(16)
        val wrMatch = Regex("""WR:([0-9A-Fa-f,]+)""").find(rawText)?.groupValues?.get(1).orEmpty()
        val wrCodes = wrMatch.split(',')
            .mapNotNull { it.trim().toIntOrNull(16) }
        val hasInkWarn = wrCodes.any { it in 0x10..0x1A || it in 0x51..0x5A || it in 0x71..0x7A }

        val inkMap = linkedMapOf<String, String>()
        val iqHex = Regex("""IQ:([0-9A-Fa-f]+)""").find(rawText)?.groupValues?.get(1).orEmpty()
        if (iqHex.length >= 2) {
            val defaultNames = listOf("BK", "C", "M", "Y")
            val vals = iqHex.chunked(2).mapNotNull { it.toIntOrNull(16) }
            vals.forEachIndexed { idx, v ->
                val ch = defaultNames.getOrElse(idx) { "CH${idx + 1}" }
                inkMap[ch] = when {
                    v == 0 -> "หมด"
                    v in 1..100 -> "$v%"
                    else -> if (hasInkWarn) "ใกล้หมด" else "ปกติ"
                }
            }
        }

        return buildStatus(
            stCode = stHex,
            erCode = erHex,
            cancelRequested = false,
            hasLowOrOutInk = hasInkWarn || erHex in setOf(0x05, 0x47, 0x56),
            inkMap = inkMap,
            rawHex = rawText.trim(),
        )
    }

    private fun buildStatus(
        stCode: Int?,
        erCode: Int?,
        cancelRequested: Boolean,
        hasLowOrOutInk: Boolean,
        inkMap: Map<String, String>,
        rawHex: String,
    ): CanonPrinterStatus {
        val isJam = erCode in setOf(0x04, 0x12)
        val isPaperOut = erCode in setOf(0x06, 0x4C, 0x57)
        val isCoverOpen = erCode in setOf(0x02, 0x1A, 0x25, 0x37)
        val isAbsorber = erCode in setOf(0x10, 0x2C)
        val isInkOut = erCode in setOf(0x05, 0x47, 0x56)
        val isSizeMismatch = erCode in setOf(0x0A, 0x0C, 0x17, 0x55)
        val isTrayClosed = erCode in setOf(0x29, 0x46, 0x4E)
        val isNotInitFill = erCode == 0x33
        val isError = erCode != null || stCode == 0x00

        val stateLabel = when {
            cancelRequested -> "Canceling"
            isError -> "Error"
            stCode == 0x07 -> "Cleaning"
            stCode == 0x01 -> "SelfPrinting"
            stCode in setOf(0x02, 0x03, 0x0D) -> "Busy"
            stCode == 0x0A -> "Shutdown"
            stCode == 0x04 -> "Idle"
            else -> "Unknown"
        }

        val isBusy = stCode in setOf(0x01, 0x02, 0x03, 0x07, 0x0D)

        val supportCode = when {
            isAbsorber -> "E-11"
            erCode != null -> "ER-0x%02X".format(erCode)
            else -> null
        }

        val (humanMessage, recoveryHint) = when {
            isJam && erCode == 0x12 -> (
                "ดึงกระดาษซ้อน / กระดาษติดใน Epson (ER-0x12)"
            ) to "กดปุ่ม Stop (รูปสามเหลี่ยม) หรือค่อยๆ ดึงกระดาษที่ซ้อนออกตามแนวม้วนกระดาษ แล้วใส่กระดาษใหม่ให้เรียบก่อนกดทำต่อ"

            isJam -> (
                "กระดาษติดในเครื่องพิมพ์ Epson (ER-0x04)"
            ) to "เปิดฝาครอบสแกนเนอร์/ฝาหลัง ค่อยๆ ใช้สองมืดดึงกระดาษที่ติดค้างออกอย่าให้ฉีกขาด จากนั้นปิดฝาและกดปุ่ม Stop"

            isPaperOut -> (
                "กระดาษหมด / ยังไม่ใส่กระดาษ (ER-0x%02X)".format(erCode)
            ) to "ใส่กระดาษในถาดป้อนด้านหลัง เลื่อนตัวกั้นกระดาษให้พอดี แล้วกดปุ่ม Stop หรือ Start บนตัวเครื่อง"

            isCoverOpen -> (
                "ฝาครอบเครื่องพิมพ์ / ชุดสแกนเนอร์เปิดอยู่ (ER-0x%02X)".format(erCode)
            ) to "ปิดฝาครอบชุดสแกนเนอร์ด้านบนและฝาช่องป้อนกระดาษด้านหลังของ Epson EcoTank ให้สนิท"

            isAbsorber -> (
                "แผ่นซับหมึกทิ้งใกล้/เต็มอายุการใช้งาน (E-11)"
            ) to "แจ้งเตือนแผ่นซับหมึกทิ้งของ Epson EcoTank เต็ม — งดสั่งล้างหัวพิมพ์ซ้ำ และติดต่อศูนย์บริการ/เปลี่ยนแผ่นซับหมึก"

            isInkOut -> (
                "หมึกหมด / ต้องเติมหมึกแทงก์ Epson 003 (ER-0x%02X)".format(erCode)
            ) to "ตรวจระดับน้ำหมึกที่ช่องใสหน้าแทงก์ เติมหมึกขวดแท้ Epson 003 (T00V) แล้วทำตามคู่มือรีเซ็ตหมึกหากไฟยังค้าง"

            isNotInitFill -> (
                "ยังไม่ได้เติมและชาร์จน้ำหมึกเริ่มต้นจากโรงงาน (ER-0x33)"
            ) to "เติมหมึกทั้ง 4 สีให้เต็มแล้วกดปุ่ม Stop ค้าง 5 วินาทีเพื่อทำการชาร์จหมึกเริ่มต้น (~10 นาที)"

            isSizeMismatch -> (
                "ขนาดหรือชนิดกระดาษไม่ตรงกับการตั้งค่า (ER-0x%02X)".format(erCode)
            ) to "ตรวจขนาดกระดาษ (A4 / Letter / 4×6\") ในถาดป้อนด้านหลังให้ตรงกับที่เลือกไว้ในแอป"

            isTrayClosed -> (
                "ถาดรองกระดาษออกปิดอยู่ (ER-0x%02X)".format(erCode)
            ) to "ดึงถาดรับกระดาษออกด้านหน้าให้สุดแล้วลองใหม่อีกครั้ง"

            erCode != null -> (
                "เครื่องพิมพ์ Epson แจ้งข้อผิดพลาด (ER-0x%02X)".format(erCode)
            ) to "ตรวจไฟเตือนบนตัวเครื่อง ลองปิด-เปิดเครื่องใหม่หรือถอด-เสียบปลั๊ก 30 วินาที"

            cancelRequested -> "เครื่องพิมพ์กำลังยกเลิกงาน" to null
            stCode == 0x00 -> (
                "เครื่องพิมพ์ Epson แจ้งข้อผิดพลาด (ST-0x00)"
            ) to "ตรวจไฟกระพริบหน้าเครื่อง (กระดาษติด/ฝาเปิด) หรือปิดเครื่องแล้วเปิดใหม่"
            stCode == 0x07 -> "กำลังล้างหัวพิมพ์ (Cleaning)..." to null
            stCode == 0x01 -> "กำลังพิมพ์หน้าทดสอบจากตัวเครื่อง..." to null
            stCode == 0x02 || stCode == 0x0D -> "เครื่องพิมพ์กำลังทำงาน (Printing / Busy)..." to null
            stCode == 0x03 -> "เครื่องพิมพ์กำลังรอ..." to null
            stCode == 0x0A -> "เครื่องพิมพ์กำลังปิดตัวลง (Shutting down)" to null
            stCode == 0x04 -> (if (hasLowOrOutInk) "พร้อมพิมพ์ (เตือนน้ำหมึกใกล้หมด)" else "พร้อมพิมพ์ (Ready)") to null
            else -> "ได้รับสถานะ Epson (${stateLabel})" to null
        }

        return CanonPrinterStatus(
            operation = "BDC ST2",
            response = if (isError) "NG" else "OK",
            state = stateLabel,
            detail = listOfNotNull(
                stCode?.let { "ST=%02X".format(it) },
                erCode?.let { "ER=%02X".format(it) },
            ).joinToString(" "),
            supportCode = supportCode,
            isError = isError,
            isPaperOut = isPaperOut,
            isCoverOpen = isCoverOpen,
            isPaperJam = isJam,
            isBusy = isBusy,
            humanMessage = humanMessage,
            rawXml = rawHex,
            inkStatuses = inkMap,
            recoveryHint = recoveryHint,
            isInkLowOrOut = hasLowOrOutInk,
            isAbsorberWarning = isAbsorber,
        )
    }

    private fun mapEpsonColorCode(cartCode: Int, colorCode: Int): String {
        if (cartCode == 0x0B) return "MBK"
        return when (colorCode) {
            0x00 -> "BK"
            0x01 -> "C"
            0x02 -> "M"
            0x03 -> "Y"
            0x04 -> "LC"
            0x05 -> "LM"
            0x08 -> "LK"
            0x0C -> "LLK"
            else -> "BK"
        }
    }

    private data class ParsedInkEntry(
        val slotIndex: Int,
        val cartCode: Int,
        val colorCode: Int,
        val levelRaw: Int,
    )
}
