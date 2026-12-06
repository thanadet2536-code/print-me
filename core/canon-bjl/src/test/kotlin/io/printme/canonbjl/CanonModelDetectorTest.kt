// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonModelDetectorTest {

    @Test
    fun detectsMp287ByPidAndDeviceId() {
        val detected = CanonModelDetector.detect(
            vendorId = 0x04A9,
            productId = 0x1746,
            deviceId = "MFG:Canon;MDL:MP280 series;CMD:BJL,BJRaster3,BSCCe,IVEC,IVECPLI;CLS:PRINTER;",
        )
        assertEquals(CanonModelProfile.MP287, detected.profile)
        assertTrue(detected.supportsBjraster3)
        assertFalse(detected.isNewerNcceModel)
    }

    @Test
    fun detectsG2010WithRealIeee1284DeviceId() {
        val detected = CanonModelDetector.detect(
            vendorId = 0x04A9,
            productId = 0x183A,
            deviceId = "SERN:0C7A8F;MFG:Canon;CMD:BJRaster3,IVEC;MDL:G2010 series;CLS:PRINTER;DES:Canon G2010 series;VER:1.040;STA:10;PSE:KLHP82489;CID:CA_BJR520_IJP;",
        )
        assertEquals(CanonModelProfile.G2000_G2010, detected.profile)
        assertEquals("G2010 series", detected.modelName)
        assertEquals("0C7A8F", detected.serial)
        assertTrue(detected.supportsBjraster3)
        assertFalse(detected.isNewerNcceModel)
        assertTrue(detected.profile.defaultSafeBottomMargin)
    }

    @Test
    fun detectsG2000ByPid() {
        val detected = CanonModelDetector.detect(
            vendorId = 0x04A9,
            productId = 0x1795,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.G2000_G2010, detected.profile)
    }

    @Test
    fun flagsNewerNcceModelsForInformation() {
        val detected = CanonModelDetector.detect(
            vendorId = 0x04A9,
            productId = 0x183B,
            deviceId = "MFG:Canon;CMD:BJRaster3,NCCe,IVEC;MDL:G3010 series;",
        )
        assertTrue(detected.isNewerNcceModel)
    }
}
