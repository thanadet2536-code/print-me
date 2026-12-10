// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

enum class PrinterProtocolFamily {
    CANON_BJRASTER3,
    CANON_IVEC_PWG,
    HP_ZJSTREAM_Z2,
    EPSON_ESCPR,
    BROTHER_BRLASER,
    BROTHER_INKTANK_PWG,
    BROTHER_INKTANK_BRJPC,
    SAMSUNG_QPDL,
    GENERIC_PCL5E,
    CANON_CAPT,
    HP_PCL3GUI2,
}

interface PageRasterEncoder {
    val dpi: Int
    val printableWidthPx: Int
    val printableHeightPx: Int
    fun startJob()
    fun beginPage()
    fun addArgbLine(argb: IntArray, offset: Int = 0, width: Int = printableWidthPx)
    fun addBlankLines(count: Int)
    fun endPage()
    fun endJob()
}
