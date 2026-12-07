// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * Parses 1-indexed page ranges like "", "all", "1-3, 5, 7-9" into sorted unique 0-indexed page numbers.
 */
object PageRangeParser {

    fun parse(spec: String, totalPages: Int): List<Int> {
        if (totalPages <= 0) return emptyList()
        val trimmed = spec.trim()
        if (trimmed.isEmpty() || trimmed.equals("all", ignoreCase = true) || trimmed == "ทั้งหมด") {
            return (0 until totalPages).toList()
        }

        val selected = sortedSetOf<Int>()
        for (partRaw in trimmed.split(',')) {
            val part = partRaw.trim()
            if (part.isEmpty()) continue
            val dash = part.indexOf('-')
            if (dash >= 0) {
                val leftStr = part.substring(0, dash).trim()
                val rightStr = part.substring(dash + 1).trim()
                val start1 = if (leftStr.isEmpty()) 1 else leftStr.toIntOrNull()
                    ?: throw IllegalArgumentException("รูปแบบช่วงหน้าไม่ถูกต้อง: '$part'")
                val end1 = if (rightStr.isEmpty()) totalPages else rightStr.toIntOrNull()
                    ?: throw IllegalArgumentException("รูปแบบช่วงหน้าไม่ถูกต้อง: '$part'")
                if (start1 < 1 || end1 < 1) {
                    throw IllegalArgumentException("เลขหน้าต้องเริ่มตั้งแต่ 1 ขึ้นไป: '$part'")
                }
                val lo = minOf(start1, end1).coerceIn(1, totalPages)
                val hi = maxOf(start1, end1).coerceIn(1, totalPages)
                if (start1 <= totalPages || end1 <= totalPages) {
                    for (p in lo..hi) {
                        selected.add(p - 1)
                    }
                }
            } else {
                val page1 = part.toIntOrNull()
                    ?: throw IllegalArgumentException("รูปแบบเลขหน้าไม่ถูกต้อง: '$part'")
                if (page1 < 1) {
                    throw IllegalArgumentException("เลขหน้าต้องเริ่มตั้งแต่ 1 ขึ้นไป: '$part'")
                }
                if (page1 <= totalPages) {
                    selected.add(page1 - 1)
                }
            }
        }
        return selected.toList()
    }

    /**
     * Converts Android PrintService 0-indexed [IntRange] entries (`printJob.info.pages`) into a 1-indexed
     * [pageRange] specification for a PDF with [actualPdfPageCount] pages. Returns `""` (all pages) when:
     * - all pages are requested,
     * - a range equals `PageRange.ALL_PAGES` (`0..Int.MAX_VALUE`),
     * - or the spooler already pre-filtered the PDF to [actualPdfPageCount] pages whose count matches the selection.
     */
    fun resolveSystemPrintPageRange(ranges: List<IntRange>, actualPdfPageCount: Int): String {
        if (actualPdfPageCount <= 0 || ranges.isEmpty()) return ""
        if (ranges.any { it.first == 0 && it.last == Int.MAX_VALUE }) return ""

        val rawIndices = sortedSetOf<Int>()
        for (r in ranges) {
            if (r.last < r.first) continue
            val lo = r.first.coerceAtLeast(0)
            val hi = if (r.last == Int.MAX_VALUE) actualPdfPageCount - 1 else r.last
            if (lo > hi) continue
            // Guard against huge synthetic ranges
            val boundedHi = minOf(hi, lo + 10_000)
            for (idx in lo..boundedHi) {
                rawIndices.add(idx)
            }
        }
        if (rawIndices.isEmpty()) return ""

        val hasOutOfBounds = rawIndices.any { it >= actualPdfPageCount }
        if (hasOutOfBounds && rawIndices.size == actualPdfPageCount) {
            return ""
        }

        val valid = rawIndices.filter { it < actualPdfPageCount }
        if (valid.isEmpty()) return ""
        if (valid.size == actualPdfPageCount && valid.first() == 0 && valid.last() == actualPdfPageCount - 1) {
            return ""
        }

        val parts = mutableListOf<String>()
        var runStart = valid[0]
        var runEnd = valid[0]
        for (i in 1 until valid.size) {
            val cur = valid[i]
            if (cur == runEnd + 1) {
                runEnd = cur
            } else {
                parts += if (runStart == runEnd) "${runStart + 1}" else "${runStart + 1}-${runEnd + 1}"
                runStart = cur
                runEnd = cur
            }
        }
        parts += if (runStart == runEnd) "${runStart + 1}" else "${runStart + 1}-${runEnd + 1}"
        return parts.joinToString(",")
    }
}
