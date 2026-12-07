// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

enum class InkVisualLevel {
    PERCENTAGE,
    NORMAL,
    LOW,
    OUT,
    UNKNOWN,
    MISSING,
}

data class InkChannelBarInfo(
    val channelCode: String,
    val labelThai: String,
    val statusText: String,
    val fillFraction: Float,
    val visualLevel: InkVisualLevel,
)

object InkTelemetryFormatter {

    fun toBars(inkStatuses: Map<String, String>): List<InkChannelBarInfo> {
        if (inkStatuses.isEmpty()) return emptyList()
        return inkStatuses.entries.map { (rawCode, rawStatus) ->
            val code = rawCode.trim().uppercase()
            val statusText = rawStatus.trim()
            val labelThai = mapChannelLabel(code)
            val (level, fill) = parseLevelAndFraction(statusText)
            InkChannelBarInfo(
                channelCode = code,
                labelThai = labelThai,
                statusText = statusText,
                fillFraction = fill,
                visualLevel = level,
            )
        }
    }

    private fun mapChannelLabel(code: String): String = when (code) {
        "BK" -> "ดำ (BK)"
        "PGBK" -> "ดำใหญ่ (PGBK)"
        "TONER" -> "โทนเนอร์ดำ (Toner)"
        "CL" -> "สีรวม (CL)"
        "C" -> "ฟ้า (C)"
        "M" -> "ชมพู (M)"
        "Y" -> "เหลือง (Y)"
        else -> code
    }

    private fun parseLevelAndFraction(statusText: String): Pair<InkVisualLevel, Float> {
        if (statusText.endsWith("%")) {
            val pctRaw = statusText.removeSuffix("%").trim().toIntOrNull()
            if (pctRaw != null) {
                val pct = pctRaw.coerceIn(0, 100)
                return when {
                    pct == 0 -> InkVisualLevel.OUT to 0.0f
                    pct <= 15 -> InkVisualLevel.LOW to (pct / 100f)
                    else -> InkVisualLevel.PERCENTAGE to (pct / 100f)
                }
            }
        }
        return when (statusText) {
            "ปกติ" -> InkVisualLevel.NORMAL to 1.0f
            "ใกล้หมด" -> InkVisualLevel.LOW to 0.20f
            "หมด" -> InkVisualLevel.OUT to 0.04f
            "ไม่พบตลับ" -> InkVisualLevel.MISSING to 0.0f
            else -> InkVisualLevel.UNKNOWN to 0.50f
        }
    }
}
