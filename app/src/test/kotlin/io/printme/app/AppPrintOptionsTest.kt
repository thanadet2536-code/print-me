// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import io.printme.app.prefs.MaintenanceRecord
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.service.ActivePrintJobState
import io.printme.app.service.QueuedJobSummary
import io.printme.app.update.ReleaseInfo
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
            tagName = "v0.2.0",
            title = "PrintMe 0.2.0",
            notes = "Phase 2",
            apkUrl = "https://example.com/app.apk",
            apkName = "print-me-0.2.0-github-release.apk",
            sha256Url = "https://example.com/SHA256SUMS.txt",
            htmlUrl = "https://example.com/releases/v0.2.0",
            apkSizeBytes = 12_345_678L,
            publishedAt = "2026-12-06T12:00:00Z",
        )
        assertEquals(12_345_678L, rel.apkSizeBytes)
        assertEquals("2026-12-06T12:00:00Z", rel.publishedAt)
    }
}
