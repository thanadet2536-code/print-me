// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import io.printme.app.prefs.MaintenanceRecord
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.service.ActivePrintJobState
import io.printme.app.service.PersistedJobRecord
import io.printme.app.service.QueuedJobSummary
import io.printme.app.service.SpoolException
import io.printme.app.update.AppUpdater
import io.printme.app.update.ReleaseInfo
import io.printme.app.usb.MaintenanceExecutionResult
import io.printme.app.usb.PrinterTargetIdentity
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.InkTelemetryFormatter
import io.printme.canonbjl.InkVisualLevel
import io.printme.canonbjl.IvecStatusParser
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.MaintenanceAction
import io.printme.canonbjl.MaintenanceProtocol
import io.printme.canonbjl.PageSelectionSummary
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintJobCalculator
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.PrinterProtocolFamily
import io.printme.canonbjl.ScaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AppPrintOptionsTest {

    @Test
    fun safeBottomMarginShrinksBottomPrintableAreaOnA4() {
        val full = PrintOptions(paperSize = PaperSize.A4, safeBottomMargin = false).contentBoxPx(600)
        val safe = PrintOptions(paperSize = PaperSize.A4, safeBottomMargin = true).contentBoxPx(600)
        assertEquals(0, full.left)
        assertEquals(0, full.top)
        assertTrue("Safe bottom box must be shorter than full area to avoid ~15.5mm G2010 dead zone", safe.top + safe.height < full.height)

        val hpBox = PrintOptions(paperSize = PaperSize.A4, safeBottomMargin = false).contentBoxPx(600, 4768, 6824)
        assertEquals(4768, hpBox.width)
        assertEquals(6824, hpBox.height)
    }

    @Test
    fun g2000Mp287AndHpM12aDefaultProfileCapabilities() {
        assertTrue(CanonModelProfile.G2000_G2010.defaultSafeBottomMargin)
        assertTrue(CanonModelProfile.G2000_G2010.defaultReverseOrder)
        assertEquals(false, CanonModelProfile.MP287.defaultSafeBottomMargin)
        assertFalse(CanonModelProfile.MP287.defaultReverseOrder)

        val hp = CanonModelProfile.HP_LASERJET_PRO_M12A
        assertEquals(PrinterProtocolFamily.HP_ZJSTREAM_Z2, hp.protocolFamily)
        assertFalse(hp.supportsColor)
        assertFalse(hp.supportsQuietMode)
        assertFalse(hp.defaultSafeBottomMargin)
        assertFalse(hp.defaultReverseOrder)

        val epson = CanonModelProfile.EPSON_ECOTANK_L3210
        assertEquals(PrinterProtocolFamily.EPSON_ESCPR, epson.protocolFamily)
        assertTrue(epson.supportsColor)
        assertTrue(epson.supportsQuietMode)
        assertFalse(epson.defaultSafeBottomMargin)
        assertFalse(epson.defaultReverseOrder)

        val fujiXerox = CanonModelProfile.FUJI_XEROX_P115B
        assertEquals(PrinterProtocolFamily.BROTHER_BRLASER, fujiXerox.protocolFamily)
        assertFalse(fujiXerox.supportsColor)
        assertFalse(fujiXerox.supportsQuietMode)
        assertFalse(fujiXerox.defaultSafeBottomMargin)

        val brotherLaser = CanonModelProfile.BROTHER_LASER
        assertEquals(PrinterProtocolFamily.BROTHER_BRLASER, brotherLaser.protocolFamily)
        assertFalse(brotherLaser.supportsColor)
        assertFalse(brotherLaser.supportsQuietMode)
        assertFalse(brotherLaser.defaultSafeBottomMargin)
        assertFalse(brotherLaser.defaultReverseOrder)

        val hp107a = CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL
        assertEquals(PrinterProtocolFamily.SAMSUNG_QPDL, hp107a.protocolFamily)
        assertFalse(hp107a.supportsColor)
        assertFalse(hp107a.supportsQuietMode)
        assertFalse(hp107a.defaultSafeBottomMargin)

        val pcl5e = CanonModelProfile.PCL5E_LASER
        assertEquals(PrinterProtocolFamily.GENERIC_PCL5E, pcl5e.protocolFamily)
        assertFalse(pcl5e.supportsColor)
        assertFalse(pcl5e.supportsQuietMode)
        assertFalse(pcl5e.defaultSafeBottomMargin)

        val g3020 = CanonModelProfile.CANON_PIXMA_G3020_NCCE
        assertEquals(PrinterProtocolFamily.CANON_IVEC_PWG, g3020.protocolFamily)
        assertTrue(g3020.supportsColor)
        assertFalse(g3020.supportsQuietMode)
        assertFalse(g3020.defaultSafeBottomMargin)
        assertFalse(g3020.defaultReverseOrder)

        val t500w = CanonModelProfile.BROTHER_INKTANK_T500W
        assertEquals(PrinterProtocolFamily.BROTHER_INKTANK_BRJPC, t500w.protocolFamily)
        assertTrue(t500w.supportsColor)
        assertFalse(t500w.supportsQuietMode)
        assertFalse(t500w.defaultSafeBottomMargin)

        val t420w = CanonModelProfile.BROTHER_INKTANK_T420W
        assertEquals(PrinterProtocolFamily.BROTHER_INKTANK_PWG, t420w.protocolFamily)
        assertTrue(t420w.supportsColor)
        assertFalse(t420w.supportsQuietMode)
        assertFalse(t420w.defaultSafeBottomMargin)

        val capt = CanonModelProfile.CANON_LBP2900_CAPT
        assertEquals(PrinterProtocolFamily.CANON_CAPT, capt.protocolFamily)
        assertFalse(capt.supportsColor)
        assertFalse(capt.supportsQuietMode)
        assertFalse(capt.defaultSafeBottomMargin)
        assertFalse(capt.defaultReverseOrder)

        val hp315 = CanonModelProfile.HP_INK_TANK_315
        assertEquals(PrinterProtocolFamily.HP_PCL3GUI2, hp315.protocolFamily)
        assertTrue(hp315.supportsColor)
        assertFalse(hp315.supportsQuietMode)
        assertTrue(hp315.defaultSafeBottomMargin)
        assertFalse(hp315.defaultReverseOrder)

        val tonerBars = InkTelemetryFormatter.toBars(mapOf("TONER" to "ใกล้หมด"))
        assertEquals(1, tonerBars.size)
        assertEquals("โทนเนอร์ดำ (Toner)", tonerBars[0].labelThai)
        assertEquals(InkVisualLevel.LOW, tonerBars[0].visualLevel)
    }

    @Test
    fun layoutModeAndScaleModeFromIdAndDefaults() {
        assertEquals(LayoutMode.SINGLE, LayoutMode.fromId(null))
        assertEquals(LayoutMode.SINGLE, LayoutMode.fromId("unknown"))
        assertEquals(LayoutMode.SINGLE, LayoutMode.fromId("single"))
        assertEquals(LayoutMode.TWO_UP, LayoutMode.fromId("two_up"))

        assertEquals(ScaleMode.FIT, ScaleMode.fromId(null))
        assertEquals(ScaleMode.FIT, ScaleMode.fromId("unknown"))
        assertEquals(ScaleMode.FIT, ScaleMode.fromId("fit"))
        assertEquals(ScaleMode.FILL, ScaleMode.fromId("fill"))

        val defaultOptions = PrintOptions()
        assertFalse(defaultOptions.quietMode)
        assertFalse(defaultOptions.reverseOrder)
        assertEquals(LayoutMode.SINGLE, defaultOptions.layoutMode)
        assertEquals(ScaleMode.FIT, defaultOptions.scaleMode)

        val quietTwoUp = PrintOptions(
            quietMode = true,
            layoutMode = LayoutMode.TWO_UP,
            scaleMode = ScaleMode.FILL,
            reverseOrder = true,
        )
        assertTrue(quietTwoUp.quietMode)
        assertTrue(quietTwoUp.reverseOrder)
        assertEquals(LayoutMode.TWO_UP, quietTwoUp.layoutMode)
        assertEquals(ScaleMode.FILL, quietTwoUp.scaleMode)
    }

    @Test
    fun historyRecordsAndQueueModelsHoldExpectedFields() {
        val maint = MaintenanceRecord(
            timestampMs = 1700000000000L,
            printerName = "Canon G2010",
            actionId = MaintenanceAction.CLEAN_DEEP.id,
            actionTitle = MaintenanceAction.CLEAN_DEEP.displayName,
            protocolUsed = MaintenanceProtocol.IVEC_XML.displayName,
            success = true,
        )
        assertEquals("clean_deep", maint.actionId)
        assertTrue(maint.success)
        assertTrue(maint.verified)

        val unverifiedMaint = maint.copy(verified = false)
        assertFalse(unverifiedMaint.verified)

        val print = PrintHistoryRecord(
            timestampMs = 1700000100000L,
            title = "contract.pdf",
            printerName = "Canon MP287",
            pagesInfo = "A4 • 2 แผ่น",
            success = true,
        )
        assertEquals("contract.pdf", print.title)
        assertEquals("A4 • 2 แผ่น", print.pagesInfo)

        val queued = QueuedJobSummary(
            jobId = "job-1",
            title = "invoice.pdf",
            subtitle = "A4 • 600 DPI",
            isMaintenance = false,
        )
        val jobState = ActivePrintJobState(
            isRunning = true,
            activeJobId = "job-0",
            queuedJobs = listOf(queued),
            wakeLockHeld = true,
        )
        assertTrue(jobState.isRunning)
        assertTrue(jobState.wakeLockHeld)
        assertFalse(jobState.isMaintenanceJob)
        assertEquals(1, jobState.queuedJobs.size)
        assertNull(jobState.latestStatus)

        val rel = ReleaseInfo(
            tagName = "v0.2.1",
            title = "PrintMe 0.2.1",
            notes = "Audit Hardening",
            apkUrl = "https://example.com/print-me-v0.2.1-github.apk",
            apkName = "print-me-v0.2.1-github.apk",
            sha256Url = "https://example.com/SHA256SUMS.txt",
            htmlUrl = "https://example.com/releases/v0.2.1",
            apkSizeBytes = 12_345_678L,
            publishedAt = "2026-12-06T12:00:00Z",
        )
        assertEquals(12_345_678L, rel.apkSizeBytes)
        assertEquals("2026-12-06T12:00:00Z", rel.publishedAt)
    }

    @Test
    fun targetIdentityPersistenceAndExecutionModelsHoldExpectedFields() {
        val target = PrinterTargetIdentity(
            vendorId = 0x04A9,
            productId = 0x183A,
            serial = "ABC12345",
            lastDeviceName = "/dev/bus/usb/001/002",
        )
        assertEquals(0x04A9, target.vendorId)
        assertEquals(0x183A, target.productId)
        assertEquals("ABC12345", target.serial)
        assertEquals("/dev/bus/usb/001/002", target.lastDeviceName)

        val persisted = PersistedJobRecord(
            jobId = "job-99",
            jobKind = "print",
            target = target,
            profileId = CanonModelProfile.G2000_G2010.id,
            sourceType = "pdf",
            sourceUri = "file:///data/user/0/io.printme.app/no_backup/spool/pdf_1.pdf",
            sourceName = "doc.pdf",
            reverseOrder = true,
        )
        assertEquals("job-99", persisted.jobId)
        assertEquals(target, persisted.target)
        assertTrue(persisted.reverseOrder)

        val execResult = MaintenanceExecutionResult(lastStatus = null, verifiedByPrinter = false)
        assertNull(execResult.lastStatus)
        assertFalse(execResult.verifiedByPrinter)

        val spoolEx: IOException = SpoolException("spool failed")
        assertEquals("spool failed", spoolEx.message)
    }

    @Test
    fun printJobCalculatorAndInkTelemetryIntegrationForAppFlows() {
        assertEquals(listOf(AppTab.PRINT, AppTab.MAINTENANCE, AppTab.SETTINGS), AppTab.entries)
        assertTrue(AppScreen.entries.contains(AppScreen.PRINTER_SELECT))
        assertTrue(AppScreen.entries.contains(AppScreen.ID_CARD))

        // PDF 2-Up odd pages + custom range + multi-copy
        val opts = PrintOptions(
            paperSize = PaperSize.A4,
            printMode = PrintJobCalculator.resolvePrintMode(isColor = false, dpi = 300),
            copies = 2,
            pageRange = "1, 3-5",
            layoutMode = LayoutMode.TWO_UP,
            quietMode = true,
        )
        assertEquals(PrintMode.FAST_300_MONO, opts.printMode)
        assertEquals(
            "A4 · ขาวดำ · 300dpi · 2 ชุด · 2 หน้า/แผ่น · หน้า 1, 3-5 · พิมพ์เงียบ",
            PrintJobCalculator.oneLineSummary(opts, isPdf = true),
        )
        val summary = PrintJobCalculator.evaluate(rawPageCount = 5, isPdf = true, options = opts) as PageSelectionSummary.Valid
        assertEquals(listOf(0, 2, 3, 4), summary.selectedPages)
        assertEquals(4, summary.selectedPageCount)
        assertEquals(2, summary.sheetsPerCopy)
        assertEquals(4, summary.totalSheets)
        assertEquals("พิมพ์เลย • 4 แผ่น (2 แผ่น × 2 ชุด)", PrintJobCalculator.printButtonLabel(summary, isPdf = true))

        // Invalid range
        val invalid = PrintJobCalculator.evaluate(rawPageCount = 3, isPdf = true, options = opts.copy(pageRange = "5-8"))
        assertTrue(invalid is PageSelectionSummary.Invalid)
        assertEquals("ช่วงหน้าไม่ถูกต้อง — แตะแก้ไข", PrintJobCalculator.printButtonLabel(invalid, isPdf = true))

        // Non-PDF 4x6 photo fill
        val photoOpts = PrintOptions(
            paperSize = PaperSize.PHOTO_4X6,
            printMode = PrintJobCalculator.resolvePrintMode(isColor = true, dpi = 600),
            copies = 1,
            scaleMode = ScaleMode.FILL,
        )
        assertEquals("4×6\" · สี · 600dpi · 1 ชุด · เต็มแผ่น", PrintJobCalculator.oneLineSummary(photoOpts, isPdf = false))
        val photoSummary = PrintJobCalculator.evaluate(rawPageCount = 1, isPdf = false, options = photoOpts)
        assertEquals("เพิ่มเข้าคิว • 1 แผ่น", PrintJobCalculator.printButtonLabel(photoSummary, isPdf = false, isRunningOtherJob = true))

        // End-to-end IVEC XML -> InkTelemetryFormatter.toBars
        val xml = """<cmd><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set><ivec:response>OK</ivec:response><ivec:state>Idle</ivec:state><ivec:response_detail>CIR:CL=040,BK=UK;CTK:CL,LOW,/,BK,SETZ;</ivec:response_detail></ivec:param_set></ivec:contents></cmd>"""
        val parsedStatus = IvecStatusParser.parse(xml)!!
        val bars = InkTelemetryFormatter.toBars(parsedStatus.inkStatuses)
        assertEquals(2, bars.size)
        val cl = bars.first { it.channelCode == "CL" }
        val bk = bars.first { it.channelCode == "BK" }
        assertEquals("สีรวม (CL)", cl.labelThai)
        assertEquals("40%", cl.statusText)
        assertEquals(0.40f, cl.fillFraction, 0.001f)
        assertEquals(InkVisualLevel.PERCENTAGE, cl.visualLevel)
        assertEquals("ดำ (BK)", bk.labelThai)
        assertEquals("ไม่ทราบระดับ (UK)", bk.statusText)
        assertEquals(0.50f, bk.fillFraction, 0.001f)
        assertEquals(InkVisualLevel.UNKNOWN, bk.visualLevel)
    }

    @Test
    fun updaterFlavorSupportAndStrictGithubAssetSelection() {
        assertEquals(BuildConfig.SELF_UPDATE_ENABLED, AppUpdater.isSupported)

        val strictRegex = Regex(
            "^print-me-v[0-9]+\\.[0-9]+\\.[0-9]+(?:-[0-9A-Za-z.]+)?-github\\.apk$",
            RegexOption.IGNORE_CASE,
        )
        fun isStrictGithubReleaseAsset(name: String): Boolean {
            val trimmed = name.trim()
            if (!strictRegex.matches(trimmed)) return false
            val lower = trimmed.lowercase()
            return !lower.contains("-debug") &&
                !lower.contains("-unsigned") &&
                !lower.contains("-offline")
        }

        val validAssets = listOf(
            "print-me-v0.2.1-github.apk",
            "print-me-v1.0.0-rc.1-github.apk",
            "Print-Me-v0.2.1-github.apk",
        )
        val invalidAssets = listOf(
            "print-me-v0.2.1-github-debug.apk",
            "print-me-v0.2.1-github-unsigned.apk",
            "print-me-v0.2.1-offline.apk",
            "print-me-v0.2.1-debug-github.apk",
            "print-me-v0.2.1-unsigned-github.apk",
            "print-me-v0.2.1-offline-github.apk",
            "app-github-release.apk",
            "print-me-0.2.1-github.apk",
            "print-me-v0.2.1-github.apk.sha256",
        )

        for (name in validAssets) {
            assertTrue("Expected valid GitHub release APK name: $name", isStrictGithubReleaseAsset(name))
        }
        for (name in invalidAssets) {
            assertFalse("Expected rejected APK name: $name", isStrictGithubReleaseAsset(name))
        }

        if (AppUpdater.isSupported) {
            val method = AppUpdater::class.java.getMethod("isEligibleGithubReleaseApkName", String::class.java)
            val regexField = AppUpdater::class.java.getMethod("getGITHUB_APK_ASSET_REGEX")
            val actualRegex = regexField.invoke(AppUpdater) as Regex
            assertEquals(strictRegex.pattern, actualRegex.pattern)
            for (name in validAssets) {
                assertTrue("AppUpdater rejected valid asset: $name", method.invoke(AppUpdater, name) as Boolean)
            }
            for (name in invalidAssets) {
                assertFalse("AppUpdater accepted invalid asset: $name", method.invoke(AppUpdater, name) as Boolean)
            }
        }
    }
}
