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

        val combined = "$state $detail ${supportCode.orEmpty()} $resp".lowercase()
        val isPaperOut = supportCode == "1000" || combined.contains("paperout") || combined.contains("paper_out") || combined.contains("nopaper")
        val isCoverOpen = supportCode == "1200" || combined.contains("coveropen") || combined.contains("cover_open")
        val isPaperJam = supportCode == "1300" || combined.contains("paperjam") || combined.contains("paper_jam")
        val isBusy = combined.contains("busy") || combined.contains("printing") || combined.contains("processing")
        val isError = isPaperOut || isCoverOpen || isPaperJam ||
            resp.equals("NG", ignoreCase = true) ||
            combined.contains("error") ||
            combined.contains("attention") ||
            combined.contains("canceling")

        val human = when {
            isPaperOut -> "กระดาษหมด (${supportCode ?: "PaperOut"}) — ใส่กระดาษแล้วกดปุ่ม Black/Color บนเครื่องพิมพ์"
            isCoverOpen -> "ฝาเครื่องพิมพ์เปิดอยู่ (${supportCode ?: "CoverOpen"}) — กรุณาปิดฝาเครื่องพิมพ์"
            isPaperJam -> "กระดาษติด (${supportCode ?: "PaperJam"}) — กรุณาเคลียร์กระดาษแล้วลองใหม่"
            combined.contains("canceling") -> "กำลังยกเลิกงานพิมพ์บนเครื่อง..."
            isBusy -> "เครื่องพิมพ์กำลังทำงาน ($state)"
            resp.equals("NG", ignoreCase = true) -> "เครื่องพิมพ์ตอบปฏิเสธ ($detail)"
            state.isNotEmpty() -> "สถานะ: $state${if (detail.isNotEmpty()) " ($detail)" else ""}"
            else -> if (op.isNotEmpty()) "$op: $resp".trimEnd(':', ' ') else "ได้รับข้อมูลสถานะจากเครื่องพิมพ์"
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
        )
    }
}
