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

    @Test
    fun detectsFujiXeroxP115bAndP255() {
        for (mdl in listOf(
            "DocuPrint P115 b",
            "Fuji Xerox DocuPrint M115 w",
            "DocuPrint P225 d",
            "FX DocuPrint P265 dw",
        )) {
            val detected = CanonModelDetector.detect(
                vendorId = CanonModelDetector.FUJI_XEROX_VENDOR_ID,
                productId = 0x0138,
                deviceId = "MFG:FUJI XEROX;MDL:$mdl;CMD:PJL,HBP;CLS:PRINTER;",
            )
            assertEquals("Expected FUJI_XEROX_P115B for $mdl", CanonModelProfile.FUJI_XEROX_P115B, detected.profile)
            assertEquals(PrinterProtocolFamily.BROTHER_BRLASER, detected.profile.protocolFamily)
            assertTrue(detected.supportsBrLaser)
            assertFalse(detected.profile.supportsColor)
            assertFalse(detected.profile.supportsQuietMode)
            assertFalse(detected.profile.defaultSafeBottomMargin)
        }

        val fxCmdFallback = CanonModelDetector.detect(
            vendorId = CanonModelDetector.FUJI_XEROX_VENDOR_ID,
            productId = 0x0199,
            deviceId = "MFG:FX;MDL:Laser Printer;CMD:PJL,XL2HB;",
        )
        assertEquals(CanonModelProfile.FUJI_XEROX_P115B, fxCmdFallback.profile)
        assertTrue(fxCmdFallback.supportsBrLaser)

        val p255 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.FUJI_XEROX_VENDOR_ID,
            productId = 0x0150,
            deviceId = "MFG:FUJI XEROX;MDL:DocuPrint P255 d;CMD:PCL5E,PJL;",
        )
        assertEquals(CanonModelProfile.PCL5E_LASER, p255.profile)
        assertEquals(PrinterProtocolFamily.GENERIC_PCL5E, p255.profile.protocolFamily)
        assertTrue(p255.supportsPcl5e)
    }

    @Test
    fun detectsBrotherLaserAndRejectsBrotherInkTank() {
        for ((pid, mdl) in listOf(
            0x0064 to "HL-L2320D series",
            0x0062 to "HL-1110 series",
            0x006A to "HL-1210W series",
            0x0320 to "DCP-1510 series",
            0x0322 to "DCP-L2540DW series",
        )) {
            val byPid = CanonModelDetector.detect(
                vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
                productId = pid,
                deviceId = "",
            )
            assertEquals("Expected BROTHER_LASER for PID 0x${pid.toString(16)}", CanonModelProfile.BROTHER_LASER, byPid.profile)
            assertEquals("Brother", byPid.manufacturer)
            assertTrue(byPid.supportsBrLaser)

            val byMdl = CanonModelDetector.detect(
                vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
                productId = 0x0999,
                deviceId = "MFG:Brother;MDL:$mdl;CMD:PJL,HBP;CLS:PRINTER;",
            )
            assertEquals("Expected BROTHER_LASER for $mdl", CanonModelProfile.BROTHER_LASER, byMdl.profile)
            assertEquals(PrinterProtocolFamily.BROTHER_BRLASER, byMdl.profile.protocolFamily)
            assertTrue(byMdl.supportsBrLaser)
            assertFalse(byMdl.profile.supportsColor)
        }

        val inkTankDcpT420w = CanonModelDetector.detect(
            vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
            productId = 0x0482,
            deviceId = "MFG:Brother;MDL:DCP-T420W;CMD:HBP;CLS:PRINTER;",
        )
        assertFalse(
            "Brother InkTank DCP-T420W must NOT match BROTHER_LASER",
            inkTankDcpT420w.profile == CanonModelProfile.BROTHER_LASER,
        )
        assertFalse(
            "Brother InkTank DCP-T420W must NOT match BROTHER_BRLASER protocol",
            inkTankDcpT420w.profile.protocolFamily == PrinterProtocolFamily.BROTHER_BRLASER,
        )
        assertFalse(inkTankDcpT420w.supportsBrLaser)
    }

    @Test
    fun detectsHp107aAndSamsungQpdlPrinters() {
        val hp107aByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0xE82A,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL, hp107aByPid.profile)
        assertEquals(PrinterProtocolFamily.SAMSUNG_QPDL, hp107aByPid.profile.protocolFamily)
        assertEquals("HP", hp107aByPid.manufacturer)
        assertTrue(hp107aByPid.supportsQpdl)
        assertFalse(hp107aByPid.profile.supportsColor)

        val mfp135a = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x9991,
            deviceId = "MFG:HP;MDL:HP Laser MFP 135a;CMD:SPL,PJL;",
        )
        assertEquals(CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL, mfp135a.profile)
        assertTrue(mfp135a.supportsQpdl)

        val ml2165ByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.SAMSUNG_VENDOR_ID,
            productId = 0x3321,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL, ml2165ByPid.profile)
        assertEquals("Samsung", ml2165ByPid.manufacturer)
        assertTrue(ml2165ByPid.supportsQpdl)

        val m2020 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.SAMSUNG_VENDOR_ID,
            productId = 0x3469,
            deviceId = "MFG:Samsung;MDL:M2020 Series;CMD:QPDL;CLS:PRINTER;",
        )
        assertEquals(CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL, m2020.profile)
        assertTrue(m2020.supportsQpdl)
    }

    @Test
    fun detectsPcl5eOfficeLasersAndExpandedEpsonLSeries() {
        val kyoceraByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.KYOCERA_VENDOR_ID,
            productId = 0x069B,
            deviceId = "MFG:Kyocera;MDL:ECOSYS P2040dn;CMD:PCL5E,PCLXL,PJL;",
        )
        assertEquals(CanonModelProfile.PCL5E_LASER, kyoceraByPid.profile)
        assertEquals(PrinterProtocolFamily.GENERIC_PCL5E, kyoceraByPid.profile.protocolFamily)
        assertTrue(kyoceraByPid.supportsPcl5e)

        val hpP2055 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x2C17,
            deviceId = "MFG:Hewlett-Packard;MDL:HP LaserJet P2055dn;CMD:PCL5,PJL;",
        )
        assertEquals(CanonModelProfile.PCL5E_LASER, hpP2055.profile)
        assertTrue(hpP2055.supportsPcl5e)

        val ricohSp = CanonModelDetector.detect(
            vendorId = CanonModelDetector.RICOH_VENDOR_ID,
            productId = 0x0456,
            deviceId = "MFG:RICOH;MDL:RICOH SP 230DNw;CMD:PCL5E;",
        )
        assertEquals(CanonModelProfile.PCL5E_LASER, ricohSp.profile)
        assertTrue(ricohSp.supportsPcl5e)

        for (mdl in listOf("L120 Series", "L220 Series", "L360 Series", "L3210 Series")) {
            val epson = CanonModelDetector.detect(
                vendorId = 0,
                productId = 0,
                deviceId = "MFG:EPSON;MDL:$mdl;CMD:ESCPR1;",
            )
            assertEquals("Expected EPSON_ECOTANK_L3210 for $mdl", CanonModelProfile.EPSON_ECOTANK_L3210, epson.profile)
            assertTrue(epson.supportsEscpr)
        }

        val l120ByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.EPSON_VENDOR_ID,
            productId = 0x08D1,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.EPSON_ECOTANK_L3210, l120ByPid.profile)
        assertEquals("Epson", l120ByPid.manufacturer)
        assertTrue(l120ByPid.supportsEscpr)
    }
}
