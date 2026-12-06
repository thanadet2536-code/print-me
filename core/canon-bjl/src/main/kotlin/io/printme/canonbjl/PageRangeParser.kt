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
}
