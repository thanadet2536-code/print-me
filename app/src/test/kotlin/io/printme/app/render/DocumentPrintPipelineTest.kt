// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.PrintOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.Closeable
import java.io.IOException

class DocumentPrintPipelineTest {

    private class FakeFd(val label: String) : Closeable {
        var closed: Boolean = false
            private set

        override fun close() {
            closed = true
        }
    }

    private class FakeRenderer(private val fd: FakeFd) : Closeable {
        var closed: Boolean = false
            private set

        init {
            if (fd.closed) {
                throw IOException("File descriptor not seekable")
            }
        }

        override fun close() {
            closed = true
            fd.close()
        }
    }

    @Test
    fun computePdfTotalSheetsHintHandlesSingleTwoUpAndRanges() {
        assertEquals(0, DocumentPrintPipeline.computePdfTotalSheetsHint(0, PrintOptions()))
        assertEquals(3, DocumentPrintPipeline.computePdfTotalSheetsHint(3, PrintOptions()))
        assertEquals(6, DocumentPrintPipeline.computePdfTotalSheetsHint(3, PrintOptions(copies = 2)))

        assertEquals(
            4,
            DocumentPrintPipeline.computePdfTotalSheetsHint(
                pageCount = 5,
                options = PrintOptions(
                    pageRange = "1, 3-5",
                    layoutMode = LayoutMode.TWO_UP,
                    copies = 2,
                ),
            ),
        )
        assertEquals(
            2,
            DocumentPrintPipeline.computePdfTotalSheetsHint(
                pageCount = 5,
                options = PrintOptions(
                    pageRange = "1-3",
                    layoutMode = LayoutMode.TWO_UP,
                    copies = 1,
                ),
            ),
        )
        assertEquals(
            3,
            DocumentPrintPipeline.computePdfTotalSheetsHint(
                pageCount = 1,
                options = PrintOptions(
                    layoutMode = LayoutMode.TWO_UP,
                    copies = 3,
                ),
            ),
        )
        assertEquals(
            0,
            DocumentPrintPipeline.computePdfTotalSheetsHint(
                pageCount = 3,
                options = PrintOptions(pageRange = "abc"),
            ),
        )
    }

    @Test
    fun resolvePageAndTwoUpSheetOrderSupportsNormalAndReverse() {
        val fivePages = listOf(0, 1, 2, 3, 4)
        assertEquals(listOf(0, 1, 2, 3, 4), DocumentPrintPipeline.resolveSinglePageOrder(fivePages, reverseOrder = false))
        assertEquals(listOf(4, 3, 2, 1, 0), DocumentPrintPipeline.resolveSinglePageOrder(fivePages, reverseOrder = true))

        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3), listOf(4)),
            DocumentPrintPipeline.resolveTwoUpSheetOrder(fivePages, reverseOrder = false),
        )
        assertEquals(
            listOf(listOf(4), listOf(2, 3), listOf(0, 1)),
            DocumentPrintPipeline.resolveTwoUpSheetOrder(fivePages, reverseOrder = true),
        )
    }

    @Test
    fun openRendererWithTempFallbackUsesSingleDirectRendererWhenSeekable() {
        val directFd = FakeFd("direct")
        lateinit var createdRenderer: FakeRenderer
        var tempOpened = false
        var cleanedUp = false
        var blockCalls = 0

        val result = DocumentPrintPipeline.openRendererWithTempFallback(
            isFileUri = false,
            openDirectFd = { directFd },
            createRenderer = { fd ->
                assertFalse("createRenderer must not receive an already-closed FD", fd.closed)
                FakeRenderer(fd).also { createdRenderer = it }
            },
            openTempFd = {
                tempOpened = true
                FakeFd("temp")
            },
            cleanupTemp = { cleanedUp = true },
            block = { renderer ->
                blockCalls++
                assertFalse(renderer.closed)
                "ok"
            },
        )

        assertEquals("ok", result)
        assertEquals(1, blockCalls)
        assertFalse(tempOpened)
        assertFalse(cleanedUp)
        assertTrue(createdRenderer.closed)
        assertTrue(directFd.closed)
    }

    @Test
    fun openRendererWithTempFallbackDoesNotRetryBlockOnStreamingIoException() {
        val directFd = FakeFd("direct")
        lateinit var createdRenderer: FakeRenderer
        var tempOpened = false
        var cleanedUp = false
        var blockCalls = 0
        val streamError = IOException("USB pipe broken")

        try {
            DocumentPrintPipeline.openRendererWithTempFallback(
                isFileUri = false,
                openDirectFd = { directFd },
                createRenderer = { fd -> FakeRenderer(fd).also { createdRenderer = it } },
                openTempFd = {
                    tempOpened = true
                    FakeFd("temp")
                },
                cleanupTemp = { cleanedUp = true },
                block = {
                    blockCalls++
                    throw streamError
                },
            )
            fail("Expected IOException to propagate")
        } catch (e: IOException) {
            assertSame(streamError, e)
        }

        assertEquals(1, blockCalls)
        assertFalse("Temp fallback must never re-run a block that failed mid-stream", tempOpened)
        assertFalse(cleanedUp)
        assertTrue(createdRenderer.closed)
        assertTrue(directFd.closed)
    }

    @Test
    fun openRendererWithTempFallbackFallsBackForNonSeekableContentFd() {
        for (nonSeekableEx in listOf(
            IOException("File descriptor not seekable"),
            IllegalArgumentException("Seekable fd required"),
        )) {
            val directFd = FakeFd("pipe")
            val tempFd = FakeFd("temp")
            var tempRenderer: FakeRenderer? = null
            var cleanedUp = false
            var blockCalls = 0

            val result = DocumentPrintPipeline.openRendererWithTempFallback(
                isFileUri = false,
                openDirectFd = { directFd },
                createRenderer = { fd ->
                    if (fd === directFd) throw nonSeekableEx
                    FakeRenderer(fd).also { tempRenderer = it }
                },
                openTempFd = { tempFd },
                cleanupTemp = { cleanedUp = true },
                block = { renderer ->
                    blockCalls++
                    assertSame(tempRenderer, renderer)
                    42
                },
            )

            assertEquals(42, result)
            assertEquals(1, blockCalls)
            assertTrue("Direct FD must be closed when createRenderer fails", directFd.closed)
            assertTrue(tempRenderer!!.closed)
            assertTrue(tempFd.closed)
            assertTrue(cleanedUp)
        }
    }

    @Test
    fun openRendererWithTempFallbackRethrowsSecurityExceptionWithoutTempCopy() {
        val directFd = FakeFd("direct")
        var tempOpened = false
        var cleanedUp = false
        val secEx = SecurityException("Permission revoked")

        try {
            DocumentPrintPipeline.openRendererWithTempFallback(
                isFileUri = false,
                openDirectFd = { directFd },
                createRenderer = { throw secEx },
                openTempFd = {
                    tempOpened = true
                    FakeFd("temp")
                },
                cleanupTemp = { cleanedUp = true },
                block = { fail("Block must not be invoked") },
            )
            fail("Expected SecurityException")
        } catch (e: SecurityException) {
            assertSame(secEx, e)
        }

        assertTrue(directFd.closed)
        assertFalse(tempOpened)
        assertFalse(cleanedUp)
    }

    @Test
    fun openRendererWithTempFallbackRethrowsFileUriIoExceptionWithoutTempCopy() {
        val directFd = FakeFd("file")
        var tempOpened = false
        var cleanedUp = false
        val corruptEx = IOException("cannot create document: File not in PDF format or corrupted.")

        try {
            DocumentPrintPipeline.openRendererWithTempFallback(
                isFileUri = true,
                openDirectFd = { directFd },
                createRenderer = { throw corruptEx },
                openTempFd = {
                    tempOpened = true
                    FakeFd("temp")
                },
                cleanupTemp = { cleanedUp = true },
                block = { fail("Block must not be invoked") },
            )
            fail("Expected IOException")
        } catch (e: IOException) {
            assertSame(corruptEx, e)
        }

        assertTrue(directFd.closed)
        assertFalse(tempOpened)
        assertFalse(cleanedUp)
    }

    @Test
    fun openRendererWithTempFallbackClosesTempFdAndCleansUpIfTempCreateRendererFails() {
        val directFd = FakeFd("pipe")
        val tempFd = FakeFd("temp")
        var cleanedUp = false
        val tempErr = IOException("Corrupt temp PDF")

        try {
            DocumentPrintPipeline.openRendererWithTempFallback(
                isFileUri = false,
                openDirectFd = { directFd },
                createRenderer = { fd ->
                    if (fd === directFd) throw IOException("File descriptor not seekable")
                    throw tempErr
                },
                openTempFd = { tempFd },
                cleanupTemp = { cleanedUp = true },
                block = { fail("Block must not be invoked") },
            )
            fail("Expected IOException")
        } catch (e: IOException) {
            assertSame(tempErr, e)
        }

        assertTrue(directFd.closed)
        assertTrue(tempFd.closed)
        assertTrue(cleanedUp)
    }
}
