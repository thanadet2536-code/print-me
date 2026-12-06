// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import io.printme.canonbjl.CanonBjlEncoder
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.PageRangeParser
import io.printme.canonbjl.PrintOptions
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
    data object TestPage : PrintSource {
        override val displayName: String = "หน้าทดสอบ (PrintMe Calibration)"
    }
}

data class PreviewResult(
    val bitmap: Bitmap,
    val totalPages: Int,
)

object DocumentPrintPipeline {
    const val BAND_HEIGHT = 256 // multiple of 8 for Canon ESC (F blocks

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
        return openSeekablePdf(context, uri) { pfd ->
            PdfRenderer(pfd).use { it.pageCount }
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
        when (source) {
            is PrintSource.TestPage -> {
                val row = IntArray(outW)
                for (y in 0 until outH) {
                    TestPagePattern.renderRow(y, outW, outH, (300 * scaleOut).toInt().coerceAtLeast(72), row)
                    previewBmp.setPixels(row, 0, outW, 0, y, outW, 1)
                }
            }
            is PrintSource.PdfUri -> {
                openSeekablePdf(context, source.uri) { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        totalPages = renderer.pageCount
                        val safeIdx = pageIndex.coerceIn(0, max(0, totalPages - 1))
                        if (totalPages > 0) {
                            renderer.openPage(safeIdx).use { page ->
                                val m = computeTransformMatrix(
                                    srcW = page.width.toFloat(),
                                    srcH = page.height.toFloat(),
                                    target = targetRect,
                                    rotationDegrees = options.rotationDegrees,
                                    scaleMode = options.scaleMode,
                                )
                                val clipRect = android.graphics.Rect(
                                    targetRect.left.toInt().coerceIn(0, outW),
                                    targetRect.top.toInt().coerceIn(0, outH),
                                    targetRect.right.toInt().coerceIn(0, outW),
                                    targetRect.bottom.toInt().coerceIn(0, outH),
                                )
                                page.render(previewBmp, clipRect, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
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
        }

        return PreviewResult(previewBmp, totalPages)
    }

    /**
     * Streams a print source through [CanonBjlEncoder] in constant-RAM 256-line horizontal bands.
     */
    fun streamToEncoder(
        context: Context,
        source: PrintSource,
        out: OutputStream,
        profile: CanonModelProfile,
        options: PrintOptions,
        onSync: ((String) -> Unit)? = null,
        onProgress: (currentPage: Int, totalPages: Int, message: String) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val encoder = CanonBjlEncoder(
            out = out,
            profile = profile,
            paperSize = options.paperSize,
            printMode = options.printMode,
            onSync = onSync,
        )
        val dpi = encoder.dpi
        val areaW = encoder.printableWidthPx
        val areaH = encoder.printableHeightPx
        val box = options.contentBoxPx(dpi)
        val targetRect = RectF(
            box.left.toFloat(),
            box.top.toFloat(),
            (box.left + box.width).toFloat(),
            (box.top + box.height).toFloat(),
        )

        encoder.startJob()
        try {
            val copies = options.copies.coerceIn(1, 99)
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
                is PrintSource.PdfUri -> {
                    openSeekablePdf(context, source.uri) { pfd ->
                        streamPdfFromFd(
                            pfd = pfd,
                            encoder = encoder,
                            options = options,
                            targetRect = targetRect,
                            onProgress = onProgress,
                            cancelled = cancelled,
                        )
                    }
                }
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
        onSync: ((String) -> Unit)? = null,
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
            ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { seekable ->
                val encoder = CanonBjlEncoder(
                    out = out,
                    profile = profile,
                    paperSize = options.paperSize,
                    printMode = options.printMode,
                    onSync = onSync,
                )
                val box = options.contentBoxPx(encoder.dpi)
                val targetRect = RectF(
                    box.left.toFloat(),
                    box.top.toFloat(),
                    (box.left + box.width).toFloat(),
                    (box.top + box.height).toFloat(),
                )
                encoder.startJob()
                streamPdfFromFd(
                    pfd = seekable,
                    encoder = encoder,
                    options = options,
                    targetRect = targetRect,
                    onProgress = onProgress,
                    cancelled = cancelled,
                )
                if (!cancelled()) {
                    encoder.endJob()
                }
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun streamPdfFromFd(
        pfd: ParcelFileDescriptor,
        encoder: CanonBjlEncoder,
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
            PdfRenderer(pfd).use { renderer ->
                val pages = PageRangeParser.parse(options.pageRange, renderer.pageCount)
                if (pages.isEmpty()) {
                    throw IOException("ไม่พบหน้าเอกสารที่ตรงกับช่วงที่ระบุ")
                }
                val copies = options.copies.coerceIn(1, 99)
                val totalJobs = pages.size * copies
                var jobIdx = 0
                for (copy in 1..copies) {
                    for (pageIndex in pages) {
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
            }
        } finally {
            bandBitmap.recycle()
        }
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

    private inline fun <T> openSeekablePdf(
        context: Context,
        uri: Uri,
        block: (ParcelFileDescriptor) -> T,
    ): T {
        var tempFile: File? = null
        return try {
            val direct = try {
                context.contentResolver.openFileDescriptor(uri, "r")
            } catch (_: Exception) {
                null
            }
            if (direct != null) {
                // Verify seekability by testing file descriptor via temp copy fallback if needed
                try {
                    return direct.use { block(it) }
                } catch (e: IOException) {
                    // Non-seekable pipe FD from some content providers; fall through to temp copy
                } catch (e: SecurityException) {
                    throw e
                }
            }
            val tmp = File.createTempFile("pdf_view_", ".pdf", context.cacheDir)
            tempFile = tmp
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { out -> input.copyTo(out, 32768) }
            } ?: throw IOException("ไม่สามารถอ่านไฟล์ PDF ได้")
            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { block(it) }
        } finally {
            tempFile?.delete()
        }
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: throw IOException("ไม่สามารถเปิดไฟล์รูปภาพได้")

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IOException("ไม่สามารถถอดรหัสรูปภาพได้")

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return raw
        }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }
}
