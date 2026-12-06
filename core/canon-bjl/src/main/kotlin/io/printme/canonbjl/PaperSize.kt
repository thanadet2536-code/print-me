// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * Supported paper sizes with exact Canon ESC (p 1/600" dimensions and ESC (P paper codes
 * verified against Gutenprint 5.3.4 output.
 */
enum class PaperSize(
    val id: String,
    val displayName: String,
    val widthPt: Int,
    val heightPt: Int,
    val escPSizeCode: Int,
    val width600: Int,
    val height600: Int,
) {
    A4(
        id = "a4",
        displayName = "A4 (210 × 297 มม.)",
        widthPt = 595,
        heightPt = 842,
        escPSizeCode = 0x03,
        width600 = 4961,
        height600 = 7016,
    ),
    LETTER(
        id = "letter",
        displayName = "Letter (8.5 × 11 นิ้ว)",
        widthPt = 612,
        heightPt = 792,
        escPSizeCode = 0x0d,
        width600 = 5100,
        height600 = 6600,
    ),
    PHOTO_4X6(
        id = "4x6",
        displayName = "4×6 นิ้ว (102 × 152 มม.)",
        widthPt = 288,
        heightPt = 432,
        escPSizeCode = 0x00,
        width600 = 2400,
        height600 = 3600,
    );

    val areaWidthPt: Int get() = widthPt - BORDER_LEFT_PT - BORDER_RIGHT_PT
    val areaHeightPt: Int get() = heightPt - BORDER_TOP_PT - BORDER_BOTTOM_PT

    fun printableWidthPx(dpi: Int): Int = areaWidthPt * dpi / 72
    fun printableHeightPx(dpi: Int): Int = areaHeightPt * dpi / 72
    fun leftBorderPx(dpi: Int): Int = BORDER_LEFT_PT * dpi / 72
    fun topBorderPx(dpi: Int): Int = BORDER_TOP_PT * dpi / 72

    companion object {
        const val BORDER_LEFT_PT = 10
        const val BORDER_RIGHT_PT = 10
        const val BORDER_TOP_PT = 9
        const val BORDER_BOTTOM_PT = 15

        fun fromId(id: String?): PaperSize = entries.firstOrNull { it.id == id } ?: A4
    }
}
