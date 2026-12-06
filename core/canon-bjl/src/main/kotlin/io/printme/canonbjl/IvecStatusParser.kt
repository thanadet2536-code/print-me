// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * IVEC XML commands and streaming status parser for Canon BJRaster3 / IVEC printers.
 */
object IvecCommands {
    const val START_JOB_V1 =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>StartJob</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000001</ivec:jobID><ivec:bidi>0</ivec:bidi></ivec:param_set></ivec:contents></cmd>"""

    const val MODE_SHIFT_V1 =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/" xmlns:vcn="http://www.canon.com/ns/cmd/2008/07/canon/"><ivec:contents><ivec:operation>VendorCmd</ivec:operation><ivec:param_set servicetype="print"><vcn:ijoperation>ModeShift</vcn:ijoperation><vcn:ijmode>1</vcn:ijmode><ivec:jobID>00000001</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""

    const val END_JOB_V1 =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>EndJob</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>00000001</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""

    const val GET_STATUS =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>GetStatus</ivec:operation><ivec:param_set servicetype="print"/></ivec:contents></cmd>"""

    fun cancelJob(serviceType: String = "print", jobId: String = "00000001"): String =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>CancelJob</ivec:operation><ivec:param_set servicetype="$serviceType"><ivec:jobID>$jobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
}

data class CanonPrinterStatus(
    val operation: String,
    val response: String,
    val state: String,
    val detail: String,
    val supportCode: String?,
    val isError: Boolean,
    val isPaperOut: Boolean,
    val isCoverOpen: Boolean,
    val isPaperJam: Boolean,
    val isBusy: Boolean,
    val humanMessage: String,
    val rawXml: String,
    val inkStatuses: Map<String, String> = emptyMap(),
    val recoveryHint: String? = null,
    val isInkLowOrOut: Boolean = false,
    val isAbsorberWarning: Boolean = false,
)

/**
 * Reassembles chunked USB bulk-IN bytes into complete `<cmd>...</cmd>` IVEC XML responses
 * and translates Canon status/error codes into readable Thai/English messages.
 */
class IvecStatusFeed {
    private val buffer = StringBuilder()

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<CanonPrinterStatus> {
        if (length <= 0) return emptyList()
        buffer.append(String(bytes, 0, length, Charsets.UTF_8))
        val out = mutableListOf<CanonPrinterStatus>()
        while (true) {
            val start = buffer.indexOf("<cmd")
            val end = buffer.indexOf("</cmd>")
            if (end == -1) {
                if (buffer.length > 65536) {
                    buffer.clear()
                }
                break
            }
            val xmlStart = if (start in 0 until end) start else 0
            val xml = buffer.substring(xmlStart, end + 6)
            buffer.delete(0, end + 6)
            IvecStatusParser.parse(xml)?.let(out::add)
        }
        return out
    }

    fun reset() {
        buffer.clear()
    }
}

object IvecStatusParser {
    private val TAG_OP = Regex("<(?:[a-zA-Z0-9]+:)?operation>([^<]*)</(?:[a-zA-Z0-9]+:)?operation>")
    private val TAG_RESP = Regex("<(?:[a-zA-Z0-9]+:)?response>([^<]*)</(?:[a-zA-Z0-9]+:)?response>")
    private val TAG_STATE = Regex("<(?:[a-zA-Z0-9]+:)?state>([^<]*)</(?:[a-zA-Z0-9]+:)?state>")
    private val TAG_STATUS = Regex("<(?:[a-zA-Z0-9]+:)?status>([^<]*)</(?:[a-zA-Z0-9]+:)?status>")
    private val TAG_DETAIL = Regex("<(?:[a-zA-Z0-9]+:)?response_detail>([^<]*)</(?:[a-zA-Z0-9]+:)?response_detail>")
    private val TAG_DATA = Regex("<(?:[a-zA-Z0-9]+:)?data>([^<]*)</(?:[a-zA-Z0-9]+:)?data>")
    private val TAG_SUPPORT = Regex("<(?:[a-zA-Z0-9]+:)?support_?code>([^<]*)</(?:[a-zA-Z0-9]+:)?support_?code>")

    private val CIR_REGEX = Regex("""CIR:([^;<\r\n]+)""", RegexOption.IGNORE_CASE)
    private val CTK_REGEX = Regex("""CTK:([^;<\r\n]+)""", RegexOption.IGNORE_CASE)

    private val HALTING_SUPPORT_CODES = setOf(
        "1000", "1200", "1300",
        "1401", "1403", "1485",
        "1686", "1687", "1688",
        "5100", "5B00", "5B01", "B200",
    )

    fun parse(xml: String): CanonPrinterStatus? {
        if (!xml.contains("<cmd")) return null
        val op = TAG_OP.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        val resp = TAG_RESP.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        val state = TAG_STATE.find(xml)?.groupValues?.get(1)?.trim()
            ?: TAG_STATUS.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        val detail = TAG_DETAIL.find(xml)?.groupValues?.get(1)?.trim()
            ?: TAG_DATA.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        val supportCode = TAG_SUPPORT.find(xml)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() }

        val codeUpper = supportCode?.uppercase()
        val telemetrySource = if (detail.isNotEmpty()) "$detail\n$xml" else xml
        val (inkStatuses, inkLowOrOutFromTokens) = parseInkTelemetry(telemetrySource)

        val combined = "$state $detail ${supportCode.orEmpty()} $resp".lowercase()
        val isPaperOut = codeUpper == "1000" || combined.contains("paperout") || combined.contains("paper_out") || combined.contains("nopaper")
        val isCoverOpen = codeUpper == "1200" || combined.contains("coveropen") || combined.contains("cover_open")
        val isPaperJam = codeUpper == "1300" || combined.contains("paperjam") || combined.contains("paper_jam")
        val isBusy = combined.contains("busy") ||
            combined.contains("printing") ||
            combined.contains("processing") ||
            state.equals("Cleaning", ignoreCase = true)
        val isInkLowOrOut = inkLowOrOutFromTokens || codeUpper in setOf("1686", "1688")
        val isAbsorberWarning = codeUpper in setOf("1700", "1701", "5B00", "5B01")
        val isError = isPaperOut || isCoverOpen || isPaperJam ||
            (codeUpper != null && codeUpper in HALTING_SUPPORT_CODES) ||
            resp.equals("NG", ignoreCase = true) ||
            combined.contains("error") ||
            combined.contains("attention") ||
            combined.contains("canceling")

        val (human, hint) = when {
            isPaperOut -> (
                "กระดาษหมด (${supportCode ?: "PaperOut"}) — ใส่กระดาษแล้วกดปุ่ม Black/Color บนเครื่องพิมพ์"
            ) to "ใส่กระดาษลงในถาดป้อนด้านหลังให้ชิดขอบ แล้วกดปุ่ม Black หรือ Color บนตัวเครื่องพิมพ์เพื่อพิมพ์ต่อ"

            isCoverOpen -> (
                "ฝาเครื่องพิมพ์เปิดอยู่ (${supportCode ?: "CoverOpen"}) — กรุณาปิดฝาเครื่องพิมพ์"
            ) to "ปิดฝาครอบเครื่องพิมพ์ให้สนิท และตรวจดูว่าไม่มีสายหรือกระดาษขวางกลไกฝาปิด"

            isPaperJam -> (
                "กระดาษติด (${supportCode ?: "PaperJam"}) — กรุณาเคลียร์กระดาษแล้วลองใหม่"
            ) to "ดึงกระดาษที่ติดค้างออกช้าๆ ตามแนวทางออกกระดาษ (ระวังฉีกขาดค้างด้านใน) จากนั้นกดปุ่ม Black/Color หรือปิดเปิดเครื่องใหม่"

            codeUpper == "1401" -> (
                "ไม่พบหัวพิมพ์ / ตลับหัวพิมพ์ ($supportCode) — ตรวจสอบการติดตั้งตลับหัวพิมพ์"
            ) to "ปิดเครื่อง เปิดฝา ถอดตลับหัวพิมพ์ออกมาเช็ดหน้าสัมผัสทองแดงเบาๆ ด้วยผ้าแห้งสะอาด แล้วกดใส่กลับให้แน่นจนดังคลิก"

            codeUpper == "1403" -> (
                "หัวพิมพ์ผิดปกติหรือชนิดไม่ตรงรุ่น ($supportCode) — หัวพิมพ์อาจชำรุด"
            ) to "ปิดเครื่องถอดปลั๊กพักไว้ 1–2 นาที ถอดตลับหัวพิมพ์เช็ดหน้าสัมผัสแล้วใส่ใหม่ หากไม่หายหัวพิมพ์อาจมีปัญหา"

            codeUpper == "1485" -> (
                "ตลับหมึกไม่ถูกต้องหรือไม่รองรับ ($supportCode) — ตรวจสอบรุ่นตลับหมึก"
            ) to "ตรวจสอบรุ่นตลับหมึกให้ตรงกับเครื่องพิมพ์ และกดใส่ตลับกลับให้เข้าล็อกแน่นสนิท"

            codeUpper == "1686" -> (
                "ตรวจจับระดับหมึกไม่ได้ / หมึกอาจหมด ($supportCode)"
            ) to "ตรวจดูระดับน้ำหมึกจริงที่แทงก์/ตลับแล้วเติมให้เรียบร้อย จากนั้นกดปุ่ม Stop/Cancel บนตัวเครื่องค้างไว้ 5 วินาทีเพื่อรีเซ็ตตัวนับ"

            codeUpper == "1687" -> (
                "ติดตั้งตลับหมึกไม่แน่นหรือเครื่องอ่านตลับไม่ได้ ($supportCode)"
            ) to "เปิดฝาเครื่อง ถอดแล้วกดตลับหมึกดำและสีกลับให้เข้าล็อกแน่นสนิท แล้วปิดฝาเครื่อง"

            codeUpper == "1688" -> (
                "หมึกหมด / ตัวนับหมึกครบกำหนด ($supportCode) — เติมหมึกหรือรีเซ็ตตัวนับ"
            ) to "ตรวจระดับน้ำหมึกจริงจากแทงก์/ตลับแล้วเติมให้เต็ม จากนั้นกดปุ่ม Stop/Cancel บนตัวเครื่องค้างไว้ 5 วินาทีเพื่อปิดตัวนับและพิมพ์ต่อ"

            codeUpper in setOf("1700", "1701") -> (
                "แผ่นซับหมึกทิ้งใกล้เต็ม ($supportCode) — ใช้งานต่อได้ชั่วคราว แต่ควรงด Deep Clean"
            ) to "กดปุ่ม Black/Color บนตัวเครื่องเพื่อพิมพ์ต่อชั่วคราว และควรนำเครื่องเข้าล้าง/เปลี่ยนแผ่นซับหมึกพร้อมรีเซ็ตตัวนับก่อนขึ้น 5B00"

            codeUpper == "5100" -> (
                "แคร่หัวพิมพ์ติดขัด ($supportCode) — ตรวจสอบสิ่งกีดขวางในรางเลื่อน"
            ) to "ปิดเครื่องถอดปลั๊ก เปิดฝาตรวจดูเศษกระดาษ คลิป หรือคราบหมึกบนแถบฟิล์มใส (Encoder Strip) เช็ดเบาๆ ด้วยผ้าแห้ง แล้วเปิดเครื่องใหม่"

            codeUpper in setOf("5B00", "5B01") -> (
                "แผ่นซับหมึกทิ้งเต็มแล้ว ($supportCode) — เครื่องพิมพ์หยุดทำงานเพื่อป้องกันหมึกล้น"
            ) to "ต้องล้างหรือเปลี่ยนแผ่นซับหมึกทิ้ง และรีเซ็ตตัวนับซับหมึก (Waste Ink Counter) ด้วยโปรแกรม Service Tool หรือนำส่งศูนย์บริการ Canon"

            codeUpper == "B200" -> (
                "หัวพิมพ์หรือระบบไฟผิดปกติร้ายแรง ($supportCode)"
            ) to "ปิดเครื่องและถอดปลั๊กพักไว้ 5–10 นาที ตรวจความสะอาดหน้าสัมผัสตลับหัวพิมพ์ หากยังขึ้น B200 อีกแสดงว่าหัวพิมพ์อาจชำรุด"

            combined.contains("canceling") -> "กำลังยกเลิกงานพิมพ์บนเครื่อง..." to null

            isBusy -> "เครื่องพิมพ์กำลังทำงาน ($state)" to null

            resp.equals("NG", ignoreCase = true) -> "เครื่องพิมพ์ตอบปฏิเสธ ($detail)" to null

            state.isNotEmpty() -> (
                "สถานะ: $state${if (detail.isNotEmpty()) " ($detail)" else ""}"
            ) to (if (isInkLowOrOut) "หมึกบางสีใกล้หมดหรือหมด — ตรวจสอบระดับหมึกที่ช่องใสหรือตลับหมึก" else null)

            else -> (
                if (op.isNotEmpty()) "$op: $resp".trimEnd(':', ' ') else "ได้รับข้อมูลสถานะจากเครื่องพิมพ์"
            ) to (if (isInkLowOrOut) "หมึกบางสีใกล้หมดหรือหมด — ตรวจสอบระดับหมึกที่ช่องใสหรือตลับหมึก" else null)
        }

        return CanonPrinterStatus(
            operation = op,
            response = resp,
            state = state,
            detail = detail,
            supportCode = supportCode,
            isError = isError,
            isPaperOut = isPaperOut,
            isCoverOpen = isCoverOpen,
            isPaperJam = isPaperJam,
            isBusy = isBusy,
            humanMessage = human,
            rawXml = xml.trim(),
            inkStatuses = inkStatuses,
            recoveryHint = hint,
            isInkLowOrOut = isInkLowOrOut,
            isAbsorberWarning = isAbsorberWarning,
        )
    }

    private fun parseInkTelemetry(source: String): Pair<Map<String, String>, Boolean> {
        val inkMap = linkedMapOf<String, String>()
        var hasLowOrOut = false

        // Parse CTK: first so CIR: percentage readings override generic SET/SETZ states,
        // while keeping CTK LOW/OUT warnings when CIR only reports UK.
        for (match in CTK_REGEX.findAll(source)) {
            val payload = match.groupValues[1]
            for (rawSeg in payload.split('/')) {
                val seg = rawSeg.trim().trim(',')
                if (seg.isEmpty()) continue
                if (seg.contains('=')) {
                    val eqIdx = seg.indexOf('=')
                    if (eqIdx > 0) {
                        val channel = seg.substring(0, eqIdx).trim().uppercase()
                        val token = seg.substring(eqIdx + 1).trim().uppercase()
                        if (channel.isNotEmpty()) {
                            applyToken(inkMap, channel, token)?.let { if (it) hasLowOrOut = true }
                        }
                    }
                } else {
                    val tokens = seg.split(',')
                        .map { it.trim().uppercase() }
                        .filter { it.isNotEmpty() }
                    var i = 0
                    while (i + 1 < tokens.size) {
                        val channel = tokens[i]
                        val token = tokens[i + 1]
                        applyToken(inkMap, channel, token)?.let { if (it) hasLowOrOut = true }
                        i += 2
                    }
                }
            }
        }

        for (match in CIR_REGEX.findAll(source)) {
            val payload = match.groupValues[1]
            for (rawEntry in payload.split(',')) {
                val entry = rawEntry.trim()
                val eqIdx = entry.indexOf('=')
                if (eqIdx <= 0) continue
                val channel = entry.substring(0, eqIdx).trim().uppercase()
                val rawVal = entry.substring(eqIdx + 1).trim().uppercase()
                if (channel.isEmpty() || rawVal.isEmpty()) continue
                val pct = rawVal.removeSuffix("%").toIntOrNull()
                if (pct != null) {
                    val clamped = pct.coerceIn(0, 100)
                    inkMap[channel] = "$clamped%"
                    if (clamped <= 10) hasLowOrOut = true
                } else {
                    val translated = translateInkToken(rawVal)
                    if (translated != null) {
                        if (rawVal in setOf("UK", "IUK")) {
                            val existing = inkMap[channel]
                            if (existing != "ใกล้หมด" && existing != "หมด") {
                                inkMap[channel] = translated
                            }
                        } else {
                            inkMap[channel] = translated
                            if (rawVal in setOf("LOW", "OUT", "IO")) {
                                hasLowOrOut = true
                            }
                        }
                    }
                }
            }
        }

        return inkMap to hasLowOrOut
    }

    private fun applyToken(inkMap: MutableMap<String, String>, channel: String, token: String): Boolean? {
        val pct = token.removeSuffix("%").toIntOrNull()
        if (pct != null) {
            val clamped = pct.coerceIn(0, 100)
            inkMap[channel] = "$clamped%"
            return clamped <= 10
        }
        val translated = translateInkToken(token) ?: return null
        inkMap[channel] = translated
        return token in setOf("LOW", "OUT", "IO")
    }

    private fun translateInkToken(token: String): String? = when (token) {
        "LOW" -> "ใกล้หมด"
        "OUT", "IO" -> "หมด"
        "SET", "SETZ", "OK" -> "ปกติ"
        "UK", "IUK" -> "ไม่ทราบระดับ (UK)"
        "NO", "NON", "NOTSET" -> "ไม่พบตลับ"
        else -> null
    }
}
