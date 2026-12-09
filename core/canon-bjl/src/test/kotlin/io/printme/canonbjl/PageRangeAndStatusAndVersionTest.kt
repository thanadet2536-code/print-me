// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRangeAndStatusAndVersionTest {

    @Test
    fun pageRangeParsesAllRangesAndSingles() {
        assertEquals(listOf(0, 1, 2, 3, 4), PageRangeParser.parse("", 5))
        assertEquals(listOf(0, 1, 2, 4), PageRangeParser.parse("1-3, 5", 6))
        assertEquals(listOf(1, 2, 3), PageRangeParser.parse("4-2, 2", 5))
    }

    @Test
    fun ivecStatusFeedReassemblesFragmentedXmlAndDetectsPaperOut() {
        val feed = IvecStatusFeed()
        val xml = """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/" xmlns:vcn="http://www.canon.com/ns/cmd/2008/07/canon/"><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set servicetype="print"><ivec:response>OK</ivec:response><ivec:state>AttentionRequired</ivec:state><vcn:support_code>1000</vcn:support_code></ivec:param_set></ivec:contents></cmd>"""
        val bytes = xml.toByteArray()
        assertTrue(feed.feed(bytes.copyOfRange(0, 45)).isEmpty())
        val parsed = feed.feed(bytes.copyOfRange(45, bytes.size))
        assertEquals(1, parsed.size)
        assertTrue(parsed[0].isPaperOut)
        assertTrue(parsed[0].isError)
        assertEquals("1000", parsed[0].supportCode)
    }

    @Test
    fun versionComparatorHandlesTagsAndPrereleases() {
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.1.0"))
        assertTrue(VersionComparator.isNewer("v0.1.1", "0.1.0"))
        assertTrue(VersionComparator.isNewer("v1.0.0", "0.9.9"))
        assertFalse(VersionComparator.isNewer("v0.1.0", "0.1.0"))
        assertFalse(VersionComparator.isNewer("v0.2.0-beta.1", "0.2.0"))
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.2.0-beta.1"))
    }

    @Test
    fun versionComparatorStripsFlavorSuffixesWhilePreservingPrereleases() {
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = false),
            VersionComparator.parse("0.2.0-github"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = false),
            VersionComparator.parse("0.2.0-github-debug"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = false),
            VersionComparator.parse("v0.2.0-OFFLINE-DEBUG"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = true),
            VersionComparator.parse("0.2.0-beta1"),
        )
        assertEquals(
            VersionComparator.SemVer(0, 2, 0, isPrerelease = true),
            VersionComparator.parse("0.2.0-beta.1-github"),
        )
        assertFalse(VersionComparator.isNewer("v0.2.0", "0.2.0-github"))
        assertFalse(VersionComparator.isNewer("v0.2.0", "0.2.0-github-debug"))
        assertTrue(VersionComparator.isNewer("v0.2.1", "0.2.0-github"))
        assertTrue(VersionComparator.isNewer("v0.2.0", "0.2.0-beta1"))
    }

    @Test
    fun scaleModeFromIdResolvesFitAndFillWithFitFallback() {
        assertEquals(ScaleMode.FIT, ScaleMode.fromId(null))
        assertEquals(ScaleMode.FIT, ScaleMode.fromId(""))
        assertEquals(ScaleMode.FIT, ScaleMode.fromId("unknown"))
        assertEquals(ScaleMode.FIT, ScaleMode.fromId("fit"))
        assertEquals(ScaleMode.FILL, ScaleMode.fromId("fill"))
    }

    @Test
    fun printJobCalculatorEvaluatesPdfOneUpTwoUpOddPagesCustomRangesAndNonPdf() {
        // 1-Up PDF, all 5 pages, 1 copy
        val oneUpSingleCopy = PrintJobCalculator.evaluate(
            rawPageCount = 5,
            isPdf = true,
            options = PrintOptions(copies = 1, layoutMode = LayoutMode.SINGLE),
        ) as PageSelectionSummary.Valid
        assertEquals(listOf(0, 1, 2, 3, 4), oneUpSingleCopy.selectedPages)
        assertEquals(5, oneUpSingleCopy.selectedPageCount)
        assertEquals(5, oneUpSingleCopy.sheetsPerCopy)
        assertEquals(1, oneUpSingleCopy.copies)
        assertEquals(5, oneUpSingleCopy.totalSheets)
        assertFalse(oneUpSingleCopy.useTwoUp)
        assertEquals("พิมพ์เลย • 5 หน้า", PrintJobCalculator.printButtonLabel(oneUpSingleCopy, isPdf = true))
        assertEquals(
            "เพิ่มเข้าคิว • 5 หน้า",
            PrintJobCalculator.printButtonLabel(oneUpSingleCopy, isPdf = true, isRunningOtherJob = true),
        )

        // 1-Up PDF, all 5 pages, 3 copies
        val oneUpMultiCopy = PrintJobCalculator.evaluate(
            rawPageCount = 5,
            isPdf = true,
            options = PrintOptions(copies = 3, layoutMode = LayoutMode.SINGLE),
        ) as PageSelectionSummary.Valid
        assertEquals(15, oneUpMultiCopy.totalSheets)
        assertEquals(
            "พิมพ์เลย • 15 แผ่น (5 หน้า × 3 ชุด)",
            PrintJobCalculator.printButtonLabel(oneUpMultiCopy, isPdf = true),
        )

        // 2-Up PDF, odd 5 pages -> 3 sheets, 1 copy
        val twoUpOdd = PrintJobCalculator.evaluate(
            rawPageCount = 5,
            isPdf = true,
            options = PrintOptions(copies = 1, layoutMode = LayoutMode.TWO_UP),
        ) as PageSelectionSummary.Valid
        assertEquals(5, twoUpOdd.selectedPageCount)
        assertEquals(3, twoUpOdd.sheetsPerCopy)
        assertEquals(3, twoUpOdd.totalSheets)
        assertTrue(twoUpOdd.useTwoUp)
        assertEquals(
            "พิมพ์เลย • 3 แผ่น (5 หน้า)",
            PrintJobCalculator.printButtonLabel(twoUpOdd, isPdf = true),
        )

        // 2-Up PDF, custom range "1-3, 5" (4 pages -> 2 sheets), 2 copies -> 4 total sheets
        val twoUpCustomMultiCopy = PrintJobCalculator.evaluate(
            rawPageCount = 6,
            isPdf = true,
            options = PrintOptions(pageRange = "1-3, 5", copies = 2, layoutMode = LayoutMode.TWO_UP),
        ) as PageSelectionSummary.Valid
        assertEquals(listOf(0, 1, 2, 4), twoUpCustomMultiCopy.selectedPages)
        assertEquals(4, twoUpCustomMultiCopy.selectedPageCount)
        assertEquals(2, twoUpCustomMultiCopy.sheetsPerCopy)
        assertEquals(2, twoUpCustomMultiCopy.copies)
        assertEquals(4, twoUpCustomMultiCopy.totalSheets)
        assertTrue(twoUpCustomMultiCopy.useTwoUp)
        assertEquals(
            "พิมพ์เลย • 4 แผ่น (2 แผ่น × 2 ชุด)",
            PrintJobCalculator.printButtonLabel(twoUpCustomMultiCopy, isPdf = true),
        )
        assertEquals(
            "เพิ่มเข้าคิว • 4 แผ่น (2 แผ่น × 2 ชุด)",
            PrintJobCalculator.printButtonLabel(twoUpCustomMultiCopy, isPdf = true, isRunningOtherJob = true),
        )

        // 2-Up option on a 1-page PDF keeps useTwoUp = false
        val twoUpSinglePagePdf = PrintJobCalculator.evaluate(
            rawPageCount = 1,
            isPdf = true,
            options = PrintOptions(layoutMode = LayoutMode.TWO_UP),
        ) as PageSelectionSummary.Valid
        assertFalse(twoUpSinglePagePdf.useTwoUp)
        assertEquals(1, twoUpSinglePagePdf.sheetsPerCopy)
        assertEquals("พิมพ์เลย • 1 หน้า", PrintJobCalculator.printButtonLabel(twoUpSinglePagePdf, isPdf = true))

        // Non-PDF (image / ID card / test page) ignores pageRange and layoutMode
        val imageSingle = PrintJobCalculator.evaluate(
            rawPageCount = 1,
            isPdf = false,
            options = PrintOptions(pageRange = "invalid-ignored", copies = 1, layoutMode = LayoutMode.TWO_UP),
        ) as PageSelectionSummary.Valid
        assertEquals(listOf(0), imageSingle.selectedPages)
        assertEquals(1, imageSingle.sheetsPerCopy)
        assertEquals(1, imageSingle.totalSheets)
        assertFalse(imageSingle.useTwoUp)
        assertEquals("พิมพ์เลย • 1 แผ่น", PrintJobCalculator.printButtonLabel(imageSingle, isPdf = false))

        val imageMultiCopy = PrintJobCalculator.evaluate(
            rawPageCount = 1,
            isPdf = false,
            options = PrintOptions(copies = 4),
        ) as PageSelectionSummary.Valid
        assertEquals(4, imageMultiCopy.totalSheets)
        assertEquals(
            "พิมพ์เลย • 4 แผ่น (4 ชุด)",
            PrintJobCalculator.printButtonLabel(imageMultiCopy, isPdf = false),
        )
        assertEquals(
            "เพิ่มเข้าคิว • 4 แผ่น (4 ชุด)",
            PrintJobCalculator.printButtonLabel(imageMultiCopy, isPdf = false, isRunningOtherJob = true),
        )

        // Copies clamping (0 -> 1, 200 -> 99)
        val clampedLow = PrintJobCalculator.evaluate(1, isPdf = false, options = PrintOptions(copies = 0)) as PageSelectionSummary.Valid
        val clampedHigh = PrintJobCalculator.evaluate(1, isPdf = false, options = PrintOptions(copies = 200)) as PageSelectionSummary.Valid
        assertEquals(1, clampedLow.copies)
        assertEquals(99, clampedHigh.copies)
    }

    @Test
    fun printJobCalculatorRejectsInvalidAndOutOfRangePageRanges() {
        val syntaxErr = PrintJobCalculator.evaluate(
            rawPageCount = 5,
            isPdf = true,
            options = PrintOptions(pageRange = "1-abc"),
        )
        assertTrue(syntaxErr is PageSelectionSummary.Invalid)
        assertEquals("ช่วงหน้าไม่ถูกต้อง — แตะแก้ไข", PrintJobCalculator.printButtonLabel(syntaxErr, isPdf = true))

        val zeroErr = PrintJobCalculator.evaluate(
            rawPageCount = 5,
            isPdf = true,
            options = PrintOptions(pageRange = "0-2"),
        )
        assertTrue(zeroErr is PageSelectionSummary.Invalid)

        val outOfRange = PrintJobCalculator.evaluate(
            rawPageCount = 5,
            isPdf = true,
            options = PrintOptions(pageRange = "9-12"),
        )
        assertTrue(outOfRange is PageSelectionSummary.Invalid)
        assertEquals(
            "ไม่พบหน้าที่อยู่ในช่วง 1–5",
            (outOfRange as PageSelectionSummary.Invalid).errorMessage,
        )

        val commaOnly = PrintJobCalculator.evaluate(
            rawPageCount = 3,
            isPdf = true,
            options = PrintOptions(pageRange = " , "),
        )
        assertTrue(commaOnly is PageSelectionSummary.Invalid)
        assertEquals(
            "ไม่พบหน้าที่อยู่ในช่วง 1–3",
            (commaOnly as PageSelectionSummary.Invalid).errorMessage,
        )
    }

    @Test
    fun printJobCalculatorOneLineSummaryAndResolvePrintMode() {
        assertEquals(
            "A4 · สี · 600dpi · 1 ชุด · ทุกหน้า",
            PrintJobCalculator.oneLineSummary(PrintOptions(), isPdf = true),
        )
        assertEquals(
            "A4 · สี · 600dpi · 1 ชุด · ทุกหน้า",
            PrintJobCalculator.oneLineSummary(PrintOptions(pageRange = "ALL"), isPdf = true),
        )
        assertEquals(
            "A4 · สี · 600dpi · 1 ชุด · ทุกหน้า",
            PrintJobCalculator.oneLineSummary(PrintOptions(pageRange = "ทั้งหมด"), isPdf = true),
        )
        assertEquals(
            "Letter · ขาวดำ · 300dpi · 2 ชุด · 2 หน้า/แผ่น · หน้า 1-3 · พิมพ์เงียบ",
            PrintJobCalculator.oneLineSummary(
                PrintOptions(
                    paperSize = PaperSize.LETTER,
                    printMode = PrintMode.FAST_300_MONO,
                    copies = 2,
                    pageRange = "1-3",
                    quietMode = true,
                    layoutMode = LayoutMode.TWO_UP,
                ),
                isPdf = true,
            ),
        )
        assertEquals(
            "4×6\" · สี · 600dpi · 1 ชุด · เต็มแผ่น · พิมพ์เงียบ",
            PrintJobCalculator.oneLineSummary(
                PrintOptions(
                    paperSize = PaperSize.PHOTO_4X6,
                    printMode = PrintMode.STANDARD_600_COLOR,
                    scaleMode = ScaleMode.FILL,
                    quietMode = true,
                ),
                isPdf = false,
            ),
        )
        assertEquals(
            "A4 · สี · 600dpi · 1 ชุด · ทุกหน้า · พิมพ์ย้อนกลับ",
            PrintJobCalculator.oneLineSummary(PrintOptions(reverseOrder = true), isPdf = true),
        )
        assertEquals(
            "A4 · ขาวดำ · 600dpi · 1 ชุด",
            PrintJobCalculator.oneLineSummary(
                PrintOptions(
                    printMode = PrintMode.STANDARD_600_MONO,
                    scaleMode = ScaleMode.FIT,
                    reverseOrder = true,
                ),
                isPdf = false,
            ),
        )

        assertEquals(PrintMode.STANDARD_600_COLOR, PrintJobCalculator.resolvePrintMode(isColor = true, dpi = 600))
        assertEquals(PrintMode.FAST_300_COLOR, PrintJobCalculator.resolvePrintMode(isColor = true, dpi = 300))
        assertEquals(PrintMode.STANDARD_600_MONO, PrintJobCalculator.resolvePrintMode(isColor = false, dpi = 600))
        assertEquals(PrintMode.FAST_300_MONO, PrintJobCalculator.resolvePrintMode(isColor = false, dpi = 300))
    }

    @Test
    fun inkTelemetryFormatterMapsChannelsPercentagesAndStatuses() {
        assertTrue(InkTelemetryFormatter.toBars(emptyMap()).isEmpty())

        val pctBars = InkTelemetryFormatter.toBars(
            linkedMapOf(
                "BK" to "0%",
                "PGBK" to "10%",
                "C" to "15%",
                "M" to "16%",
                "Y" to "40%",
                "CL" to "100%",
            ),
        )
        assertEquals(6, pctBars.size)
        assertEquals(InkChannelBarInfo("BK", "ดำ (BK)", "0%", 0.0f, InkVisualLevel.OUT), pctBars[0])
        assertEquals(InkChannelBarInfo("PGBK", "ดำใหญ่ (PGBK)", "10%", 0.10f, InkVisualLevel.LOW), pctBars[1])
        assertEquals(InkChannelBarInfo("C", "ฟ้า (C)", "15%", 0.15f, InkVisualLevel.LOW), pctBars[2])
        assertEquals(InkChannelBarInfo("M", "ชมพู (M)", "16%", 0.16f, InkVisualLevel.PERCENTAGE), pctBars[3])
        assertEquals(InkChannelBarInfo("Y", "เหลือง (Y)", "40%", 0.40f, InkVisualLevel.PERCENTAGE), pctBars[4])
        assertEquals(InkChannelBarInfo("CL", "สีรวม (CL)", "100%", 1.0f, InkVisualLevel.PERCENTAGE), pctBars[5])

        val tokenBars = InkTelemetryFormatter.toBars(
            linkedMapOf(
                "BK" to "ปกติ",
                "C" to "ใกล้หมด",
                "M" to "หมด",
                "Y" to "ไม่พบตลับ",
                "CL" to "ไม่ทราบระดับ (UK)",
                "GY" to "ค่าอื่นๆ",
            ),
        )
        assertEquals(6, tokenBars.size)
        assertEquals(InkChannelBarInfo("BK", "ดำ (BK)", "ปกติ", 1.0f, InkVisualLevel.NORMAL), tokenBars[0])
        assertEquals(InkChannelBarInfo("C", "ฟ้า (C)", "ใกล้หมด", 0.20f, InkVisualLevel.LOW), tokenBars[1])
        assertEquals(InkChannelBarInfo("M", "ชมพู (M)", "หมด", 0.04f, InkVisualLevel.OUT), tokenBars[2])
        assertEquals(InkChannelBarInfo("Y", "เหลือง (Y)", "ไม่พบตลับ", 0.0f, InkVisualLevel.MISSING), tokenBars[3])
        assertEquals(InkChannelBarInfo("CL", "สีรวม (CL)", "ไม่ทราบระดับ (UK)", 0.50f, InkVisualLevel.UNKNOWN), tokenBars[4])
        assertEquals(InkChannelBarInfo("GY", "GY", "ค่าอื่นๆ", 0.50f, InkVisualLevel.UNKNOWN), tokenBars[5])
    }

    @Test
    fun printJobCalculatorPreviewRegenAndCurrentPageRangeSpec() {
        val base = PrintOptions(
            paperSize = PaperSize.A4,
            printMode = PrintMode.STANDARD_600_COLOR,
            copies = 1,
            pageRange = "",
            scaleMode = ScaleMode.FIT,
            rotationDegrees = 0,
            safeBottomMargin = true,
            quietMode = false,
            layoutMode = LayoutMode.SINGLE,
        )

        // Changing copies, quietMode, reverseOrder, or color/DPI printMode should NOT re-render preview bitmap
        assertFalse(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(copies = 5)))
        assertFalse(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(quietMode = true)))
        assertFalse(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(reverseOrder = true)))
        assertFalse(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(printMode = PrintMode.FAST_300_MONO)))

        // Changing geometry/layout/range MUST re-render preview bitmap
        assertTrue(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(paperSize = PaperSize.LETTER)))
        assertTrue(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(scaleMode = ScaleMode.FILL)))
        assertTrue(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(rotationDegrees = 90)))
        assertTrue(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(safeBottomMargin = false)))
        assertTrue(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(layoutMode = LayoutMode.TWO_UP)))
        assertTrue(PrintJobCalculator.requiresPreviewBitmapRegen(base, base.copy(pageRange = "1-2")))

        // 1-Up currentPageRangeSpec
        assertEquals("1", PrintJobCalculator.currentPageRangeSpec(rawPageCount = 5, previewPageIndex = 0, options = base))
        assertEquals("3", PrintJobCalculator.currentPageRangeSpec(rawPageCount = 5, previewPageIndex = 2, options = base))
        assertEquals("5", PrintJobCalculator.currentPageRangeSpec(rawPageCount = 5, previewPageIndex = 99, options = base))

        // 2-Up contiguous sheets (5 pages -> sheets [1-2], [3-4], [5])
        val twoUp = base.copy(layoutMode = LayoutMode.TWO_UP)
        assertEquals("1-2", PrintJobCalculator.currentPageRangeSpec(rawPageCount = 5, previewPageIndex = 0, options = twoUp))
        assertEquals("3-4", PrintJobCalculator.currentPageRangeSpec(rawPageCount = 5, previewPageIndex = 1, options = twoUp))
        assertEquals("5", PrintJobCalculator.currentPageRangeSpec(rawPageCount = 5, previewPageIndex = 2, options = twoUp))

        // 2-Up with non-contiguous custom range "1, 5"
        val twoUpSparse = twoUp.copy(pageRange = "1, 5")
        assertEquals("1, 5", PrintJobCalculator.currentPageRangeSpec(rawPageCount = 6, previewPageIndex = 0, options = twoUpSparse))
    }
}
