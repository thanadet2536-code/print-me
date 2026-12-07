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
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.MaintenanceAction
import io.printme.canonbjl.MaintenanceProtocol
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintOptions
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
    }

    @Test
    fun g2000AndMp287DefaultSafeMarginSettings() {
        assertTrue(CanonModelProfile.G2000_G2010.defaultSafeBottomMargin)
        assertEquals(false, CanonModelProfile.MP287.defaultSafeBottomMargin)
    }

    @Test
    fun layoutModeFromIdAndDefaults() {
        assertEquals(LayoutMode.SINGLE, LayoutMode.fromId(null))
        assertEquals(LayoutMode.SINGLE, LayoutMode.fromId("unknown"))
        assertEquals(LayoutMode.SINGLE, LayoutMode.fromId("single"))
        assertEquals(LayoutMode.TWO_UP, LayoutMode.fromId("two_up"))

        val defaultOptions = PrintOptions()
        assertFalse(defaultOptions.quietMode)
        assertEquals(LayoutMode.SINGLE, defaultOptions.layoutMode)

        val quietTwoUp = PrintOptions(quietMode = true, layoutMode = LayoutMode.TWO_UP)
        assertTrue(quietTwoUp.quietMode)
        assertEquals(LayoutMode.TWO_UP, quietTwoUp.layoutMode)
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
        )
        assertEquals("job-99", persisted.jobId)
        assertEquals(target, persisted.target)

        val execResult = MaintenanceExecutionResult(lastStatus = null, verifiedByPrinter = false)
        assertNull(execResult.lastStatus)
        assertFalse(execResult.verifiedByPrinter)

        val spoolEx: IOException = SpoolException("spool failed")
        assertEquals("spool failed", spoolEx.message)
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
