// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PackBitsTest {

    @Test
    fun roundTripAllZerosLongRun() {
        val raw = ByteArray(600) { 0x00 }
        val compressed = ByteArray(PackBits.maxCompressedSize(raw.size))
        val len = PackBits.compress(raw, raw.size, compressed)
        assertTrue("Long zero run should compress tightly, got $len", len <= 12)
        val restored = PackBits.decompress(compressed, 0, len)
        assertArrayEquals(raw, restored)
    }

    @Test
    fun roundTripMixedLiteralAndRepeatRuns() {
        val raw = ByteArray(400) { i ->
            when {
                i in 20..160 -> 0x5A.toByte() // 141 identical bytes (> 128 boundary)
                i in 200..202 -> 0xFF.toByte() // exact 3-byte repeat run
                else -> ((i * 37) and 0xFF).toByte()
            }
        }
        val compressed = ByteArray(PackBits.maxCompressedSize(raw.size))
        val len = PackBits.compress(raw, raw.size, compressed)
        val restored = PackBits.decompress(compressed, 0, len)
        assertArrayEquals(raw, restored)
    }

    @Test
    fun roundTripExact128And129RunBoundary() {
        val raw128 = ByteArray(128) { 0xAA.toByte() }
        val comp128 = ByteArray(PackBits.maxCompressedSize(128))
        val len128 = PackBits.compress(raw128, 128, comp128)
        assertEquals(2, len128)
        assertEquals((-127).toByte(), comp128[0])
        assertEquals(0xAA.toByte(), comp128[1])
        assertArrayEquals(raw128, PackBits.decompress(comp128, 0, len128))

        val raw129 = ByteArray(129) { 0xAA.toByte() }
        val comp129 = ByteArray(PackBits.maxCompressedSize(129))
        val len129 = PackBits.compress(raw129, 129, comp129)
        assertArrayEquals(raw129, PackBits.decompress(comp129, 0, len129))
    }
}
