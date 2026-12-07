// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IdCardBoundaryDetectorTest {
    @Test
    fun detectsPerspectiveCardWithShadowAndInternalEdges() {
        val width = 320
        val height = 240
        val corners = listOf(CardPoint(54f, 43f), CardPoint(270f, 60f), CardPoint(249f, 194f), CardPoint(67f, 178f))
        val image = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val noise = (x * 41 + y * 53) % 13
            val inside = corners.indices.all { i ->
                val first = corners[i]
                val second = corners[(i + 1) % corners.size]
                (second.x - first.x) * (y - first.y) - (second.y - first.y) * (x - first.x) >= 0f
            }
            val lettering = x in 105..205 && y in 78..157 && y % 13 < 2 && x % 15 < 11
            val shadow = if (x - y / 3 < 108) 45 else 0
            val value = when {
                !inside -> 67 + noise - shadow / 2
                lettering -> 45 + noise - shadow / 3
                else -> 191 + noise - shadow
            }
            gray(value)
        }

        val detected = IdCardBoundaryDetector.detect(image, width, height)
        assertNotNull(detected)
        corners.zip(detected!!).forEach { (expected, actual) ->
            assertEquals(expected.x, actual.x * width, 5f)
            assertEquals(expected.y, actual.y * height, 5f)
        }
    }

    @Test
    fun doesNotFindCardOnPlainOrStripedSurface() {
        val width = 160
        val height = 100
        assertNull(IdCardBoundaryDetector.detect(IntArray(width * height) { gray(190) }, width, height))
        val striped = IntArray(width * height) { gray(if ((it / width) / 12 % 2 == 0) 70 else 160) }
        assertNull(IdCardBoundaryDetector.detect(striped, width, height))
    }

    @Test
    fun rejectsCrossedAndCollapsedCrops() {
        val corners = listOf(CardPoint(0.2f, 0.2f), CardPoint(0.8f, 0.2f), CardPoint(0.8f, 0.8f), CardPoint(0.2f, 0.8f))
        assertFalse(isCardQuadrilateral(listOf(corners[0], corners[2], corners[1], corners[3])))
        assertFalse(isCardQuadrilateral(corners.map { it.copy(y = 0.3f) }))
    }

    private fun gray(value: Int): Int = -0x1000000 or (value shl 16) or (value shl 8) or value
}
