// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class MaintenanceProtocol(val id: String, val displayName: String) {
    AUTO("auto", "อัตโนมัติตามรุ่นเครื่อง"),
    IVEC_XML_V2("ivec_xml_v2", "IVEC XML V2 (G1020 / G2020 / G3020 / TS3400)"),
    IVEC_XML("ivec_xml", "IVEC XML (รุ่นใหม่ G2010 / G1010 / G3010 / TS3100)"),
    BJL_CLASSIC("bjl_classic", "Canon BJL (รุ่น MP287 / G2000 / G1000 / MG2500)"),
    HP_PJL("hp_pjl", "HP PJL (LaserJet Pro M12a / M12w / P1102)"),
    HP_PCL3GUI_PML("hp_pcl3gui_pml", "HP PCL3GUI / PML (Ink Tank 315 / 310 / 415 / Smart Tank)"),
    LASER_PJL("laser_pjl", "PJL มาตรฐาน (Fuji Xerox / Brother / HP 107a / Samsung / PCL 5e)"),
    BROTHER_PJL("brother_pjl", "Brother InkTank PJL Status (DCP-T500W / T420W / T520W)"),
    CANON_CAPT_STATUS("canon_capt", "Canon CAPT Extended Status (LBP2900 / LBP3000 / LBP6000)"),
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
 * `BJL_CLASSIC` / `cmdtocanonij2`), laser PJL status polling (`HP_PJL` / `LASER_PJL`),
 * Epson Remote Mode (`EPSON_REMOTE`), HP Ink Tank PML (`HP_PCL3GUI_PML`), plus Thai hardware cheat sheets.
 */
object CanonMaintenance {
    const val DEEP_CLEAN_REST_MS: Long = 10 * 60 * 1000L

    private const val NS_IVEC = "http://www.canon.com/ns/cmd/2008/07/common/"
    private const val NS_VCN = "http://www.canon.com/ns/cmd/2008/07/canon/"

    private val IVEC_PIDS = setOf(0x183A, 0x1839, 0x183B, 0x183D)
    private val IVEC_MODEL_REGEX = Regex("G[1234][01245]10|E31\\d\\d|TS31\\d\\d", RegexOption.IGNORE_CASE)
    private val NCCE_MODEL_REGEX = Regex("G[1234]0[2367]\\d|TS3[34]\\d\\d|TR4[567]\\d\\d", RegexOption.IGNORE_CASE)
    private val HP_LASER_REGEX = Regex("LASERJET.*(?:M12|P1102|P1566|P1606)", RegexOption.IGNORE_CASE)
    private val HP_INKTANK_REGEX = Regex(
        "\\b(?:INK\\s*TANK(?:\\s*WIRELESS)?\\s*(?:11\\d|31\\d|41\\d)|SMART\\s*TANK(?:\\s*(?:PLUS|WIRELESS))?\\s*(?:35\\d|45\\d|50\\d|51\\d|53\\d|55\\d|57\\d|61\\d)|DESKJET\\s*GT\\s*58[12]\\d)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val EPSON_ECOTANK_REGEX = Regex(
        "ECOTANK|EPSON.*L\\d{3,4}|\\b(?:L(?:120|130|200|210|220|310|36[05]|38[05]|405|455|565)|L111\\d|L12[15]\\d|L31[0156]\\d|L32[0156]\\d|L35[56]\\d|L41[56]\\d|L426\\d|L519\\d|L529\\d|ET-[1234]\\d{3})\\b",
        RegexOption.IGNORE_CASE,
    )
    private val BJL_CONTROL_HEADER = byteArrayOf(0x1B, 0x5B, 0x4B, 0x02, 0x00, 0x00, 0x1F)

    fun isUnsupportedNcceModel(detected: DetectedPrinterInfo): Boolean {
        if (detected.isUnsupportedUfriiModel) {
            return true
        }
        if (detected.profile.protocolFamily != PrinterProtocolFamily.CANON_BJRASTER3) {
            return false
        }
        return (detected.isNewerNcceModel && !detected.supportsBjraster3) ||
            NCCE_MODEL_REGEX.containsMatchIn(detected.modelName)
    }

    fun unsupportedModelReasonThai(detected: DetectedPrinterInfo): String? {
        if (!isUnsupportedNcceModel(detected)) return null
        if (detected.isUnsupportedUfriiModel) {
            return "เครื่อง Canon รุ่นนี้ (${detected.modelName}) ใช้โปรโตคอล UFR-II LT (LIPSLX/CPCA) แบบปิด ซึ่งยังไม่รองรับในเวอร์ชันนี้ — รองรับเครื่องเลเซอร์ Canon ตระกูล CAPT (LBP2900 / LBP3000 / LBP3010 / LBP6000)"
        }
        return "เครื่องรุ่นนี้ (${detected.modelName}) ใช้โปรโตคอล NCCe รุ่นใหม่ ซึ่งยังไม่รองรับการพิมพ์แบบ BJRaster3 ในเวอร์ชันนี้"
    }

    fun isActionSupported(
        action: MaintenanceAction,
        resolvedProtocol: MaintenanceProtocol,
    ): Boolean {
        if (resolvedProtocol == MaintenanceProtocol.HP_PJL ||
            resolvedProtocol == MaintenanceProtocol.LASER_PJL ||
            resolvedProtocol == MaintenanceProtocol.BROTHER_PJL ||
            resolvedProtocol == MaintenanceProtocol.CANON_CAPT_STATUS
        ) {
            return action == MaintenanceAction.STATUS_REFRESH
        }
        if (resolvedProtocol == MaintenanceProtocol.HP_PCL3GUI_PML) {
            return action == MaintenanceAction.STATUS_REFRESH ||
                action == MaintenanceAction.CLEAN_REGULAR ||
                action == MaintenanceAction.CLEAN_DEEP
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
        if (resolvedProtocol == MaintenanceProtocol.IVEC_XML_V2) {
            return action != MaintenanceAction.QUIET_MODE_ON &&
                action != MaintenanceAction.QUIET_MODE_OFF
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
        if (resolvedProtocol == MaintenanceProtocol.HP_PCL3GUI_PML) {
            val hpHint = when (action) {
                MaintenanceAction.NOZZLE_CHECK -> "ให้กดปุ่มถ่ายเอกสารสี (Start Copy Color) บนตัวเครื่องค้าง 3 วินาทีเพื่อพิมพ์ Print Quality Diagnostic Page หรือสั่งพิมพ์ 'หน้าทดสอบ' จากแท็บพิมพ์"
                MaintenanceAction.ROLLER_CLEAN,
                MaintenanceAction.BOTTOM_PLATE_CLEAN,
                MaintenanceAction.QUIET_MODE_ON,
                MaintenanceAction.QUIET_MODE_OFF,
                -> "ให้ดูวิธีดูแลตัวเครื่อง รหัส E3/E4 และปุ่มหน้าเครื่องในคู่มือ HP Ink Tank ด้านล่าง"
                else -> "โปรดดูคู่มือปุ่มกดหน้าเครื่อง HP Ink Tank ด้านล่าง"
            }
            return "HP Ink Tank (PCL3GUI / PML) ไม่รองรับคำสั่ง '${action.displayName}' ผ่าน USB — $hpHint"
        }
        if (resolvedProtocol == MaintenanceProtocol.LASER_PJL) {
            return "เครื่องพิมพ์เลเซอร์ขาวดำ (Fuji Xerox / Brother / HP 107a / Samsung / PCL 5e) ใช้ผงหมึกแห้ง จึงไม่มีคำสั่งล้างหัวพิมพ์หรือโหมดอิงก์เจ็ต '${action.displayName}' — รองรับการอ่านสถานะ PJL และดูคู่มือไฟ LED / แก้กระดาษติดด้านล่าง"
        }
        if (resolvedProtocol == MaintenanceProtocol.BROTHER_PJL) {
            return "เครื่องพิมพ์แทงก์ Brother InkTank (DCP-T500W / T420W / T520W) ไม่รองรับคำสั่ง '${action.displayName}' ผ่าน USB — ให้กดเมนูบนตัวเครื่อง (Menu -> Ink -> Cleaning หรือปุ่ม Stop + Mono/Color) ตามคู่มือด้านล่าง (รองรับการอ่านสถานะ PJL)"
        }
        if (resolvedProtocol == MaintenanceProtocol.CANON_CAPT_STATUS) {
            return "เครื่องพิมพ์เลเซอร์ Canon CAPT (LBP2900 / LBP3000 / LBP6000) ใช้ผงหมึกแห้ง (Canon 303 / 312 / 325) จึงไม่มีคำสั่งล้างหัวพิมพ์หรือโหมดอิงก์เจ็ต '${action.displayName}' — รองรับการอ่านสถานะ CAPT และดูคู่มือไฟ LED / แก้กระดาษติดด้านล่าง"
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
        if (resolvedProtocol == MaintenanceProtocol.IVEC_XML_V2) {
            return "โปรโตคอล IVEC XML V2 ไม่รองรับคำสั่ง '${action.displayName}' ผ่าน USB — กรุณาตั้งค่าผ่านหน้าจอ/ปุ่มบนเครื่องพิมพ์หรือ Web UI ของเครื่องแทน"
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
        if (profile.protocolFamily == PrinterProtocolFamily.HP_PCL3GUI2) {
            return MaintenanceProtocol.HP_PCL3GUI_PML
        }
        if (profile.protocolFamily == PrinterProtocolFamily.BROTHER_BRLASER ||
            profile.protocolFamily == PrinterProtocolFamily.SAMSUNG_QPDL ||
            profile.protocolFamily == PrinterProtocolFamily.GENERIC_PCL5E
        ) {
            return MaintenanceProtocol.LASER_PJL
        }
        if (profile.protocolFamily == PrinterProtocolFamily.BROTHER_INKTANK_PWG ||
            profile.protocolFamily == PrinterProtocolFamily.BROTHER_INKTANK_BRJPC
        ) {
            return MaintenanceProtocol.BROTHER_PJL
        }
        if (profile.protocolFamily == PrinterProtocolFamily.CANON_CAPT) {
            return MaintenanceProtocol.CANON_CAPT_STATUS
        }
        if (profile.protocolFamily == PrinterProtocolFamily.EPSON_ESCPR) {
            return MaintenanceProtocol.EPSON_REMOTE
        }
        if (profile.protocolFamily == PrinterProtocolFamily.CANON_IVEC_PWG) {
            return when (override) {
                MaintenanceProtocol.IVEC_XML_V2,
                MaintenanceProtocol.IVEC_XML,
                MaintenanceProtocol.BJL_CLASSIC,
                -> override
                else -> MaintenanceProtocol.IVEC_XML_V2
            }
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
        jobId: String? = null,
    ): ByteArray {
        if (action == MaintenanceAction.STATUS_REFRESH) {
            return when (resolvedProtocol) {
                MaintenanceProtocol.HP_PJL,
                MaintenanceProtocol.HP_PCL3GUI_PML,
                MaintenanceProtocol.LASER_PJL,
                MaintenanceProtocol.BROTHER_PJL,
                -> HpPjlCommands.INFO_STATUS.toByteArray(Charsets.US_ASCII)
                MaintenanceProtocol.CANON_CAPT_STATUS -> CaptPackets.encode(CaptPackets.CHKXSTATUS)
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

        if (effectiveProtocol == MaintenanceProtocol.HP_PCL3GUI_PML) {
            return when (action) {
                MaintenanceAction.CLEAN_REGULAR ->
                    HpPcl3Gui2Commands.buildEmbeddedPmlCleanPayload(HpPcl3Gui2Commands.CLEAN_LEVEL_1)
                MaintenanceAction.CLEAN_DEEP ->
                    HpPcl3Gui2Commands.buildEmbeddedPmlCleanPayload(HpPcl3Gui2Commands.CLEAN_LEVEL_2)
                else -> throw IllegalArgumentException(
                    unsupportedActionReasonThai(action, effectiveProtocol)
                        ?: "Unsupported maintenance action $action for $effectiveProtocol",
                )
            }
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

        val effectiveJobId = jobId ?: if (effectiveProtocol == MaintenanceProtocol.IVEC_XML_V2) {
            CanonIvecPwgEncoder.JOB_ID_V2
        } else {
            CanonIvecPwgEncoder.JOB_ID_V1
        }

        val out = ByteArrayOutputStream()
        if (effectiveProtocol == MaintenanceProtocol.IVEC_XML_V2) {
            val datetime = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date())
            val startXml =
                """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC" xmlns:vcn="$NS_VCN"><ivec:contents><ivec:operation>StartJob</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$effectiveJobId</ivec:jobID><ivec:bidi>0</ivec:bidi><ivec:jobname/><ivec:username/><ivec:computername/><ivec:job_description><![CDATA[1]]></ivec:job_description><vcn:host_environment>linux</vcn:host_environment></ivec:param_set></ivec:contents></cmd>"""
            val jobConfigXml =
                """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>SetJobConfiguration</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$effectiveJobId</ivec:jobID><ivec:mismatch_mode>none</ivec:mismatch_mode><ivec:datetime>$datetime</ivec:datetime></ivec:param_set></ivec:contents></cmd>"""
            val opXml = when (action) {
                MaintenanceAction.NOZZLE_CHECK ->
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>TestPrint</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:type>nozzle_check</ivec:type><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                MaintenanceAction.CLEAN_REGULAR,
                MaintenanceAction.CLEAN_DEEP,
                -> {
                    val cleanType = if (action == MaintenanceAction.CLEAN_DEEP) "deep" else "regular"
                    val effectiveInk = if (action == MaintenanceAction.CLEAN_DEEP && inkGroup == InkGroup.COLOR) {
                        InkGroup.ALL.ivecValue
                    } else {
                        inkGroup.ivecValue
                    }
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>Cleaning</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:inkgroup>$effectiveInk</ivec:inkgroup><ivec:type>$cleanType</ivec:type><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                }
                MaintenanceAction.ROLLER_CLEAN ->
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>RollerCleaning</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:type>roller</ivec:type><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                MaintenanceAction.BOTTOM_PLATE_CLEAN ->
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>RollerCleaning</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:type>platen</ivec:type><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                else -> throw IllegalArgumentException(
                    unsupportedActionReasonThai(action, effectiveProtocol)
                        ?: "Unsupported maintenance action $action for $effectiveProtocol",
                )
            }
            val endXml =
                """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>EndJob</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""

            out.write(startXml.toByteArray(Charsets.UTF_8))
            out.write(jobConfigXml.toByteArray(Charsets.UTF_8))
            out.write(opXml.toByteArray(Charsets.UTF_8))
            out.write(endXml.toByteArray(Charsets.UTF_8))
            return out.toByteArray()
        }

        if (effectiveProtocol == MaintenanceProtocol.IVEC_XML) {
            val startXml =
                """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>StartJob</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$effectiveJobId</ivec:jobID><ivec:bidi>0</ivec:bidi><ivec:jobname/><ivec:username/><ivec:computername/><ivec:job_description><![CDATA[1]]></ivec:job_description></ivec:param_set></ivec:contents></cmd>"""
            val startBytes = startXml.toByteArray(Charsets.US_ASCII)
            val nulPadding = ByteArray(startBytes.size)
            val opXml = when (action) {
                MaintenanceAction.NOZZLE_CHECK ->
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>TestPrint</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:type>nozzle_check</ivec:type><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                MaintenanceAction.CLEAN_REGULAR,
                MaintenanceAction.CLEAN_DEEP,
                -> {
                    val cleanType = if (action == MaintenanceAction.CLEAN_DEEP) "deep" else "regular"
                    """<?xml version="1.0" encoding="utf-8"?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>Cleaning</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:inkgroup>${inkGroup.ivecValue}</ivec:inkgroup><ivec:type>$cleanType</ivec:type><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""
                }
                else -> throw IllegalArgumentException(
                    unsupportedActionReasonThai(action, effectiveProtocol)
                        ?: "Unsupported maintenance action $action for $effectiveProtocol",
                )
            }
            val endXml =
                """<?xml version="1.0" encoding="utf-8" ?><cmd xmlns:ivec="$NS_IVEC"><ivec:contents><ivec:operation>EndJob</ivec:operation><ivec:param_set servicetype="maintenance"><ivec:jobID>$effectiveJobId</ivec:jobID></ivec:param_set></ivec:contents></cmd>"""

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
        if (profile == CanonModelProfile.CANON_LBP2900_CAPT ||
            productId in CanonModelDetector.CANON_CAPT_PIDS
        ) {
            return HardwareMaintenanceGuide(
                familyTitle = "Canon Laser Shot LBP2900 / LBP3000 / LBP3010 / LBP6000 (CAPT Hi-SCoA)",
                inkNoteThai = "หมายเหตุโทนเนอร์ Canon CAPT: LBP2900 / LBP2900B / LBP3000 ใช้ตลับ Canon 303 (CRG-303), LBP3010 / LBP3018 / LBP3050 / LBP3100 ใช้ตลับ Canon 312 (CRG-312), และ LBP6000 / LBP6018 ใช้ตลับ Canon 325 (CRG-325) — เครื่องเลเซอร์ใช้ผงหมึกแห้ง จึงไม่ต้องล้างหัวพิมพ์ หากงานพิมพ์จางสามารถถอดตลับออกมาเขย่าซ้าย-ขวาเบาๆ 4–5 ครั้ง",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Ready สีเขียวติดนิ่ง",
                        title = "เครื่องอุ่นตัวเสร็จและพร้อมพิมพ์ (Ready)",
                        stepsThai = "สามารถสั่งพิมพ์ PDF, รูปภาพ หรือบัตรประชาชนแบบขาวดำ 600 DPI (หรือประหยัดผงหมึก Tonersave 300 DPI) ได้ทันที",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Paper / Alarm กระพริบหรือติดค้าง",
                        title = "กระดาษหมด / ฝาเปิด / ไม่พบตลับผงหมึก",
                        stepsThai = "1. ตรวจใส่กระดาษ A4 ในถาดป้อนด้านหน้าและดันตัวกั้นกระดาษให้พอดี จากนั้นกดปุ่ม Paper / Resume หน้าเครื่อง\n2. เปิดแล้วปิดฝาครอบด้านบนให้สนิท\n3. ตรวจว่าใส่ตลับ Canon 303 / 312 / 325 เข้าล็อกแน่นและดึงแถบซีลออกแล้ว",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "การแก้ไขกระดาษติด (Paper Jam)",
                        title = "วิธีดึงกระดาษติดอย่างปลอดภัย",
                        stepsThai = "เปิดฝาครอบด้านบนแล้วถอดตลับผงหมึก Canon 303 / 312 / 325 ออกก่อน จากนั้นค่อยๆ ดึงกระดาษที่ติดค้างออกด้วยสองมือ (ระวังชุดทำความร้อน Fuser ด้านในยังร้อนมาก) แล้วใส่ตลับกลับจนลงล็อกและปิดฝาให้สนิท",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "โหมด EconoMode / Tonersave",
                        title = "ประหยัดผงหมึกบน 600 DPI",
                        stepsThai = "เมื่อเลือก 'ประหยัดผงหมึก (EconoMode)' แอปจะเปิดบิต Tonersave บนตัวเครื่อง CAPT 600 DPI ให้โดยอัตโนมัติ ช่วยลดปริมาณผงหมึกที่ใช้กับเอกสารร่าง",
                    ),
                ),
            )
        }

        if (profile == CanonModelProfile.BROTHER_INKTANK_T500W ||
            productId in CanonModelDetector.BROTHER_INKTANK_BRJPC_PIDS
        ) {
            return HardwareMaintenanceGuide(
                familyTitle = "Brother InkTank DCP-T500W / DCP-T300 / DCP-T700W / DCP-T510W (แทงก์ BT6000BK / BT5000)",
                inkNoteThai = "หมายเหตุหมึกขวดแท้ Brother: รุ่น DCP-T300 / T500W / T700W / MFC-T800W ใช้หมึกขวด BT6000BK (ดำ) และ BT5000C / BT5000M / BT5000Y (สี) ส่วนรุ่น T310 / T510W / T710W ใช้ BTD60BK — แทงก์เติมด้านหน้าใช้การตรวจระดับด้วยตาเปล่า กรุณาดูช่องใสหน้าแทงก์และเติมก่อนถึงขีดล่างเพื่อป้องกันอากาศเข้าสายหมึก",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "Menu -> Ink -> Test Print",
                        title = "พิมพ์ลายตรวจเช็กหัวพิมพ์ (Print Quality Check)",
                        stepsThai = "1. ใส่กระดาษ A4 ในถาดหน้า\n2. กดปุ่ม Menu บนตัวเครื่อง -> เลือก Ink -> Test Print -> เลือก Print Quality -> กด Mono Start หรือ Color Start",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Menu -> Ink -> Cleaning",
                        title = "ล้างหัวพิมพ์ผ่านหน้าจอ LCD (Black / Color / All)",
                        stepsThai = "กดปุ่ม Menu -> เลือก Ink -> Cleaning -> เลือกสีที่ต้องการล้าง (Black, Color หรือ All) แล้วกด Mono Start / Color Start — หากเส้นยังขาดให้ทำซ้ำได้ไม่เกิน 2–3 ครั้งแล้วพักเครื่อง",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Unable to Clean 46 / Machine Error 46",
                        title = "แผ่นซับหมึกทิ้งเต็ม (Ink Absorber Pad Full)",
                        stepsThai = "เครื่องแจ้งว่ากล่องซับหมึกทิ้งด้านในเต็มอายุการใช้งาน — งดสั่งล้างหัวพิมพ์ซ้ำ และติดต่อศูนย์บริการ Brother เพื่อเปลี่ยนแผ่นซับหมึกและรีเซ็ตตัวนับ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "การแก้กระดาษติด (Paper Jam)",
                        title = "ถอดถาดหน้าและเปิดฝาหลัง (Jam Clear Cover)",
                        stepsThai = "ดึงถาดกระดาษด้านหน้าออกตรวจดูกระดาษค้าง และเปิดฝาหลัง (Jam Clear Cover) เพื่อดึงกระดาษที่ติดด้านหลังออกช้าๆ ด้วยสองมือ แล้วปิดฝาให้สนิท",
                    ),
                ),
            )
        }

        if (profile == CanonModelProfile.BROTHER_INKTANK_T420W ||
            productId in CanonModelDetector.BROTHER_INKTANK_PWG_PIDS
        ) {
            return HardwareMaintenanceGuide(
                familyTitle = "Brother InkTank DCP-T420W / DCP-T520W / DCP-T720DW / DCP-T220 (แทงก์ BTD60BK / BT5000)",
                inkNoteThai = "หมายเหตุหมึกขวดแท้ Brother: ตระกูล DCP-T220 / T230 / T420W / T430W / T520W / T720DW / T820DW ใช้หมึก BTD60BK (ดำ) และ BT5000C / BT5000M / BT5000Y (สี) — ควรสังเกตระดับน้ำหมึกผ่านช่องใสหน้าแทงก์สม่ำเสมอ คำเตือน: ไม่ควรสั่ง Purge / Ink Flush ถี่เกินความจำเป็นเพราะเปลืองหมึกมากและทำให้ซับหมึกเต็มเร็ว (Error 46)",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "ปุ่มลัด DCP-T220 / DCP-T420W (ไม่มีจอ)",
                        title = "เช็กหัวพิมพ์และล้างหัวพิมพ์ด้วยปุ่มหน้าเครื่อง",
                        stepsThai = "• รุ่นไม่มีจอ (DCP-T220 / T420W): ใช้ปุ่มชุดคำสั่งบนแผงหน้าเครื่อง (Stop + Mono Start / Color Start หรือกดปุ่มถ่ายเอกสารตามคู่มือรุ่น) หรือสั่ง Maintenance ผ่านแอป Brother Mobile Connect\n• ข้อควรระวัง: หลีกเลี่ยงการทำ Ink Flush / Purge แรงซ้ำติดกันหลายครั้ง",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Menu -> Ink -> Test Print / Cleaning (รุ่นมีจอ)",
                        title = "ล้างหัวพิมพ์บน DCP-T520W / DCP-T720DW / DCP-T820DW",
                        stepsThai = "กดปุ่ม Menu -> Ink -> Test Print (ตรวจลายหัวพิมพ์) หรือ Cleaning (เลือก Black / Color / All) จากนั้นกดปุ่ม Start เพื่อเริ่มทำงาน",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Unable to Clean 46 / Machine Error 46",
                        title = "คำเตือนแผ่นซับหมึกทิ้งเต็ม (Purge & Ink Flush Warning)",
                        stepsThai = "หากจอ/ไฟเตือนขึ้น Error 46 แสดงว่าแผ่นซับหมึกทิ้งเต็มแล้ว ให้หยุดสั่ง Purge / Ink Flush ทันทีและนำเครื่องเปลี่ยนแผ่นซับหมึกที่ศูนย์บริการ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "การแก้กระดาษติด (Paper Jam)",
                        title = "ถาดหน้า & ฝาหลัง Jam Clear Cover",
                        stepsThai = "ดึงถาดกระดาษด้านหน้าและเปิดฝาหลัง Jam Clear Cover (รวมถึงฝาช่องป้อนกระดาษแผ่นเดียวด้านหลังในรุ่น T520W/T720DW) ค่อยๆ ดึงกระดาษออกสองมือแล้วกดปุ่ม Stop/Start เพื่อพิมพ์ต่อ",
                    ),
                ),
            )
        }

        if (profile == CanonModelProfile.CANON_PIXMA_G3020_NCCE ||
            productId in CanonModelDetector.CANON_IVEC_NCCE_PIDS ||
            NCCE_MODEL_REGEX.containsMatchIn(modelName)
        ) {
            return HardwareMaintenanceGuide(
                familyTitle = "Canon PIXMA G1020 / G2020 / G3020 / G3060 / TS3400 (PWG-over-IVEC)",
                inkNoteThai = "หมายเหตุหมึก & ตลับซับหมึก Canon รุ่นใหม่: ตระกูล G1020 / G2020 / G3020 / G3060 ใช้หมึกขวด GI-71 (PGBK/C/M/Y) และใช้กล่องซับหมึกแบบถอดเปลี่ยนเองได้รุ่น MC-G02 (หรือ MC-G04 สำหรับ G1030 / G2030 / G3070) — รุ่นนี้รองรับการพิมพ์ PWG-over-IVEC และสั่งบำรุงรักษา IVEC XML V2 ผ่าน USB ได้ครบแล้ว (สำหรับ TS3300/TS3400 ใช้ตลับ PG-47 / CL-57)",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "สั่งผ่านแอป (IVEC V2)",
                        title = "เช็กหัวพิมพ์ / ล้างหัวพิมพ์ / ล้างลูกยาง / เช็ดแผ่นรอง ผ่าน USB",
                        stepsThai = "สามารถกดสั่งพิมพ์ลายเช็กหัวพิมพ์, ล้างปกติ, ล้างขั้นลึก, ล้างลูกยางดึงกระดาษ และเช็ดคราบหมึกแผ่นรองจากหน้าจอนี้ได้โดยตรง (หรือใช้เมนูรูปคีม/ไขควงบนจอ LCD หน้าเครื่อง)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Support Code 1700 / 1726",
                        title = "กล่องซับหมึก MC-G02 / MC-G04 ใกล้เต็มหรือเต็มแล้ว",
                        stepsThai = "เปิดฝาช่องใส่ตลับซับหมึกด้านหลัง/ข้างเครื่องตามรุ่น แล้วถอดกล่องซับหมึก MC-G02 หรือ MC-G04 (Replaceable Maintenance Cartridge) อันเดิมออกและใส่ตลับใหม่เข้าล็อก เครื่องจะรีเซ็ตตัวนับให้อัตโนมัติโดยไม่ต้องเข้าศูนย์",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Support Code 1688 / E16",
                        title = "หมึกหมด / ตัวนับระดับหมึกครบกำหนด",
                        stepsThai = "ตรวจดูระดับน้ำหมึกจริงที่แทงก์หน้าเครื่องและเติมหมึก GI-71 ให้เรียบร้อย จากนั้นกดปุ่ม Stop/Cancel บนตัวเครื่องค้างไว้ 5 วินาทีเพื่อรีเซ็ตตัวนับ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "Ink Flush (ไล่อากาศสายหมึก)",
                        title = "ใช้เมื่อมีฟองอากาศในท่อหมึกเท่านั้น",
                        stepsThai = "หากท่อหมึกขาดช่วงมากสามารถเลือกคำสั่ง Ink Flush จากเมนูรูปเครื่องมือบนจอ LCD (ใช้หมึกมากและควรถอดตรวจกล่องซับหมึก MC-G02/MC-G04 หลังทำ)",
                    ),
                ),
            )
        }

        if (profile == CanonModelProfile.FUJI_XEROX_P115B) {
            return HardwareMaintenanceGuide(
                familyTitle = "Fuji Xerox DocuPrint P115b / M115b / P225d / P265dw (PJL + 1030m)",
                inkNoteThai = "หมายเหตุโทนเนอร์ & ดรัม Fuji Xerox: รุ่น P115b/M115b ใช้ตลับหมึก CT202137 และชุดดรัม CT351005 (ส่วน P225d/P265dw/M225dw ใช้ CT202330 และดรัม CT351055) — หากงานพิมพ์จางหรือเป็นเส้นขาว สามารถดึงตลับโทนเนอร์ออกมาเขย่าซ้าย-ขวาเบาๆ และทำความสะอาดลวดโคโรนา (เลื่อนแถบสีฟ้า/เขียวบนชุดดรัมไป-มา 2–3 ครั้งแล้วดึงกลับตำแหน่งเดิม)",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Ready สีเขียวติดนิ่ง",
                        title = "เครื่องพร้อมพิมพ์งาน (Ready)",
                        stepsThai = "เครื่องอุ่นตัวเรียบร้อยแล้ว สามารถส่งพิมพ์ PDF, รูปภาพ หรือบัตรประชาชนแบบขาวดำ 600 DPI / EconoMode 300 DPI ได้ทันที",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Error สีส้ม/แดงติดหรือกระพริบ",
                        title = "กระดาษหมด / ฝาหน้าเปิด / โทนเนอร์หรือดรัมมีปัญหา",
                        stepsThai = "1. ตรวจกระดาษในถาดป้อนด้านหน้าและดันตัวกั้นกระดาษให้พอดี\n2. เปิดแล้วปิดฝาครอบด้านหน้าให้สนิท\n3. ตรวจว่าตลับโทนเนอร์ CT202137 / CT202330 ใส่เข้ากับชุดดรัมแน่นดีแล้ว",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "การแก้ไขกระดาษติด (Paper Jam)",
                        title = "วิธีนำกระดาษที่ติดออกอย่างปลอดภัย",
                        stepsThai = "เปิดฝาหน้าแล้วดึงชุดดรัมพร้อมตลับโทนเนอร์ออกมาทั้งชุด จากนั้นค่อยๆ ดึงกระดาษที่ติดค้างออกด้วยสองมือ (ระวังชุดทำความร้อน Fuser ด้านหลังยังร้อนมาก) แล้วใส่ชุดดรัมกลับให้ลงล็อกและปิดฝาหน้า",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "รีเซ็ตตัวนับดรัม (Drum Reset)",
                        title = "หลังเปลี่ยนชุดดรัม CT351005 / CT351055 ใหม่แล้วไฟยังเตือน Replace Drum",
                        stepsThai = "• รุ่นไม่มีจอ (P115b / P225d): เปิดฝาหน้าเครื่องค้างไว้ -> กดปุ่ม Power/Go ค้างไว้ ~4 วินาทีจนไฟทุกดวงติดนิ่ง แล้วปล่อยนิ้ว -> ปิดฝาหน้า\n• รุ่นมีจอ (M115b / M115z / P265dw): เปิดฝาหน้า -> กดปุ่ม OK ค้างไว้ 2 วินาที -> จอขึ้น Replace Drum? -> กดขึ้น (▲) เพื่อ Reset แล้วปิดฝาหน้า",
                    ),
                ),
            )
        }

        if (profile == CanonModelProfile.BROTHER_LASER || productId in CanonModelDetector.BROTHER_LASER_PIDS) {
            return HardwareMaintenanceGuide(
                familyTitle = "Brother Laser HL-L2320D / HL-1110 / HL-1210W / DCP-1510 / DCP-L2540DW",
                inkNoteThai = "หมายเหตุโทนเนอร์ & ดรัม Brother: ตระกูล HL-1110/HL-1210W/DCP-1510 ใช้ตลับหมึก TN-1000 และดรัม DR-1000; ตระกูล HL-L2320D/HL-L2360D/DCP-L2540DW/MFC-L2700D ใช้ตลับหมึก TN-2360 (หรือ TN-2380) และดรัม DR-2355 — ควรรูดแถบทำความสะอาดลวดโคโรนาสีเขียวบนชุดดรัมไป-มา 2–3 ครั้งแล้วเลื่อนกลับลูกศรตำแหน่งเดิมหากมีเส้นดำแนวตั้ง",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "กดปุ่ม Go 3 ครั้งติดกัน",
                        title = "พิมพ์หน้าทดสอบ / ข้อมูลเครื่อง (Printer Settings / Test Print)",
                        stepsThai = "ใส่กระดาษ A4 ในถาดแล้วกดปุ่ม Go (ปุ่มสีเขียว/หลัก) เร็วๆ 3 ครั้งภายใน 2 วินาที เพื่อพิมพ์หน้าการตั้งค่าและจำนวนหน้าที่พิมพ์ไปแล้ว (สำหรับรุ่นมีจอใช้เมนู Print Settings)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Toner / Drum / Paper / Error",
                        title = "ความหมายไฟ LED แจ้งเตือนบนตัวเครื่อง",
                        stepsThai = "• ไฟ Toner ติดค้าง/กระพริบ: ผงหมึก TN-1000 / TN-2360 ใกล้หมดหรือหมด — ลองเขย่าตลับแนวนอนเบาๆ หรือเปลี่ยนตลับใหม่\n• ไฟ Drum ติดค้าง/กระพริบ: ลวดโคโรนาสกปรกหรือชุดดรัม DR-1000 / DR-2355 ครบอายุ\n• ไฟ Paper / Error: กระดาษหมด, ฝาเปิด, หรือมีกระดาษติด",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระดาษติดด้านหลัง / Duplex Jam",
                        title = "วิธีแก้กระดาษติดฝาหลังและถาดพิมพ์ 2 หน้า (HL-L2320D / DCP-L2540DW)",
                        stepsThai = "1. เปิดฝาหน้าและถอดชุดดรัม+ตลับหมึกออกก่อน (ระวัง Fuser ร้อน)\n2. เปิดฝาครอบด้านหลังและดึงถาด Duplex (หากมี) ออกมาตรวจดูกระดาษที่พับค้าง\n3. ดึงกระดาษออกช้าๆ ตามแนวทางเดินกระดาษ ปิดฝาหลัง ใส่ดรัมกลับ และกดปุ่ม Go เพื่อพิมพ์ต่อ",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "รีเซ็ตดรัม (Drum Counter Reset)",
                        title = "วิธีรีเซ็ตตัวนับหลังเปลี่ยนดรัม DR-1000 / DR-2355",
                        stepsThai = "• รุ่นไฟ LED (HL-1110 / HL-1210W / HL-L2320D): เปิดฝาหน้าเครื่องไว้ -> กดปุ่ม Go ค้างไว้ ~4 วินาทีจนไฟ LED ทุกดวงสว่าง (บน HL-1110 ให้กดปุ่ม Power 7 ครั้งติดต่อกันเมื่อฝาปิด หรือกดตามคู่มือรุ่น) แล้วปิดฝาหน้า\n• รุ่นมีจอ (DCP-1510 / DCP-L2540DW / MFC-L2700D): เปิดฝาหน้า -> กดปุ่ม OK ค้างไว้ 2 วิ -> เลือก Yes/▲ Reset Drum",
                    ),
                ),
            )
        }

        if (profile == CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL ||
            productId in CanonModelDetector.HP_QPDL_107_PIDS ||
            productId in CanonModelDetector.SAMSUNG_QPDL_PIDS
        ) {
            return HardwareMaintenanceGuide(
                familyTitle = "HP Laser 107a / MFP 135a & Samsung ML-2165 / M2020 / SCX-3405 (QPDL / SPL)",
                inkNoteThai = "หมายเหตุโทนเนอร์ HP 107A / Samsung: HP Laser 107a/107w/MFP 135a ใช้ตลับ HP 107A (W1107A); Samsung ML-2165/SCX-3405 ใช้ตลับ MLT-D101S; Samsung Xpress M2020/M2070 ใช้ตลับ MLT-D111S — เครื่องพิมพ์ส่งงานผ่านสตรีม QPDL v2 + Algo 0x11 และรองรับ EconoMode ประหยัดผงหมึก",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Status / Toner LED",
                        title = "อ่านสัญญาณไฟสถานะหน้าเครื่อง",
                        stepsThai = "• ไฟ Status สีเขียวติดนิ่ง: พร้อมพิมพ์\n• ไฟ Status กระพริบเขียว: กำลังรับข้อมูล QPDL หรืออุ่นเครื่อง\n• ไฟ Toner สีส้มติด/กระพริบ: ผงหมึก HP 107A / MLT-D101S / MLT-D111S ใกล้หมดหรือชิปไม่ถูกอ่าน\n• ไฟ Status สีแดงติดค้าง: กระดาษหมด, ฝาบนเปิด หรือกระดาษติด",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ปุ่ม Cancel / Resume (✕ / ▼)",
                        title = "ยกเลิกงาน / พิมพ์ต่อหลังเติมกระดาษ / พิมพ์ Demo Page",
                        stepsThai = "• กดปุ่ม Cancel (รูปกากบาท) 1 ครั้งระหว่างพิมพ์เพื่อยกเลิกงานปัจจุบัน\n• กดปุ่ม Resume / Cancel สั้นๆ เมื่อเติมกระดาษใหม่เพื่อให้เครื่องดูดกระดาษต่อ\n• กดปุ่ม Cancel ค้างไว้ ~4 วินาทีขณะเครื่องว่างเพื่อพิมพ์หน้า Demo / Configuration",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "การแก้ไขกระดาษติด (Paper Jam)",
                        title = "วิธีดึงกระดาษติดอย่างปลอดภัย",
                        stepsThai = "เปิดฝาครอบด้านบน/ด้านหน้า ดึงตลับผงหมึก HP 107A / Samsung ออกก่อน จากนั้นค่อยๆ ดึงกระดาษที่ติดออกตามทิศทางลูกศร (ระวังชุด Fuser ร้อนมากหลังใช้งาน) แล้วใส่ตลับกลับจนคลิกล็อกและปิดฝาให้สนิท",
                    ),
                ),
            )
        }

        if (profile == CanonModelProfile.PCL5E_LASER ||
            productId in CanonModelDetector.HP_PCL5E_PIDS ||
            productId in CanonModelDetector.KYOCERA_PCL5E_PIDS
        ) {
            return HardwareMaintenanceGuide(
                familyTitle = "เครื่องพิมพ์เลเซอร์สำนักงาน PCL 5e (HP P2035 / M402 / Kyocera ECOSYS / Ricoh SP)",
                inkNoteThai = "หมายเหตุโทนเนอร์ PCL 5e: รองรับเครื่องพิมพ์เลเซอร์สำนักงานมาตรฐาน PCL 5e แบบสากล (เช่น HP 12A/49A/05A/26A/59A, Kyocera TK-1114/1178, Ricoh SP 230/311, Fuji Xerox P255/P355) — ใช้การบีบอัด TIFF PackBits 300/600 DPI ขาวดำ พร้อมข้ามบรรทัดว่างอัตโนมัติ",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Ready / หน้าจอ LCD",
                        title = "ตรวจสถานะพร้อมพิมพ์และถาดกระดาษ",
                        stepsThai = "ตรวจสอบว่าเครื่องแสดงสถานะ Ready และถาดกระดาษที่ตั้งค่าตรงกับขนาด A4 / Letter ในแอป (หากเครื่องรอป้อนกระดาษถาด Manual Feed ให้กดปุ่ม OK / Go หน้าเครื่อง)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ไฟ Attention / Error",
                        title = "กระดาษหมด / ฝาเปิด / ผงหมึกหมด",
                        stepsThai = "1. เติมกระดาษในถาดหลักและตรวจตัวกั้นกระดาษ\n2. ตรวจปิดฝาหน้าและฝาครอบด้านหลังให้สนิท\n3. เช็กตลับโทนเนอร์และรีเซ็ต/เปลี่ยนเมื่อขึ้น Toner Empty",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กระดาษติดฝาหลัง / ชุดทำความร้อน",
                        title = "วิธีดึงกระดาษติดอย่างปลอดภัย (Fuser Safety)",
                        stepsThai = "ปิดสวิตช์หรือถอดตลับโทนเนอร์ด้านหน้าและเปิดฝาหลังออกก่อน ค่อยๆ ดึงกระดาษออกสองมือเพื่อไม่ให้ฉีกขาดค้างในชุด Fuser ที่มีความร้อนสูง เมื่อเคลียร์หมดแล้วให้ปิดฝาทุกด้านให้สนิท",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "พิมพ์หน้าทดสอบ / Configuration Page",
                        title = "วิธีทดสอบการทำงานของตัวเครื่องก่อนสั่งพิมพ์",
                        stepsThai = "• HP LaserJet: กดปุ่ม Go ค้าง 5 วินาที (หรือเมนู Reports -> Configuration Page)\n• Kyocera ECOSYS: กดเมนู Status Page -> Print\n• Ricoh SP: กดปุ่ม Info / Menu ค้างเพื่อพิมพ์ Config Page",
                    ),
                ),
            )
        }

        val isEpsonEcoTankFamily = profile == CanonModelProfile.EPSON_ECOTANK_L3210 ||
            productId in CanonModelDetector.EPSON_ECOTANK_PIDS ||
            EPSON_ECOTANK_REGEX.containsMatchIn(modelName)

        if (isEpsonEcoTankFamily) {
            return HardwareMaintenanceGuide(
                familyTitle = "Epson EcoTank L120 / L220 / L310 / L360 / L3110 / L3210 / L3250 (แทงก์หมึก Epson 003 / 664)",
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

        if (profile == CanonModelProfile.HP_INK_TANK_315 ||
            productId in CanonModelDetector.HP_PCL3GUI2_INKTANK_PIDS ||
            HP_INKTANK_REGEX.containsMatchIn(modelName)
        ) {
            return HardwareMaintenanceGuide(
                familyTitle = "HP Ink Tank 315 / 310 / 415 / 115 & Smart Tank 500 / 510 (PCL3GUI2)",
                inkNoteThai = "หมายเหตุหมึก & หัวพิมพ์ HP Ink Tank: ใช้หมึกขวด HP GT51 / GT53 (ดำ) และ GT52 (C/M/Y) คู่กับหัวพิมพ์ถอดเปลี่ยนได้ (M0H51A ดำ / M0H50A สี) — คำเตือนสำคัญ: ห้ามเปิดสลักล็อกหัวพิมพ์สีน้ำเงินด้านในเครื่องหลังเติมหมึกแล้ว (เปิดเฉพาะตอนเปลี่ยนหัวพิมพ์ใหม่หรือขนย้ายระยะไกล) และหมั่นตรวจดูระดับน้ำหมึกผ่านช่องใสหน้าแทงก์ไม่ให้ต่ำกว่าขีดล่าง",
                entries = listOf(
                    HardwareGuideEntry(
                        codeOrSignal = "กดปุ่มถ่ายเอกสารสี (Start Copy Color) ค้าง 3 วินาที",
                        title = "พิมพ์หน้าทดสอบคุณภาพหัวพิมพ์ (Print Quality Diagnostic Page)",
                        stepsThai = "ใส่กระดาษ A4 ในถาดด้านหลัง -> กดปุ่ม Start Copy Color (ไอคอนถ่ายเอกสารสี) ค้างไว้ 3 วินาทีแล้วปล่อยนิ้ว เพื่อพิมพ์ตารางเช็กสี C/M/Y/K และแนวหัวพิมพ์",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "กดปุ่มยกเลิก (Cancel / X) ค้าง 3 วินาที",
                        title = "พิมพ์รายงานสถานะเครื่อง (Printer Status Report)",
                        stepsThai = "ใส่กระดาษ A4 -> กดปุ่ม Cancel (กากบาท X) ค้างไว้ 3 วินาทีเพื่อพิมพ์ข้อมูลรุ่น, Serial Number และจำนวนหน้าที่พิมพ์สะสม",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "หน้าจอขึ้น E3 / E4",
                        title = "แคร่หัวพิมพ์ติด (E3) หรือกระดาษติด (E4)",
                        stepsThai = "• E3 (Carriage Jam): ปิดเครื่องและเปิดฝาหน้า + ฝาช่องหัวพิมพ์ตรวจดูสิ่งกีดขวางหรือเศษกระดาษ (ห้ามเปิดสลักล็อกหัวพิมพ์สีน้ำเงิน) ขยับแคร่เบาๆ แล้วปิดฝา\n• E4 (Paper Jam): เปิดฝาหน้าและถาดรับกระดาษด้านหลัง ค่อยๆ ดึงกระดาษที่ติดออกช้าๆ ด้วยสองมือ จากนั้นกดปุ่ม Resume (ลูกศร/กระดาษ)",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ตัวอักษร P กระพริบ / A กระพริบ",
                        title = "การตั้งค่าครั้งแรก (Ink Priming & Alignment)",
                        stepsThai = "• P กระพริบ: เครื่องรอเริ่มเติมหมึกเข้าสาย — กดปุ่ม Resume ค้าง 3 วินาที\n• A กระพริบ: เครื่องรอปรับแนวหัวพิมพ์ — วางแผ่นทดสอบที่พิมพ์ออกมาคว่ำลงบนกระจกสแกนมุมขวาหน้า แล้วกดปุ่ม Start Copy Black หรือ Color",
                    ),
                    HardwareGuideEntry(
                        codeOrSignal = "ล้างหัวพิมพ์ผ่านแอป (PML)",
                        title = "สั่งล้างหัวพิมพ์ปกติ / ขั้นลึกผ่าน USB",
                        stepsThai = "แอป PrintMe ส่งคำสั่ง Embedded PML ล้างหัวพิมพ์ระดับ 1 (ปกติ) และระดับ 2 (ขั้นลึก) ผ่านสาย USB ได้โดยตรง พร้อมตัวจับเวลาพักหัวพิมพ์ 10 นาทีหลังล้างขั้นลึก",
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
