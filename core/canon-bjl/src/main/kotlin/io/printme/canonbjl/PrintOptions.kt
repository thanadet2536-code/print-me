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
    ;

    companion object {
        fun fromId(id: String?): ScaleMode = entries.firstOrNull { it.id == id } ?: FIT
    }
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
    val reverseOrder: Boolean = false,
) {
    /**
     * Computes inner pixel padding inside the printable area when [safeBottomMargin] is enabled.
     * G1000/G1010/G2000/G2010 hardware has a ~15.5 mm physical bottom dead zone on A4 plain paper;
     * using top=10mm, sides=8mm, bottom=20mm from the physical sheet edges keeps full-page prints
     * from getting clipped at the bottom.
     */
    fun contentBoxPx(
        dpi: Int,
        areaWidthPx: Int = paperSize.printableWidthPx(dpi),
        areaHeightPx: Int = paperSize.printableHeightPx(dpi),
    ): ContentBox {
        val w = areaWidthPx
        val h = areaHeightPx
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

sealed interface PageSelectionSummary {
    data class Valid(
        val selectedPages: List<Int>,
        val selectedPageCount: Int,
        val sheetsPerCopy: Int,
        val copies: Int,
        val totalSheets: Int,
        val useTwoUp: Boolean,
    ) : PageSelectionSummary

    data class Invalid(
        val errorMessage: String,
    ) : PageSelectionSummary
}

object PrintJobCalculator {
    fun evaluate(rawPageCount: Int, isPdf: Boolean, options: PrintOptions): PageSelectionSummary {
        val safeRaw = rawPageCount.coerceAtLeast(1)
        val copies = options.copies.coerceIn(1, 99)
        if (!isPdf) {
            return PageSelectionSummary.Valid(
                selectedPages = listOf(0),
                selectedPageCount = 1,
                sheetsPerCopy = 1,
                copies = copies,
                totalSheets = copies,
                useTwoUp = false,
            )
        }
        val parsed = try {
            PageRangeParser.parse(options.pageRange, safeRaw)
        } catch (e: IllegalArgumentException) {
            return PageSelectionSummary.Invalid(
                e.message ?: "รูปแบบช่วงหน้าไม่ถูกต้อง (เช่น 1-3, 5)",
            )
        }
        if (parsed.isEmpty()) {
            return PageSelectionSummary.Invalid("ไม่พบหน้าที่อยู่ในช่วง 1–$safeRaw")
        }
        val useTwoUp = options.layoutMode == LayoutMode.TWO_UP && safeRaw > 1
        val sheetsPerCopy = if (useTwoUp) (parsed.size + 1) / 2 else parsed.size
        val totalSheets = sheetsPerCopy * copies
        return PageSelectionSummary.Valid(
            selectedPages = parsed,
            selectedPageCount = parsed.size,
            sheetsPerCopy = sheetsPerCopy,
            copies = copies,
            totalSheets = totalSheets,
            useTwoUp = useTwoUp,
        )
    }

    fun oneLineSummary(options: PrintOptions, isPdf: Boolean): String {
        val parts = mutableListOf<String>()
        parts += when (options.paperSize) {
            PaperSize.A4 -> "A4"
            PaperSize.LETTER -> "Letter"
            PaperSize.PHOTO_4X6 -> "4×6\""
        }
        parts += if (options.printMode.isColor) "สี" else "ขาวดำ"
        parts += "${options.printMode.dpi}dpi"
        parts += "${options.copies.coerceIn(1, 99)} ชุด"
        if (isPdf) {
            if (options.layoutMode == LayoutMode.TWO_UP) {
                parts += "2 หน้า/แผ่น"
            }
            val tr = options.pageRange.trim()
            parts += if (tr.isEmpty() || tr.equals("all", ignoreCase = true) || tr == "ทั้งหมด") {
                "ทุกหน้า"
            } else {
                "หน้า $tr"
            }
            if (options.reverseOrder) {
                parts += "พิมพ์ย้อนกลับ"
            }
        } else if (options.scaleMode == ScaleMode.FILL) {
            parts += "เต็มแผ่น"
        }
        if (options.quietMode) {
            parts += "พิมพ์เงียบ"
        }
        return parts.joinToString(" · ")
    }

    fun printButtonLabel(
        summary: PageSelectionSummary,
        isPdf: Boolean,
        isRunningOtherJob: Boolean = false,
    ): String {
        return when (summary) {
            is PageSelectionSummary.Invalid -> "ช่วงหน้าไม่ถูกต้อง — แตะแก้ไข"
            is PageSelectionSummary.Valid -> {
                val prefix = if (isRunningOtherJob) "เพิ่มเข้าคิว" else "พิมพ์เลย"
                when {
                    !isPdf -> if (summary.copies > 1) {
                        "$prefix • ${summary.totalSheets} แผ่น (${summary.copies} ชุด)"
                    } else {
                        "$prefix • 1 แผ่น"
                    }
                    summary.useTwoUp -> if (summary.copies > 1) {
                        "$prefix • ${summary.totalSheets} แผ่น (${summary.sheetsPerCopy} แผ่น × ${summary.copies} ชุด)"
                    } else {
                        "$prefix • ${summary.sheetsPerCopy} แผ่น (${summary.selectedPageCount} หน้า)"
                    }
                    else -> if (summary.copies > 1) {
                        "$prefix • ${summary.totalSheets} แผ่น (${summary.selectedPageCount} หน้า × ${summary.copies} ชุด)"
                    } else {
                        "$prefix • ${summary.selectedPageCount} หน้า"
                    }
                }
            }
        }
    }

    fun resolvePrintMode(isColor: Boolean, dpi: Int): PrintMode = when {
        isColor && dpi >= 600 -> PrintMode.STANDARD_600_COLOR
        isColor -> PrintMode.FAST_300_COLOR
        dpi >= 600 -> PrintMode.STANDARD_600_MONO
        else -> PrintMode.FAST_300_MONO
    }

    fun requiresPreviewBitmapRegen(prev: PrintOptions, next: PrintOptions): Boolean =
        prev.paperSize != next.paperSize ||
            prev.scaleMode != next.scaleMode ||
            prev.rotationDegrees != next.rotationDegrees ||
            prev.safeBottomMargin != next.safeBottomMargin ||
            prev.layoutMode != next.layoutMode ||
            prev.pageRange != next.pageRange

    fun currentPageRangeSpec(rawPageCount: Int, previewPageIndex: Int, options: PrintOptions): String {
        val safeRaw = rawPageCount.coerceAtLeast(1)
        val selected = try {
            PageRangeParser.parse(options.pageRange, safeRaw).ifEmpty { (0 until safeRaw).toList() }
        } catch (_: IllegalArgumentException) {
            (0 until safeRaw).toList()
        }
        if (options.layoutMode == LayoutMode.TWO_UP && safeRaw > 1) {
            val sheets = selected.chunked(2)
            val sheet = sheets[previewPageIndex.coerceIn(0, sheets.lastIndex)]
            return if (sheet.size == 2) {
                if (sheet[1] == sheet[0] + 1) {
                    "${sheet[0] + 1}-${sheet[1] + 1}"
                } else {
                    "${sheet[0] + 1}, ${sheet[1] + 1}"
                }
            } else {
                "${sheet[0] + 1}"
            }
        }
        val page = selected[previewPageIndex.coerceIn(0, selected.lastIndex)]
        return "${page + 1}"
    }
}
