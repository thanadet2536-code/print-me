// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IdCardImageProcessorTest {
    @Test
    fun removesPerspectiveWithoutCroppingOrFlippingCardQuadrants() {
        val card = Bitmap.createBitmap(200, 126, Bitmap.Config.ARGB_8888)
        val image = Bitmap.createBitmap(280, 210, Bitmap.Config.ARGB_8888)
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val cardCanvas = Canvas(card)
        val paint = Paint()
        cardCanvas.drawRect(0f, 0f, 100f, 63f, paint.apply { color = colors[0] })
        cardCanvas.drawRect(100f, 0f, 200f, 63f, paint.apply { color = colors[1] })
        cardCanvas.drawRect(100f, 63f, 200f, 126f, paint.apply { color = colors[2] })
        cardCanvas.drawRect(0f, 63f, 100f, 126f, paint.apply { color = colors[3] })
        val corners = floatArrayOf(38f, 28f, 246f, 55f, 231f, 174f, 57f, 159f)
        val transform = Matrix()
        assertTrue(transform.setPolyToPoly(floatArrayOf(0f, 0f, 200f, 0f, 200f, 126f, 0f, 126f), 0, corners, 0, 4))
        Canvas(image).drawBitmap(card, transform, null)

        val normalized = List(4) { i -> CardPoint(corners[i * 2] / image.width, corners[i * 2 + 1] / image.height) }
        val corrected = IdCardImageProcessor.render(image, normalized, reduceShadow = false)
        val left = corrected.width / 4
        val right = corrected.width * 3 / 4
        val top = corrected.height / 4
        val bottom = corrected.height * 3 / 4
        assertEquals(85.6f / 54f, corrected.width.toFloat() / corrected.height, 0.01f)
        assertEquals(colors, listOf(
            corrected.getPixel(left, top), corrected.getPixel(right, top),
            corrected.getPixel(right, bottom), corrected.getPixel(left, bottom),
        ))
    }

    @Test
    fun lightensShadowedMidtonesWithoutChangingBlackTextOrCorrectlyExposedAreas() {
        val image = Bitmap.createBitmap(320, 202, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val light = Color.rgb(211, 221, 230)
        val shadow = Color.rgb(139, 146, 152)
        canvas.drawColor(light)
        canvas.drawRect(0f, 0f, 160f, 202f, Paint().apply { color = shadow })
        canvas.drawRect(40f, 82f, 120f, 94f, Paint().apply { color = Color.BLACK })

        reduceCardShadows(image)

        val adjusted = image.getPixel(75, 50)
        assertTrue(Color.red(adjusted) >= Color.red(shadow) + 30)
        assertTrue(Color.red(adjusted) < Color.green(adjusted) && Color.green(adjusted) < Color.blue(adjusted))
        assertEquals(Color.BLACK, image.getPixel(75, 87))
        assertEquals(light, image.getPixel(230, 50))
    }

    @Test
    fun decodesPhotoBoundsAndAppliesMirroredExifOrientation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("id-card-", ".jpg", context.cacheDir)
        try {
            val raw = Bitmap.createBitmap(80, 48, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(raw)
            canvas.drawColor(Color.WHITE)
            canvas.drawRect(0f, 0f, 28f, 20f, Paint().apply { color = Color.RED })
            file.outputStream().use { assertTrue(raw.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            val original = IdCardImageProcessor.decode(context, Uri.fromFile(file))
            assertEquals(80, original.width)
            assertEquals(48, original.height)
            assertTrue(Color.green(original.getPixel(10, 10)) < 35)

            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_TRANSVERSE.toString())
                saveAttributes()
            }
            val oriented = IdCardImageProcessor.decode(context, Uri.fromFile(file))
            assertEquals(48, oriented.width)
            assertEquals(80, oriented.height)
            assertTrue(Color.green(oriented.getPixel(38, 70)) < 35)
            assertTrue(Color.green(oriented.getPixel(10, 10)) > 220)
        } finally {
            file.delete()
        }
    }
}
