// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CmykDithererTest {

    @Test
    fun pureWhiteProducesZeroInkEverywhere() {
        val ditherer = CmykDitherer(64, "CMYK", intArrayOf(2, 2, 1, 1))
        val row = IntArray(64) { 0xFFFFFFFF.toInt() }
        val hasInk = BooleanArray(4)
        val out = ditherer.ditherArgbLine(row, 0, 64, 0, hasInk)
        assertFalse(hasInk.any { it })
        for (ch in out) {
            assertTrue(ch.all { it == 0.toByte() })
        }
    }

    @Test
    fun pureBlackUsesOnlyBlackChannelInCmykGcr() {
        val ditherer = CmykDitherer(32, "CMYK", intArrayOf(2, 2, 1, 1))
        val row = IntArray(32) { 0xFF000000.toInt() }
        val hasInk = BooleanArray(4)
        val out = ditherer.ditherArgbLine(row, 0, 32, 0, hasInk)
        assertFalse("C should be empty for pure black", hasInk[0])
        assertFalse("M should be empty for pure black", hasInk[1])
        assertFalse("Y should be empty for pure black", hasInk[2])
        assertTrue("K must have ink for pure black", hasInk[3])
        assertTrue(out[3].all { it == 0xFF.toByte() })
    }

    @Test
    fun monoModeSetsLuminanceInkCorrectly() {
        val ditherer = CmykDitherer(16, "K", intArrayOf(1))
        val row = IntArray(16) { idx -> if (idx < 8) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val hasInk = BooleanArray(1)
        val out = ditherer.ditherArgbLine(row, 0, 16, 0, hasInk)
        assertTrue(hasInk[0])
        assertTrue(out[0][0] == 0xFF.toByte())
        assertTrue(out[0][1] == 0x00.toByte())
    }
}
