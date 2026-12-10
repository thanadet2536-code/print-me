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
        assertEquals(CanonModelProfile.G2000_G2010, detected.profile)
        assertTrue(detected.supportsBjraster3)
    }

    @Test
    fun detectsCanonG3000AndG3010WithoutConflictingWithMg3000() {
        val g3000ByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x1794,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.G2000_G2010, g3000ByPid.profile)
        assertEquals(PrinterProtocolFamily.CANON_BJRASTER3, g3000ByPid.profile.protocolFamily)
        assertTrue(g3000ByPid.profile.defaultSafeBottomMargin)
        assertTrue(g3000ByPid.supportsBjraster3)

        val g3000ByModel = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0,
            deviceId = "MFG:Canon;CMD:BJRaster3,IVEC;MDL:G3000 series;",
        )
        assertEquals(CanonModelProfile.G2000_G2010, g3000ByModel.profile)
        assertTrue(g3000ByModel.profile.defaultSafeBottomMargin)

        val g3010ByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x183B,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.G2000_G2010, g3010ByPid.profile)
        assertEquals(PrinterProtocolFamily.CANON_BJRASTER3, g3010ByPid.profile.protocolFamily)
        assertTrue(g3010ByPid.supportsBjraster3)

        val g4010ByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x183D,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.G2000_G2010, g4010ByPid.profile)

        val mg3000 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x180B,
            deviceId = "MFG:Canon;CMD:BJRaster3,IVEC;MDL:MG3000 series;",
        )
        assertEquals(CanonModelProfile.MG2900, mg3000.profile)

        val mg3000ByModelOnly = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0,
            deviceId = "MFG:Canon;MDL:MG3000 series;",
        )
        assertEquals(CanonModelProfile.MG2900, mg3000ByModelOnly.profile)

        val e3100ByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x1828,
            deviceId = "MFG:Canon;MDL:E3100 series;CMD:BJRaster3,IVEC;",
        )
        assertEquals(CanonModelProfile.E3100, e3100ByPid.profile)
    }

    @Test
    fun detectsCanonPwgOverIvecNcceModels() {
        val g3020 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x18BF,
            deviceId = "MFG:Canon;CMD:NCCe,IVEC,URF;MDL:G3020 series;",
        )
        assertEquals(CanonModelProfile.CANON_PIXMA_G3020_NCCE, g3020.profile)
        assertEquals(PrinterProtocolFamily.CANON_IVEC_PWG, g3020.profile.protocolFamily)
        assertTrue(g3020.supportsCanonIvecPwg)
        assertTrue(g3020.isNewerNcceModel)
        assertFalse(g3020.supportsBjraster3)
        assertTrue(g3020.profile.supportsColor)
        assertFalse(g3020.profile.defaultSafeBottomMargin)

        for ((pid, mdl) in listOf(
            0x18BD to "",
            0x18B7 to "TS3400 series",
            0x18BF to "",
        )) {
            val byPid = CanonModelDetector.detect(
                vendorId = CanonModelDetector.CANON_VENDOR_ID,
                productId = pid,
                deviceId = if (mdl.isNotEmpty()) "MFG:Canon;MDL:$mdl;CMD:NCCe,IVEC;" else "",
            )
            assertEquals("Expected G3020_NCCE for PID 0x${pid.toString(16)}", CanonModelProfile.CANON_PIXMA_G3020_NCCE, byPid.profile)
            assertTrue(byPid.supportsCanonIvecPwg)
        }

        val g1020ByModel = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x9999,
            deviceId = "MFG:Canon;MDL:G1020 series;CMD:NCCe,IVEC;",
        )
        assertEquals(CanonModelProfile.CANON_PIXMA_G3020_NCCE, g1020ByModel.profile)
        assertTrue(g1020ByModel.supportsCanonIvecPwg)

        val unknownNcceIvec = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x9998,
            deviceId = "MFG:Canon;MDL:PIXMA Future;CMD:NCCe,IVEC;",
        )
        assertEquals(CanonModelProfile.CANON_PIXMA_G3020_NCCE, unknownNcceIvec.profile)
        assertTrue(unknownNcceIvec.supportsCanonIvecPwg)
        assertTrue(unknownNcceIvec.isNewerNcceModel)
        assertFalse(unknownNcceIvec.supportsBjraster3)
    }

    @Test
    fun detectsBrotherInkTankBrjpcAndPwgModels() {
        val t500wByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
            productId = 0x0394,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.BROTHER_INKTANK_T500W, t500wByPid.profile)
        assertEquals(PrinterProtocolFamily.BROTHER_INKTANK_BRJPC, t500wByPid.profile.protocolFamily)
        assertEquals("Brother", t500wByPid.manufacturer)
        assertTrue(t500wByPid.supportsBrotherInkjet)
        assertFalse(t500wByPid.supportsBrLaser)
        assertTrue(t500wByPid.profile.supportsColor)

        val t500wByModel = CanonModelDetector.detect(
            vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
            productId = 0x0991,
            deviceId = "MFG:Brother;MDL:DCP-T500W;CMD:HBP;CLS:PRINTER;",
        )
        assertEquals(CanonModelProfile.BROTHER_INKTANK_T500W, t500wByModel.profile)
        assertEquals(PrinterProtocolFamily.BROTHER_INKTANK_BRJPC, t500wByModel.profile.protocolFamily)
        assertTrue(t500wByModel.supportsBrotherInkjet)

        for (pid in listOf(0x0393, 0x0395, 0x040F)) {
            val brjpc = CanonModelDetector.detect(
                vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
                productId = pid,
                deviceId = "",
            )
            assertEquals("Expected BROTHER_INKTANK_T500W for PID 0x${pid.toString(16)}", CanonModelProfile.BROTHER_INKTANK_T500W, brjpc.profile)
            assertTrue(brjpc.supportsBrotherInkjet)
        }

        val t420wByPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
            productId = 0x0469,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.BROTHER_INKTANK_T420W, t420wByPid.profile)
        assertEquals(PrinterProtocolFamily.BROTHER_INKTANK_PWG, t420wByPid.profile.protocolFamily)
        assertTrue(t420wByPid.supportsBrotherInkjet)
        assertFalse(t420wByPid.supportsBrLaser)
        assertTrue(t420wByPid.profile.supportsColor)

        for (pid in listOf(0x0465, 0x0468, 0x046B)) {
            val pwg = CanonModelDetector.detect(
                vendorId = CanonModelDetector.BROTHER_VENDOR_ID,
                productId = pid,
                deviceId = "",
            )
            assertEquals("Expected BROTHER_INKTANK_T420W for PID 0x${pid.toString(16)}", CanonModelProfile.BROTHER_INKTANK_T420W, pwg.profile)
            assertEquals(PrinterProtocolFamily.BROTHER_INKTANK_PWG, pwg.profile.protocolFamily)
            assertTrue(pwg.supportsBrotherInkjet)
        }
    }

    @Test
    fun detectsCanonCaptPrintersAndGuardsUnsupportedUfriiLt() {
        val captCases = listOf(
            Triple(0x2676, "Canon LBP2900", CanonCaptModelVariant.LBP2900),
            Triple(0x266A, "LBP3000", CanonCaptModelVariant.LBP3000),
            Triple(0x26DA, "LBP3010", CanonCaptModelVariant.LBP3010),
            Triple(0x271A, "LBP6000/LBP6018", CanonCaptModelVariant.LBP6000),
        )
        for ((pid, mdl, expectedVariant) in captCases) {
            val byPid = CanonModelDetector.detect(
                vendorId = CanonModelDetector.CANON_VENDOR_ID,
                productId = pid,
                deviceId = "",
            )
            assertEquals("Expected CANON_LBP2900_CAPT for PID 0x${pid.toString(16)}", CanonModelProfile.CANON_LBP2900_CAPT, byPid.profile)
            assertEquals(PrinterProtocolFamily.CANON_CAPT, byPid.profile.protocolFamily)
            assertTrue(byPid.supportsCanonCapt)
            assertFalse(byPid.profile.supportsColor)
            assertFalse(byPid.isUnsupportedUfriiModel)
            assertEquals(expectedVariant, CanonModelDetector.resolveCaptVariant(pid, mdl))

            val byMdl = CanonModelDetector.detect(
                vendorId = CanonModelDetector.CANON_VENDOR_ID,
                productId = 0,
                deviceId = "MFG:Canon;MDL:$mdl;CMD:CAPT;",
            )
            assertEquals(CanonModelProfile.CANON_LBP2900_CAPT, byMdl.profile)
            assertTrue(byMdl.supportsCanonCapt)
            assertEquals(expectedVariant, CanonModelDetector.resolveCaptVariant(0, mdl))
        }

        val lbp6030 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x27C0,
            deviceId = "MFG:Canon;CMD:LIPSLX,CPCA;MDL:LBP6030/6040/6018L;",
        )
        assertTrue(lbp6030.isUnsupportedUfriiModel)
        assertFalse(lbp6030.supportsCanonCapt)
        assertFalse(lbp6030.profile == CanonModelProfile.CANON_LBP2900_CAPT)

        val lbp6030ByModelOnly = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0,
            deviceId = "MFG:Canon;CMD:LIPSLX,CPCA;MDL:LBP6030/6040/6018L;",
        )
        assertTrue(lbp6030ByModelOnly.isUnsupportedUfriiModel)
        assertFalse(lbp6030ByModelOnly.supportsCanonCapt)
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
        assertEquals(
            CanonModelProfile.BROTHER_INKTANK_T420W,
            inkTankDcpT420w.profile,
        )
        assertEquals(
            PrinterProtocolFamily.BROTHER_INKTANK_PWG,
            inkTankDcpT420w.profile.protocolFamily,
        )
        assertTrue(inkTankDcpT420w.supportsBrotherInkjet)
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

    @Test
    fun detectsHpInkTank315AndSiblingsWithoutMisroutingPcl5eOrM12a() {
        val byPid = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x1053,
            deviceId = "",
        )
        assertEquals(CanonModelProfile.HP_INK_TANK_315, byPid.profile)
        assertEquals("HP", byPid.manufacturer)
        assertEquals(PrinterProtocolFamily.HP_PCL3GUI2, byPid.profile.protocolFamily)
        assertTrue(byPid.supportsHpPcl3Gui2)
        assertFalse(byPid.supportsPcl5e)
        assertFalse(byPid.supportsZjStream)
        assertTrue(byPid.profile.supportsColor)
        assertFalse(byPid.profile.supportsQuietMode)
        assertTrue(byPid.profile.defaultSafeBottomMargin)

        val real315 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x1053,
            deviceId = "MFG:HP;MDL:Ink Tank 310 series;CMD:PCL3GUI,PCL3,PJL,PCL,DW-PCL,DESKJET,MLC,DOT4,DYN;CLS:PRINTER;SERN:TH12345678;",
        )
        assertEquals(CanonModelProfile.HP_INK_TANK_315, real315.profile)
        assertTrue(real315.supportsHpPcl3Gui2)
        assertFalse(real315.supportsPcl5e)
        assertEquals("Ink Tank 310 series", real315.modelName)
        assertEquals("TH12345678", real315.serial)

        for (mdlName in listOf(
            "HP Ink Tank 315",
            "HP Ink Tank Wireless 415",
            "HP Ink Tank 115",
            "HP Smart Tank 515",
            "DeskJet GT 5810",
            "DeskJet GT 5820 All-in-One",
        )) {
            val byMdl = CanonModelDetector.detect(
                vendorId = CanonModelDetector.HP_VENDOR_ID,
                productId = 0x9999,
                deviceId = "MFG:HP;MDL:$mdlName;CLS:PRINTER;",
            )
            assertEquals("Expected HP_INK_TANK_315 for $mdlName", CanonModelProfile.HP_INK_TANK_315, byMdl.profile)
            assertTrue(byMdl.supportsHpPcl3Gui2)
        }

        val byCmdOnly = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x9998,
            deviceId = "MFG:HP;MDL:Generic Tank Printer;CMD:PCL3GUI,PJL,PCL;CLS:PRINTER;",
        )
        assertEquals(CanonModelProfile.HP_INK_TANK_315, byCmdOnly.profile)
        assertTrue(byCmdOnly.supportsHpPcl3Gui2)
        assertFalse(byCmdOnly.supportsPcl5e)

        // Ensure PCL5e Laser and M12a ZjStream still resolve properly and do not misroute to HP_INK_TANK_315
        val pcl5eHp = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x9997,
            deviceId = "MFG:Hewlett-Packard;MDL:HP LaserJet 1020;CMD:PCL5E,PJL;",
        )
        assertEquals(CanonModelProfile.PCL5E_LASER, pcl5eHp.profile)
        assertTrue(pcl5eHp.supportsPcl5e)
        assertFalse(pcl5eHp.supportsHpPcl3Gui2)

        val m12a = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x942A,
            deviceId = "MFG:Hewlett-Packard;MDL:HP LaserJet Professional M12a;CMD:ZJS,PJL;",
        )
        assertEquals(CanonModelProfile.HP_LASERJET_PRO_M12A, m12a.profile)
        assertTrue(m12a.supportsZjStream)
        assertFalse(m12a.supportsHpPcl3Gui2)
    }
}
