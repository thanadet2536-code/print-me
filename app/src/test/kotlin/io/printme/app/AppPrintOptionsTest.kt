// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPrintOptionsTest {

    @Test
    fun safeBottomMarginShrinksBottomPrintableAreaOnA4() {
        val full = PrintOptions(paperSize = PaperSize.A4, safeBottomMargin = false).contentBoxPx(600)
        val safe = PrintOptions(paperSize = PaperSize.A4, safeBottomMargin = true).contentBoxPx(600)
        assertEquals(0, full.left)
        assertEquals(0, full.top)
        assertTrue("Safe bottom box must be shorter than full area to avoid ~15.5mm G2010 dead zone", safe.top + safe.height < full.height)
    }

    @Test
    fun g2000AndMp287DefaultSafeMarginSettings() {
        assertTrue(CanonModelProfile.G2000_G2010.defaultSafeBottomMargin)
        assertEquals(false, CanonModelProfile.MP287.defaultSafeBottomMargin)
    }
}
