// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.printme.app.printservice.PrintOptionsActivity
import io.printme.app.ui.PrintMeCameraFileProvider
import org.junit.Rule
import org.junit.Test

class PrintMeUiTest {
    @get:Rule
    val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun testPageRendersAndPrinterSelectionReturnsToPreview() {
        ui.onNodeWithText("พิมพ์ PDF").assertIsDisplayed()
        ui.onNodeWithText("พิมพ์รูปภาพ").assertIsDisplayed()
        ui.onNodeWithText("พิมพ์หน้าทดสอบ").performScrollTo().performClick()
        ui.onNodeWithText("ตัวอย่างก่อนพิมพ์").assertIsDisplayed()
        ui.waitUntil(timeoutMillis = 20_000) {
            ui.onAllNodesWithContentDescription("ตัวอย่างก่อนพิมพ์").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("ตั้งค่าการพิมพ์").performClick()
        ui.onNodeWithText("กระดาษ").assertIsDisplayed()
        ui.onNodeWithText("ปิด").performClick()

        ui.onNodeWithText("เชื่อมต่อเครื่องพิมพ์").performClick()
        ui.onNodeWithText("ยังไม่พบเครื่องพิมพ์").assertIsDisplayed()
        ui.onNodeWithText("Wi-Fi").performClick()
        ui.onNodeWithText("เปิดตั้งค่าการพิมพ์ของ Android").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("กลับ").performClick()
        ui.onNodeWithText("ตัวอย่างก่อนพิมพ์").assertIsDisplayed()
    }

    @Test
    fun idCardRequiresFrontImage() {
        ui.onNodeWithText("ถ่ายเอกสารบัตรประชาชน").performScrollTo().performClick()
        ui.onNodeWithText("ด้านหน้าบัตร").assertIsDisplayed()
        ui.onNodeWithText("ด้านหลังบัตร").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("เพิ่มรูปด้านหน้าเพื่อดูตัวอย่าง").assertIsNotEnabled()
        ui.onNodeWithContentDescription("กลับ").performClick()
        ui.onNodeWithText("เริ่มงานพิมพ์").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun sharedCardCanBeCroppedAndUsedInPrintPreview() {
        val activity = ui.activity
        val launchIntent = activity.intent
        val uri = PrintMeCameraFileProvider.createTempCaptureUri(activity, "test_card")
        try {
            val photo = Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(photo)
                canvas.drawColor(Color.DKGRAY)
                canvas.drawRect(70f, 75f, 410f, 289f, Paint().apply { color = Color.WHITE })
                checkNotNull(activity.contentResolver.openOutputStream(uri)).use {
                    check(photo.compress(Bitmap.CompressFormat.JPEG, 95, it))
                }
            } finally {
                photo.recycle()
            }
            ui.runOnUiThread {
                activity.startActivity(Intent(activity, MainActivity::class.java).apply {
                    action = Intent.ACTION_SEND_MULTIPLE
                    type = "image/jpeg"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri))
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }

            ui.waitUntil(timeoutMillis = 20_000) {
                ui.onAllNodesWithText("ปรับขอบและแสง").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("ปรับขอบและแสง").performScrollTo().performClick()
            ui.waitUntil(timeoutMillis = 20_000) {
                ui.onAllNodesWithText("ใช้ภาพที่ปรับแล้ว").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("ลดเงาอัตโนมัติ").assertIsDisplayed()
            ui.onNodeWithText("ใช้ภาพที่ปรับแล้ว").performClick()
            ui.waitUntil(timeoutMillis = 20_000) {
                ui.onAllNodesWithText("ปรับขอบแล้ว").fetchSemanticsNodes().isNotEmpty()
            }
            ui.onNodeWithText("ดูตัวอย่างบนกระดาษ A4").performClick()
            ui.waitUntil(timeoutMillis = 20_000) {
                ui.onAllNodesWithContentDescription("ตัวอย่างก่อนพิมพ์").fetchSemanticsNodes().isNotEmpty()
            }
        } finally {
            // ActivityScenario matches lifecycle callbacks against the intent it launched with.
            ui.runOnUiThread { activity.intent = launchIntent }
            PrintMeCameraFileProvider.deleteTempCapture(activity, uri)
        }
    }

    @Test
    fun maintenanceAndUpdateAreReachableFromNavigation() {
        ui.onNodeWithText("บำรุงรักษา").performClick()
        ui.onNodeWithText("ดูแลเครื่องพิมพ์").assertIsDisplayed()
        ui.onNodeWithText("เลือกรุ่นเครื่องพิมพ์").performScrollTo().assertIsDisplayed()

        ui.onNodeWithText("ตั้งค่า").performClick()
        ui.onNodeWithText("เกี่ยวกับและอัปเดต").performScrollTo().performClick()
        val updateAction = if (BuildConfig.SELF_UPDATE_ENABLED) {
            "ตรวจสอบอัปเดตจาก GitHub"
        } else {
            "ดูวิธีอัปเดตแบบออฟไลน์"
        }
        ui.onNodeWithText(updateAction).performScrollTo().performClick()
        val updateTitle = if (BuildConfig.SELF_UPDATE_ENABLED) {
            "อัปเดต PrintMe"
        } else {
            "อัปเดต PrintMe รุ่นออฟไลน์"
        }
        ui.onNodeWithText(updateTitle).assertIsDisplayed()
        ui.onNodeWithText("ติดตั้งอยู่ v${BuildConfig.VERSION_NAME}").assertIsDisplayed()
    }
}

class AndroidPrintOptionsUiTest {
    @get:Rule
    val ui = createAndroidComposeRule<PrintOptionsActivity>()

    @Test
    fun androidPrintOptionsCanBeOpened() {
        ui.onNodeWithText("ตัวเลือกพิมพ์").assertIsDisplayed()
        ui.onNodeWithText("เว้นขอบล่าง 20 มม.").assertIsDisplayed()
        ui.onNodeWithText("พิมพ์เงียบ").assertIsDisplayed()
        ui.onNodeWithText("พิมพ์ย้อนกลับ (Reverse)").assertIsDisplayed()
        ui.onNodeWithText("ใช้ตัวเลือก").assertIsDisplayed()
        ui.onNodeWithText("ยกเลิก").assertIsDisplayed()
    }
}
