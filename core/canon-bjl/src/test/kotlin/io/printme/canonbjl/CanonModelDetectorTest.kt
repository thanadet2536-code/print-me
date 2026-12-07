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

    @Test
    fun detectsHpLaserJetProM12aAndZjStreamSiblings() {
        val m12aWithDevId = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x942A,
            deviceId = "MFG:Hewlett-Packard;MDL:HP LaserJet Professional M12a;CMD:ZJS,PJL,ACL,HTTP;CLS:PRINTER;DES:HP LaserJet Professional M12a;FWVER:20090924;",
        )
        assertEquals(CanonModelProfile.HP_LASERJET_PRO_M12A, m12aWithDevId.profile)
        assertEquals(PrinterProtocolFamily.HP_ZJSTREAM_Z2, m12aWithDevId.profile.protocolFamily)
        assertFalse(m12aWithDevId.profile.supportsColor)
        assertFalse(m12aWithDevId.profile.supportsQuietMode)
        assertFalse(m12aWithDevId.profile.defaultSafeBottomMargin)
        assertFalse(m12aWithDevId.isNewerNcceModel)
        assertFalse(m12aWithDevId.supportsBjraster3)
        assertTrue(m12aWithDevId.supportsZjStream)
        assertEquals("HP LaserJet Professional M12a", m12aWithDevId.modelName)

        for (pid in listOf(0x942A, 0x952A, 0x002A, 0x032A)) {
            val byPid = CanonModelDetector.detect(
                vendorId = CanonModelDetector.HP_VENDOR_ID,
                productId = pid,
                deviceId = "",
            )
            assertEquals(CanonModelProfile.HP_LASERJET_PRO_M12A, byPid.profile)
            assertEquals("HP", byPid.manufacturer)
        }

        val p1566 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x9999,
            deviceId = "MFG:Hewlett-Packard;MDL:HP LaserJet Pro P1566;CMD:ACL;CLS:PRINTER;",
        )
        assertEquals(CanonModelProfile.HP_LASERJET_PRO_M12A, p1566.profile)

        val p1606dn = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x9998,
            deviceId = "MFG:Hewlett-Packard;MDL:HP LaserJet Professional P1606dn;CMD:ACL;CLS:PRINTER;",
        )
        assertEquals(CanonModelProfile.HP_LASERJET_PRO_M12A, p1606dn.profile)
    }

    @Test
    fun detectsEpsonEcoTankL3210AndSiblings() {
        val l3210 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.EPSON_VENDOR_ID,
            productId = 0x1188,
            deviceId = "MFG:EPSON;CMD:ESCPL2,BDC,D4,D4PX,ESCPR1,END4;MDL:L3210 Series;CLS:PRINTER;DES:EPSON L3210 Series;SERN:XYZ987654;",
        )
        assertEquals(CanonModelProfile.EPSON_ECOTANK_L3210, l3210.profile)
        assertEquals(PrinterProtocolFamily.EPSON_ESCPR, l3210.profile.protocolFamily)
        assertTrue(l3210.profile.supportsColor)
        assertTrue(l3210.profile.supportsQuietMode)
        assertFalse(l3210.profile.defaultSafeBottomMargin)
        assertFalse(l3210.isNewerNcceModel)
        assertFalse(l3210.supportsBjraster3)
        assertFalse(l3210.supportsZjStream)
        assertTrue(l3210.supportsEscpr)
        assertEquals("L3210 Series", l3210.modelName)
        assertEquals("XYZ987654", l3210.serial)

        for (pid in listOf(0x1188, 0x118A, 0x1142)) {
            val byPid = CanonModelDetector.detect(
                vendorId = CanonModelDetector.EPSON_VENDOR_ID,
                productId = pid,
                deviceId = "",
            )
            assertEquals(CanonModelProfile.EPSON_ECOTANK_L3210, byPid.profile)
            assertEquals("Epson", byPid.manufacturer)
        }

        for (mdlName in listOf("L3110 Series", "L3250 Series", "EPSON L1210 Series", "L5290 Series")) {
            val sibling = CanonModelDetector.detect(
                vendorId = CanonModelDetector.EPSON_VENDOR_ID,
                productId = 0x9990,
                deviceId = "MFG:EPSON;MDL:$mdlName;CLS:PRINTER;",
            )
            assertEquals("Expected Epson EcoTank profile for $mdlName", CanonModelProfile.EPSON_ECOTANK_L3210, sibling.profile)
        }

        val genericEpson = CanonModelDetector.detect(
            vendorId = CanonModelDetector.EPSON_VENDOR_ID,
            productId = 0x1234,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.EPSON_ECOTANK_L3210, genericEpson.profile)
        assertTrue(genericEpson.supportsEscpr)
        assertFalse(genericEpson.supportsZjStream)
    }
}
