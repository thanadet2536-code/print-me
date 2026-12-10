// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import io.printme.canonbjl.BrLaserEncoder
import io.printme.canonbjl.BrotherBrjpcEncoder
import io.printme.canonbjl.BrotherInkjetPwgEncoder
import io.printme.canonbjl.CanonBjlEncoder
import io.printme.canonbjl.CanonCaptEncoder
import io.printme.canonbjl.CanonCaptModelVariant
import io.printme.canonbjl.CanonIvecPwgEncoder
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.CaptPacketChannel
import io.printme.canonbjl.EpsonEscprEncoder
import io.printme.canonbjl.HpPcl3Gui2Encoder
import io.printme.canonbjl.HpZjStreamEncoder
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.PageRangeParser
import io.printme.canonbjl.PageRasterEncoder
import io.printme.canonbjl.Pcl5eMonoEncoder
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.PrinterProtocolFamily
import io.printme.canonbjl.SamsungQpdlEncoder
import io.printme.canonbjl.ScaleMode
import io.printme.canonbjl.TestPagePattern
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

sealed interface PrintSource {
    val displayName: String

    data class PdfUri(val uri: Uri, override val displayName: String) : PrintSource
    data class ImageUri(val uri: Uri, override val displayName: String) : PrintSource
    data class IdCardSheet(
        val frontUri: Uri,
        val backUri: Uri?,
        val scalePercent: Int = 100,
        val highContrastMono: Boolean = false,
        override val displayName: String = "สำเนาบัตรประชาชน (หน้า-หลัง)",
    ) : PrintSource

    data object TestPage : PrintSource {
        override val displayName: String = "หน้าทดสอบ (PrintMe Calibration)"
    }
}

data class PreviewResult(
    val bitmap: Bitmap,
    val totalPages: Int,
    val rawPageCount: Int = totalPages,
)

object DocumentPrintPipeline {
    const val BAND_HEIGHT = 256 // multiple of 8 for Canon ESC (F blocks
    private const val ID_CARD_WIDTH_MM = 85.6f
    private const val ID_CARD_HEIGHT_MM = 54.0f

    fun queryDisplayName(context: Context, uri: Uri, fallback: String): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                } ?: uri.lastPathSegment ?: fallback
        } catch (_: Exception) {
            uri.lastPathSegment ?: fallback
        }
    }

    fun queryPdfPageCount(context: Context, uri: Uri): Int {
        return openPdfRenderer(context, uri) { renderer ->
            renderer.pageCount
        }
    }

    fun renderPreview(
        context: Context,
        source: PrintSource,
        pageIndex: Int,
        options: PrintOptions,
        maxLongEdgePx: Int = 900,
    ): PreviewResult {
        val paper = options.paperSize
        val fullW = paper.printableWidthPx(300)
        val fullH = paper.printableHeightPx(300)
        val scaleOut = min(1f, maxLongEdgePx.toFloat() / max(fullW, fullH))
        val outW = (fullW * scaleOut).toInt().coerceAtLeast(100)
        val outH = (fullH * scaleOut).toInt().coerceAtLeast(100)

        val previewBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        previewBmp.eraseColor(Color.WHITE)

        val box = options.contentBoxPx(300)
        val targetRect = RectF(
            box.left * scaleOut,
            box.top * scaleOut,
            (box.left + box.width) * scaleOut,
            (box.top + box.height) * scaleOut,
        )

        var totalPages = 1
        var rawPageCount = 1
        when (source) {
            is PrintSource.TestPage -> {
                val row = IntArray(outW)
                for (y in 0 until outH) {
                    TestPagePattern.renderRow(y, outW, outH, (300 * scaleOut).toInt().coerceAtLeast(72), row)
                    previewBmp.setPixels(row, 0, outW, 0, y, outW, 1)
                }
            }
            is PrintSource.PdfUri -> {
                openPdfRenderer(context, source.uri) { renderer ->
                    val rawCount = renderer.pageCount
                    rawPageCount = rawCount.coerceAtLeast(1)
                    val selectedPages = try {
                        PageRangeParser.parse(options.pageRange, rawCount)
                            .ifEmpty { (0 until rawCount).toList() }
                    } catch (_: IllegalArgumentException) {
                        (0 until rawCount).toList()
                    }
                    val useTwoUp = options.layoutMode == LayoutMode.TWO_UP && rawCount > 1
                    if (useTwoUp) {
                        val sheets = selectedPages.chunked(2)
                        totalPages = sheets.size.coerceAtLeast(1)
                        val safeSheet = pageIndex.coerceIn(0, max(0, totalPages - 1))
                        val sheet = sheets.getOrNull(safeSheet)
                        val firstIdx = sheet?.getOrNull(0)
                        val secondIdx = sheet?.getOrNull(1)
                        val (topRect, bottomRect) = splitTwoUpRects(targetRect)
                        if (firstIdx != null && firstIdx < rawCount) {
                            renderer.openPage(firstIdx).use { page ->
                                renderPdfPageToBitmap(
                                    page = page,
                                    destBmp = previewBmp,
                                    destRect = topRect,
                                    maxW = outW,
                                    maxH = outH,
                                    options = options,
                                    renderMode = PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                                )
                            }
                        }
                        if (secondIdx != null && secondIdx < rawCount) {
                            renderer.openPage(secondIdx).use { page ->
                                renderPdfPageToBitmap(
                                    page = page,
                                    destBmp = previewBmp,
                                    destRect = bottomRect,
                                    maxW = outW,
                                    maxH = outH,
                                    options = options,
                                    renderMode = PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                                )
                            }
                        }
                    } else {
                        totalPages = selectedPages.size.coerceAtLeast(1)
                        val safeIdx = pageIndex.coerceIn(0, max(0, totalPages - 1))
                        val targetPage = selectedPages.getOrNull(safeIdx)
                        if (targetPage != null && targetPage < rawCount) {
                            renderer.openPage(targetPage).use { page ->
                                renderPdfPageToBitmap(
                                    page = page,
                                    destBmp = previewBmp,
                                    destRect = targetRect,
                                    maxW = outW,
                                    maxH = outH,
                                    options = options,
                                    renderMode = PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                                )
                            }
                        }
                    }
                }
            }
            is PrintSource.ImageUri -> {
                val decoded = decodeOrientedBitmap(context, source.uri, maxDim = 2048)
                try {
                    val canvas = Canvas(previewBmp)
                    canvas.save()
                    canvas.clipRect(targetRect)
                    val m = computeTransformMatrix(
                        srcW = decoded.width.toFloat(),
                        srcH = decoded.height.toFloat(),
                        target = targetRect,
                        rotationDegrees = options.rotationDegrees,
                        scaleMode = options.scaleMode,
                    )
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    canvas.drawBitmap(decoded, m, paint)
                    canvas.restore()
                } finally {
                    decoded.recycle()
                }
            }
            is PrintSource.IdCardSheet -> {
                val frontBmp = decodeOrientedBitmap(context, source.frontUri, maxDim = 2048)
                val backBmp = source.backUri?.let { decodeOrientedBitmap(context, it, maxDim = 2048) }
                try {
                    val canvas = Canvas(previewBmp)
                    val layout = computeIdCardLayout(
                        targetRect = targetRect,
                        dpi = 300f * scaleOut,
                        scalePercent = source.scalePercent,
                        hasBack = backBmp != null,
                    )
                    val paint = createIdCardPaint(source.highContrastMono)
                    val markPaint = createCropMarkPaint(300f * scaleOut)
                    drawIdCardInBand(
                        canvas = canvas,
                        bitmap = frontBmp,
                        cardRect = layout.frontRect,
                        bandTop = 0,
                        bandH = outH,
                        paint = paint,
                        markPaint = markPaint,
                        markLen = layout.cropMarkLenPx,
                        rotationDegrees = options.rotationDegrees,
                        scaleMode = options.scaleMode,
                    )
                    if (backBmp != null && layout.backRect != null) {
                        drawIdCardInBand(
                            canvas = canvas,
                            bitmap = backBmp,
                            cardRect = layout.backRect,
                            bandTop = 0,
                            bandH = outH,
                            paint = paint,
                            markPaint = markPaint,
                            markLen = layout.cropMarkLenPx,
                            rotationDegrees = options.rotationDegrees,
                            scaleMode = options.scaleMode,
                        )
                    }
                } finally {
                    frontBmp.recycle()
                    backBmp?.recycle()
                }
            }
        }

        return PreviewResult(previewBmp, totalPages, rawPageCount = rawPageCount)
    }

    private fun createEncoder(
        out: OutputStream,
        profile: CanonModelProfile,
        options: PrintOptions,
        onSync: ((String) -> Unit)?,
        totalPagesHint: Int = 0,
        captChannel: CaptPacketChannel? = null,
        captVariant: CanonCaptModelVariant = CanonCaptModelVariant.LBP2900,
    ): PageRasterEncoder = when (profile.protocolFamily) {
        PrinterProtocolFamily.HP_ZJSTREAM_Z2 -> HpZjStreamEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
        )
        PrinterProtocolFamily.HP_PCL3GUI2 -> HpPcl3Gui2Encoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
        )
        PrinterProtocolFamily.BROTHER_BRLASER -> BrLaserEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
        )
        PrinterProtocolFamily.BROTHER_INKTANK_PWG -> BrotherInkjetPwgEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
        )
        PrinterProtocolFamily.BROTHER_INKTANK_BRJPC -> BrotherBrjpcEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
        )
        PrinterProtocolFamily.SAMSUNG_QPDL -> SamsungQpdlEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
        )
        PrinterProtocolFamily.GENERIC_PCL5E -> Pcl5eMonoEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
        )
        PrinterProtocolFamily.EPSON_ESCPR -> EpsonEscprEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
            quietMode = options.quietMode,
            totalPagesHint = totalPagesHint,
        )
        PrinterProtocolFamily.CANON_IVEC_PWG -> CanonIvecPwgEncoder(
            out = out,
            paperSize = options.paperSize,
            printMode = options.printMode,
            totalPagesHint = totalPagesHint,
        )
        PrinterProtocolFamily.CANON_BJRASTER3 -> CanonBjlEncoder(
            out = out,
            profile = profile,
            paperSize = options.paperSize,
            printMode = options.printMode,
            onSync = onSync,
            quietModeOverride = if (options.quietMode) true else null,
        )
        PrinterProtocolFamily.CANON_CAPT -> if (captChannel != null) {
            CanonCaptEncoder(
                channel = captChannel,
                paperSize = options.paperSize,
                printMode = options.printMode,
                variant = captVariant,
            )
        } else {
            CanonCaptEncoder(
                out = out,
                paperSize = options.paperSize,
                printMode = options.printMode,
                variant = captVariant,
            )
        }
    }

    private fun computeTargetRect(encoder: PageRasterEncoder, options: PrintOptions): RectF {
        val box = options.contentBoxPx(encoder.dpi, encoder.printableWidthPx, encoder.printableHeightPx)
        return RectF(
            box.left.toFloat(),
            box.top.toFloat(),
            (box.left + box.width).toFloat(),
            (box.top + box.height).toFloat(),
        )
    }

    internal fun computePdfTotalSheetsHint(pageCount: Int, options: PrintOptions): Int {
        if (pageCount <= 0) return 0
        val pages = try {
            PageRangeParser.parse(options.pageRange, pageCount)
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
        val copies = options.copies.coerceIn(1, 99)
        val useTwoUp = options.layoutMode == LayoutMode.TWO_UP && pageCount > 1
        val sheetsPerCopy = if (useTwoUp) (pages.size + 1) / 2 else pages.size
        return sheetsPerCopy * copies
    }

    /**
     * Streams a print source through the selected [PageRasterEncoder] in constant-RAM 256-line horizontal bands.
     */
    fun streamToEncoder(
        context: Context,
        source: PrintSource,
        out: OutputStream,
        profile: CanonModelProfile,
        options: PrintOptions,
        onSync: ((String) -> Unit)? = null,
        captChannel: CaptPacketChannel? = null,
        captVariant: CanonCaptModelVariant = CanonCaptModelVariant.LBP2900,
        onProgress: (currentPage: Int, totalPages: Int, message: String) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val copies = options.copies.coerceIn(1, 99)
        if (source is PrintSource.PdfUri) {
            openPdfRenderer(context, source.uri) { renderer ->
                streamPdfJob(
                    renderer = renderer,
                    out = out,
                    profile = profile,
                    options = options,
                    requestedPageRanges = emptyList(),
                    onSync = onSync,
                    captChannel = captChannel,
                    captVariant = captVariant,
                    onProgress = onProgress,
                    cancelled = cancelled,
                )
            }
            return
        }

        val encoder = createEncoder(
            out = out,
            profile = profile,
            options = options,
            onSync = onSync,
            totalPagesHint = copies,
            captChannel = captChannel,
            captVariant = captVariant,
        )
        val dpi = encoder.dpi
        val areaW = encoder.printableWidthPx
        val areaH = encoder.printableHeightPx
        val targetRect = computeTargetRect(encoder, options)

        encoder.startJob()
        try {
            when (source) {
                is PrintSource.TestPage -> {
                    val row = IntArray(areaW)
                    for (copy in 1..copies) {
                        if (cancelled()) return
                        onProgress(copy, copies, "กำลังพิมพ์หน้าทดสอบ (ชุดที่ $copy/$copies)")
                        encoder.beginPage()
                        for (y in 0 until areaH) {
                            if (cancelled()) return
                            TestPagePattern.renderRow(y, areaW, areaH, dpi, row)
                            encoder.addArgbLine(row, 0, areaW)
                        }
                        encoder.endPage()
                    }
                }
                is PrintSource.ImageUri -> {
                    val maxDecodeDim = max(areaW, areaH).coerceAtMost(4200)
                    val decoded = decodeOrientedBitmap(context, source.uri, maxDim = maxDecodeDim)
                    val bandBitmap = Bitmap.createBitmap(areaW, BAND_HEIGHT, Bitmap.Config.ARGB_8888)
                    val rowBuf = IntArray(areaW)
                    try {
                        val canvas = Canvas(bandBitmap)
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        val baseMatrix = computeTransformMatrix(
                            srcW = decoded.width.toFloat(),
                            srcH = decoded.height.toFloat(),
                            target = targetRect,
                            rotationDegrees = options.rotationDegrees,
                            scaleMode = options.scaleMode,
                        )
                        for (copy in 1..copies) {
                            if (cancelled()) return
                            onProgress(copy, copies, "กำลังส่งรูปภาพ (ชุดที่ $copy/$copies)")
                            encoder.beginPage()
                            var bandTop = 0
                            while (bandTop < areaH) {
                                if (cancelled()) return
                                val bandH = min(BAND_HEIGHT, areaH - bandTop)
                                bandBitmap.eraseColor(Color.WHITE)
                                val bandMatrix = Matrix(baseMatrix)
                                bandMatrix.postTranslate(0f, -bandTop.toFloat())
                                canvas.save()
                                canvas.clipRect(
                                    targetRect.left,
                                    (targetRect.top - bandTop).coerceIn(0f, bandH.toFloat()),
                                    targetRect.right,
                                    (targetRect.bottom - bandTop).coerceIn(0f, bandH.toFloat()),
                                )
                                canvas.drawBitmap(decoded, bandMatrix, paint)
                                canvas.restore()
                                for (localY in 0 until bandH) {
                                    bandBitmap.getPixels(rowBuf, 0, areaW, 0, localY, areaW, 1)
                                    encoder.addArgbLine(rowBuf, 0, areaW)
                                }
                                bandTop += bandH
                            }
                            encoder.endPage()
                        }
                    } finally {
                        bandBitmap.recycle()
                        decoded.recycle()
                    }
                }
                is PrintSource.IdCardSheet -> {
                    val maxDecodeDim = max(areaW, areaH).coerceAtMost(4200)
                    val frontBmp = decodeOrientedBitmap(context, source.frontUri, maxDim = maxDecodeDim)
                    val backBmp = source.backUri?.let { decodeOrientedBitmap(context, it, maxDim = maxDecodeDim) }
                    val bandBitmap = Bitmap.createBitmap(areaW, BAND_HEIGHT, Bitmap.Config.ARGB_8888)
                    val rowBuf = IntArray(areaW)
                    try {
                        val canvas = Canvas(bandBitmap)
                        val layout = computeIdCardLayout(
                            targetRect = targetRect,
                            dpi = dpi.toFloat(),
                            scalePercent = source.scalePercent,
                            hasBack = backBmp != null,
                        )
                        val paint = createIdCardPaint(source.highContrastMono)
                        val markPaint = createCropMarkPaint(dpi.toFloat())
                        for (copy in 1..copies) {
                            if (cancelled()) return
                            onProgress(copy, copies, "กำลังพิมพ์สำเนาบัตรประชาชน (ชุดที่ $copy/$copies)")
                            encoder.beginPage()
                            var bandTop = 0
                            while (bandTop < areaH) {
                                if (cancelled()) return
                                val bandH = min(BAND_HEIGHT, areaH - bandTop)
                                bandBitmap.eraseColor(Color.WHITE)
                                drawIdCardInBand(
                                    canvas = canvas,
                                    bitmap = frontBmp,
                                    cardRect = layout.frontRect,
                                    bandTop = bandTop,
                                    bandH = bandH,
                                    paint = paint,
                                    markPaint = markPaint,
                                    markLen = layout.cropMarkLenPx,
                                    rotationDegrees = options.rotationDegrees,
                                    scaleMode = options.scaleMode,
                                )
                                if (backBmp != null && layout.backRect != null) {
                                    drawIdCardInBand(
                                        canvas = canvas,
                                        bitmap = backBmp,
                                        cardRect = layout.backRect,
                                        bandTop = bandTop,
                                        bandH = bandH,
                                        paint = paint,
                                        markPaint = markPaint,
                                        markLen = layout.cropMarkLenPx,
                                        rotationDegrees = options.rotationDegrees,
                                        scaleMode = options.scaleMode,
                                    )
                                }
                                for (localY in 0 until bandH) {
                                    bandBitmap.getPixels(rowBuf, 0, areaW, 0, localY, areaW, 1)
                                    encoder.addArgbLine(rowBuf, 0, areaW)
                                }
                                bandTop += bandH
                            }
                            encoder.endPage()
                        }
                    } finally {
                        bandBitmap.recycle()
                        frontBmp.recycle()
                        backBmp?.recycle()
                    }
                }
                is PrintSource.PdfUri -> Unit
            }
            if (!cancelled()) {
                encoder.endJob()
            }
        } finally {
            // Note: do not send endJob if cancelled mid-stream; USB transport resets instead.
        }
    }

    /**
     * Streams a PrintService pipe ParcelFileDescriptor safely by copying to a temporary file
     * in cacheDir (PdfRenderer requires a seekable file descriptor) and deleting it in finally.
     */
    fun streamPrintServicePipePdf(
        context: Context,
        pipeFd: ParcelFileDescriptor,
        out: OutputStream,
        profile: CanonModelProfile,
        options: PrintOptions,
        requestedPageRanges: List<IntRange> = emptyList(),
        onSync: ((String) -> Unit)? = null,
        captChannel: CaptPacketChannel? = null,
        captVariant: CanonCaptModelVariant = CanonCaptModelVariant.LBP2900,
        onProgress: (currentPage: Int, totalPages: Int, message: String) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val tempFile = File.createTempFile("printjob_", ".pdf", context.cacheDir)
        try {
            FileInputStream(pipeFd.fileDescriptor).use { input ->
                FileOutputStream(tempFile).use { fileOut ->
                    input.copyTo(fileOut, bufferSize = 32768)
                }
            }
            openPdfRendererFromFile(tempFile) { renderer ->
                streamPdfJob(
                    renderer = renderer,
                    out = out,
                    profile = profile,
                    options = options,
                    requestedPageRanges = requestedPageRanges,
                    onSync = onSync,
                    captChannel = captChannel,
                    captVariant = captVariant,
                    onProgress = onProgress,
                    cancelled = cancelled,
                )
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun streamPdfJob(
        renderer: PdfRenderer,
        out: OutputStream,
        profile: CanonModelProfile,
        options: PrintOptions,
        requestedPageRanges: List<IntRange>,
        onSync: ((String) -> Unit)?,
        captChannel: CaptPacketChannel?,
        captVariant: CanonCaptModelVariant,
        onProgress: (Int, Int, String) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val pageCount = renderer.pageCount
        val resolvedRange = if (options.pageRange.isBlank() && requestedPageRanges.isNotEmpty()) {
            PageRangeParser.resolveSystemPrintPageRange(requestedPageRanges, pageCount)
        } else {
            options.pageRange
        }
        val effectiveOptions = if (resolvedRange != options.pageRange) {
            options.copy(pageRange = resolvedRange)
        } else {
            options
        }
        val pages = PageRangeParser.parse(effectiveOptions.pageRange, pageCount)
        if (pages.isEmpty()) {
            throw IOException("ไม่พบหน้าเอกสารที่ตรงกับช่วงที่ระบุ")
        }
        val hint = computePdfTotalSheetsHint(pageCount, effectiveOptions)
        val encoder = createEncoder(
            out = out,
            profile = profile,
            options = effectiveOptions,
            onSync = onSync,
            totalPagesHint = hint,
            captChannel = captChannel,
            captVariant = captVariant,
        )
        val targetRect = computeTargetRect(encoder, effectiveOptions)
        encoder.startJob()
        streamPdfFromRenderer(
            renderer = renderer,
            pages = pages,
            encoder = encoder,
            options = effectiveOptions,
            targetRect = targetRect,
            onProgress = onProgress,
            cancelled = cancelled,
        )
        if (!cancelled()) {
            encoder.endJob()
        }
    }

    internal fun resolveSinglePageOrder(pages: List<Int>, reverseOrder: Boolean): List<Int> =
        if (reverseOrder) pages.asReversed() else pages

    internal fun resolveTwoUpSheetOrder(pages: List<Int>, reverseOrder: Boolean): List<List<Int>> {
        val sheets = pages.chunked(2)
        return if (reverseOrder) sheets.asReversed() else sheets
    }

    private fun streamPdfFromRenderer(
        renderer: PdfRenderer,
        pages: List<Int>,
        encoder: PageRasterEncoder,
        options: PrintOptions,
        targetRect: RectF,
        onProgress: (Int, Int, String) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val areaW = encoder.printableWidthPx
        val areaH = encoder.printableHeightPx
        val bandBitmap = Bitmap.createBitmap(areaW, BAND_HEIGHT, Bitmap.Config.ARGB_8888)
        val rowBuf = IntArray(areaW)
        try {
            val copies = options.copies.coerceIn(1, 99)
            val useTwoUp = options.layoutMode == LayoutMode.TWO_UP && renderer.pageCount > 1

            if (!useTwoUp) {
                val orderedPages = resolveSinglePageOrder(pages, options.reverseOrder)
                val totalJobs = orderedPages.size * copies
                var jobIdx = 0
                for (copy in 1..copies) {
                    for (pageIndex in orderedPages) {
                        if (cancelled()) return
                        jobIdx++
                        onProgress(jobIdx, totalJobs, "กำลังพิมพ์หน้า ${pageIndex + 1} (แผ่นที่ $jobIdx/$totalJobs)")
                        renderer.openPage(pageIndex).use { page ->
                            val baseMatrix = computeTransformMatrix(
                                srcW = page.width.toFloat(),
                                srcH = page.height.toFloat(),
                                target = targetRect,
                                rotationDegrees = options.rotationDegrees,
                                scaleMode = options.scaleMode,
                            )
                            encoder.beginPage()
                            var bandTop = 0
                            while (bandTop < areaH) {
                                if (cancelled()) return
                                val bandH = min(BAND_HEIGHT, areaH - bandTop)
                                bandBitmap.eraseColor(Color.WHITE)
                                val bandMatrix = Matrix(baseMatrix)
                                bandMatrix.postTranslate(0f, -bandTop.toFloat())
                                val clipRect = android.graphics.Rect(
                                    targetRect.left.toInt().coerceIn(0, areaW),
                                    (targetRect.top - bandTop).toInt().coerceIn(0, bandH),
                                    targetRect.right.toInt().coerceIn(0, areaW),
                                    (targetRect.bottom - bandTop).toInt().coerceIn(0, bandH),
                                )
                                if (clipRect.width() > 0 && clipRect.height() > 0) {
                                    page.render(bandBitmap, clipRect, bandMatrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                }
                                for (localY in 0 until bandH) {
                                    bandBitmap.getPixels(rowBuf, 0, areaW, 0, localY, areaW, 1)
                                    encoder.addArgbLine(rowBuf, 0, areaW)
                                }
                                bandTop += bandH
                            }
                            encoder.endPage()
                        }
                    }
                }
            } else {
                val sheets = resolveTwoUpSheetOrder(pages, options.reverseOrder)
                val totalJobs = sheets.size * copies
                val (topRect, bottomRect) = splitTwoUpRects(targetRect)
                var jobIdx = 0
                for (copy in 1..copies) {
                    for (sheet in sheets) {
                        if (cancelled()) return
                        jobIdx++
                        val firstIdx = sheet[0]
                        val secondIdx = sheet.getOrNull(1)
                        val pageLabel = if (secondIdx != null) {
                            "หน้า ${firstIdx + 1}-${secondIdx + 1}"
                        } else {
                            "หน้า ${firstIdx + 1}"
                        }
                        onProgress(jobIdx, totalJobs, "กำลังพิมพ์ $pageLabel (แผ่นที่ $jobIdx/$totalJobs)")

                        var page1: PdfRenderer.Page? = null
                        var page2: PdfRenderer.Page? = null
                        try {
                            page1 = renderer.openPage(firstIdx)
                            val topMatrix = computeTransformMatrix(
                                srcW = page1.width.toFloat(),
                                srcH = page1.height.toFloat(),
                                target = topRect,
                                rotationDegrees = options.rotationDegrees,
                                scaleMode = options.scaleMode,
                            )
                            var botMatrix: Matrix? = null

                            encoder.beginPage()
                            var bandTop = 0
                            while (bandTop < areaH) {
                                if (cancelled()) return
                                val bandH = min(BAND_HEIGHT, areaH - bandTop)
                                bandBitmap.eraseColor(Color.WHITE)

                                val topClip = android.graphics.Rect(
                                    topRect.left.toInt().coerceIn(0, areaW),
                                    (topRect.top - bandTop).toInt().coerceIn(0, bandH),
                                    topRect.right.toInt().coerceIn(0, areaW),
                                    (topRect.bottom - bandTop).toInt().coerceIn(0, bandH),
                                )
                                val currentP1 = page1
                                if (currentP1 != null && topClip.width() > 0 && topClip.height() > 0) {
                                    val bandTopMatrix = Matrix(topMatrix)
                                    bandTopMatrix.postTranslate(0f, -bandTop.toFloat())
                                    currentP1.render(bandBitmap, topClip, bandTopMatrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                }

                                if (secondIdx != null) {
                                    val botClip = android.graphics.Rect(
                                        bottomRect.left.toInt().coerceIn(0, areaW),
                                        (bottomRect.top - bandTop).toInt().coerceIn(0, bandH),
                                        bottomRect.right.toInt().coerceIn(0, areaW),
                                        (bottomRect.bottom - bandTop).toInt().coerceIn(0, bandH),
                                    )
                                    if (botClip.width() > 0 && botClip.height() > 0) {
                                        try {
                                            page1?.close()
                                        } catch (_: Exception) {
                                        }
                                        page1 = null
                                        val currentP2 = page2 ?: renderer.openPage(secondIdx).also { p2 ->
                                            page2 = p2
                                            botMatrix = computeTransformMatrix(
                                                srcW = p2.width.toFloat(),
                                                srcH = p2.height.toFloat(),
                                                target = bottomRect,
                                                rotationDegrees = options.rotationDegrees,
                                                scaleMode = options.scaleMode,
                                            )
                                        }
                                        val activeBotMatrix = botMatrix
                                        if (activeBotMatrix != null) {
                                            val bandBotMatrix = Matrix(activeBotMatrix)
                                            bandBotMatrix.postTranslate(0f, -bandTop.toFloat())
                                            currentP2.render(bandBitmap, botClip, bandBotMatrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                        }
                                    }
                                }

                                for (localY in 0 until bandH) {
                                    bandBitmap.getPixels(rowBuf, 0, areaW, 0, localY, areaW, 1)
                                    encoder.addArgbLine(rowBuf, 0, areaW)
                                }
                                bandTop += bandH
                            }
                            encoder.endPage()
                        } finally {
                            try {
                                page1?.close()
                            } catch (_: Exception) {
                            }
                            try {
                                page2?.close()
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            }
        } finally {
            bandBitmap.recycle()
        }
    }

    private fun splitTwoUpRects(targetRect: RectF): Pair<RectF, RectF> {
        val gap = min(targetRect.height() * 0.025f, targetRect.width() * 0.04f)
        val halfH = (targetRect.height() - gap) / 2f
        val topRect = RectF(targetRect.left, targetRect.top, targetRect.right, targetRect.top + halfH)
        val bottomRect = RectF(targetRect.left, targetRect.top + halfH + gap, targetRect.right, targetRect.bottom)
        return topRect to bottomRect
    }

    private fun renderPdfPageToBitmap(
        page: PdfRenderer.Page,
        destBmp: Bitmap,
        destRect: RectF,
        maxW: Int,
        maxH: Int,
        options: PrintOptions,
        renderMode: Int,
    ) {
        val m = computeTransformMatrix(
            srcW = page.width.toFloat(),
            srcH = page.height.toFloat(),
            target = destRect,
            rotationDegrees = options.rotationDegrees,
            scaleMode = options.scaleMode,
        )
        val clipRect = android.graphics.Rect(
            destRect.left.toInt().coerceIn(0, maxW),
            destRect.top.toInt().coerceIn(0, maxH),
            destRect.right.toInt().coerceIn(0, maxW),
            destRect.bottom.toInt().coerceIn(0, maxH),
        )
        if (clipRect.width() > 0 && clipRect.height() > 0) {
            page.render(destBmp, clipRect, m, renderMode)
        }
    }

    private data class IdCardLayout(
        val frontRect: RectF,
        val backRect: RectF?,
        val cropMarkLenPx: Float,
    )

    private fun computeIdCardLayout(
        targetRect: RectF,
        dpi: Float,
        scalePercent: Int,
        hasBack: Boolean,
    ): IdCardLayout {
        val pxPerMm = dpi / 25.4f
        val gap = min(targetRect.height() * 0.03f, pxPerMm * 6f)
        val upperHalf = RectF(targetRect.left, targetRect.top, targetRect.right, targetRect.centerY() - gap / 2f)
        val lowerHalf = RectF(targetRect.left, targetRect.centerY() + gap / 2f, targetRect.right, targetRect.bottom)

        val factor = scalePercent.coerceIn(50, 200) / 100f
        val desiredW = ID_CARD_WIDTH_MM * factor * pxPerMm
        val desiredH = ID_CARD_HEIGHT_MM * factor * pxPerMm
        val maxW = upperHalf.width() * 0.94f
        val maxH = upperHalf.height() * 0.94f
        val clamp = min(1f, min(maxW / max(1f, desiredW), maxH / max(1f, desiredH)))
        val cardW = desiredW * clamp
        val cardH = desiredH * clamp

        val frontRect = RectF(
            upperHalf.centerX() - cardW / 2f,
            upperHalf.centerY() - cardH / 2f,
            upperHalf.centerX() + cardW / 2f,
            upperHalf.centerY() + cardH / 2f,
        )
        val backRect = if (hasBack) {
            RectF(
                lowerHalf.centerX() - cardW / 2f,
                lowerHalf.centerY() - cardH / 2f,
                lowerHalf.centerX() + cardW / 2f,
                lowerHalf.centerY() + cardH / 2f,
            )
        } else {
            null
        }
        val cropLen = (4.0f * pxPerMm).coerceAtLeast(5f)
        return IdCardLayout(frontRect = frontRect, backRect = backRect, cropMarkLenPx = cropLen)
    }

    private fun createIdCardPaint(highContrastMono: Boolean): Paint {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (highContrastMono) {
            val gray = ColorMatrix().apply { setSaturation(0f) }
            val contrast = 1.45f
            val translate = (-0.5f * contrast + 0.5f) * 255f + 16f
            gray.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
            paint.colorFilter = ColorMatrixColorFilter(gray)
        }
        return paint
    }

    private fun createCropMarkPaint(dpi: Float): Paint {
        val pxPerMm = dpi / 25.4f
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(110, 110, 110)
            strokeWidth = (0.35f * pxPerMm).coerceIn(1f, 3f)
            style = Paint.Style.STROKE
        }
    }

    private fun drawIdCardInBand(
        canvas: Canvas,
        bitmap: Bitmap,
        cardRect: RectF,
        bandTop: Int,
        bandH: Int,
        paint: Paint,
        markPaint: Paint,
        markLen: Float,
        rotationDegrees: Int,
        scaleMode: ScaleMode,
    ) {
        val shifted = RectF(
            cardRect.left,
            cardRect.top - bandTop,
            cardRect.right,
            cardRect.bottom - bandTop,
        )
        if (shifted.bottom + markLen < 0f || shifted.top - markLen > bandH.toFloat()) return

        val effectiveRot = if (bitmap.height > bitmap.width) (rotationDegrees + 90) % 360 else rotationDegrees
        val m = computeTransformMatrix(
            srcW = bitmap.width.toFloat(),
            srcH = bitmap.height.toFloat(),
            target = shifted,
            rotationDegrees = effectiveRot,
            scaleMode = scaleMode,
        )
        canvas.save()
        canvas.clipRect(shifted)
        canvas.drawBitmap(bitmap, m, paint)
        canvas.restore()

        // Subtle L-shaped corner crop marks
        val l = shifted.left
        val t = shifted.top
        val r = shifted.right
        val b = shifted.bottom
        canvas.drawLine(l, t, l + markLen, t, markPaint)
        canvas.drawLine(l, t, l, t + markLen, markPaint)
        canvas.drawLine(r - markLen, t, r, t, markPaint)
        canvas.drawLine(r, t, r, t + markLen, markPaint)
        canvas.drawLine(l, b, l + markLen, b, markPaint)
        canvas.drawLine(l, b - markLen, l, b, markPaint)
        canvas.drawLine(r - markLen, b, r, b, markPaint)
        canvas.drawLine(r, b - markLen, r, b, markPaint)
    }

    private fun computeTransformMatrix(
        srcW: Float,
        srcH: Float,
        target: RectF,
        rotationDegrees: Int,
        scaleMode: ScaleMode,
    ): Matrix {
        val rot = ((rotationDegrees % 360) + 360) % 360
        val rotatedW = if (rot == 90 || rot == 270) srcH else srcW
        val rotatedH = if (rot == 90 || rot == 270) srcW else srcH

        val sx = target.width() / max(1f, rotatedW)
        val sy = target.height() / max(1f, rotatedH)
        val scale = if (scaleMode == ScaleMode.FILL) max(sx, sy) else min(sx, sy)

        val m = Matrix()
        m.postTranslate(-srcW / 2f, -srcH / 2f)
        if (rot != 0) m.postRotate(rot.toFloat())
        m.postScale(scale, scale)
        m.postTranslate(target.centerX(), target.centerY())
        return m
    }

    internal fun <F : AutoCloseable, R : AutoCloseable, T> openRendererWithTempFallback(
        isFileUri: Boolean,
        openDirectFd: () -> F?,
        createRenderer: (F) -> R,
        openTempFd: () -> F,
        cleanupTemp: () -> Unit,
        block: (R) -> T,
    ): T {
        val direct = openDirectFd()
        if (direct != null) {
            val renderer = try {
                createRenderer(direct)
            } catch (e: SecurityException) {
                try {
                    direct.close()
                } catch (_: Exception) {
                }
                throw e
            } catch (e: Exception) {
                try {
                    direct.close()
                } catch (_: Exception) {
                }
                if (isFileUri) {
                    throw e
                }
                null
            } catch (t: Throwable) {
                try {
                    direct.close()
                } catch (_: Exception) {
                }
                throw t
            }
            if (renderer != null) {
                return renderer.use(block)
            }
        }
        return try {
            val tempFd = openTempFd()
            val renderer = try {
                createRenderer(tempFd)
            } catch (t: Throwable) {
                try {
                    tempFd.close()
                } catch (_: Exception) {
                }
                throw t
            }
            renderer.use(block)
        } finally {
            cleanupTemp()
        }
    }

    private fun <T> openPdfRenderer(
        context: Context,
        uri: Uri,
        block: (PdfRenderer) -> T,
    ): T {
        var tempFile: File? = null
        return openRendererWithTempFallback(
            isFileUri = uri.scheme == ContentResolver.SCHEME_FILE,
            openDirectFd = {
                try {
                    context.contentResolver.openFileDescriptor(uri, "r")
                } catch (e: SecurityException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            },
            createRenderer = { pfd -> PdfRenderer(pfd) },
            openTempFd = {
                val tmp = context.contentResolver.openInputStream(uri)?.use { input ->
                    val f = File.createTempFile("pdf_view_", ".pdf", context.cacheDir)
                    tempFile = f
                    FileOutputStream(f).use { out -> input.copyTo(out, 32768) }
                    f
                } ?: throw IOException("ไม่สามารถอ่านไฟล์ PDF ได้")
                ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            },
            cleanupTemp = {
                tempFile?.delete()
            },
            block = block,
        )
    }

    private fun <T> openPdfRendererFromFile(
        file: File,
        block: (PdfRenderer) -> T,
    ): T {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(pfd)
        } catch (t: Throwable) {
            try {
                pfd.close()
            } catch (_: Exception) {
            }
            throw t
        }
        return renderer.use(block)
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap =
        decodeOrientedBitmap(context, uri, sampleLimit = 2L * maxDim)
}
