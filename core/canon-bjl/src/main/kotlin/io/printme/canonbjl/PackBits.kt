// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.ByteArrayOutputStream

/**
 * Canon PackBits (TIFF-style RLE) compressor used inside ESC (F raster blocks.
 * Runs of 3+ identical bytes encode as (1 - count) & 0xFF followed by the byte;
 * literal runs encode as (count - 1) followed by the raw bytes (max 128 per run).
 */
object PackBits {

    fun maxCompressedSize(rawLength: Int): Int = rawLength + (rawLength + 127) / 128 + 1

    fun compress(
        input: ByteArray,
        length: Int,
        out: ByteArray,
        outOffset: Int = 0,
    ): Int {
        var i = 0
        var o = outOffset
        while (i < length) {
            val litStart = i
            while (i + 2 < length && !(input[i] == input[i + 1] && input[i + 1] == input[i + 2])) {
                i++
            }
            var lit = litStart
            while (lit < i) {
                val n = minOf(128, i - lit)
                out[o++] = (n - 1).toByte()
                System.arraycopy(input, lit, out, o, n)
                o += n
                lit += n
            }
            if (i < length) {
                val v = input[i]
                val runStart = i
                while (i < length && input[i] == v) {
                    i++
                }
                var count = i - runStart
                while (count > 0) {
                    val n = minOf(128, count)
                    out[o++] = (1 - n).toByte()
                    out[o++] = v
                    count -= n
                }
            }
        }
        return o - outOffset
    }

    fun decompress(compressed: ByteArray, offset: Int = 0, length: Int = compressed.size - offset): ByteArray {
        val out = ByteArrayOutputStream()
        var i = offset
        val end = offset + length
        while (i < end) {
            val header = compressed[i++].toInt() // signed -128..127
            if (header >= 0) {
                val count = header + 1
                require(i + count <= end) { "Truncated literal run in PackBits stream" }
                out.write(compressed, i, count)
                i += count
            } else if (header != -128) {
                val count = 1 - header
                require(i < end) { "Truncated repeat run in PackBits stream" }
                val value = compressed[i++].toInt() and 0xFF
                repeat(count) { out.write(value) }
            }
        }
        return out.toByteArray()
    }
}
