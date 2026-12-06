// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

enum class PrintMode(
    val id: String,
    val displayName: String,
    val dpi: Int,
    val isColor: Boolean,
    val escCQualityByte: Byte,
) {
    FAST_300_COLOR("300_color", "300 DPI สี (เร็ว)", 300, true, 0x01),
    STANDARD_600_COLOR("600_color", "600 DPI สี (คมชัด)", 600, true, 0x02),
    FAST_300_MONO("300_mono", "300 DPI ขาวดำ (เร็ว)", 300, false, 0x01),
    STANDARD_600_MONO("600_mono", "600 DPI ขาวดำ (คมชัด)", 600, false, 0x02);

    val escCColorByte: Byte get() = if (isColor) 0x30 else 0x31

    companion object {
        fun fromId(id: String?): PrintMode = entries.firstOrNull { it.id == id } ?: STANDARD_600_COLOR
    }
}

enum class ScaleMode(val id: String, val displayName: String) {
    FIT("fit", "พอดีหน้า (ไม่ตัดขอบ)"),
    FILL("fill", "เต็มพื้นที่พิมพ์"),
}

enum class LayoutMode(val id: String, val displayName: String) {
    SINGLE("single", "1 หน้าต่อแผ่น"),
    TWO_UP("two_up", "2 หน้าต่อแผ่น (ประหยัดกระดาษ)"),
    ;

    companion object {
        fun fromId(id: String?): LayoutMode = entries.firstOrNull { it.id == id } ?: SINGLE
    }
}

data class PrintOptions(
    val paperSize: PaperSize = PaperSize.A4,
    val printMode: PrintMode = PrintMode.STANDARD_600_COLOR,
    val copies: Int = 1,
    val pageRange: String = "",
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val rotationDegrees: Int = 0,
    val safeBottomMargin: Boolean = true,
    val quietMode: Boolean = false,
    val layoutMode: LayoutMode = LayoutMode.SINGLE,
) {
    /**
     * Computes inner pixel padding inside the printable area when [safeBottomMargin] is enabled.
     * G1000/G1010/G2000/G2010 hardware has a ~15.5 mm physical bottom dead zone on A4 plain paper;
     * using top=10mm, sides=8mm, bottom=20mm from the physical sheet edges keeps full-page prints
     * from getting clipped at the bottom.
     */
    fun contentBoxPx(dpi: Int): ContentBox {
        val w = paperSize.printableWidthPx(dpi)
        val h = paperSize.printableHeightPx(dpi)
        if (!safeBottomMargin || paperSize == PaperSize.PHOTO_4X6) {
            return ContentBox(left = 0, top = 0, width = w, height = h)
        }
        val pxPerMm = dpi / 25.4f
        val sheetLeftPx = paperSize.leftBorderPx(dpi)
        val sheetTopPx = paperSize.topBorderPx(dpi)
        val sheetWidthPx = paperSize.widthPt * dpi / 72
        val sheetHeightPx = paperSize.heightPt * dpi / 72

        val safeLeftFromSheet = (8.0f * pxPerMm).toInt()
        val safeRightFromSheet = (8.0f * pxPerMm).toInt()
        val safeTopFromSheet = (10.0f * pxPerMm).toInt()
        val safeBottomFromSheet = (20.0f * pxPerMm).toInt()

        val padLeft = (safeLeftFromSheet - sheetLeftPx).coerceAtLeast(0)
        val padTop = (safeTopFromSheet - sheetTopPx).coerceAtLeast(0)
        val rightEdgeInArea = (sheetWidthPx - safeRightFromSheet - sheetLeftPx).coerceAtMost(w)
        val bottomEdgeInArea = (sheetHeightPx - safeBottomFromSheet - sheetTopPx).coerceAtMost(h)

        return ContentBox(
            left = padLeft,
            top = padTop,
            width = (rightEdgeInArea - padLeft).coerceAtLeast(1),
            height = (bottomEdgeInArea - padTop).coerceAtLeast(1),
        )
    }
}

data class ContentBox(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)
