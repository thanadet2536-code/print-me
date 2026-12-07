// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * HP PJL commands and streaming response parser for HP LaserJet Pro M12a / M12w / P1102 printers.
 */
object HpPjlCommands {
    const val INFO_STATUS = "\u001B%-12345X@PJL INFO STATUS\r\n\u001B%-12345X"
    const val END_JOB = "\u001B%-12345X@PJL EOJ\n\u001B%-12345X"
}

/**
 * Reassembles chunked USB bulk-IN PJL responses terminated by Form Feed (`0x0C`)
 * and parses them via [HpPjlStatusParser].
 */
class HpPjlStatusFeed(
    private val tonerLabel: String = "HP 79A (CF279A)",
) {
    private val buffer = StringBuilder()

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<CanonPrinterStatus> {
        if (length <= 0) return emptyList()
        buffer.append(String(bytes, 0, length, Charsets.ISO_8859_1))
        if (buffer.length > 65536) {
            buffer.clear()
            return emptyList()
        }
        val out = mutableListOf<CanonPrinterStatus>()
        while (true) {
            val ffIdx = buffer.indexOf("\u000C")
            if (ffIdx == -1) break
            val block = buffer.substring(0, ffIdx)
            buffer.delete(0, ffIdx + 1)
            HpPjlStatusParser.parse(block, tonerLabel)?.let(out::add)
        }
        // Fallback when a device omits trailing FF after a complete multi-line PJL status stanza
        val cur = buffer.toString()
        if (cur.contains("@PJL") && (cur.endsWith("\n") || cur.endsWith("\r"))) {
            val hasTerminalField = cur.contains("ONLINE=", ignoreCase = true) ||
                cur.contains("PAGES=", ignoreCase = true) ||
                cur.contains("RESULT=", ignoreCase = true) ||
                Regex("""@PJL\s+USTATUS\s+JOB\s+(?:START|END|CANCELED)""", RegexOption.IGNORE_CASE).containsMatchIn(cur)
            if (hasTerminalField) {
                buffer.clear()
                HpPjlStatusParser.parse(cur, tonerLabel)?.let(out::add)
            }
        }
        return out
    }

    fun flushPending(): List<CanonPrinterStatus> {
        if (buffer.isEmpty()) return emptyList()
        val block = buffer.toString()
        buffer.clear()
        return listOfNotNull(HpPjlStatusParser.parse(block, tonerLabel))
    }

    fun reset() {
        buffer.clear()
    }
}

object HpPjlStatusParser {
    private val CODE_REGEX = Regex("""(?im)^CODE\s*=\s*(\d+)""")
    private val DISPLAY_REGEX = Regex("""(?im)^DISPLAY\s*=\s*"([^"]*)"""")
    private val ONLINE_REGEX = Regex("""(?im)^ONLINE\s*=\s*(TRUE|FALSE)""")
    private val PAGES_REGEX = Regex("""(?im)^PAGES\s*=\s*(\d+)""")
    private val RESULT_REGEX = Regex("""(?im)^RESULT\s*=\s*([^\r\n]+)""")
    private val HEADER_REGEX = Regex("""(?im)^@PJL\s+(INFO\s+STATUS|USTATUS\s+\w+(?:\s+\w+)?)""")

    fun parse(
        rawBlock: String,
        tonerLabel: String = "HP 79A (CF279A)",
    ): CanonPrinterStatus? {
        val trimmed = rawBlock.trim()
        if (!trimmed.contains("@PJL", ignoreCase = true) && !CODE_REGEX.containsMatchIn(trimmed)) {
            return null
        }

        val headerOp = HEADER_REGEX.find(trimmed)?.groupValues?.get(1)?.trim().orEmpty()
        val codeStr = CODE_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()
        val code = codeStr?.toIntOrNull()
        val display = DISPLAY_REGEX.find(trimmed)?.groupValues?.get(1)?.trim().orEmpty()
        val onlineStr = ONLINE_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()?.uppercase()
        val pages = PAGES_REGEX.find(trimmed)?.groupValues?.get(1)?.trim()?.toIntOrNull()
        val result = RESULT_REGEX.find(trimmed)?.groupValues?.get(1)?.trim().orEmpty()

        val displayUpper = display.uppercase()
        val headerUpper = headerOp.uppercase()
        val hasUstatusJobKeyword = headerUpper.startsWith("USTATUS JOB") && (
            trimmed.contains("START", ignoreCase = true) ||
                trimmed.contains("END", ignoreCase = true) ||
                trimmed.contains("CANCEL", ignoreCase = true)
            )
        if (code == null && display.isEmpty() && onlineStr == null && pages == null && result.isEmpty() && !hasUstatusJobKeyword) {
            return null
        }

        if (headerUpper.startsWith("USTATUS JOB")) {
            val isStart = trimmed.contains("START", ignoreCase = true)
            val isEnd = trimmed.contains("END", ignoreCase = true) || result.equals("OK", ignoreCase = true)
            val isCanceled = trimmed.contains("CANCEL", ignoreCase = true) || result.equals("CANCELED", ignoreCase = true)
            val (msg, state, busy) = when {
                isCanceled -> Triple("ยกเลิกงานพิมพ์บน HP LaserJet แล้ว", "Canceling", false)
                isStart && !isEnd -> Triple("กำลังรับ/พิมพ์งาน...", "Printing", true)
                isEnd -> Triple("พร้อมพิมพ์ (Ready)", "Ready", false)
                else -> Triple("สถานะงานพิมพ์ HP: ${result.ifBlank { display.ifBlank { "OK" } }}", "Info", false)
            }
            return CanonPrinterStatus(
                operation = headerOp,
                response = result.ifBlank { "OK" },
                state = state,
                detail = display,
                supportCode = codeStr,
                isError = false,
                isPaperOut = false,
                isCoverOpen = false,
                isPaperJam = false,
                isBusy = busy,
                humanMessage = msg,
                rawXml = trimmed,
            )
        }

        if (headerUpper.startsWith("USTATUS PAGE") || pages != null) {
            val pLabel = pages?.toString() ?: "?"
            return CanonPrinterStatus(
                operation = headerOp.ifBlank { "USTATUS PAGE" },
                response = "OK",
                state = "Printing",
                detail = "PAGES=$pLabel",
                supportCode = codeStr,
                isError = false,
                isPaperOut = false,
                isCoverOpen = false,
                isPaperJam = false,
                isBusy = true,
                humanMessage = "กำลังพิมพ์หน้า $pLabel",
                rawXml = trimmed,
            )
        }

        val isJam = (code in 42000..42999) || code == 40023 || displayUpper.contains("JAM")
        val isCoverOpen = code in setOf(40020, 40021, 40079) ||
            displayUpper.contains("DOOR OPEN") ||
            displayUpper.contains("COVER OPEN")
        val isPaperOut = (code in 41000..41999) ||
            displayUpper.contains("LOAD ") ||
            displayUpper.contains("PAPER OUT") ||
            displayUpper.contains("NO PAPER") ||
            displayUpper.contains("MANUAL FEED")
        val isMissingCartridge = code in setOf(40022, 40062) ||
            displayUpper.contains("NO EP CARTRIDGE") ||
            displayUpper.contains("INSTALL CARTRIDGE") ||
            displayUpper.contains("NO CARTRIDGE")
        val isTonerLow = code in setOf(10006, 10007, 40038) ||
            displayUpper.contains("TONER LOW") ||
            displayUpper.contains("LOW TONER")
        val hasExplicitErrorDisplay = displayUpper.contains("ERROR") ||
            displayUpper.contains("FAIL") ||
            displayUpper.contains("FAULT") ||
            displayUpper.contains("SERVICE") ||
            displayUpper.contains("MALFUNCTION") ||
            displayUpper.contains("FUSER")
        val hasSleepDisplay = displayUpper.contains("SLEEP") ||
            displayUpper.contains("POWER SAV") ||
            displayUpper.contains("POWERSAV") ||
            displayUpper.contains("ENERGY SAV") ||
            displayUpper.contains("STANDBY") ||
            displayUpper.contains("STAND BY")
        // PJL status code 40000 is standard SLEEP MODE (STANDBY) in HP PJL Tech Ref & Brother/Fuji Xerox firmware.
        val isSleep = (code == null || code < 50000) &&
            !isJam && !isCoverOpen && !isPaperOut && !isMissingCartridge && !isTonerLow &&
            !hasExplicitErrorDisplay &&
            (hasSleepDisplay || (code == 40000 && onlineStr != "FALSE"))
        val isHardwareError = (code != null && code >= 50000) ||
            (code != null && code in 40000..49999 && !isSleep && !isJam && !isCoverOpen && !isPaperOut && !isMissingCartridge && !isTonerLow) ||
            (onlineStr == "FALSE" && !isSleep && (code == null || code >= 40000))

        val isWarming = code in setOf(10002, 10003) || displayUpper.contains("WARM") || displayUpper.contains("INITIALIZ")
        val isBusy = code in setOf(10003, 10023, 10024) ||
            displayUpper.contains("PROCESSING") ||
            displayUpper.contains("PRINTING") ||
            displayUpper.contains("CLEANING") ||
            displayUpper.contains("WAKE")

        val isError = isJam || isCoverOpen || isPaperOut || isMissingCartridge || isHardwareError

        val inkMap = when {
            isMissingCartridge -> mapOf("TONER" to "ไม่พบตลับ")
            isTonerLow -> mapOf("TONER" to "ใกล้หมด")
            else -> emptyMap()
        }

        val (human, hint) = when {
            isJam -> (
                "กระดาษติดในเครื่องพิมพ์ (${codeStr ?: "JAM"})"
            ) to "เปิดฝาบน ถอดตลับโทนเนอร์ $tonerLabel ออกก่อน แล้วค่อยๆ ดึงกระดาษที่ติดค้างออก (ระวังชุดทำความร้อนยังร้อนอยู่) จากนั้นใส่ตลับและปิดฝาให้สนิท"

            isCoverOpen -> (
                "ฝาบนเครื่องพิมพ์เปิดอยู่ (${codeStr ?: "DOOR OPEN"})"
            ) to "ปิดฝาครอบด้านบนของเครื่องพิมพ์เลเซอร์ให้สนิทจนไฟ Ready ติดนิ่ง"

            isPaperOut -> (
                "กระดาษหมด / รอป้อนกระดาษ (${codeStr ?: "PAPER OUT"})"
            ) to "ใส่กระดาษขนาดที่ต้องการลงในถาดป้อนด้านหน้าให้ชิดตัวนำกระดาษ จากนั้นเครื่องจะดูดกระดาษพิมพ์ต่ออัตโนมัติ"

            isMissingCartridge -> (
                "ไม่พบตลับโทนเนอร์ $tonerLabel (${codeStr ?: "NO CARTRIDGE"})"
            ) to "เปิดฝาบน ถอดและใส่ตลับผงหมึก $tonerLabel กลับให้เข้าล็อกแน่น แล้วปิดฝาเครื่อง"

            isTonerLow -> (
                "ผงหมึกโทนเนอร์ใกล้หมด (${codeStr ?: "TONER LOW"})"
            ) to "ผงหมึก $tonerLabel เหลือน้อย — สามารถนำตลับมาเขย่าเบาๆ แนวนอนเพื่อใช้งานต่อชั่วคราว และควรเตรียมตลับสำรอง"

            isHardwareError -> (
                "เครื่องพิมพ์เลเซอร์แจ้งข้อผิดพลาด (${codeStr ?: display.ifBlank { "ERROR" }})"
            ) to "ปิดสวิตช์เครื่องพิมพ์รอ 30 วินาที แล้วเปิดใหม่ หากยังไม่หายให้ตรวจชุดทำความร้อนและตลับโทนเนอร์"

            isWarming -> "เครื่องพิมพ์กำลังอุ่นเครื่อง / เตรียมพร้อม (${codeStr ?: display.ifBlank { "WARMING" }})" to null

            isBusy -> "เครื่องพิมพ์กำลังประมวลผล / พิมพ์งาน (${codeStr ?: display.ifBlank { "BUSY" }})" to null

            isSleep -> "พร้อมพิมพ์ (โหมดพักเครื่อง)" to null

            code == 10001 || displayUpper == "READY" || onlineStr == "TRUE" ->
                "พร้อมพิมพ์ (Ready)" to null

            else -> {
                val desc = listOfNotNull(codeStr, display.takeIf { it.isNotEmpty() }).joinToString(" • ")
                (if (desc.isNotEmpty()) "สถานะ HP PJL: $desc" else "ได้รับข้อมูลสถานะ HP PJL") to null
            }
        }

        val stateLabel = when {
            isError -> "AttentionRequired"
            isBusy || isWarming -> "Busy"
            isTonerLow -> "Warning"
            else -> "Ready"
        }

        return CanonPrinterStatus(
            operation = headerOp.ifBlank { "INFO STATUS" },
            response = if (isError) "NG" else "OK",
            state = stateLabel,
            detail = display,
            supportCode = codeStr,
            isError = isError,
            isPaperOut = isPaperOut,
            isCoverOpen = isCoverOpen,
            isPaperJam = isJam,
            isBusy = isBusy,
            humanMessage = human,
            rawXml = trimmed,
            inkStatuses = inkMap,
            recoveryHint = hint,
            isInkLowOrOut = isTonerLow || isMissingCartridge,
            isAbsorberWarning = false,
        )
    }
}
