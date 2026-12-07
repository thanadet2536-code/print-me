// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

enum class PrinterProtocolFamily {
    CANON_BJRASTER3,
    HP_ZJSTREAM_Z2,
    EPSON_ESCPR,
    BROTHER_BRLASER,
    SAMSUNG_QPDL,
    GENERIC_PCL5E,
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
