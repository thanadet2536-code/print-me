// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.ByteArrayOutputStream

enum class MaintenanceProtocol(val id: String, val displayName: String) {
    AUTO("auto", "อัตโนมัติตามรุ่นเครื่อง"),
    IVEC_XML("ivec_xml", "IVEC XML (รุ่นใหม่ G2010 / G1010 / G3010 / TS3100)"),
    BJL_CLASSIC("bjl_classic", "Canon BJL (รุ่น MP287 / G2000 / G1000 / MG2500)"),
    HP_PJL("hp_pjl", "HP PJL (LaserJet Pro M12a / M12w / P1102)"),
    EPSON_REMOTE("epson_remote", "Epson Remote Mode (EcoTank L3210 / L3110 / L3250)"),
    ;

    companion object {
        fun fromId(id: String?): MaintenanceProtocol = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class InkGroup(
    val id: String,
    val displayName: String,
    val ivecValue: String,
    val bjlSuffix: String,
) {
    ALL("all", "ทุกสี (BK + C/M/Y)", "all", "ALL"),
    BLACK("black", "เฉพาะหมึกดำ (BK)", "black", "BLACK"),
    COLOR("color", "เฉพาะหมึกสี (C/M/Y)", "color", "COLOR"),
    ;

    companion object {
        fun fromId(id: String?): InkGroup = entries.firstOrNull { it.id == id } ?: ALL
    }
}

enum class MaintenanceAction(
    val id: String,
    val displayName: String,
    val estimatedSeconds: Int,
    val requiresPlainPaperA4: Boolean,
    val isHeavyInkUse: Boolean,
) {
    NOZZLE_CHECK("nozzle_check", "พิมพ์ลายตรวจเช็กหัวพิมพ์ (Nozzle Check)", 35, true, false),
    CLEAN_REGULAR("clean_regular", "ล้างหัวพิมพ์ปกติ (Standard Cleaning)", 65, false, false),
    CLEAN_DEEP("clean_deep", "ล้างหัวพิมพ์ขั้นลึก (Deep Cleaning)", 150, false, true),
    ROLLER_CLEAN("roller_clean", "ล้างลูกยางดึงกระดาษ (Roller Cleaning)", 90, true, false),
    BOTTOM_PLATE_CLEAN("bottom_plate_clean", "เช็ดคราบหมึกแผ่นรอง (Bottom Plate Cleaning)", 90, true, false),
    QUIET_MODE_ON("quiet_on", "เปิดโหมดพิมพ์เงียบ (Quiet Mode ON)", 5, false, false),
    QUIET_MODE_OFF("quiet_off", "ปิดโหมดพิมพ์เงียบ (Quiet Mode OFF)", 5, false, false),
    STATUS_REFRESH("status_refresh", "อ่านสถานะและระดับหมึกสด", 5, false, false),
    ;

    companion object {
        fun fromId(id: String?): MaintenanceAction = entries.firstOrNull { it.id == id } ?: STATUS_REFRESH
    }
}

data class HardwareGuideEntry(
    val codeOrSignal: String,
    val title: String,
    val stepsThai: String,
)

data class HardwareMaintenanceGuide(
    val familyTitle: String,
    val inkNoteThai: String,
    val entries: List<HardwareGuideEntry>,
)

/**
 * Dual-protocol Canon maintenance command builder (`IVEC_XML` / `cmdtocanonij3` and
 * `BJL_CLASSIC` / `cmdtocanonij2`), HP PJL status polling (`HP_PJL`),
 * Epson Remote Mode (`EPSON_REMOTE`), plus Thai hardware cheat sheets.
 */
object CanonMaintenance {
    const val DEEP_CLEAN_REST_MS: Long = 10 * 60 * 1000L

    private val IVEC_PIDS = setOf(0x183A, 0x1839, 0x183B)
    private val IVEC_MODEL_REGEX = Regex("G[1234][01245]10|E31\\d\\d|TS31\\d\\d", RegexOption.IGNORE_CASE)
    private val NCCE_MODEL_REGEX = Regex("G[1234]0[267]0|TS3[34]\\d\\d|TR4[56]\\d\\d", RegexOption.IGNORE_CASE)
    private val HP_LASER_REGEX = Regex("LASERJET.*(?:M12|P1102|P1566|P1606)", RegexOption.IGNORE_CASE)
    private val EPSON_ECOTANK_REGEX = Regex("ECOTANK|EPSON.*L\\d{4}|\\b(?:L111\\d|L12[15]\\d|L31[0156]\\d|L32[0156]\\d|L35[56]\\d|L41[56]\\d|L426\\d|L519\\d|L529\\d|ET-[1234]\\d{3})\\b", RegexOption.IGNORE_CASE)
    private val BJL_CONTROL_HEADER = byteArrayOf(0x1B, 0x5B, 0x4B, 0x02, 0x00, 0x00, 0x1F)

    fun isUnsupportedNcceModel(detected: DetectedPrinterInfo): Boolean {
        if (detected.profile.protocolFamily != PrinterProtocolFamily.CANON_BJRASTER3) {
            return false
        }
        return (detected.isNewerNcceModel && !detected.supportsBjraster3) ||
            NCCE_MODEL_REGEX.containsMatchIn(detected.modelName)
    }

    fun isActionSupported(
        action: MaintenanceAction,
        resolvedProtocol: MaintenanceProtocol,
    ): Boolean {
        if (resolvedProtocol == MaintenanceProtocol.HP_PJL) {
            return action == MaintenanceAction.STATUS_REFRESH
        }
        if (resolvedProtocol == MaintenanceProtocol.EPSON_REMOTE) {
            return action == MaintenanceAction.STATUS_REFRESH ||
                action == MaintenanceAction.NOZZLE_CHECK ||
                action == MaintenanceAction.CLEAN_REGULAR
        }
        if (resolvedProtocol == MaintenanceProtocol.IVEC_XML) {
            return action == MaintenanceAction.STATUS_REFRESH ||
                action == MaintenanceAction.NOZZLE_CHECK ||
                action == MaintenanceAction.CLEAN_REGULAR ||
                action == MaintenanceAction.CLEAN_DEEP
        }
        return true
    }

    fun unsupportedActionReasonThai(
        action: MaintenanceAction,
        resolvedProtocol: MaintenanceProtocol,
    ): String? {
        if (isActionSupported(action, resolvedProtocol)) return null
        if (resolvedProtocol == MaintenanceProtocol.HP_PJL) {
            return "เครื่องพิมพ์ HP LaserJet Pro M12a/M12w ใช้ผงหมึกเลเซอร์ (HP 79A / CF279A) จึงไม่มีคำสั่งล้างหัวพิมพ์หรือโหมดอิงก์เจ็ต '${action.displayName}' — รองรับการอ่านสถานะ HP PJL และดูคู่มือแก้ไขปัญหาด้านล่าง"
        }
        if (resolvedProtocol == MaintenanceProtocol.EPSON_REMOTE) {
            val epsonHint = when (action) {
                MaintenanceAction.CLEAN_DEEP -> "Epson EcoTank ใช้คำสั่ง 'ล้างหัวพิมพ์ปกติ' ผ่าน USB เพื่อล้างทั้ง 4 สี; หากเส้นยังขาดรุนแรงให้ดูวิธีทำ Power Cleaning (พักเครื่อง 12 ชม.) ในคู่มือหน้าเครื่องด้านล่าง"
                MaintenanceAction.QUIET_MODE_ON,
                MaintenanceAction.QUIET_MODE_OFF -> "สามารถเปิด/ปิดโหมดพิมพ์เงียบรายชิ้นงานได้ในหน้าตั้งค่าการพิมพ์ก่อนสั่งพิมพ์ (ESC/P-R)"
                MaintenanceAction.ROLLER_CLEAN,
                MaintenanceAction.BOTTOM_PLATE_CLEAN -> "ให้ใช้กระดาษ A4 พิมพ์ซ้ำเพื่อไล่ฝุ่นลูกยางหรือเช็ดด้วยผ้าหมาดตามคู่มือ Epson EcoTank ด้านล่าง"
                else -> "โปรดดูคู่มือปุ่มกดหน้าเครื่อง Epson EcoTank ด้านล่าง"
            }
            return "Epson Remote Mode ไม่รองรับคำสั่ง '${action.displayName}' ผ่าน USB — $epsonHint"
        }
        val buttonHint = when (action) {
            MaintenanceAction.ROLLER_CLEAN -> "ให้กดปุ่มหน้าเครื่องเลือกเลข 6 แทน"
            MaintenanceAction.BOTTOM_PLATE_CLEAN -> "ให้กดปุ่มหน้าเครื่องเลือกเลข 7 แทน"
            MaintenanceAction.QUIET_MODE_ON,
            MaintenanceAction.QUIET_MODE_OFF -> "ให้ตั้งค่าผ่านหน้าจอ/เมนูเครื่องพิมพ์หรือ Web UI ของเครื่องแทน (ส่ง Quiet Mode ต่อชิ้นงานได้ตอนพิมพ์ผ่าน BJRaster3)"
            else -> "โปรดใช้เมนูกดปุ่มบนตัวเครื่องพิมพ์แทน"
        }
        return "โปรโตคอล IVEC XML (cmdtocanonij3) ไม่รองรับคำสั่ง '${action.displayName}' ผ่าน USB — $buttonHint"
    }

    fun resolveProtocol(
        profile: CanonModelProfile,
        productId: Int = 0,
        modelName: String = "",
        override: MaintenanceProtocol = MaintenanceProtocol.AUTO,
    ): MaintenanceProtocol {
        if (profile.protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2) {
            return MaintenanceProtocol.HP_PJL
        }
        if (profile.protocolFamily == PrinterProtocolFamily.EPSON_ESCPR) {
            return MaintenanceProtocol.EPSON_REMOTE
        }
        if (override != MaintenanceProtocol.AUTO) return override
        return if (
            productId in IVEC_PIDS ||
            profile == CanonModelProfile.E3100 ||
            IVEC_MODEL_REGEX.containsMatchIn(modelName)
        ) {
            MaintenanceProtocol.IVEC_XML
        } else {
            MaintenanceProtocol.BJL_CLASSIC
        }
    }

    fun buildPayload(
        action: MaintenanceAction,
        inkGroup: InkGroup = InkGroup.ALL,
        resolvedProtocol: MaintenanceProtocol,
        jobId: String = "00000001",
    ): ByteArray {
        if (action == MaintenanceAction.STATUS_REFRESH) {
            return when (resolvedProtocol) {
                MaintenanceProtocol.HP_PJL -> HpPjlCommands.INFO_STATUS.toByteArray(Charsets.US_ASCII)
                MaintenanceProtocol.EPSON_REMOTE -> EpsonRemoteCommands.STATUS_QUERY
                else -> IvecCommands.GET_STATUS.toByteArray(Charsets.US_ASCII)
            }
        }

        val effectiveProtocol = if (resolvedProtocol == MaintenanceProtocol.AUTO) {
            MaintenanceProtocol.BJL_CLASSIC
        } else {
            resolvedProtocol
        }

        if (!isActionSupported(action, effectiveProtocol)) {
            throw IllegalArgumentException(
                unsupportedActionReasonThai(action, effectiveProtocol)
                    ?: "Unsupported maintenance action $action for $effectiveProtocol",
            )
        }

        if (effectiveProtocol == MaintenanceProtocol.EPSON_REMOTE) {
            return when (action) {
                MaintenanceAction.NOZZLE_CHECK -> EpsonRemoteCommands.buildNozzleCheckPayload()
                MaintenanceAction.CLEAN_REGULAR -> EpsonRemoteCommands.buildHeadCleaningPayload()
                else -> throw IllegalArgumentException(
                    unsupportedActionReasonThai(action, effectiveProtocol)
                        ?: "Unsupported maintenance action $action for $effectiveProtocol",
                )
            }
        }

        val out = ByteArrayOutputStream()
        if (effectiveProtocol == MaintenanceProtocol.IVEC_XML) {
            val startXml =
                """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>StartJob</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$jobId</ivec:jobID><ivec:bidi>0</ivec:bidi><ivec:jobname/><ivec:username/><ivec:computername/><ivec:job_description><![CDATA[1]]></ivec:job_description></ivec:param_set></ivec:contents></cmd>"""
            val startBytes = startXml.toByteArray(Charsets.US_ASCII)
            val nulPadding = ByteArray(startBytes.size)
            val opXml = when (action) {
                MaintenanceAction.NOZZLE_CHECK ->
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>TestPrint</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:type>nozzle_check</ivec:type><ivec:jobID>$jobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                MaintenanceAction.CLEAN_REGULAR,
                MaintenanceAction.CLEAN_DEEP,
                -> {
                    val cleanType = if (action == MaintenanceAction.CLEAN_DEEP) "deep" else "regular"
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>Cleaning</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:inkgroup>${inkGroup.ivecValue}</ivec:inkgroup><ivec:type>$cleanType</ivec:type><ivec:jobID>$jobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                }
                else -> throw IllegalArgumentException(
                    unsupportedActionReasonThai(action, effectiveProtocol)
                        ?: "Unsupported maintenance action $action for $effectiveProtocol",
                )
            }
            val endXml =
                """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="http://www.canon.com/ns/cmd/2008/07/common/"><ivec:contents><ivec:operation>EndJob</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$jobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""

            out.write(startBytes)
            out.write(nulPadding)
            out.write(opXml.toByteArray(Charsets.US_ASCII))
            out.write(endXml.toByteArray(Charsets.US_ASCII))
            return out.toByteArray()
        }

        val bjlBody = when (action) {
            MaintenanceAction.NOZZLE_CHECK -> "@TestPrint=NozzleCheck"
            MaintenanceAction.CLEAN_REGULAR -> "@Cleaning=1${inkGroup.bjlSuffix}"
            MaintenanceAction.CLEAN_DEEP -> "@Cleaning=2${inkGroup.bjlSuffix}"
            MaintenanceAction.ROLLER_CLEAN -> "@RollerCleaning=1"
            MaintenanceAction.BOTTOM_PLATE_CLEAN -> "@BottomPlateCleaning=1"
            MaintenanceAction.QUIET_MODE_ON -> "ControlMode=Common\nSetSilent=ON"
            MaintenanceAction.QUIET_MODE_OFF -> "ControlMode=Common\nSetSilent=OFF"
            MaintenanceAction.STATUS_REFRESH -> ""
        }

        out.write(IvecCommands.START_JOB_V1.toByteArray(Charsets.US_ASCII))
        out.write(IvecCommands.MODE_SHIFT_V1.toByteArray(Charsets.US_ASCII))
        out.write(BJL_CONTROL_HEADER)
        out.write("BJLSTART\n$bjlBody\nBJLEND\n".toByteArray(Charsets.US_ASCII))
        out.write(IvecCommands.END_JOB_V1.toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    fun guideFor(
        profile: CanonModelProfile,
        productId: Int = 0,
        modelName: String = "",
    ): HardwareMaintenanceGuide {
        val isEpsonEcoTankFamily = profile == CanonModelProfile.EPSON_ECOTANK_L3210 ||
            productId in CanonModelDetector.EPSON_ECOTANK_PIDS ||
            EPSON_ECOTANK_REGEX.containsMatchIn(modelName)

        if (isEpsonEcoTankFamily) {
            return HardwareMaintenanceGuide(
                familyTitle = "Epson EcoTank L3210 / L3250 / L3110 / L1210 (แทงก์หมึก Epson 003)",
                inkNoteThai = "หมายเหตุหมึกขวดแท้ Epson 003 (BK/C/M/Y): แทงก์เป็นระบบหัวล็อกเติมไม่หก (Key-Lock) ไม่สามารถเสียบผิดสีได้ ควรตรวจระดับน้ำหมึกผ่านช่องใสหน้าแทงก์สม่ำเสมอและเติมก่อนต่ำกว่าเส้นล่างเพื่อป้องกันอากาศเข้าสายหมึก (หลังล้างหัว/ชาร์จหมึกแรงควรพักหัวพิมพ์ 12 ชม. เพื่อให้ฟองอากาศยุบตัว)",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "กด Stop + Power (ตอนเปิดเครื่อง)",
                        title = "พิมพ์ลายตรวจเช็กหัวพิมพ์ (Nozzle Check)",
                        stepsThai = "1. ปิดเครื่องพิมพ์ให้สนิทและใส่กระดาษ A4 ในถาดหลัง\n2. กดปุ่ม Stop (รูปสามเหลี่ยมวงกลมสีแดง) ค้างไว้พร้อมกับกดปุ่ม Power เปิดเครื่อง ค้างไว้ ~5 วินาทีจนไฟ Power กระพริบ แล้วปล่อยพร้อมกัน",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กด Stop ค้าง 5 วิ (ขณะเครื่องเปิดอยู่)",
                        title = "ล้างหัวพิมพ์ปกติ (Head Cleaning)",
                        stepsThai = "เมื่อเครื่องเปิดและไฟ Power ติดนิ่ง ให้กดปุ่ม Stop (รูปสามเหลี่ยมวงกลมสีแดง) ค้างไว้ 5 วินาทีจนไฟ Power เริ่มกระพริบแล้วปล่อยนิ้ว รอประมาณ 1–2 นาทีจนไฟ Power หยุดกระพริบ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ปุ่มถ่ายเอกสารขาวดำ + สี",
                        title = "ถ่ายเอกสารด่วน / โหมดประหยัด (Copy & Draft Copy)",
                        stepsThai = "วางต้นฉบับบนกระจกสแกนเนอร์ -> กดปุ่ม Black Copy (ถ่ายขาวดำ) หรือ Color Copy (ถ่ายสี) — หากต้องการถ่ายแบบร่างความเร็วสูง ให้กดปุ่ม Black Copy และ Color Copy พร้อมกัน",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟหยดหมึกติดค้าง / กระพริบ",
                        title = "หมึกใกล้หมด หรือถึงรอบเช็กน้ำหมึกในแทงก์",
                        stepsThai = "ตรวจช่องใสหน้าเครื่องทั้ง 4 สี เติมหมึก Epson 003 ให้เรียบร้อย หากเครื่องเตือนหลังเติมเต็มแล้วให้กดปุ่ม Stop ค้าง 5 วินาทีเพื่อยืนยันระดับหมึกใหม่",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟกระดาษติด/กระพริบ (Paper LED)",
                        title = "กระดาษหมด หรือกระดาษติด (Paper Out / Paper Jam)",
                        stepsThai = "ตรวจถาดหลังหากกระดาษหมดให้เติม A4 แล้วกดปุ่ม Stop; หากกระดาษติดให้ปิดเครื่อง ยกชุดสแกนเนอร์/ฝาครอบด้านบนแล้วค่อยๆ ดึงกระดาษออกสองมืออย่างเบามือ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟหยดหมึก + ไฟกระดาษกระพริบสลับกัน (E-11)",
                        title = "แผ่นซับหมึกทิ้งเต็มอายุการใช้งาน (Ink Pad End of Service Life)",
                        stepsThai = "เครื่องแจ้งว่าซับหมึกทิ้งด้านในเต็ม (ต้องเปลี่ยนแผ่นซับหมึก/Maintenance Box ที่ศูนย์บริการ Epson หรือผู้เชี่ยวชาญ) ควรงดสั่งล้างหัวพิมพ์ซ้ำ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Power Cleaning (ล้างขั้นสูง)",
                        title = "ข้อควรระวังก่อนล้างหมึกขั้นรุนแรง",
                        stepsThai = "การไล่น้ำหมึกแรง (Power Cleaning) ใช้น้ำหมึกจำนวนมากและเพิ่มภาระซับหมึก — ควรตรวจสอบให้หมึกในแทงก์มีเกินครึ่งก่อนทำ และหลังทำต้องพักหัวพิมพ์อย่างน้อย 12 ชั่วโมงก่อนทำซ้ำ",
                    ),
                ),
            )
        }

        val isHpLaserFamily = profile == CanonModelProfile.HP_LASERJET_PRO_M12A ||
            productId in CanonModelDetector.HP_ZJSTREAM_PRO_PIDS ||
            HP_LASER_REGEX.containsMatchIn(modelName)

        if (isHpLaserFamily) {
            return HardwareMaintenanceGuide(
                familyTitle = "HP LaserJet Pro M12a / M12w (P1102 / P1566 / P1606dn) — เครื่องพิมพ์เลเซอร์ขาวดำ",
                inkNoteThai = "หมายเหตุโทนเนอร์ HP 79A (CF279A): เครื่องรุ่นนี้ใช้ผงหมึกแห้งแบบเลเซอร์ จึงไม่มีการล้างหัวพิมพ์หรือเติมหมึกน้ำ หากงานพิมพ์เริ่มจางหรือเป็นแถบขาว ให้ถอดตลับโทนเนอร์ออกมาเขย่าซ้าย-ขวาเบาๆ 4–5 ครั้งเพื่อให้ผงหมึกกระจายตัว และใช้ผ้าแห้งเช็ดลูกยางดึงกระดาษหากดึงกระดาษลื่น",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Ready ติดนิ่ง (สีเขียว)",
                        title = "เครื่องพร้อมพิมพ์งาน (Ready / Standby)",
                        stepsThai = "สามารถส่งพิมพ์ PDF, รูปภาพ หรือบัตรประชาชนแบบขาวดำได้ทันที (ระบบจะส่งสตรีม ZjStream 600 DPI FastRes 1200)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Ready กระพริบ",
                        title = "กำลังรับข้อมูล / อุ่นชุดทำความร้อน (Initializing / Printing)",
                        stepsThai = "รอให้เครื่องพิมพ์อุ่น Fuser และดึงกระดาษจนครบ (ห้ามปิดเครื่องหรือถอดสาย USB OTG ระหว่างไฟ Ready กำลังกระพริบ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Attention กระพริบ (สีเหลือง/ส้ม)",
                        title = "กระดาษหมด / ฝาบนเปิด / ไม่พบตลับโทนเนอร์",
                        stepsThai = "1. ตรวจว่าใส่กระดาษ A4 ในถาดหน้าพอและดันตัวกั้นกระดาษชิดขอบ\n2. เปิดแล้วปิดฝาครอบบนให้สนิท\n3. ตรวจว่าใส่ตลับผงหมึก HP 79A (CF279A) เข้าล็อกแน่นและดึงแถบซีลส้มออกแล้ว",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Attention + Ready ติดค้างพร้อมกัน",
                        title = "ข้อผิดพลาดร้ายแรง / ระบบขัดข้อง (Fatal Error)",
                        stepsThai = "ปิดสวิตช์ไฟที่ตัวเครื่อง HP ทิ้งไว้ 30 วินาที แล้วเปิดใหม่ หากยังค้างให้ตรวจชุดทำความร้อนด้านหลังหรือตลับโทนเนอร์",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "การแก้ไขกระดาษติด (Paper Jam)",
                        title = "วิธีดึงกระดาษติดอย่างปลอดภัย",
                        stepsThai = "เปิดฝาบนแล้วถอดตลับโทนเนอร์ HP 79A ออกก่อน จากนั้นค่อยๆ ใช้สองมือดึงกระดาษที่ติดออกตามแนวทางเดินกระดาษ — ข้อควรระวัง: ชุดทำความร้อน (Fuser) ด้านในร้อนมากหลังพิมพ์ ห้ามสัมผัสโดยตรง เสร็จแล้วใส่ตลับและปิดฝาให้สนิท",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "HP Smart Install (โหมด CD-ROM)",
                        title = "เสียบสาย OTG แล้วเครื่องไม่ยอมพิมพ์ / เห็นเป็นไดรฟ์เสมือน",
                        stepsThai = "เครื่องรุ่น M12a / P1102 บางล็อตเปิดฟีเจอร์ HP Smart Install (CD-ROM) มาจากโรงงาน ทำให้ครั้งแรกเห็นเป็น USB Mass Storage — หากแอปแสดงแถบ 'โหมด HP Smart Install' ให้กดปุ่ม 'สลับเป็นโหมดเครื่องพิมพ์' เพื่อสั่งสลับโหมด USB Printer Class 7 ทันที",
                    ),
                ),
            )
        }

        val isG2010OrLcdFamily = productId in IVEC_PIDS ||
            profile == CanonModelProfile.E3100 ||
            IVEC_MODEL_REGEX.containsMatchIn(modelName)

        if (isG2010OrLcdFamily) {
            return HardwareMaintenanceGuide(
                familyTitle = "Canon PIXMA G2010 / G1010 / G3010 / G4010 / E3100 (จอ LCD 1 หลัก)",
                inkNoteThai = "หมายเหตุหมึก MegaTank (CISS): เครื่องตระกูล G1010/G2010/G3010 ไม่มีเซนเซอร์ลูกลอยวัดน้ำหมึกจริง ค่าที่อ่านทาง USB มาจากตัวนับหยดหมึกซอฟต์แวร์ กรุณาสังเกตระดับน้ำหมึกผ่านช่องใสหน้าแทงก์โดยตรงและเติมหมึกก่อนถึงขีดล่าง หากไฟเตือนหมึกหมด (E16 / 1688) หลังเติมเต็มแล้ว ให้กดปุ่ม Stop/Cancel ค้าง 5 วินาที (สำหรับรุ่น E3100/TS3100 ใช้ตลับหมึก PG-47 / CL-57)",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 1",
                        title = "พิมพ์ลายตรวจเช็กหัวพิมพ์ (Nozzle Check)",
                        stepsThai = "ใส่กระดาษ A4 ธรรมดา 1 แผ่น -> กดปุ่มเครื่องมือ (รูปคีม/ไขควง) ซ้ำจนจอขึ้นเลข 1 -> กดปุ่ม Black หรือ Color เพื่อพิมพ์",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 2",
                        title = "ล้างหัวพิมพ์ปกติ (Head Cleaning)",
                        stepsThai = "กดปุ่มเครื่องมือซ้ำจนจอขึ้นเลข 2 -> กดปุ่ม Black หรือ Color (ใช้เวลา ~1 นาที รอจนไฟ Power นิ่งสนิท)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 3",
                        title = "ล้างหัวพิมพ์ขั้นลึก (Deep Cleaning)",
                        stepsThai = "กดปุ่มเครื่องมือซ้ำจนจอขึ้นเลข 3 -> กดปุ่ม Black หรือ Color (ใช้น้ำหมึกสูง ควรพักหัวพิมพ์ 10 นาทีหลังทำ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 4 / 5",
                        title = "ปรับแนวหัวพิมพ์ (Print Head Alignment)",
                        stepsThai = "ใส่กระดาษ A4 -> กดปุ่มเครื่องมือจนขึ้นเลข 4 เพื่อพิมพ์แผ่นปรับแนว (รุ่นมีสแกนเนอร์ให้นำแผ่นคว่ำบนกระจกแล้วกดเลข 5 หรือปุ่ม Color/Black ตามคู่มือรุ่น)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 6",
                        title = "ล้างลูกยางดึงกระดาษ (Roller Cleaning)",
                        stepsThai = "นำกระดาษออกจากถาดหลังทั้งหมด -> กดปุ่มเครื่องมือจนขึ้นเลข 6 -> กด Black/Color (รอบแรกหมุนเปล่า จากนั้นใส่ A4 1 แผ่นแล้วทำซ้ำ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 7",
                        title = "เช็ดคราบหมึกแผ่นรอง (Bottom Plate Cleaning)",
                        stepsThai = "พับกระดาษ A4 ครึ่งแผ่นตามขวางแล้วคลี่ออก วางด้านพับคว่ำลงในถาดหลัง -> กดปุ่มเครื่องมือจนขึ้นเลข 7 -> กด Black/Color",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 8 / Stop 5 วิ",
                        title = "รีเซ็ตตัวนับระดับหมึก (Ink Counter Reset)",
                        stepsThai = "หลังเติมหมึกจนเต็มขีดบนแล้ว หากหน้าจอขึ้น E16 หรือ Support Code 1688 ให้กดปุ่ม Stop/Cancel ค้างไว้อย่างน้อย 5 วินาที หรือใช้เมนูเลข 8 ตามรุ่น",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 9",
                        title = "ตั้งค่าโหมดเสริม / Wi-Fi Direct (ตามรุ่นย่อย)",
                        stepsThai = "ใช้ปรับโหมดการเชื่อมต่อหรือค่าพิเศษในบางรุ่นย่อยที่รองรับ Wi-Fi (เช่น G3010/G4010) ให้ดูเมนูคู่กับคู่มือรุ่นนั้นๆ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 10",
                        title = "ไล่อากาศสายหมึก (Ink Flush / System Cleaning)",
                        stepsThai = "ใช้เมื่อสายหมึกมีฟองอากาศหรือหมึกขาดช่วงรุนแรง กดปุ่มเครื่องมือจนขึ้นเลข 10 -> กด Black/Color (ใช้เวลา ~10 นาทีและเปลืองหมึกมาก ห้ามถอดปลั๊กระหว่างทำ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "เลข 11",
                        title = "พิมพ์ข้อมูลเครือข่าย (Network Config / Serial / MAC)",
                        stepsThai = "สำหรับรุ่นที่มี Wi-Fi (เช่น G3010 / G4010): ใส่กระดาษ A4 -> กดปุ่มเครื่องมือจนจอขึ้นเลข 11 -> กด Black/Color เพื่อพิมพ์ค่า IP, MAC และ Serial Number",
                    ),
                ),
            )
        }

        val isMegaTankBlinkFamily = profile == CanonModelProfile.G2000_G2010 ||
            productId in setOf(0x1795, 0x1796, 0x181D, 0x1794) ||
            Regex("G[1234]00\\d", RegexOption.IGNORE_CASE).containsMatchIn(modelName)

        if (isMegaTankBlinkFamily) {
            return HardwareMaintenanceGuide(
                familyTitle = "Canon PIXMA G2000 / G1000 / G3000 / G4000 (ไม่มีจอ — นับไฟสีส้ม Alarm)",
                inkNoteThai = "หมายเหตุหมึก MegaTank (CISS): รุ่น G1000/G2000/G3000 ไม่มีเซนเซอร์ลูกลอยในแทงก์ ค่าจากคอมพิวเตอร์/แอปเป็นตัวนับหยดหมึก จึงอาจขึ้น 100% หรือไม่ทราบค่า (UK) ให้ตรวจระดับหมึกจริงจากช่องใสหน้าเครื่องเสมอและเติมก่อนถึงขีดล่าง หากไฟส้มเตือนหมึกหมดหลังเติมแล้ว ให้กดปุ่ม Stop/Cancel ค้าง 5 วินาที",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "กระพริบ 1 ครั้ง",
                        title = "พิมพ์ลายตรวจเช็กหัวพิมพ์ (Nozzle Check)",
                        stepsThai = "ใส่กระดาษ A4 1 แผ่น -> กดปุ่ม Stop/Cancel ค้างไว้จนไฟ Alarm สีส้มกระพริบ 1 ครั้ง แล้วปล่อยนิ้วทันที",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระพริบ 2 ครั้ง",
                        title = "ล้างหัวพิมพ์ปกติ (Head Cleaning)",
                        stepsThai = "กดปุ่ม Stop/Cancel ค้างไว้จนไฟ Alarm สีส้มกระพริบ 2 ครั้ง แล้วปล่อยนิ้ว (รอจนไฟ Power หยุดกระพริบ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระพริบ 3 ครั้ง",
                        title = "ล้างหัวพิมพ์ขั้นลึก (Deep Cleaning)",
                        stepsThai = "กดปุ่ม Stop/Cancel ค้างไว้จนไฟ Alarm สีส้มกระพริบ 3 ครั้ง แล้วปล่อยนิ้ว (ควรพักหัวพิมพ์อย่างน้อย 10 นาทีหลังทำ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระพริบ 4 ครั้ง",
                        title = "ปรับแนวหัวพิมพ์ (Print Head Alignment)",
                        stepsThai = "ใส่กระดาษ A4 -> กดปุ่ม Stop/Cancel ค้างไว้จนไฟ Alarm สีส้มกระพริบ 4 ครั้ง แล้วปล่อยนิ้ว",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระพริบ 5 ครั้ง",
                        title = "ไล่อากาศสายหมึก (Ink Flush / System Cleaning)",
                        stepsThai = "ใช้เฉพาะเมื่อมีฟองอากาศในท่อหมึกมาก -> กดปุ่ม Stop/Cancel ค้างไว้จนไฟ Alarm สีส้มกระพริบ 5 ครั้ง แล้วปล่อยนิ้ว (ใช้เวลา ~6–10 นาทีและใช้หมึกสูงมาก)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระพริบ 7 ครั้ง",
                        title = "เช็ดคราบหมึกแผ่นรอง (Bottom Plate Cleaning)",
                        stepsThai = "พับกระดาษ A4 ครึ่งแผ่นแล้วคลี่ออก ใส่ในถาดหลัง -> กดปุ่ม Stop/Cancel ค้างจนไฟ Alarm สีส้มกระพริบ 7 ครั้ง แล้วปล่อยนิ้ว",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระพริบ 8 ครั้ง",
                        title = "ล้างลูกยางดึงกระดาษ (Roller Cleaning)",
                        stepsThai = "นำกระดาษออกจากถาดให้หมด -> กดปุ่ม Stop/Cancel ค้างจนไฟ Alarm สีส้มกระพริบ 8 ครั้ง แล้วปล่อยนิ้ว (รอบสองใส่ A4 1 แผ่นแล้วทำซ้ำ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กด Stop ค้าง 5 วินาที",
                        title = "รีเซ็ตตัวนับระดับหมึก (Ink Counter Reset)",
                        stepsThai = "เมื่อไฟส้มเตือนหมึกหมดหรือ Support Code 1688 หลังเติมแทงก์แล้ว ให้กดปุ่ม Stop/Cancel ค้างไว้ 5 วินาทีขึ้นไปจนเครื่องเริ่มทำงานต่อ",
                    ),
                ),
            )
        }

        val isMp287Family = profile == CanonModelProfile.MP287 ||
            productId == 0x1746 ||
            Regex("MP28\\d", RegexOption.IGNORE_CASE).containsMatchIn(modelName)

        if (isMp287Family) {
            return HardwareMaintenanceGuide(
                familyTitle = "Canon PIXMA MP287 / MP280 (จอ LED 7-Segment ตัวอักษร)",
                inkNoteThai = "หมายเหตุตลับหมึก (PG-810 ดำ / CL-811 สี หรือรุ่นต่อแทงก์เสริม): หากเติมหมึกใส่ตลับเดิมแล้วขึ้นรหัส E13 หรือ E16 (Support Code 1686/1688) ให้กดปุ่ม Stop/Reset ค้างไว้ 5 วินาทีเพื่อปิดตัวนับหมึกและใช้งานต่อ",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "ตัวอักษร A",
                        title = "พิมพ์ลายตรวจเช็กหัวพิมพ์ (Nozzle Check)",
                        stepsThai = "ใส่กระดาษ A4 1 แผ่น -> กดปุ่มเครื่องมือ (รูปคีม/ไขควง) ซ้ำจนหน้าจอขึ้นตัว A -> กดปุ่ม Color หรือ Black",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ตัวอักษร H",
                        title = "ล้างหัวพิมพ์ปกติ (Head Cleaning)",
                        stepsThai = "กดปุ่มเครื่องมือซ้ำจนหน้าจอขึ้นตัว H -> กดปุ่ม Color หรือ Black แล้วรอจนไฟทำงานนิ่ง",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ตัวอักษร Y",
                        title = "ล้างหัวพิมพ์ขั้นลึก (Deep Cleaning)",
                        stepsThai = "กดปุ่มเครื่องมือซ้ำจนหน้าจอขึ้นตัว Y -> กดปุ่ม Color หรือ Black (เปลืองหมึก ควรพักหัวพิมพ์ 10 นาทีหลังทำ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ตัวอักษร U",
                        title = "ล้างลูกยางดึงกระดาษ (Roller Cleaning)",
                        stepsThai = "นำกระดาษออกจากถาดก่อน -> กดปุ่มเครื่องมือจนขึ้นตัว U -> กด Black/Color (รอบที่สองใส่ A4 1 แผ่นแล้วทำซ้ำ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ตัวอักษร L",
                        title = "เช็ดคราบหมึกแผ่นรอง (Bottom Plate Cleaning)",
                        stepsThai = "พับกระดาษ A4 ครึ่งแผ่นแล้วคลี่ออก ใส่ถาดหลัง -> กดปุ่มเครื่องมือจนขึ้นตัว L -> กด Black/Color",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กด Stop ค้าง 5 วิ",
                        title = "รีเซ็ตตัวนับตลับหมึก (E13 / E16)",
                        stepsThai = "เมื่อจอขึ้น E13 หรือ E16 หลังเติมหมึกในตลับเดิม ให้กดปุ่ม Stop/Reset ค้างไว้ 5 วินาทีจนตัวเครื่องปล่อยล็อก",
                    ),
                ),
            )
        }

        return HardwareMaintenanceGuide(
            familyTitle = "Canon PIXMA (iP2700 / MP230 / MG2400 / MG2500 / MG2900 / E470)",
            inkNoteThai = "หมายเหตุตลับหมึก: สำหรับรุ่นตลับหมึกแยกหรือรุ่นติดแทงก์เสริม หากเครื่องหยุดพิมพ์จากตัวนับหมึก (Support Code 1686 / 1688) หลังเติมหมึกแล้ว ให้กดปุ่ม Stop/Resume ค้างไว้ 5 วินาทีเพื่อรีเซ็ตตัวนับและพิมพ์ต่อ (ตรวจระดับหมึกด้วยสายตาเสมอเพื่อป้องกันหัวพิมพ์ไหม้)",
            entries = listOf(
                HardwareGuideEntry(
                    codeOrSignal = "กระพริบ 1 ครั้ง",
                    title = "พิมพ์ลายตรวจเช็กหัวพิมพ์ (Nozzle Check)",
                    stepsThai = "ใส่กระดาษ A4 1 แผ่น -> กดปุ่ม Stop/Resume ค้างไว้จนไฟ Alarm/Power กระพริบ 1 ครั้ง แล้วปล่อยนิ้ว",
                ),
                HardwareGuideEntry(
                    codeOrSignal = "กระพริบ 2 ครั้ง",
                    title = "ล้างหัวพิมพ์ปกติ (Head Cleaning)",
                    stepsThai = "กดปุ่ม Stop/Resume ค้างไว้จนไฟกระพริบ 2 ครั้ง แล้วปล่อยนิ้ว รอจนเครื่องหยุดทำงาน",
                ),
                HardwareGuideEntry(
                    codeOrSignal = "กระพริบ 3 ครั้ง",
                    title = "ล้างหัวพิมพ์ขั้นลึก (Deep Cleaning)",
                    stepsThai = "กดปุ่ม Stop/Resume ค้างไว้จนไฟกระพริบ 3 ครั้ง แล้วปล่อยนิ้ว (ควรพักเครื่องอย่างน้อย 10 นาทีหลังทำ)",
                ),
                HardwareGuideEntry(
                    codeOrSignal = "กระพริบ 7 ครั้ง",
                    title = "เช็ดคราบหมึกแผ่นรอง (Bottom Plate Cleaning)",
                    stepsThai = "พับกระดาษ A4 ครึ่งแผ่นแล้วคลี่ออก วางในถาดป้อนกระดาษ -> กดปุ่ม Stop/Resume ค้างจนไฟกระพริบ 7 ครั้ง แล้วปล่อย",
                ),
                HardwareGuideEntry(
                    codeOrSignal = "กระพริบ 8 ครั้ง",
                    title = "ล้างลูกยางดึงกระดาษ (Roller Cleaning)",
                    stepsThai = "นำกระดาษออกจากถาด -> กดปุ่ม Stop/Resume ค้างจนไฟกระพริบ 8 ครั้ง แล้วปล่อย (ทำรอบที่สองโดยใส่ A4 1 แผ่น)",
                ),
                HardwareGuideEntry(
                    codeOrSignal = "กด Stop ค้าง 5 วิ",
                    title = "ข้าม/รีเซ็ตการเตือนหมึกหมด (1686 / 1688)",
                    stepsThai = "กดปุ่ม Stop/Resume ค้างไว้อย่างน้อย 5 วินาทีเมื่อเครื่องเตือนหมึกหมดหลังจากเติมหมึกในตลับเดิมเรียบร้อยแล้ว",
                ),
            ),
        )
    }
}
