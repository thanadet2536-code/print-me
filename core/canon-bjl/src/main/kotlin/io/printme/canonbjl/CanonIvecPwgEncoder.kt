// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CanonIvecPaperGeometry(
    val pwgName: String,
    val pageSizeName: String,
    val widthPt: Int,
    val heightPt: Int,
    val width600: Int,
    val height600: Int,
    val imagingBBoxPt: IntArray,
    val exactImageAreaPt: DoubleArray,
) {
    fun widthPx(dpi: Int): Int = width600 * dpi / 600

    fun heightPx(dpi: Int): Int = height600 * dpi / 600

    fun imageBoxPx(dpi: Int): IntArray = IntArray(4) { i ->
        (exactImageAreaPt[i] * dpi / 72.0).toInt()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CanonIvecPaperGeometry) return false
        return pwgName == other.pwgName &&
            pageSizeName == other.pageSizeName &&
            widthPt == other.widthPt &&
            heightPt == other.heightPt &&
            width600 == other.width600 &&
            height600 == other.height600 &&
            imagingBBoxPt.contentEquals(other.imagingBBoxPt) &&
            exactImageAreaPt.contentEquals(other.exactImageAreaPt)
    }

    override fun hashCode(): Int {
        var result = pwgName.hashCode()
        result = 31 * result + pageSizeName.hashCode()
        result = 31 * result + widthPt
        result = 31 * result + heightPt
        result = 31 * result + width600
        result = 31 * result + height600
        result = 31 * result + imagingBBoxPt.contentHashCode()
        result = 31 * result + exactImageAreaPt.contentHashCode()
        return result
    }
}

/**
 * Canon NCCe PWG-over-IVEC encoder for PIXMA G1020 / G2020 / G3020 / G3060 / G2070 / G3070 / TS3400.
 *
 * Wraps single-page 24-bit sRGB PWG Raster (`RaS2`) payloads inside Canon IVEC V2 XML framing
 * (`StartJob`, `SetJobConfiguration`, `SetConfiguration`, per-page `VendorCmd`/`SetPageConfiguration`
 * + `SendData` + `PWGRaster`, and `EndJob`). Because Canon NCCe firmware disables grayscale stream
 * optimization (`optimization = false`), monochrome print modes convert ARGB pixels using Rec.709
 * luminance (`(2126*R + 7152*G + 722*B) / 10000`) into `(Y, Y, Y)` 24-bit sRGB scanlines while
 * setting `<ivec:printcolormode>monochrome</ivec:printcolormode>`.
 */
class CanonIvecPwgEncoder(
    private val out: OutputStream,
    val paperSize: PaperSize,
    val printMode: PrintMode,
    val protocolVersion: Int = 2,
    val hostEnv: String = "linux",
    private val totalPagesHint: Int = 0,
    private val clock: () -> String = { SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date()) },
) : PageRasterEncoder {

    private val geom: CanonIvecPaperGeometry = geometryFor(paperSize)

    override val dpi: Int = printMode.dpi
    override val printableWidthPx: Int = geom.widthPx(dpi)
    override val printableHeightPx: Int = geom.heightPx(dpi)

    private val jobId: String = if (protocolVersion == 1) JOB_ID_V1 else JOB_ID_V2
    private val rgbRow = ByteArray(printableWidthPx * 3)

    private var pageBaos: ByteArrayOutputStream? = null
    private var pageWriter: PwgPageStreamWriter? = null
    private var pendingPageBytes: ByteArray? = null
    private var inPage = false
    private var linesDone = 0
    private var pagesFinished = 0

    init {
        require(dpi == 300 || dpi == 600) {
            "Unsupported Canon IVEC PWG resolution: $dpi"
        }
    }

    override fun startJob() {
        pageBaos = null
        pageWriter = null
        pendingPageBytes = null
        inPage = false
        linesDone = 0
        pagesFinished = 0

        writeXml(buildStartJobXml())
        if (protocolVersion != 1) {
            writeXml(buildSetJobConfigurationXml())
        }
        writeXml(buildSetConfigurationXml())
        out.flush()
    }

    override fun beginPage() {
        if (inPage) {
            endPage()
        }
        pendingPageBytes?.let { prev ->
            pendingPageBytes = null
            flushPage(prev, morePages = true)
        }

        val header = PwgPageHeader(
            widthPx = printableWidthPx,
            heightPx = printableHeightPx,
            resolution = dpi,
            gray = false,
            mediaType = PwgPageHeader.DEFAULT_MEDIA_TYPE,
            duplex = false,
            tumble = false,
            numCopies = 1,
            pageSizePtWidth = geom.widthPt,
            pageSizePtHeight = geom.heightPt,
            imagingBBoxPt = geom.imagingBBoxPt.copyOf(),
            imageBoxPx = geom.imageBoxPx(dpi),
            totalPageCount = 1,
            alternatePrimary = PwgPageHeader.DEFAULT_ALTERNATE_PRIMARY,
            renderingIntent = PwgPageHeader.DEFAULT_RENDERING_INTENT,
            pageSizeName = geom.pageSizeName,
        )

        val baos = ByteArrayOutputStream(65536)
        pageBaos = baos
        pageWriter = PwgPageStreamWriter(baos, header, writeMagic = true)
        linesDone = 0
        inPage = true
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || linesDone >= printableHeightPx) return
        val writer = pageWriter ?: return
        val safeOffset = offset.coerceAtLeast(0)
        val copyWidth = if (safeOffset >= argb.size || width <= 0) {
            0
        } else {
            minOf(width, printableWidthPx, argb.size - safeOffset)
        }

        val isColor = printMode.isColor
        var dst = 0
        for (x in 0 until copyWidth) {
            val px = argb[safeOffset + x]
            val a = (px ushr 24) and 0xFF
            var r = (px ushr 16) and 0xFF
            var g = (px ushr 8) and 0xFF
            var b = px and 0xFF
            if (a != 255) {
                val invA = 255 - a
                r = (r * a + 255 * invA) / 255
                g = (g * a + 255 * invA) / 255
                b = (b * a + 255 * invA) / 255
            }
            if (isColor) {
                rgbRow[dst++] = r.toByte()
                rgbRow[dst++] = g.toByte()
                rgbRow[dst++] = b.toByte()
            } else {
                val yByte = ((2126 * r + 7152 * g + 722 * b) / 10000).toByte()
                rgbRow[dst++] = yByte
                rgbRow[dst++] = yByte
                rgbRow[dst++] = yByte
            }
        }

        val totalBytes = printableWidthPx * 3
        while (dst < totalBytes) {
            rgbRow[dst++] = 0xFF.toByte()
        }
        writer.writeRgbRow(rgbRow, 0)
        linesDone++
    }

    override fun addBlankLines(count: Int) {
        if (!inPage || count <= 0) return
        val remaining = minOf(count, printableHeightPx - linesDone)
        if (remaining <= 0) return
        pageWriter?.writeBlankRows(remaining)
        linesDone += remaining
    }

    override fun endPage() {
        if (!inPage) return
        val writer = pageWriter ?: return
        val baos = pageBaos ?: return

        if (linesDone < printableHeightPx) {
            writer.writeBlankRows(printableHeightPx - linesDone)
            linesDone = printableHeightPx
        }
        writer.finish()
        val pwgBytes = baos.toByteArray()

        pageWriter = null
        pageBaos = null
        inPage = false
        pagesFinished++

        if (totalPagesHint > 0 && pagesFinished < totalPagesHint) {
            flushPage(pwgBytes, morePages = true)
        } else {
            pendingPageBytes = pwgBytes
        }
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        pendingPageBytes?.let { last ->
            pendingPageBytes = null
            flushPage(last, morePages = false)
        }
        writeXml(buildEndJobXml())
        out.flush()
    }

    private fun flushPage(pwgBytes: ByteArray, morePages: Boolean) {
        writeXml(buildSetPageConfigurationXml(morePages))
        writeXml(buildSendDataXml(pwgBytes.size))
        out.write(pwgBytes)
        out.flush()
    }

    private fun writeXml(xml: String) {
        out.write(xml.toByteArray(Charsets.UTF_8))
    }

    private fun buildStartJobXml(): String =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC" xmlns:vcn="$NS_VCN"><ivec:contents><ivec:operation>StartJob</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>$jobId</ivec:jobID><ivec:bidi>0</ivec:bidi><vcn:forcepmdetection>OFF</vcn:forcepmdetection><ivec:jobname/><ivec:username/><ivec:computername/><ivec:job_description><![CDATA[]]></ivec:job_description><vcn:host_environment>${escapeXmlText(hostEnv)}</vcn:host_environment></ivec:param_set></ivec:contents></cmd>"""

    private fun buildSetJobConfigurationXml(): String =
        """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>SetJobConfiguration</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>$jobId</ivec:jobID><ivec:mismatch_mode>none</ivec:mismatch_mode><ivec:datetime>${escapeXmlText(clock())}</ivec:datetime></ivec:param_set></ivec:contents></cmd>"""

    private fun buildSetConfigurationXml(): String {
        val paperType = if (paperSize == PaperSize.PHOTO_4X6) "photopaper" else "stationery"
        val colorMode = if (printMode.isColor) "color" else "monochrome"
        val printQuality = if (dpi == 300 && paperSize != PaperSize.PHOTO_4X6) {
            "<ivec:printquality>fast_draft</ivec:printquality>"
        } else {
            ""
        }
        return """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>SetConfiguration</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>$jobId</ivec:jobID><ivec:papersize>${geom.pwgName}</ivec:papersize><ivec:papertype>$paperType</ivec:papertype><ivec:borderlessprint>OFF</ivec:borderlessprint><ivec:printcolormode>$colorMode</ivec:printcolormode><ivec:duplexprint>OFF</ivec:duplexprint>$printQuality</ivec:param_set></ivec:contents></cmd>"""
    }

    private fun buildSetPageConfigurationXml(morePages: Boolean): String {
        val nextPage = if (morePages) "ON" else "OFF"
        return """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC" xmlns:vcn="$NS_VCN"><ivec:contents><ivec:operation>VendorCmd</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>$jobId</ivec:jobID><vcn:ijoperation>SetPageConfiguration</vcn:ijoperation><vcn:nextpage>$nextPage</vcn:nextpage></ivec:param_set></ivec:contents></cmd>"""
    }

    private fun buildSendDataXml(dataSize: Int): String =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>SendData</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>$jobId</ivec:jobID><ivec:format>PWGRaster</ivec:format><ivec:datasize>$dataSize</ivec:datasize></ivec:param_set></ivec:contents></cmd>"""

    private fun buildEndJobXml(): String =
        """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>EndJob</ivec:operation><ivec:param_set servicetype="print"><ivec:jobID>$jobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""

    companion object {
        const val JOB_ID_V1 = "00000001"
        const val JOB_ID_V2 = "00000002"

        private const val NS_IVEC = "http://www.canon.com/ns/cmd/2008/07/common/"
        private const val NS_VCN = "http://www.canon.com/ns/cmd/2008/07/canon/"

        fun geometryFor(paperSize: PaperSize): CanonIvecPaperGeometry = when (paperSize) {
            PaperSize.A4 -> CanonIvecPaperGeometry(
                pwgName = "iso_a4_210x297mm",
                pageSizeName = "A4",
                widthPt = 595,
                heightPt = 842,
                width600 = 4800,
                height600 = 6826,
                imagingBBoxPt = intArrayOf(10, 14, 586, 834),
                exactImageAreaPt = doubleArrayOf(9.64, 14.38, 585.64, 833.5),
            )
            PaperSize.LETTER -> CanonIvecPaperGeometry(
                pwgName = "na_letter_8.5x11in",
                pageSizeName = "Letter",
                widthPt = 612,
                heightPt = 792,
                width600 = 4800,
                height600 = 6411,
                imagingBBoxPt = intArrayOf(18, 14, 594, 784),
                exactImageAreaPt = doubleArrayOf(18.14, 14.18, 594.14, 783.5),
            )
            PaperSize.PHOTO_4X6 -> CanonIvecPaperGeometry(
                pwgName = "na_index-4x6_4x6in",
                pageSizeName = "4x6",
                widthPt = 288,
                heightPt = 432,
                width600 = 2239,
                height600 = 3411,
                imagingBBoxPt = intArrayOf(10, 14, 278, 424),
                exactImageAreaPt = doubleArrayOf(9.64, 14.18, 278.32, 423.5),
            )
        }

        private fun escapeXmlText(value: String): String {
            if (value.none { it == '&' || it == '<' || it == '>' }) return value
            return buildString(value.length) {
                for (ch in value) {
                    when (ch) {
                        '&' -> append("&amp;")
                        '<' -> append("&lt;")
                        '>' -> append("&gt;")
                        else -> append(ch)
                    }
                }
            }
        }
    }
}
