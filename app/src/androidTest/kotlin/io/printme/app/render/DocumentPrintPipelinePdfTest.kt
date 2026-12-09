// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

class DocumentPrintPipelinePdfTest {

    private fun createThreePagePdfFile(cacheDir: File): File {
        val file = File.createTempFile("pipeline_test_", ".pdf", cacheDir)
        val doc = PdfDocument()
        try {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 24f
            }
            for (pageNum in 1..3) {
                val pageInfo = PdfDocument.PageInfo.Builder(300, 420, pageNum).create()
                val page = doc.startPage(pageInfo)
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawText("PrintMe Test Page $pageNum", 24f, 60f, paint)
                page.canvas.drawRect(24f, 90f, 120f + pageNum * 30f, 160f, paint)
                doc.finishPage(page)
            }
            FileOutputStream(file).use { out ->
                doc.writeTo(out)
            }
        } finally {
            doc.close()
        }
        return file
    }

    @Test
    fun streamToEncoderAndPreviewWorkOnMultiPagePdf() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pdfFile = createThreePagePdfFile(context.cacheDir)
        try {
            val uri = Uri.fromFile(pdfFile)
            assertEquals(3, DocumentPrintPipeline.queryPdfPageCount(context, uri))

            val source = PrintSource.PdfUri(uri, "test.pdf")
            val preview = DocumentPrintPipeline.renderPreview(
                context = context,
                source = source,
                pageIndex = 0,
                options = PrintOptions(printMode = PrintMode.FAST_300_MONO),
            )
            try {
                assertEquals(3, preview.totalPages)
                assertEquals(3, preview.rawPageCount)
                assertTrue(preview.bitmap.width > 0 && preview.bitmap.height > 0)
            } finally {
                preview.bitmap.recycle()
            }

            val g2010Out = ByteArrayOutputStream()
            val g2010Progress = mutableListOf<Pair<Int, Int>>()
            DocumentPrintPipeline.streamToEncoder(
                context = context,
                source = source,
                out = g2010Out,
                profile = CanonModelProfile.G2000_G2010,
                options = PrintOptions(
                    printMode = PrintMode.FAST_300_MONO,
                    pageRange = "1-2",
                ),
                onProgress = { cur, total, _ -> g2010Progress.add(cur to total) },
                cancelled = { false },
            )
            assertTrue("Expected non-empty G2010 stream output", g2010Out.size() > 0)
            assertEquals(listOf(1 to 2, 2 to 2), g2010Progress)

            val epsonOut = ByteArrayOutputStream()
            val epsonProgress = mutableListOf<Pair<Int, Int>>()
            DocumentPrintPipeline.streamToEncoder(
                context = context,
                source = source,
                out = epsonOut,
                profile = CanonModelProfile.EPSON_ECOTANK_L3210,
                options = PrintOptions(
                    printMode = PrintMode.FAST_300_MONO,
                    layoutMode = LayoutMode.TWO_UP,
                ),
                onProgress = { cur, total, _ -> epsonProgress.add(cur to total) },
                cancelled = { false },
            )
            assertTrue("Expected non-empty Epson 2-up stream output", epsonOut.size() > 0)
            assertEquals(listOf(1 to 2, 2 to 2), epsonProgress)
        } finally {
            pdfFile.delete()
        }
    }

    @Test
    fun streamPrintServicePipePdfWorksWithPipeAndPageRanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pdfFile = createThreePagePdfFile(context.cacheDir)
        val pipe = ParcelFileDescriptor.createPipe()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        var writerError: Throwable? = null
        val writerThread = thread(start = true, name = "test-pdf-pipe-writer") {
            try {
                writeEnd.use { fd ->
                    FileOutputStream(fd.fileDescriptor).use { pipeOut ->
                        pdfFile.inputStream().use { fileIn ->
                            fileIn.copyTo(pipeOut)
                        }
                    }
                }
            } catch (t: Throwable) {
                writerError = t
            }
        }
        try {
            val out = ByteArrayOutputStream()
            val progress = mutableListOf<Pair<Int, Int>>()
            readEnd.use { fd ->
                DocumentPrintPipeline.streamPrintServicePipePdf(
                    context = context,
                    pipeFd = fd,
                    out = out,
                    profile = CanonModelProfile.G2000_G2010,
                    options = PrintOptions(printMode = PrintMode.FAST_300_MONO),
                    requestedPageRanges = listOf(0..1),
                    onProgress = { cur, total, _ -> progress.add(cur to total) },
                    cancelled = { false },
                )
            }
            writerThread.join(10_000)
            assertNull("Pipe writer thread failed: $writerError", writerError)
            assertTrue("Expected non-empty pipe PDF output", out.size() > 0)
            assertEquals(listOf(1 to 2, 2 to 2), progress)
        } finally {
            try {
                readEnd.close()
            } catch (_: Exception) {
            }
            try {
                writeEnd.close()
            } catch (_: Exception) {
            }
            writerThread.join(2_000)
            pdfFile.delete()
        }
    }

    @Test
    fun streamToEncoderSupportsReverseOrderForSingleAndTwoUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pdfFile = createThreePagePdfFile(context.cacheDir)
        try {
            val source = PrintSource.PdfUri(Uri.fromFile(pdfFile), "reverse.pdf")

            val singleOut = ByteArrayOutputStream()
            val singleMessages = mutableListOf<String>()
            DocumentPrintPipeline.streamToEncoder(
                context = context,
                source = source,
                out = singleOut,
                profile = CanonModelProfile.G2000_G2010,
                options = PrintOptions(
                    printMode = PrintMode.FAST_300_MONO,
                    reverseOrder = true,
                ),
                onProgress = { _, _, msg -> singleMessages.add(msg) },
                cancelled = { false },
            )
            assertTrue("Expected non-empty G2010 reverse stream output", singleOut.size() > 0)
            assertEquals(3, singleMessages.size)
            assertTrue(singleMessages[0].contains("หน้า 3 "))
            assertTrue(singleMessages[1].contains("หน้า 2 "))
            assertTrue(singleMessages[2].contains("หน้า 1 "))

            val twoUpOut = ByteArrayOutputStream()
            val twoUpMessages = mutableListOf<String>()
            DocumentPrintPipeline.streamToEncoder(
                context = context,
                source = source,
                out = twoUpOut,
                profile = CanonModelProfile.G2000_G2010,
                options = PrintOptions(
                    printMode = PrintMode.FAST_300_MONO,
                    layoutMode = LayoutMode.TWO_UP,
                    reverseOrder = true,
                ),
                onProgress = { _, _, msg -> twoUpMessages.add(msg) },
                cancelled = { false },
            )
            assertTrue("Expected non-empty G2010 2-up reverse stream output", twoUpOut.size() > 0)
            assertEquals(2, twoUpMessages.size)
            assertTrue(twoUpMessages[0].contains("หน้า 3 "))
            assertTrue(twoUpMessages[1].contains("หน้า 1-2 "))
        } finally {
            pdfFile.delete()
        }
    }
}
