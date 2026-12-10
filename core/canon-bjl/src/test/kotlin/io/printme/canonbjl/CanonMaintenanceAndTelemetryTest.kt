// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream

class CanonMaintenanceAndTelemetryTest {

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, from: Int = 0): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in from..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    @Test
    fun resolveProtocolSelectsIvecXmlOrBjlClassicAndHonorsManualOverride() {
        assertEquals(
            MaintenanceProtocol.BJL_CLASSIC,
            CanonMaintenance.resolveProtocol(CanonModelProfile.MP287, productId = 0x1746, modelName = "MP280 series"),
        )
        assertEquals(
            MaintenanceProtocol.BJL_CLASSIC,
            CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0x1795, modelName = "G2000 series"),
        )
        assertEquals(
            MaintenanceProtocol.BJL_CLASSIC,
            CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0x1794, modelName = "G3000 series"),
        )
        assertEquals(
            MaintenanceProtocol.IVEC_XML,
            CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0x183A, modelName = "G2010 series"),
        )
        assertEquals(
            MaintenanceProtocol.IVEC_XML,
            CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0x1839, modelName = "G1010 series"),
        )
        assertEquals(
            MaintenanceProtocol.IVEC_XML,
            CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0x183B, modelName = "G3010 series"),
        )
        assertEquals(
            MaintenanceProtocol.IVEC_XML_V2,
            CanonMaintenance.resolveProtocol(CanonModelProfile.CANON_PIXMA_G3020_NCCE, productId = 0x18BF, modelName = "G3020 series"),
        )
        assertEquals(
            MaintenanceProtocol.IVEC_XML,
            CanonMaintenance.resolveProtocol(CanonModelProfile.E3100, productId = 0x183B, modelName = "E3100 series"),
        )
        assertEquals(
            MaintenanceProtocol.IVEC_XML,
            CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0, modelName = "Canon G3010"),
        )
        assertEquals(
            MaintenanceProtocol.IVEC_XML,
            CanonMaintenance.resolveProtocol(CanonModelProfile.MP287, productId = 0x1746, modelName = "MP287", override = MaintenanceProtocol.IVEC_XML),
        )
        assertEquals(
            MaintenanceProtocol.BJL_CLASSIC,
            CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0x183A, modelName = "G2010 series", override = MaintenanceProtocol.BJL_CLASSIC),
        )
    }

    @Test
    fun ivecXmlPayloadUsesExactNulPaddingAfterStartJob() {
        val jobId = "00000042"
        val expectedStartXml =
            """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>StartJob</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$jobId</ivec:jobID><ivec:bidi>0</ivec:bidi><ivec:jobname/><ivec:username/><ivec:computername/><ivec:job_description><![CDATA[1]]></ivec:job_description></ivec:param_set></ivec:contents></cmd>"""
        val expectedStartBytes = expectedStartXml.toByteArray(Charsets.US_ASCII)

        val deepPayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.CLEAN_DEEP,
            inkGroup = InkGroup.BLACK,
            resolvedProtocol = MaintenanceProtocol.IVEC_XML,
            jobId = jobId,
        )
        assertTrue(deepPayload.size > expectedStartBytes.size * 2)
        assertArrayEquals(expectedStartBytes, deepPayload.copyOfRange(0, expectedStartBytes.size))
        for (i in expectedStartBytes.size until expectedStartBytes.size * 2) {
            assertEquals("Expected 0x00 NUL byte at index $i", 0x00.toByte(), deepPayload[i])
        }
        val tail = String(
            deepPayload,
            expectedStartBytes.size * 2,
            deepPayload.size - expectedStartBytes.size * 2,
            Charsets.US_ASCII,
        )
        assertTrue(tail.startsWith("""<?xml version="1.0" encoding="utf-8"?><cmd """))
        assertTrue(tail.contains("""<ivec:operation>Cleaning</ivec:operation>"""))
        assertTrue(tail.contains("""<ivec:param_set servicetype="maintenance">"""))
        assertTrue(tail.contains("""<ivec:inkgroup>black</ivec:inkgroup>"""))
        assertTrue(tail.contains("""<ivec:type>deep</ivec:type>"""))
        assertTrue(tail.contains("""<ivec:operation>EndJob</ivec:operation>"""))

        val regularPayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.CLEAN_REGULAR,
            inkGroup = InkGroup.ALL,
            resolvedProtocol = MaintenanceProtocol.IVEC_XML,
            jobId = jobId,
        )
        val regularTail = String(
            regularPayload,
            expectedStartBytes.size * 2,
            regularPayload.size - expectedStartBytes.size * 2,
            Charsets.US_ASCII,
        )
        assertTrue(regularTail.contains("""<ivec:inkgroup>all</ivec:inkgroup>"""))
        assertTrue(regularTail.contains("""<ivec:type>regular</ivec:type>"""))

        val nozzlePayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.NOZZLE_CHECK,
            inkGroup = InkGroup.ALL,
            resolvedProtocol = MaintenanceProtocol.IVEC_XML,
            jobId = jobId,
        )
        val nozzleTail = String(
            nozzlePayload,
            expectedStartBytes.size * 2,
            nozzlePayload.size - expectedStartBytes.size * 2,
            Charsets.US_ASCII,
        )
        assertTrue(nozzleTail.contains("""<ivec:operation>TestPrint</ivec:operation>"""))
        assertTrue(nozzleTail.contains("""<ivec:type>nozzle_check</ivec:type>"""))

        val statusPayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.STATUS_REFRESH,
            resolvedProtocol = MaintenanceProtocol.IVEC_XML,
        )
        assertArrayEquals(IvecCommands.GET_STATUS.toByteArray(Charsets.US_ASCII), statusPayload)
    }

    @Test
    fun bjlClassicPayloadMatchesExactWireFormat() {
        val escPrefix = byteArrayOf(0x1B, 0x5B, 0x4B, 0x02, 0x00, 0x00, 0x1F)
        val startV1 = IvecCommands.START_JOB_V1.toByteArray(Charsets.US_ASCII)
        val shiftV1 = IvecCommands.MODE_SHIFT_V1.toByteArray(Charsets.US_ASCII)
        val endV1 = IvecCommands.END_JOB_V1.toByteArray(Charsets.US_ASCII)

        val deepAll = CanonMaintenance.buildPayload(
            action = MaintenanceAction.CLEAN_DEEP,
            inkGroup = InkGroup.ALL,
            resolvedProtocol = MaintenanceProtocol.BJL_CLASSIC,
        )
        val expectedDeep = startV1 + shiftV1 + escPrefix +
            "BJLSTART\n@Cleaning=2ALL\nBJLEND\n".toByteArray(Charsets.US_ASCII) + endV1
        assertArrayEquals(expectedDeep, deepAll)

        val regColor = CanonMaintenance.buildPayload(
            action = MaintenanceAction.CLEAN_REGULAR,
            inkGroup = InkGroup.COLOR,
            resolvedProtocol = MaintenanceProtocol.BJL_CLASSIC,
        )
        assertTrue(indexOfBytes(regColor, "BJLSTART\n@Cleaning=1COLOR\nBJLEND\n".toByteArray(Charsets.US_ASCII)) >= 0)

        val nozzle = CanonMaintenance.buildPayload(
            action = MaintenanceAction.NOZZLE_CHECK,
            resolvedProtocol = MaintenanceProtocol.BJL_CLASSIC,
        )
        assertTrue(indexOfBytes(nozzle, "BJLSTART\n@TestPrint=NozzleCheck\nBJLEND\n".toByteArray(Charsets.US_ASCII)) >= 0)

        val roller = CanonMaintenance.buildPayload(
            action = MaintenanceAction.ROLLER_CLEAN,
            resolvedProtocol = MaintenanceProtocol.BJL_CLASSIC,
        )
        assertTrue(indexOfBytes(roller, (escPrefix + "BJLSTART\n@RollerCleaning=1\nBJLEND\n".toByteArray(Charsets.US_ASCII))) >= 0)

        val bottom = CanonMaintenance.buildPayload(
            action = MaintenanceAction.BOTTOM_PLATE_CLEAN,
            resolvedProtocol = MaintenanceProtocol.BJL_CLASSIC,
        )
        assertTrue(indexOfBytes(bottom, (escPrefix + "BJLSTART\n@BottomPlateCleaning=1\nBJLEND\n".toByteArray(Charsets.US_ASCII))) >= 0)

        val quietOn = CanonMaintenance.buildPayload(
            action = MaintenanceAction.QUIET_MODE_ON,
            resolvedProtocol = MaintenanceProtocol.BJL_CLASSIC,
        )
        assertTrue(indexOfBytes(quietOn, "BJLSTART\nControlMode=Common\nSetSilent=ON\nBJLEND\n".toByteArray(Charsets.US_ASCII)) >= 0)

        val quietOff = CanonMaintenance.buildPayload(
            action = MaintenanceAction.QUIET_MODE_OFF,
            resolvedProtocol = MaintenanceProtocol.AUTO,
        )
        assertTrue(indexOfBytes(quietOff, "BJLSTART\nControlMode=Common\nSetSilent=OFF\nBJLEND\n".toByteArray(Charsets.US_ASCII)) >= 0)
    }

    @Test
    fun ncceModelsAreUnlockedWithIvecXmlV2WhileUnknownUrfNcceAndManualBjr3StayGuarded() {
        fun detectedWith(
            modelName: String,
            isNewerNcceModel: Boolean = false,
            supportsBjraster3: Boolean = true,
            productId: Int = 0,
            profile: CanonModelProfile = CanonModelProfile.G2000_G2010,
        ) = DetectedPrinterInfo(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = productId,
            rawDeviceId = "",
            manufacturer = "Canon",
            modelName = modelName,
            commands = emptyList(),
            serial = "SER123",
            profile = profile,
            matchedBy = "test",
            isNewerNcceModel = isNewerNcceModel,
            supportsBjraster3 = supportsBjraster3,
        )

        for ((pid, ncceModel) in listOf(
            0x18BD to "Canon G2020",
            0x18BF to "G3020 series",
            0x18B7 to "Canon TS3400",
        )) {
            val detected = CanonModelDetector.detect(
                vendorId = CanonModelDetector.CANON_VENDOR_ID,
                productId = pid,
                deviceId = "MFG:Canon;MDL:$ncceModel;CMD:NCCe,IVEC;",
            )
            assertEquals(CanonModelProfile.CANON_PIXMA_G3020_NCCE, detected.profile)
            assertFalse("Expected $ncceModel to be unlocked", CanonMaintenance.isUnsupportedNcceModel(detected))
            assertNull(CanonMaintenance.unsupportedModelReasonThai(detected))
            assertEquals(
                "Expected $ncceModel to resolve to IVEC_XML_V2",
                MaintenanceProtocol.IVEC_XML_V2,
                CanonMaintenance.resolveProtocol(detected.profile, productId = pid, modelName = detected.modelName),
            )

            val forcedBjr3 = detectedWith(modelName = ncceModel, productId = pid, profile = CanonModelProfile.G2000_G2010)
            assertTrue("Forcing BJRaster3 profile onto $ncceModel must stay blocked", CanonMaintenance.isUnsupportedNcceModel(forcedBjr3))
        }

        val cmdNcceOnly = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0,
            deviceId = "MFG:Canon;MDL:Future PIXMA;CMD:NCCe,URF;",
        )
        assertTrue(cmdNcceOnly.isNewerNcceModel)
        assertFalse(cmdNcceOnly.supportsBjraster3)
        assertTrue(CanonMaintenance.isUnsupportedNcceModel(cmdNcceOnly))
        assertNotNull(CanonMaintenance.unsupportedModelReasonThai(cmdNcceOnly))

        val explicitFlagNcce = detectedWith(
            modelName = "Canon PIXMA Custom",
            isNewerNcceModel = true,
            supportsBjraster3 = false,
        )
        assertTrue(CanonMaintenance.isUnsupportedNcceModel(explicitFlagNcce))

        for ((ivecModel, pid) in listOf("Canon G2010" to 0x183A, "Canon G1010" to 0x1839, "Canon G3010" to 0x183B)) {
            val info = detectedWith(modelName = ivecModel, productId = pid)
            assertFalse("Expected $ivecModel to be supported", CanonMaintenance.isUnsupportedNcceModel(info))
            assertEquals(
                "Expected $ivecModel to resolve to IVEC_XML via IVEC_MODEL_REGEX",
                MaintenanceProtocol.IVEC_XML,
                CanonMaintenance.resolveProtocol(CanonModelProfile.G2000_G2010, productId = 0, modelName = ivecModel),
            )
        }
    }

    @Test
    fun ivecXmlV2BuildsUnpaddedPayloadsWithJobId2AndSupportsRollerAndPlatenClean() {
        for (supported in listOf(
            MaintenanceAction.STATUS_REFRESH,
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.CLEAN_REGULAR,
            MaintenanceAction.CLEAN_DEEP,
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
        )) {
            assertTrue(CanonMaintenance.isActionSupported(supported, MaintenanceProtocol.IVEC_XML_V2))
            assertNull(CanonMaintenance.unsupportedActionReasonThai(supported, MaintenanceProtocol.IVEC_XML_V2))
        }
        for (unsupported in listOf(MaintenanceAction.QUIET_MODE_ON, MaintenanceAction.QUIET_MODE_OFF)) {
            assertFalse(CanonMaintenance.isActionSupported(unsupported, MaintenanceProtocol.IVEC_XML_V2))
            assertNotNull(CanonMaintenance.unsupportedActionReasonThai(unsupported, MaintenanceProtocol.IVEC_XML_V2))
            try {
                CanonMaintenance.buildPayload(action = unsupported, resolvedProtocol = MaintenanceProtocol.IVEC_XML_V2)
                fail("Expected IllegalArgumentException for $unsupported on IVEC_XML_V2")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        val statusPayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.STATUS_REFRESH,
            resolvedProtocol = MaintenanceProtocol.IVEC_XML_V2,
        )
        assertArrayEquals(IvecCommands.GET_STATUS.toByteArray(Charsets.US_ASCII), statusPayload)

        val nozzleBytes = CanonMaintenance.buildPayload(
            action = MaintenanceAction.NOZZLE_CHECK,
            resolvedProtocol = MaintenanceProtocol.IVEC_XML_V2,
        )
        assertFalse("IVEC_XML_V2 must NOT emit NUL padding", nozzleBytes.any { it == 0x00.toByte() })
        val nozzleStr = String(nozzleBytes, Charsets.UTF_8)
        assertTrue(nozzleStr.contains("<vcn:host_environment>linux</vcn:host_environment>"))
        assertTrue(nozzleStr.contains("<ivec:operation>SetJobConfiguration</ivec:operation>"))
        assertTrue(nozzleStr.contains("<ivec:jobID>00000002</ivec:jobID>"))
        assertTrue(nozzleStr.contains("<ivec:operation>TestPrint</ivec:operation>"))
        assertTrue(nozzleStr.contains("<ivec:type>nozzle_check</ivec:type>"))
        assertTrue(nozzleStr.contains("<ivec:operation>EndJob</ivec:operation>"))

        val deepColorStr = String(
            CanonMaintenance.buildPayload(
                action = MaintenanceAction.CLEAN_DEEP,
                inkGroup = InkGroup.COLOR,
                resolvedProtocol = MaintenanceProtocol.IVEC_XML_V2,
            ),
            Charsets.UTF_8,
        )
        assertTrue(deepColorStr.contains("<ivec:operation>Cleaning</ivec:operation>"))
        assertTrue(deepColorStr.contains("<ivec:type>deep</ivec:type>"))
        assertTrue("Deep cleaning COLOR should coerce to all on G3020", deepColorStr.contains("<ivec:inkgroup>all</ivec:inkgroup>"))
        assertTrue(deepColorStr.contains("<ivec:jobID>00000002</ivec:jobID>"))

        val deepBlackStr = String(
            CanonMaintenance.buildPayload(
                action = MaintenanceAction.CLEAN_DEEP,
                inkGroup = InkGroup.BLACK,
                resolvedProtocol = MaintenanceProtocol.IVEC_XML_V2,
            ),
            Charsets.UTF_8,
        )
        assertTrue(deepBlackStr.contains("<ivec:inkgroup>black</ivec:inkgroup>"))

        val rollerStr = String(
            CanonMaintenance.buildPayload(
                action = MaintenanceAction.ROLLER_CLEAN,
                resolvedProtocol = MaintenanceProtocol.IVEC_XML_V2,
            ),
            Charsets.UTF_8,
        )
        assertTrue(rollerStr.contains("<ivec:operation>RollerCleaning</ivec:operation>"))
        assertTrue(rollerStr.contains("<ivec:type>roller</ivec:type>"))
        assertTrue(rollerStr.contains("<ivec:jobID>00000002</ivec:jobID>"))

        val platenStr = String(
            CanonMaintenance.buildPayload(
                action = MaintenanceAction.BOTTOM_PLATE_CLEAN,
                resolvedProtocol = MaintenanceProtocol.IVEC_XML_V2,
            ),
            Charsets.UTF_8,
        )
        assertTrue(platenStr.contains("<ivec:operation>RollerCleaning</ivec:operation>"))
        assertTrue(platenStr.contains("<ivec:type>platen</ivec:type>"))
        assertTrue(platenStr.contains("<ivec:jobID>00000002</ivec:jobID>"))
    }

    @Test
    fun ivecXmlRejectsUnsupportedMaintenanceActionsWithoutBjlFallback() {
        val unsupported = listOf(
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF,
        )
        for (action in unsupported) {
            assertFalse(
                "Expected $action to be unsupported on IVEC_XML",
                CanonMaintenance.isActionSupported(action, MaintenanceProtocol.IVEC_XML),
            )
            val reason = CanonMaintenance.unsupportedActionReasonThai(action, MaintenanceProtocol.IVEC_XML)
            assertNotNull(reason)
            assertTrue(reason!!.contains("IVEC XML"))

            try {
                CanonMaintenance.buildPayload(
                    action = action,
                    resolvedProtocol = MaintenanceProtocol.IVEC_XML,
                )
                fail("Expected IllegalArgumentException for $action on IVEC_XML")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message?.contains("IVEC XML") == true)
            }

            assertTrue(
                "Expected $action to be supported on BJL_CLASSIC",
                CanonMaintenance.isActionSupported(action, MaintenanceProtocol.BJL_CLASSIC),
            )
            assertNull(CanonMaintenance.unsupportedActionReasonThai(action, MaintenanceProtocol.BJL_CLASSIC))
        }

        val supportedIvec = listOf(
            MaintenanceAction.STATUS_REFRESH,
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.CLEAN_REGULAR,
            MaintenanceAction.CLEAN_DEEP,
        )
        for (action in supportedIvec) {
            assertTrue(CanonMaintenance.isActionSupported(action, MaintenanceProtocol.IVEC_XML))
            assertNull(CanonMaintenance.unsupportedActionReasonThai(action, MaintenanceProtocol.IVEC_XML))
        }
    }

    @Test
    fun hardwareGuidesProvideThaiCheatSheetsForAllFamilies() {
        val g2010 = CanonMaintenance.guideFor(CanonModelProfile.G2000_G2010, productId = 0x183A, modelName = "Canon G2010")
        assertTrue(g2010.entries.any { it.codeOrSignal == "เลข 9" })
        assertTrue(g2010.entries.any { it.codeOrSignal.contains("10") })
        assertTrue(g2010.entries.any { it.codeOrSignal == "เลข 11" })
        assertEquals(
            listOf("เลข 1", "เลข 2", "เลข 3", "เลข 4 / 5", "เลข 6", "เลข 7", "เลข 8 / Stop 5 วิ", "เลข 9", "เลข 10", "เลข 11"),
            g2010.entries.map { it.codeOrSignal },
        )
        assertTrue(g2010.inkNoteThai.contains("ช่องใส"))

        val g2000 = CanonMaintenance.guideFor(CanonModelProfile.G2000_G2010, productId = 0x1795, modelName = "G2000 series")
        assertTrue(g2000.entries.any { it.codeOrSignal.contains("กระพริบ 3") })
        assertTrue(g2000.inkNoteThai.contains("5 วินาที"))

        val g3010 = CanonMaintenance.guideFor(CanonModelProfile.G2000_G2010, productId = 0x183B, modelName = "G3010 series")
        assertTrue(g3010.familyTitle.contains("G3010"))
        assertEquals(g2010.entries.size, g3010.entries.size)

        val g3000 = CanonMaintenance.guideFor(CanonModelProfile.G2000_G2010, productId = 0x1794, modelName = "G3000 series")
        assertTrue(g3000.familyTitle.contains("G3000"))
        assertTrue(g3000.entries.any { it.codeOrSignal.contains("กระพริบ 3") })

        val g3020 = CanonMaintenance.guideFor(CanonModelProfile.CANON_PIXMA_G3020_NCCE, productId = 0x18BF, modelName = "G3020 series")
        assertTrue(g3020.familyTitle.contains("G3020"))
        assertTrue(g3020.inkNoteThai.contains("GI-71"))
        assertTrue(g3020.inkNoteThai.contains("MC-G02"))

        val t500w = CanonMaintenance.guideFor(CanonModelProfile.BROTHER_INKTANK_T500W, productId = 0x0394, modelName = "DCP-T500W")
        assertTrue(t500w.familyTitle.contains("DCP-T500W"))
        assertTrue(t500w.inkNoteThai.contains("BT6000BK"))
        assertTrue(t500w.entries.any { it.codeOrSignal.contains("46") })

        val t420w = CanonMaintenance.guideFor(CanonModelProfile.BROTHER_INKTANK_T420W, productId = 0x0469, modelName = "DCP-T420W")
        assertTrue(t420w.familyTitle.contains("DCP-T420W"))
        assertTrue(t420w.inkNoteThai.contains("BTD60BK"))
        assertTrue(t420w.entries.any { it.stepsThai.contains("Ink Flush") || it.title.contains("Ink Flush") })

        val captGuide = CanonMaintenance.guideFor(CanonModelProfile.CANON_LBP2900_CAPT, productId = 0x2676, modelName = "Canon LBP2900")
        assertTrue(captGuide.familyTitle.contains("LBP2900"))
        assertTrue(captGuide.inkNoteThai.contains("303"))
        assertTrue(captGuide.inkNoteThai.contains("325"))

        val mp287 = CanonMaintenance.guideFor(CanonModelProfile.MP287, productId = 0x1746, modelName = "MP287")
        val codes = mp287.entries.joinToString(" ") { it.codeOrSignal }
        assertTrue(codes.contains("A") && codes.contains("H") && codes.contains("Y") && codes.contains("U") && codes.contains("L"))

        val mg = CanonMaintenance.guideFor(CanonModelProfile.MG2400)
        assertTrue(mg.entries.isNotEmpty())
        assertTrue(mg.inkNoteThai.isNotBlank())
    }

    @Test
    fun statusParserDecodesCirAndCtkInkTelemetry() {
        val cirXml = """<cmd><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set><ivec:response>OK</ivec:response><ivec:state>Idle</ivec:state><ivec:response_detail>CIR:CL=040,BK=UK;</ivec:response_detail></ivec:param_set></ivec:contents></cmd>"""
        val cirStatus = IvecStatusParser.parse(cirXml)!!
        assertEquals("40%", cirStatus.inkStatuses["CL"])
        assertEquals("ไม่ทราบระดับ (UK)", cirStatus.inkStatuses["BK"])
        assertFalse(cirStatus.isInkLowOrOut)
        assertFalse(cirStatus.isError)

        val fourTankXml = """<cmd><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set><ivec:response>OK</ivec:response><ivec:state>Online</ivec:state><ivec:response_detail>CIR:BK=100,C=080,M=020,Y=100;</ivec:response_detail></ivec:param_set></ivec:contents></cmd>"""
        val fourTank = IvecStatusParser.parse(fourTankXml)!!
        assertEquals(mapOf("BK" to "100%", "C" to "80%", "M" to "20%", "Y" to "100%"), fourTank.inkStatuses)
        assertFalse(fourTank.isInkLowOrOut)

        val ctkXml = """<cmd><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set><ivec:response>OK</ivec:response><ivec:state>Idle</ivec:state><ivec:response_detail>CTK:CL,LOW,/,BK,SETZ;</ivec:response_detail></ivec:param_set></ivec:contents></cmd>"""
        val ctkStatus = IvecStatusParser.parse(ctkXml)!!
        assertEquals("ใกล้หมด", ctkStatus.inkStatuses["CL"])
        assertEquals("ปกติ", ctkStatus.inkStatuses["BK"])
        assertTrue(ctkStatus.isInkLowOrOut)

        val ctkOutXml = """<cmd><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set><ivec:response>OK</ivec:response><ivec:state>Idle</ivec:state><ivec:response_detail>CTK:BK,OUT,/,C,IO,/,M,IUK,/,Y,UK;</ivec:response_detail></ivec:param_set></ivec:contents></cmd>"""
        val ctkOut = IvecStatusParser.parse(ctkOutXml)!!
        assertEquals("หมด", ctkOut.inkStatuses["BK"])
        assertEquals("หมด", ctkOut.inkStatuses["C"])
        assertEquals("ไม่ทราบระดับ (UK)", ctkOut.inkStatuses["M"])
        assertEquals("ไม่ทราบระดับ (UK)", ctkOut.inkStatuses["Y"])
        assertTrue(ctkOut.isInkLowOrOut)

        val combinedXml = """<cmd><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set><ivec:response>OK</ivec:response><ivec:state>Idle</ivec:state><ivec:response_detail>CIR:CL=040,BK=UK;CTK:CL,LOW,/,BK,SETZ;</ivec:response_detail></ivec:param_set></ivec:contents></cmd>"""
        val combined = IvecStatusParser.parse(combinedXml)!!
        assertEquals("40%", combined.inkStatuses["CL"])
        assertEquals("ไม่ทราบระดับ (UK)", combined.inkStatuses["BK"])
        assertTrue(combined.isInkLowOrOut)
    }

    @Test
    fun statusParserMapsCanonSupportCodesAndRecoveryHints() {
        fun parseCode(code: String, state: String = "AttentionRequired"): CanonPrinterStatus {
            val xml = """<cmd><ivec:contents><ivec:operation>GetStatusResponse</ivec:operation><ivec:param_set><ivec:response>OK</ivec:response><ivec:state>$state</ivec:state><vcn:support_code>$code</vcn:support_code></ivec:param_set></ivec:contents></cmd>"""
            return IvecStatusParser.parse(xml)!!
        }

        val s1688 = parseCode("1688")
        assertTrue(s1688.isInkLowOrOut)
        assertTrue(s1688.isError)
        assertFalse(s1688.isAbsorberWarning)
        assertNotNull(s1688.recoveryHint)
        assertTrue(s1688.recoveryHint!!.contains("5 วินาที"))

        val s1700 = parseCode("1700", state = "Warning")
        assertTrue(s1700.isAbsorberWarning)
        assertFalse(s1700.isError)
        assertNotNull(s1700.recoveryHint)
        assertTrue(s1700.humanMessage.contains("ใกล้เต็ม"))

        val s5B00 = parseCode("5B00")
        assertTrue(s5B00.isAbsorberWarning)
        assertTrue(s5B00.isError)
        assertNotNull(s5B00.recoveryHint)
        assertTrue(s5B00.humanMessage.contains("เต็มแล้ว"))

        val s5100 = parseCode("5100")
        assertTrue(s5100.isError)
        assertFalse(s5100.isAbsorberWarning)
        assertNotNull(s5100.recoveryHint)

        val sB200 = parseCode("B200")
        assertTrue(sB200.isError)
        assertNotNull(sB200.recoveryHint)

        for (code in listOf("1200", "1300", "1401", "1403", "1485", "1686", "1687", "1701", "5B01")) {
            val parsed = parseCode(code, state = if (code == "1701") "Warning" else "AttentionRequired")
            assertNotNull("Expected recoveryHint for $code", parsed.recoveryHint)
        }
    }

    @Test
    fun encoderRespectsQuietModeOverrideWithoutBreakingDefaultBytes() {
        fun encodeAndCheckBjl(profile: CanonModelProfile, quietOverride: Boolean?): String {
            val out = ByteArrayOutputStream()
            val enc = CanonBjlEncoder(
                out = out,
                profile = profile,
                paperSize = PaperSize.A4,
                printMode = PrintMode.FAST_300_MONO,
                quietModeOverride = quietOverride,
            )
            enc.startJob()
            enc.beginPage()
            enc.addBlankLines(8)
            enc.endPage()
            enc.endJob()
            return String(out.toByteArray(), Charsets.ISO_8859_1)
        }

        val g2000Default = encodeAndCheckBjl(CanonModelProfile.G2000_G2010, null)
        assertFalse(g2000Default.contains("SetSilent="))

        val g2000QuietOn = encodeAndCheckBjl(CanonModelProfile.G2000_G2010, true)
        assertTrue(g2000QuietOn.contains("BJLSTART\nControlMode=Common\nSetSilent=ON\nBJLEND\n"))

        val mp287Default = encodeAndCheckBjl(CanonModelProfile.MP287, null)
        assertTrue(mp287Default.contains("BJLSTART\nControlMode=Common\nSetSilent=OFF\nBJLEND\n"))

        val mp287QuietOn = encodeAndCheckBjl(CanonModelProfile.MP287, true)
        assertTrue(mp287QuietOn.contains("BJLSTART\nControlMode=Common\nSetSilent=ON\nBJLEND\n"))
        assertFalse(mp287QuietOn.contains("SetSilent=OFF"))

        val defaultOpts = PrintOptions()
        assertFalse(defaultOpts.quietMode)
        assertEquals(LayoutMode.SINGLE, defaultOpts.layoutMode)
        assertEquals(LayoutMode.TWO_UP, LayoutMode.fromId("two_up"))
        assertEquals(MaintenanceProtocol.AUTO, MaintenanceProtocol.fromId("unknown"))
        assertEquals(InkGroup.ALL, InkGroup.fromId(null))
        assertEquals(MaintenanceAction.STATUS_REFRESH, MaintenanceAction.fromId(null))
    }

    @Test
    fun hpLaserJetProUsesHpPjlGatesInkjetCommandsAndProvidesGuide() {
        val detected = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x942A,
            deviceId = "MFG:Hewlett-Packard;MDL:HP LaserJet Professional M12a;CMD:ZJS,PJL,ACL,HTTP;",
        )
        assertFalse(CanonMaintenance.isUnsupportedNcceModel(detected))

        assertEquals(
            MaintenanceProtocol.HP_PJL,
            CanonMaintenance.resolveProtocol(
                profile = CanonModelProfile.HP_LASERJET_PRO_M12A,
                productId = 0x942A,
                modelName = detected.modelName,
                override = MaintenanceProtocol.BJL_CLASSIC,
            ),
        )

        assertTrue(CanonMaintenance.isActionSupported(MaintenanceAction.STATUS_REFRESH, MaintenanceProtocol.HP_PJL))
        assertNull(CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.STATUS_REFRESH, MaintenanceProtocol.HP_PJL))
        val statusPayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.STATUS_REFRESH,
            resolvedProtocol = MaintenanceProtocol.HP_PJL,
        )
        assertArrayEquals(HpPjlCommands.INFO_STATUS.toByteArray(Charsets.US_ASCII), statusPayload)

        val unsupportedForHp = listOf(
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.CLEAN_REGULAR,
            MaintenanceAction.CLEAN_DEEP,
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF,
        )
        for (action in unsupportedForHp) {
            assertFalse(CanonMaintenance.isActionSupported(action, MaintenanceProtocol.HP_PJL))
            val reason = CanonMaintenance.unsupportedActionReasonThai(action, MaintenanceProtocol.HP_PJL)
            assertNotNull(reason)
            assertTrue(reason!!.contains("79A"))
            try {
                CanonMaintenance.buildPayload(action = action, resolvedProtocol = MaintenanceProtocol.HP_PJL)
                fail("Expected IllegalArgumentException for $action on HP_PJL")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        val guide = CanonMaintenance.guideFor(
            profile = CanonModelProfile.HP_LASERJET_PRO_M12A,
            productId = 0x942A,
            modelName = "HP LaserJet Professional M12a",
        )
        assertTrue(guide.familyTitle.contains("M12a"))
        assertTrue(guide.inkNoteThai.contains("CF279A"))
        assertTrue(guide.entries.any { it.codeOrSignal.contains("Smart Install") })
        assertTrue(guide.entries.any { it.codeOrSignal.contains("Paper Jam") })
    }

    @Test
    fun epsonEcoTankUsesEpsonRemoteProtocolAndProvidesL3210Guide() {
        val detected = CanonModelDetector.detect(
            vendorId = CanonModelDetector.EPSON_VENDOR_ID,
            productId = 0x1188,
            deviceId = "MFG:EPSON;CMD:ESCPL2,BDC,D4,D4PX,ESCPR1,END4;MDL:L3210 Series;",
        )
        assertFalse(CanonMaintenance.isUnsupportedNcceModel(detected))

        assertEquals(
            MaintenanceProtocol.EPSON_REMOTE,
            CanonMaintenance.resolveProtocol(
                profile = CanonModelProfile.EPSON_ECOTANK_L3210,
                productId = 0x1188,
                modelName = detected.modelName,
                override = MaintenanceProtocol.BJL_CLASSIC,
            ),
        )

        for (supported in listOf(
            MaintenanceAction.STATUS_REFRESH,
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.CLEAN_REGULAR,
        )) {
            assertTrue(CanonMaintenance.isActionSupported(supported, MaintenanceProtocol.EPSON_REMOTE))
            assertNull(CanonMaintenance.unsupportedActionReasonThai(supported, MaintenanceProtocol.EPSON_REMOTE))
            val payload = CanonMaintenance.buildPayload(
                action = supported,
                resolvedProtocol = MaintenanceProtocol.EPSON_REMOTE,
            )
            assertTrue(payload.isNotEmpty())
        }

        for (unsupported in listOf(
            MaintenanceAction.CLEAN_DEEP,
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF,
        )) {
            assertFalse(CanonMaintenance.isActionSupported(unsupported, MaintenanceProtocol.EPSON_REMOTE))
            assertNotNull(CanonMaintenance.unsupportedActionReasonThai(unsupported, MaintenanceProtocol.EPSON_REMOTE))
            try {
                CanonMaintenance.buildPayload(action = unsupported, resolvedProtocol = MaintenanceProtocol.EPSON_REMOTE)
                fail("Expected IllegalArgumentException for $unsupported on EPSON_REMOTE")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        val guide = CanonMaintenance.guideFor(
            profile = CanonModelProfile.EPSON_ECOTANK_L3210,
            productId = 0x1188,
            modelName = "L3210 Series",
        )
        assertTrue(guide.familyTitle.contains("L3210"))
        assertTrue(guide.inkNoteThai.contains("003"))
        assertTrue(guide.entries.any { it.codeOrSignal.contains("Stop + Power") })
        assertTrue(guide.entries.any { it.codeOrSignal.contains("E-11") })
    }

    @Test
    fun systemPrintPageRangeResolutionHandlesSubsetsAndPreFilteredPdfs() {
        assertEquals("", PageRangeParser.resolveSystemPrintPageRange(emptyList(), 4))
        assertEquals("", PageRangeParser.resolveSystemPrintPageRange(listOf(0..Int.MAX_VALUE), 4))
        assertEquals("", PageRangeParser.resolveSystemPrintPageRange(listOf(0..3), 4))
        assertEquals("1-3", PageRangeParser.resolveSystemPrintPageRange(listOf(0..2), 4))
        assertEquals("1-2,4", PageRangeParser.resolveSystemPrintPageRange(listOf(0..1, 3..3), 5))
        // Pre-filtered 1-page PDF where PrintJobInfo still had 0-based page 2..2
        assertEquals("", PageRangeParser.resolveSystemPrintPageRange(listOf(2..2), 1))
    }

    @Test
    fun laserPjlProtocolsResolveGateInkjetActionsAndProvideGuides() {
        val laserProfiles = listOf(
            CanonModelProfile.FUJI_XEROX_P115B,
            CanonModelProfile.BROTHER_LASER,
            CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL,
            CanonModelProfile.PCL5E_LASER,
        )

        for (profile in laserProfiles) {
            assertEquals(
                MaintenanceProtocol.LASER_PJL,
                CanonMaintenance.resolveProtocol(
                    profile = profile,
                    productId = 0,
                    modelName = profile.displayName,
                    override = MaintenanceProtocol.BJL_CLASSIC,
                ),
            )
            val guide = CanonMaintenance.guideFor(profile = profile)
            assertTrue("Expected non-empty guide entries for $profile", guide.entries.isNotEmpty())
            assertTrue("Expected non-blank ink note for $profile", guide.inkNoteThai.isNotBlank())
            assertTrue("Expected non-blank familyTitle for $profile", guide.familyTitle.isNotBlank())
        }

        assertTrue(CanonMaintenance.isActionSupported(MaintenanceAction.STATUS_REFRESH, MaintenanceProtocol.LASER_PJL))
        assertNull(CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.STATUS_REFRESH, MaintenanceProtocol.LASER_PJL))
        val statusPayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.STATUS_REFRESH,
            resolvedProtocol = MaintenanceProtocol.LASER_PJL,
        )
        assertArrayEquals(HpPjlCommands.INFO_STATUS.toByteArray(Charsets.US_ASCII), statusPayload)

        val unsupportedForLaser = listOf(
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.CLEAN_REGULAR,
            MaintenanceAction.CLEAN_DEEP,
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF,
        )
        for (action in unsupportedForLaser) {
            assertFalse(CanonMaintenance.isActionSupported(action, MaintenanceProtocol.LASER_PJL))
            val reason = CanonMaintenance.unsupportedActionReasonThai(action, MaintenanceProtocol.LASER_PJL)
            assertNotNull(reason)
            assertTrue(reason!!.contains("PJL"))
            try {
                CanonMaintenance.buildPayload(action = action, resolvedProtocol = MaintenanceProtocol.LASER_PJL)
                fail("Expected IllegalArgumentException for $action on LASER_PJL")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        val fxGuide = CanonMaintenance.guideFor(CanonModelProfile.FUJI_XEROX_P115B)
        assertTrue(fxGuide.familyTitle.contains("P115b"))
        assertTrue(fxGuide.inkNoteThai.contains("CT202137"))

        val brotherGuide = CanonMaintenance.guideFor(CanonModelProfile.BROTHER_LASER)
        assertTrue(brotherGuide.familyTitle.contains("HL-L2320D"))
        assertTrue(brotherGuide.inkNoteThai.contains("TN-1000"))
        assertTrue(brotherGuide.entries.any { it.codeOrSignal.contains("Go 3") })

        val qpdlGuide = CanonMaintenance.guideFor(CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL)
        assertTrue(qpdlGuide.familyTitle.contains("107a"))
        assertTrue(qpdlGuide.inkNoteThai.contains("W1107A"))

        val pcl5eGuide = CanonMaintenance.guideFor(CanonModelProfile.PCL5E_LASER)
        assertTrue(pcl5eGuide.familyTitle.contains("PCL 5e"))
        assertTrue(pcl5eGuide.entries.any { it.codeOrSignal.contains("Fuser") || it.stepsThai.contains("Fuser") })

        val customFeed = HpPjlStatusFeed(tonerLabel = "CT202137 / TN-1000 / TN-2360")
        val customJam = customFeed.feed("@PJL INFO STATUS\r\nCODE=42000\r\nDISPLAY=\"Paper Jam\"\r\nONLINE=FALSE\r\n\u000C".toByteArray(Charsets.US_ASCII))
        assertEquals(1, customJam.size)
        assertTrue(customJam[0].recoveryHint!!.contains("CT202137"))
    }

    @Test
    fun ufriiLtGuardAndBrotherPjlAndCanonCaptStatusBehaveCorrectly() {
        val lbp6030 = CanonModelDetector.detect(
            vendorId = CanonModelDetector.CANON_VENDOR_ID,
            productId = 0x27C0,
            deviceId = "MFG:Canon;CMD:LIPSLX,CPCA;MDL:LBP6030/6040/6018L;",
        )
        assertTrue(lbp6030.isUnsupportedUfriiModel)
        assertTrue(CanonMaintenance.isUnsupportedNcceModel(lbp6030))
        val ufriiReason = CanonMaintenance.unsupportedModelReasonThai(lbp6030)
        assertNotNull(ufriiReason)
        assertTrue(ufriiReason!!.contains("UFR-II LT"))
        assertTrue(ufriiReason.contains("CAPT"))

        for (brotherProfile in listOf(
            CanonModelProfile.BROTHER_INKTANK_T500W,
            CanonModelProfile.BROTHER_INKTANK_T420W,
        )) {
            assertEquals(
                MaintenanceProtocol.BROTHER_PJL,
                CanonMaintenance.resolveProtocol(brotherProfile, override = MaintenanceProtocol.BJL_CLASSIC),
            )
        }
        assertTrue(CanonMaintenance.isActionSupported(MaintenanceAction.STATUS_REFRESH, MaintenanceProtocol.BROTHER_PJL))
        assertArrayEquals(
            HpPjlCommands.INFO_STATUS.toByteArray(Charsets.US_ASCII),
            CanonMaintenance.buildPayload(MaintenanceAction.STATUS_REFRESH, resolvedProtocol = MaintenanceProtocol.BROTHER_PJL),
        )
        for (action in listOf(
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.CLEAN_REGULAR,
            MaintenanceAction.CLEAN_DEEP,
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF,
        )) {
            assertFalse(CanonMaintenance.isActionSupported(action, MaintenanceProtocol.BROTHER_PJL))
            val reason = CanonMaintenance.unsupportedActionReasonThai(action, MaintenanceProtocol.BROTHER_PJL)
            assertNotNull(reason)
            assertTrue(reason!!.contains("Brother InkTank"))
            try {
                CanonMaintenance.buildPayload(action = action, resolvedProtocol = MaintenanceProtocol.BROTHER_PJL)
                fail("Expected IllegalArgumentException for $action on BROTHER_PJL")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        assertEquals(
            MaintenanceProtocol.CANON_CAPT_STATUS,
            CanonMaintenance.resolveProtocol(CanonModelProfile.CANON_LBP2900_CAPT, override = MaintenanceProtocol.BJL_CLASSIC),
        )
        assertTrue(CanonMaintenance.isActionSupported(MaintenanceAction.STATUS_REFRESH, MaintenanceProtocol.CANON_CAPT_STATUS))
        assertArrayEquals(
            CaptPackets.encode(CaptPackets.CHKXSTATUS),
            CanonMaintenance.buildPayload(MaintenanceAction.STATUS_REFRESH, resolvedProtocol = MaintenanceProtocol.CANON_CAPT_STATUS),
        )
        for (action in listOf(
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.CLEAN_REGULAR,
            MaintenanceAction.CLEAN_DEEP,
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF,
        )) {
            assertFalse(CanonMaintenance.isActionSupported(action, MaintenanceProtocol.CANON_CAPT_STATUS))
            val reason = CanonMaintenance.unsupportedActionReasonThai(action, MaintenanceProtocol.CANON_CAPT_STATUS)
            assertNotNull(reason)
            assertTrue(reason!!.contains("303"))
            try {
                CanonMaintenance.buildPayload(action = action, resolvedProtocol = MaintenanceProtocol.CANON_CAPT_STATUS)
                fail("Expected IllegalArgumentException for $action on CANON_CAPT_STATUS")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun hpInkTank315UsesHpPcl3GuiPmlGatesUnsupportedActionsAndProvidesGuide() {
        val detected = CanonModelDetector.detect(
            vendorId = CanonModelDetector.HP_VENDOR_ID,
            productId = 0x1053,
            deviceId = "MFG:HP;MDL:Ink Tank 310 series;CMD:PCL3GUI,PCL3,PJL;",
        )
        assertFalse(CanonMaintenance.isUnsupportedNcceModel(detected))

        assertEquals(
            MaintenanceProtocol.HP_PCL3GUI_PML,
            CanonMaintenance.resolveProtocol(
                profile = CanonModelProfile.HP_INK_TANK_315,
                productId = 0x1053,
                modelName = detected.modelName,
                override = MaintenanceProtocol.BJL_CLASSIC,
            ),
        )

        // Model-name regex fallback for hardware guide lookup even on generic profile
        val guideByName = CanonMaintenance.guideFor(
            profile = CanonModelProfile.MP287,
            productId = 0,
            modelName = "HP Ink Tank 315",
        )
        assertTrue(guideByName.familyTitle.contains("Ink Tank 315"))

        assertTrue(CanonMaintenance.isActionSupported(MaintenanceAction.STATUS_REFRESH, MaintenanceProtocol.HP_PCL3GUI_PML))
        assertTrue(CanonMaintenance.isActionSupported(MaintenanceAction.CLEAN_REGULAR, MaintenanceProtocol.HP_PCL3GUI_PML))
        assertTrue(CanonMaintenance.isActionSupported(MaintenanceAction.CLEAN_DEEP, MaintenanceProtocol.HP_PCL3GUI_PML))
        assertNull(CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.CLEAN_REGULAR, MaintenanceProtocol.HP_PCL3GUI_PML))

        val statusPayload = CanonMaintenance.buildPayload(
            action = MaintenanceAction.STATUS_REFRESH,
            resolvedProtocol = MaintenanceProtocol.HP_PCL3GUI_PML,
        )
        assertArrayEquals(HpPjlCommands.INFO_STATUS.toByteArray(Charsets.US_ASCII), statusPayload)

        val cleanRegular = CanonMaintenance.buildPayload(
            action = MaintenanceAction.CLEAN_REGULAR,
            resolvedProtocol = MaintenanceProtocol.HP_PCL3GUI_PML,
        )
        assertArrayEquals(
            HpPcl3Gui2Commands.buildEmbeddedPmlCleanPayload(HpPcl3Gui2Commands.CLEAN_LEVEL_1),
            cleanRegular,
        )

        val cleanDeep = CanonMaintenance.buildPayload(
            action = MaintenanceAction.CLEAN_DEEP,
            resolvedProtocol = MaintenanceProtocol.HP_PCL3GUI_PML,
        )
        assertArrayEquals(
            HpPcl3Gui2Commands.buildEmbeddedPmlCleanPayload(HpPcl3Gui2Commands.CLEAN_LEVEL_2),
            cleanDeep,
        )

        for (unsupported in listOf(
            MaintenanceAction.NOZZLE_CHECK,
            MaintenanceAction.ROLLER_CLEAN,
            MaintenanceAction.BOTTOM_PLATE_CLEAN,
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF,
        )) {
            assertFalse(CanonMaintenance.isActionSupported(unsupported, MaintenanceProtocol.HP_PCL3GUI_PML))
            val reason = CanonMaintenance.unsupportedActionReasonThai(unsupported, MaintenanceProtocol.HP_PCL3GUI_PML)
            assertNotNull(reason)
            assertTrue(reason!!.contains("Ink Tank") || reason.contains("Resume") || reason.contains("Start Copy"))
            try {
                CanonMaintenance.buildPayload(action = unsupported, resolvedProtocol = MaintenanceProtocol.HP_PCL3GUI_PML)
                fail("Expected IllegalArgumentException for $unsupported on HP_PCL3GUI_PML")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        val guide = CanonMaintenance.guideFor(
            profile = CanonModelProfile.HP_INK_TANK_315,
            productId = 0x1053,
            modelName = "HP Ink Tank 315",
        )
        assertTrue(guide.familyTitle.contains("Ink Tank 315"))
        assertTrue(guide.inkNoteThai.contains("GT51"))
        assertTrue(guide.inkNoteThai.contains("GT52"))
        assertTrue(guide.entries.any { it.title.contains("Start Copy Color") || it.stepsThai.contains("Start Copy Color") || it.codeOrSignal.contains("Start Copy Color") })
        assertTrue(guide.entries.any { it.codeOrSignal.contains("E3") })
        assertTrue(guide.entries.any { it.codeOrSignal.contains("E4") })
    }
}
