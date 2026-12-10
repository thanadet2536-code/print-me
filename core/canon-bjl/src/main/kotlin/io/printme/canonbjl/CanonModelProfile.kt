// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * Per-model Canon BJRaster3 wire-protocol profiles verified byte-for-byte against Gutenprint 5.3.4.
 */
enum class CanonModelProfile(
    val id: String,
    val displayName: String,
    val shortDescription: String,
    val escTSlotCount: Int,
    val escTSlotOrder: String, // "CMYK" (13-slot iP2700/MP287) or "KCMY" (7-slot G1000/G2000/G2010)
    val escTMonoOnlyKSlot: Boolean, // true on MP287/iP2700 (zeros C/M/Y slots in mono), false on G2000
    val escPSizeLen: Int, // 6 or 9
    val escPLastByte: Byte, // byte 8 of 9-byte ESC (P (0x00 or 0xff)
    val escLLen: Int, // 2 or 3
    val hasEscT: Boolean, // ESC (T cartridge cmd
    val hasEscV: Boolean, // ESC (v cmd
    val hasEscWFirstPage: Boolean, // ESC (w cmd on first page
    val bjlControlCommand: String?, // e.g. "SetSilent=OFF"
    val defaultSafeBottomMargin: Boolean,
    val protocolFamily: PrinterProtocolFamily = PrinterProtocolFamily.CANON_BJRASTER3,
    val supportsColor: Boolean = true,
    val supportsQuietMode: Boolean = true,
    val defaultReverseOrder: Boolean = false,
) {
    MP287(
        id = "mp287",
        displayName = "Canon PIXMA MP287 / MP280",
        shortDescription = "MP280 / MP287 / MP288 (13-slot CMYK, 6-byte ESC(P, ESC(T)",
        escTSlotCount = 13,
        escTSlotOrder = "CMYK",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 6,
        escPLastByte = 0x00,
        escLLen = 3,
        hasEscT = true,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = "SetSilent=OFF",
        defaultSafeBottomMargin = false,
    ),
    G2000_G2010(
        id = "g2000_g2010",
        displayName = "Canon PIXMA G2000 / G2010 / G3000 / G3010",
        shortDescription = "G1000 / G1010 / G2000 / G2010 / G3000 / G3010 / G4000 / G4010 (7-slot KCMY, 9-byte ESC(P+FF, ESC(v)",
        escTSlotCount = 7,
        escTSlotOrder = "KCMY",
        escTMonoOnlyKSlot = false,
        escPSizeLen = 9,
        escPLastByte = 0xFF.toByte(),
        escLLen = 3,
        hasEscT = false,
        hasEscV = true,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = true,
        defaultReverseOrder = true,
    ),
    IP2700(
        id = "ip2700",
        displayName = "Canon PIXMA iP2700 / MP250 / MP495",
        shortDescription = "iP2700 / iP2770 / MP250 / MP258 / MP270 / MP490 / MP495",
        escTSlotCount = 13,
        escTSlotOrder = "CMYK",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 6,
        escPLastByte = 0x00,
        escLLen = 3,
        hasEscT = true,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = "SetSilent=OFF",
        defaultSafeBottomMargin = false,
    ),
    MP230(
        id = "mp230",
        displayName = "Canon PIXMA MP230 / MP237",
        shortDescription = "MP230 / MP237 (9-byte ESC(P+00, ESC(T)",
        escTSlotCount = 13,
        escTSlotOrder = "CMYK",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 9,
        escPLastByte = 0x00,
        escLLen = 3,
        hasEscT = true,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
    ),
    MG2400(
        id = "mg2400",
        displayName = "Canon PIXMA MG2400 / MG2500 / MG2570S",
        shortDescription = "MG2400 / MG2500 / MG2570S / P200",
        escTSlotCount = 13,
        escTSlotOrder = "CMYK",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 9,
        escPLastByte = 0x00,
        escLLen = 3,
        hasEscT = false,
        hasEscV = true,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
    ),
    MG2900(
        id = "mg2900",
        displayName = "Canon PIXMA MG2900 / MG3000 / E460 / E470",
        shortDescription = "MG2900 / MG3000 / E460 / E470",
        escTSlotCount = 13,
        escTSlotOrder = "CMYK",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 9,
        escPLastByte = 0xFF.toByte(),
        escLLen = 2,
        hasEscT = false,
        hasEscV = true,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
    ),
    E3100(
        id = "e3100",
        displayName = "Canon PIXMA E3100 / TS3100 / TS3170",
        shortDescription = "E3100 / TS3100 / TS3170",
        escTSlotCount = 13,
        escTSlotOrder = "CMYK",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 9,
        escPLastByte = 0xFF.toByte(),
        escLLen = 2,
        hasEscT = false,
        hasEscV = true,
        hasEscWFirstPage = true,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
    ),
    HP_LASERJET_PRO_M12A(
        id = "hp_lj_pro_m12a",
        displayName = "HP LaserJet Pro M12a / M12w (P1102)",
        shortDescription = "HP LaserJet Pro M12a / M12w / P1102 / P1102w / P1566 / P1606dn (ZjStream JBIG1 600dpi ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.HP_ZJSTREAM_Z2,
        supportsColor = false,
        supportsQuietMode = false,
    ),
    EPSON_ECOTANK_L3210(
        id = "epson_ecotank_l3210",
        displayName = "Epson EcoTank L3210 / L3110 / L3250 / L120 / L220",
        shortDescription = "Epson EcoTank L120 / L130 / L210 / L220 / L310 / L360 / L380 / L1210 / L3110 / L3210 / L3250 / L3550 / L4260 / L5290 (ESC/P-R สี/ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = false,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.EPSON_ESCPR,
        supportsColor = true,
        supportsQuietMode = true,
    ),
    FUJI_XEROX_P115B(
        id = "fuji_xerox_p115b",
        displayName = "Fuji Xerox DocuPrint P115b / M115b / P225d",
        shortDescription = "DocuPrint P115b / P115w / M115b / M115w / M115z / P225d / P265dw / M225dw (PJL+1030m ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.BROTHER_BRLASER,
        supportsColor = false,
        supportsQuietMode = false,
    ),
    BROTHER_LASER(
        id = "brother_laser",
        displayName = "Brother Laser HL-L2320D / HL-1110 / HL-1210W / DCP-1510",
        shortDescription = "HL-L2320D / HL-L2360D / HL-1110 / HL-1210W / DCP-1510 / DCP-1610W / DCP-L2540DW / MFC-L2700D (brlaser ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.BROTHER_BRLASER,
        supportsColor = false,
        supportsQuietMode = false,
    ),
    HP_LASER_107A_SAMSUNG_SPL(
        id = "hp_laser_107a_spl",
        displayName = "HP Laser 107a / MFP 135a & Samsung ML-2165 / M2020",
        shortDescription = "HP Laser 107a / 107w / MFP 135a / 135w / Samsung ML-2165 / M2020 / M2070 / ML-1660 / SCX-3405 (QPDL/SPL ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.SAMSUNG_QPDL,
        supportsColor = false,
        supportsQuietMode = false,
    ),
    PCL5E_LASER(
        id = "pcl5e_laser",
        displayName = "เครื่องพิมพ์เลเซอร์ PCL 5e (HP P2035/M402 / Kyocera / Ricoh)",
        shortDescription = "HP LaserJet 1022 / 1320 / P2035 / P2055 / M402 / M404 / Kyocera ECOSYS / Ricoh SP / Fuji Xerox P255/P355 (PCL 5e ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.GENERIC_PCL5E,
        supportsColor = false,
        supportsQuietMode = false,
    ),
    CANON_PIXMA_G3020_NCCE(
        id = "canon_pixma_g3020_ncce",
        displayName = "Canon PIXMA G2020 / G3020 / G3060 / TS3400 (PWG-over-IVEC)",
        shortDescription = "G1020 / G2020 / G3020 / G2060 / G3060 / G2070 / G3070 / TS3300 / TS3400 / TR4500 (PWG-over-IVEC)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = false,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.CANON_IVEC_PWG,
        supportsColor = true,
        supportsQuietMode = false,
    ),
    BROTHER_INKTANK_T500W(
        id = "brother_inktank_t500w",
        displayName = "Brother InkTank DCP-T500W / T300 / T700W / T510W",
        shortDescription = "DCP-T300 / DCP-T500W / DCP-T700W / MFC-T800W / DCP-T310 / DCP-T510W / DCP-T710W (BRJPC สี/ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = false,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.BROTHER_INKTANK_BRJPC,
        supportsColor = true,
        supportsQuietMode = false,
    ),
    BROTHER_INKTANK_T420W(
        id = "brother_inktank_t420w",
        displayName = "Brother InkTank DCP-T420W / T520W / T720DW / T220",
        shortDescription = "DCP-T220 / T230 / T420W / T430W / T520W / T530DW / T720DW / T820DW (PWG Raster สี/ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = false,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.BROTHER_INKTANK_PWG,
        supportsColor = true,
        supportsQuietMode = false,
    ),
    CANON_LBP2900_CAPT(
        id = "canon_lbp2900_capt",
        displayName = "Canon Laser Shot LBP2900 / LBP3000 / LBP3010 / LBP6000",
        shortDescription = "LBP2900 / LBP2900B / LBP3000 / LBP3010 / LBP3100 / LBP6000 / LBP6018 (CAPT Hi-SCoA ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = true,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = false,
        protocolFamily = PrinterProtocolFamily.CANON_CAPT,
        supportsColor = false,
        supportsQuietMode = false,
    ),
    HP_INK_TANK_315(
        id = "hp_ink_tank_315",
        displayName = "HP Ink Tank 315 / 310 / 415 / 115 & Smart Tank",
        shortDescription = "HP Ink Tank 310 / 315 / 319 / 410 / 415 / 419 / 115 / Smart Tank 500 / 510 / 515 / 530 / 610 / DeskJet GT 5810 / 5820 (PCL3GUI2 สี/ขาวดำ)",
        escTSlotCount = 0,
        escTSlotOrder = "",
        escTMonoOnlyKSlot = false,
        escPSizeLen = 0,
        escPLastByte = 0x00,
        escLLen = 0,
        hasEscT = false,
        hasEscV = false,
        hasEscWFirstPage = false,
        bjlControlCommand = null,
        defaultSafeBottomMargin = true,
        protocolFamily = PrinterProtocolFamily.HP_PCL3GUI2,
        supportsColor = true,
        supportsQuietMode = false,
        defaultReverseOrder = false,
    );

    fun escTHeaderBytes(mode: PrintMode): ByteArray {
        val isHighColor600 = mode == PrintMode.STANDARD_600_COLOR ||
            (mode == PrintMode.STANDARD_600_MONO && !escTMonoOnlyKSlot)
        return byteArrayOf(0x80.toByte(), if (isHighColor600) 0x80.toByte() else 0x00, 0x01)
    }

    /**
     * Returns (bitsPerPixel, inkLevels) for a given logical ink channel ('C', 'M', 'Y', 'K')
     * inside ESC (t slot table.
     */
    fun escTSlotSpec(ink: Char, mode: PrintMode): Pair<Int, Int> {
        if (!mode.isColor && escTMonoOnlyKSlot) {
            return if (ink == 'K') 1 to 2 else 0 to 0
        }
        return if (mode.dpi >= 600) {
            when (ink) {
                'C', 'M' -> 2 to 3
                'Y', 'K' -> 1 to 2
                else -> 0 to 0
            }
        } else {
            1 to 2
        }
    }

    /**
     * Raster channel order for ESC (L and ESC (F blocks: always "CMYK" for color, "K" for mono.
     */
    fun rasterChannelOrder(mode: PrintMode): String = if (mode.isColor) "CMYK" else "K"

    fun rasterChannelBits(mode: PrintMode): IntArray {
        if (!mode.isColor) return intArrayOf(1)
        return if (mode.dpi >= 600) {
            intArrayOf(2, 2, 1, 1) // C=2, M=2, Y=1, K=1
        } else {
            intArrayOf(1, 1, 1, 1)
        }
    }

    companion object {
        fun fromId(id: String?): CanonModelProfile? = entries.firstOrNull { it.id == id }
    }
}

data class DetectedPrinterInfo(
    val vendorId: Int,
    val productId: Int,
    val rawDeviceId: String,
    val manufacturer: String,
    val modelName: String,
    val commands: List<String>,
    val serial: String,
    val profile: CanonModelProfile,
    val matchedBy: String,
    val isNewerNcceModel: Boolean,
    val supportsBjraster3: Boolean,
    val supportsZjStream: Boolean = false,
    val supportsEscpr: Boolean = false,
    val supportsBrLaser: Boolean = false,
    val supportsQpdl: Boolean = false,
    val supportsPcl5e: Boolean = false,
    val supportsCanonIvecPwg: Boolean = false,
    val supportsBrotherInkjet: Boolean = false,
    val supportsCanonCapt: Boolean = false,
    val supportsHpPcl3Gui2: Boolean = false,
    val isUnsupportedUfriiModel: Boolean = false,
)

object CanonModelDetector {
    const val CANON_VENDOR_ID = 0x04A9
    const val HP_VENDOR_ID = 0x03F0
    const val EPSON_VENDOR_ID = 0x04B8
    const val FUJI_XEROX_VENDOR_ID = 0x0550
    const val BROTHER_VENDOR_ID = 0x04F9
    const val SAMSUNG_VENDOR_ID = 0x04E8
    const val KYOCERA_VENDOR_ID = 0x0482
    const val RICOH_VENDOR_ID = 0x05CA

    val CANON_IVEC_NCCE_PIDS = setOf(0x18A2, 0x18A3, 0x18B7, 0x18B8, 0x18BD, 0x18BF, 0x18C1, 0x18C3, 0x18F3, 0x18F4, 0x18F5)
    val CANON_CAPT_PIDS = setOf(0x2676, 0x266A, 0x26DA, 0x26DB, 0x271A)
    val CANON_UFRII_UNSUPPORTED_PIDS = setOf(0x2771, 0x2796, 0x27C0)
    val BROTHER_INKTANK_BRJPC_PIDS = setOf(0x0393, 0x0394, 0x0395, 0x0396, 0x040E, 0x040F, 0x0410, 0x0411, 0x0412, 0x0413)
    val BROTHER_INKTANK_PWG_PIDS = setOf(
        0x0465, 0x0466, 0x0467, 0x0468, 0x0469, 0x046A, 0x046B, 0x046C, 0x046D,
        0x04D3, 0x04D4, 0x04D5, 0x04D6, 0x04D7, 0x04D8,
    )
    val HP_PCL3GUI2_INKTANK_PIDS = setOf(0x1053, 0x1353, 0x1453, 0x1954, 0x1B54, 0x2A54, 0x2B54, 0xED11, 0xEE11)
    val HP_ZJSTREAM_PRO_PIDS = setOf(0x942A, 0x952A, 0x002A, 0x032A, 0x2B17, 0x022A)
    val HP_QPDL_107_PIDS = setOf(0xE82A, 0xE92A, 0xEA2A, 0xEB2A, 0xEC2A, 0xF22A)
    val HP_PCL5E_PIDS = setOf(0x1D17, 0x2C17, 0x5C17)
    val SAMSUNG_QPDL_PIDS = setOf(0x326C, 0x327E, 0x3292, 0x3297, 0x3301, 0x330C, 0x330F, 0x3321, 0x344F, 0x3469)
    val BROTHER_LASER_PIDS = setOf(
        0x0033, 0x003F, 0x0041, 0x0042, 0x0054, 0x0055,
        0x0061, 0x0062, 0x0063, 0x0064, 0x0065, 0x006A, 0x006B,
        0x0093, 0x0096, 0x02D0, 0x0320, 0x0321, 0x0322, 0x0324,
        0x0326, 0x0328, 0x0330, 0x0331, 0x035B, 0x0373, 0x0376, 0x03BC,
    )
    val KYOCERA_PCL5E_PIDS = setOf(0x000E, 0x0015, 0x0408, 0x069B)
    val EPSON_ECOTANK_PIDS = setOf(0x0873, 0x08D1, 0x1142, 0x1143, 0x1186, 0x1188, 0x1189, 0x118A, 0x118B, 0x11B9, 0x11C8)

    fun parseIeee1284(deviceId: String): Map<String, String> {
        if (deviceId.isBlank()) return emptyMap()
        val map = linkedMapOf<String, String>()
        for (part in deviceId.split(';')) {
            val idx = part.indexOf(':')
            if (idx > 0) {
                val k = part.substring(0, idx).trim().uppercase()
                val v = part.substring(idx + 1).trim()
                if (k.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

    fun detect(
        vendorId: Int,
        productId: Int,
        deviceId: String,
        fallbackProductName: String = "",
    ): DetectedPrinterInfo {
        val fields = parseIeee1284(deviceId)
        val mfg = fields["MFG"].orEmpty()
        val mdl = fields["MDL"].orEmpty().ifBlank { fields["DES"].orEmpty() }.ifBlank { fallbackProductName }
        val cmdRaw = fields["CMD"].orEmpty()
        val cmds = cmdRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val cid = fields["CID"].orEmpty()
        val sern = fields["SERN"].orEmpty()

        val hasNcce = cmds.any { it.equals("NCCe", ignoreCase = true) }
        val hasIvec = cmds.any { it.equals("IVEC", ignoreCase = true) }
        val hasZjs = cmds.any { it.equals("ZJS", ignoreCase = true) }
        val hasEscpr = cmds.any {
            it.startsWith("ESCPR", ignoreCase = true) ||
                it.equals("ESCPL2", ignoreCase = true)
        }
        val hasExplicitBjr3 = cmds.any {
            it.equals("BJRaster3", ignoreCase = true) ||
                it.equals("BJL", ignoreCase = true)
        }
        val hasBjr3 = cmds.isEmpty() || hasExplicitBjr3
        val hasCapt = cmds.any { it.equals("CAPT", ignoreCase = true) }
        val hasUfrii = cmds.any {
            it.equals("LIPSLX", ignoreCase = true) ||
                it.equals("UFRII", ignoreCase = true) ||
                it.equals("UFR2", ignoreCase = true) ||
                it.equals("CPCA", ignoreCase = true)
        } || cid.contains("UFRII", ignoreCase = true)
        val hasPwgRasterCmd = cmds.any {
            it.equals("PWGRASTER", ignoreCase = true) ||
                it.equals("URF", ignoreCase = true)
        }
        val hasHbp = cmds.any {
            it.equals("HBP", ignoreCase = true) ||
                it.equals("XL2HB", ignoreCase = true)
        } || cid.contains("HBP", ignoreCase = true) || cid.contains("XL2HB", ignoreCase = true)
        val hasQpdl = cmds.any {
            it.equals("QPDL", ignoreCase = true) ||
                it.equals("SPL", ignoreCase = true)
        } || cid.contains("QPDL", ignoreCase = true) || cid.contains("SPL", ignoreCase = true)
        val hasPcl3Gui = cmds.any {
            val c = it.replace(" ", "")
            c.equals("PCL3GUI", ignoreCase = true) ||
                c.equals("PCL3GUI2", ignoreCase = true) ||
                c.equals("DW-PCL", ignoreCase = true)
        } || cid.contains("PCL3GUI", ignoreCase = true)
        val hasPcl5e = cmds.any {
            val c = it.replace(" ", "")
            c.equals("PCL5", ignoreCase = true) ||
                c.equals("PCL5E", ignoreCase = true) ||
                c.equals("PCL", ignoreCase = true) ||
                c.equals("PCLXL", ignoreCase = true)
        } || cid.contains("PCL5", ignoreCase = true) || cid.contains("PCLXL", ignoreCase = true)

        val isCanonVendor = vendorId == CANON_VENDOR_ID ||
            mfg.contains("CANON", ignoreCase = true)
        val isHpVendor = vendorId == HP_VENDOR_ID ||
            mfg.contains("HP", ignoreCase = true) ||
            mfg.contains("Hewlett", ignoreCase = true)
        val isEpsonVendor = vendorId == EPSON_VENDOR_ID ||
            mfg.contains("EPSON", ignoreCase = true)
        val isFujiXeroxVendor = vendorId == FUJI_XEROX_VENDOR_ID ||
            mfg.contains("FUJI XEROX", ignoreCase = true) ||
            mfg.contains("FUJIXEROX", ignoreCase = true) ||
            mfg.contains("FUJIFILM", ignoreCase = true) ||
            Regex("""\bFX\b""", RegexOption.IGNORE_CASE).containsMatchIn(mfg)
        val isBrotherVendor = vendorId == BROTHER_VENDOR_ID ||
            mfg.contains("BROTHER", ignoreCase = true)
        val isSamsungVendor = vendorId == SAMSUNG_VENDOR_ID ||
            mfg.contains("SAMSUNG", ignoreCase = true)
        val isKyoceraVendor = vendorId == KYOCERA_VENDOR_ID ||
            mfg.contains("KYOCERA", ignoreCase = true)
        val isRicohVendor = vendorId == RICOH_VENDOR_ID ||
            mfg.contains("RICOH", ignoreCase = true)

        val isBrotherInkTank = Regex("""DCP-T|MFC-T|MFC-J|DCP-J""", RegexOption.IGNORE_CASE).containsMatchIn(mdl)
        val isUnsupportedUfriiModel = ((isCanonVendor || vendorId == 0) && productId in CANON_UFRII_UNSUPPORTED_PIDS) ||
            Regex("""\bLBP[-\s]?(?:6020|6030[A-Z]*|6230[A-Z]*)\b""", RegexOption.IGNORE_CASE).containsMatchIn(mdl) ||
            (isCanonVendor && hasUfrii)

        val (profile, source) = matchByPid(vendorId, productId)
            ?.takeUnless { it == CanonModelProfile.BROTHER_LASER && isBrotherInkTank }
            ?.let { it to "USB PID 0x${productId.toString(16).uppercase()}" }
            ?: matchByModel(
                mdl = mdl,
                isHpVendor = isHpVendor,
                isEpsonVendor = isEpsonVendor,
                isFujiXeroxVendor = isFujiXeroxVendor,
                isRicohVendor = isRicohVendor,
                isBrotherInkTank = isBrotherInkTank,
                isUnsupportedUfriiModel = isUnsupportedUfriiModel,
            )?.let { it to "Device ID ($mdl)" }
            ?: when {
                hasZjs && isHpVendor -> CanonModelProfile.HP_LASERJET_PRO_M12A to "Device ID (CMD:ZJS)"
                hasQpdl && !isCanonVendor && !isEpsonVendor ->
                    CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL to "Device ID (CMD:QPDL/SPL)"
                hasHbp && isFujiXeroxVendor ->
                    CanonModelProfile.FUJI_XEROX_P115B to "Device ID (CMD:HBP)"
                isBrotherVendor && isBrotherInkTank && (cid.contains("Generic Jpeg", ignoreCase = true) || (!hasPwgRasterCmd && hasHbp)) ->
                    CanonModelProfile.BROTHER_INKTANK_T500W to "Device ID (Brother InkTank BRJPC)"
                isBrotherVendor && isBrotherInkTank && (hasPwgRasterCmd || (!cid.contains("Generic Jpeg", ignoreCase = true) && !hasHbp)) ->
                    CanonModelProfile.BROTHER_INKTANK_T420W to "Device ID (Brother InkTank PWG)"
                hasHbp && !isBrotherInkTank && (isBrotherVendor || (!isCanonVendor && !isEpsonVendor && !isHpVendor)) ->
                    CanonModelProfile.BROTHER_LASER to "Device ID (CMD:HBP)"
                isHpVendor && hasPcl3Gui ->
                    CanonModelProfile.HP_INK_TANK_315 to "Device ID (CMD:PCL3GUI)"
                hasPcl5e && !hasPcl3Gui && !isBrotherInkTank && !isCanonVendor && !isEpsonVendor ->
                    CanonModelProfile.PCL5E_LASER to "Device ID (CMD:PCL5e)"
                hasEscpr && isEpsonVendor -> CanonModelProfile.EPSON_ECOTANK_L3210 to "Device ID (CMD:ESCPR)"
                isEpsonVendor -> CanonModelProfile.EPSON_ECOTANK_L3210 to "USB VID 0x04B8 (Epson ESC/P-R)"
                isCanonVendor && hasCapt && !isUnsupportedUfriiModel ->
                    CanonModelProfile.CANON_LBP2900_CAPT to "Device ID (CMD:CAPT)"
                isCanonVendor && hasNcce && hasIvec && !hasExplicitBjr3 && !isUnsupportedUfriiModel ->
                    CanonModelProfile.CANON_PIXMA_G3020_NCCE to "Device ID (CMD:NCCe,IVEC)"
                else -> null
            }
            ?: (CanonModelProfile.G2000_G2010 to "ค่าเริ่มต้น (Canon G2000/G2010)")

        val isCanonProtocol = profile.protocolFamily == PrinterProtocolFamily.CANON_BJRASTER3
        val isCanonIvecPwgProtocol = profile.protocolFamily == PrinterProtocolFamily.CANON_IVEC_PWG
        val isHpProtocol = profile.protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2
        val isHpPcl3Gui2Protocol = profile.protocolFamily == PrinterProtocolFamily.HP_PCL3GUI2
        val isEpsonProtocol = profile.protocolFamily == PrinterProtocolFamily.EPSON_ESCPR
        val isBrLaserProtocol = profile.protocolFamily == PrinterProtocolFamily.BROTHER_BRLASER
        val isBrotherInkjetProtocol = profile.protocolFamily == PrinterProtocolFamily.BROTHER_INKTANK_PWG ||
            profile.protocolFamily == PrinterProtocolFamily.BROTHER_INKTANK_BRJPC
        val isQpdlProtocol = profile.protocolFamily == PrinterProtocolFamily.SAMSUNG_QPDL
        val isPcl5eProtocol = profile.protocolFamily == PrinterProtocolFamily.GENERIC_PCL5E
        val isCaptProtocol = profile.protocolFamily == PrinterProtocolFamily.CANON_CAPT

        return DetectedPrinterInfo(
            vendorId = vendorId,
            productId = productId,
            rawDeviceId = deviceId,
            manufacturer = mfg.ifBlank {
                when {
                    isFujiXeroxVendor || profile == CanonModelProfile.FUJI_XEROX_P115B -> "Fuji Xerox"
                    isBrotherVendor ||
                        profile == CanonModelProfile.BROTHER_LASER ||
                        profile == CanonModelProfile.BROTHER_INKTANK_T500W ||
                        profile == CanonModelProfile.BROTHER_INKTANK_T420W -> "Brother"
                    isSamsungVendor -> "Samsung"
                    isKyoceraVendor -> "Kyocera"
                    isRicohVendor -> "Ricoh"
                    isHpVendor || isHpProtocol || isHpPcl3Gui2Protocol -> "HP"
                    isEpsonVendor || isEpsonProtocol -> "Epson"
                    isQpdlProtocol -> "HP / Samsung"
                    isPcl5eProtocol -> "PCL 5e Laser"
                    else -> "Canon"
                }
            },
            modelName = mdl.ifBlank { profile.displayName },
            commands = cmds,
            serial = sern,
            profile = profile,
            matchedBy = source,
            isNewerNcceModel = (isCanonProtocol || isCanonIvecPwgProtocol) && hasNcce,
            supportsBjraster3 = isCanonProtocol && hasBjr3,
            supportsZjStream = isHpProtocol || hasZjs,
            supportsEscpr = isEpsonProtocol || hasEscpr,
            supportsBrLaser = isBrLaserProtocol || (hasHbp && !isBrotherInkTank),
            supportsQpdl = isQpdlProtocol || hasQpdl,
            supportsPcl5e = isPcl5eProtocol || (hasPcl5e && !hasPcl3Gui && !isBrotherInkTank),
            supportsCanonIvecPwg = isCanonIvecPwgProtocol,
            supportsBrotherInkjet = isBrotherInkjetProtocol,
            supportsCanonCapt = isCaptProtocol || (hasCapt && !isUnsupportedUfriiModel),
            supportsHpPcl3Gui2 = isHpPcl3Gui2Protocol || (isHpVendor && hasPcl3Gui),
            isUnsupportedUfriiModel = isUnsupportedUfriiModel,
        )
    }

    fun resolveCaptVariant(productId: Int, modelName: String): CanonCaptModelVariant {
        val m = modelName.uppercase()
        return when {
            productId == 0x271A || Regex("""\bLBP[-\s]?(?:6000|6018)\b""").containsMatchIn(m) ->
                CanonCaptModelVariant.LBP6000
            productId == 0x266A || Regex("""\bLBP[-\s]?3000\b""").containsMatchIn(m) ->
                CanonCaptModelVariant.LBP3000
            productId in setOf(0x26DA, 0x26DB) ||
                Regex("""\bLBP[-\s]?(?:3010|3018|3050|3100|3108|3150)\b""").containsMatchIn(m) ->
                CanonCaptModelVariant.LBP3010
            else -> CanonCaptModelVariant.LBP2900
        }
    }

    private fun matchByPid(vendorId: Int, pid: Int): CanonModelProfile? = when {
        vendorId == HP_VENDOR_ID -> when (pid) {
            in HP_PCL3GUI2_INKTANK_PIDS -> CanonModelProfile.HP_INK_TANK_315
            in HP_ZJSTREAM_PRO_PIDS -> CanonModelProfile.HP_LASERJET_PRO_M12A
            in HP_QPDL_107_PIDS -> CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL
            in HP_PCL5E_PIDS -> CanonModelProfile.PCL5E_LASER
            else -> null
        }
        vendorId == SAMSUNG_VENDOR_ID -> when (pid) {
            in SAMSUNG_QPDL_PIDS -> CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL
            else -> null
        }
        vendorId == BROTHER_VENDOR_ID -> when (pid) {
            in BROTHER_INKTANK_BRJPC_PIDS -> CanonModelProfile.BROTHER_INKTANK_T500W
            in BROTHER_INKTANK_PWG_PIDS -> CanonModelProfile.BROTHER_INKTANK_T420W
            in BROTHER_LASER_PIDS -> CanonModelProfile.BROTHER_LASER
            else -> null
        }
        vendorId == KYOCERA_VENDOR_ID -> when (pid) {
            in KYOCERA_PCL5E_PIDS -> CanonModelProfile.PCL5E_LASER
            else -> null
        }
        vendorId == EPSON_VENDOR_ID -> when (pid) {
            in EPSON_ECOTANK_PIDS -> CanonModelProfile.EPSON_ECOTANK_L3210
            else -> null
        }
        vendorId == CANON_VENDOR_ID || vendorId == 0 -> when (pid) {
            0x1746 -> CanonModelProfile.MP287 // PIXMA MP280 / MP287
            0x1794, 0x1795, 0x1796, 0x181D, 0x1839, 0x183A, 0x183B, 0x183D ->
                CanonModelProfile.G2000_G2010 // G3000, G2000, G1000, G4000, G1010, G2010, G3010, G4010
            0x1741, 0x173A, 0x1747, 0x173E, 0x1748 -> CanonModelProfile.IP2700 // iP2700, MP250, MP270, MP490, MP495
            0x175F -> CanonModelProfile.MP230 // MP230 / MP237
            0x176C, 0x176D, 0x177C -> CanonModelProfile.MG2400 // MG2400, MG2500, P200
            0x180B, 0x180C -> CanonModelProfile.MG2900 // MG3000, E470
            0x1827, 0x1828 -> CanonModelProfile.E3100 // TS3100, E3100
            in CANON_IVEC_NCCE_PIDS -> CanonModelProfile.CANON_PIXMA_G3020_NCCE
            in CANON_CAPT_PIDS -> CanonModelProfile.CANON_LBP2900_CAPT
            else -> null
        }
        else -> null
    }

    private fun matchByModel(
        mdl: String,
        isHpVendor: Boolean = false,
        isEpsonVendor: Boolean = false,
        isFujiXeroxVendor: Boolean = false,
        isRicohVendor: Boolean = false,
        isBrotherInkTank: Boolean = false,
        isUnsupportedUfriiModel: Boolean = false,
    ): CanonModelProfile? {
        val m = mdl.uppercase()
        if (m.isBlank()) return null

        // HP Ink Tank / Smart Tank / DeskJet GT (PCL3GUI2) BEFORE laser checks
        if (Regex("""\b(?:INK\s*TANK(?:\s*WIRELESS)?\s*(?:11\d|31\d|41\d)|SMART\s*TANK(?:\s*(?:PLUS|WIRELESS))?\s*(?:35\d|45\d|50\d|51\d|53\d|55\d|57\d|61\d)|DESKJET\s*GT\s*58[12]\d)\b""").containsMatchIn(m) ||
            (isHpVendor && Regex("""\b(?:INK\s*TANK|SMART\s*TANK)\b""").containsMatchIn(m))
        ) {
            return CanonModelProfile.HP_INK_TANK_315
        }

        // Keep HP ZjStream FIRST before HP 107a / PCL 5e
        if (Regex("""LASERJET.*(?:M12[AW]?|P1102W?|P1566|P1606DN)""").containsMatchIn(m) ||
            (isHpVendor && Regex("""\b(?:M12[AW]?|P1102W?|P1566|P1606DN)\b""").containsMatchIn(m))
        ) {
            return CanonModelProfile.HP_LASERJET_PRO_M12A
        }

        val isFxModelHint = isFujiXeroxVendor ||
            m.contains("DOCUPRINT") ||
            Regex("""\bFX\b""").containsMatchIn(m)
        if (isFxModelHint && Regex("""\b(?:P115|M115|P118|M118|P225|M225|P265|M265)""").containsMatchIn(m)) {
            return CanonModelProfile.FUJI_XEROX_P115B
        }
        if (isFxModelHint && Regex("""\b(?:P255|P355|M355|P455)""").containsMatchIn(m)) {
            return CanonModelProfile.PCL5E_LASER
        }

        if (Regex("""\b(?:DCP-T(?:300|310|500W?|510W?|700W?|710W?)|MFC-T(?:800W?|810W?|910(?:DW|W)?))\b""").containsMatchIn(m)) {
            return CanonModelProfile.BROTHER_INKTANK_T500W
        }

        if (Regex("""\b(?:DCP-T(?:220|225|230|420W?|425W?|426W?|430W?|520W?|525W?|530(?:DW|W)?|720(?:DW|W)?|730(?:DW|W)?|820(?:DW|W)?|830(?:DW|W)?)|MFC-T(?:580(?:DW|W)?|920(?:DW|W)?|930(?:DW|W)?))\b""").containsMatchIn(m)) {
            return CanonModelProfile.BROTHER_INKTANK_T420W
        }

        if (!isBrotherInkTank &&
            Regex("""\b(?:HL-(?:11\d\d|12\d\d|2[12]\d\d|L23\d\d)|DCP-(?:1[56]\d\d|70\d\d|L25\d\d)|MFC-(?:1[89]\d\d|7[348]\d\d|L27\d\d))""").containsMatchIn(m)
        ) {
            return CanonModelProfile.BROTHER_LASER
        }

        if (Regex("""LASER.*(?:10[378][AW]?|MFP\s*13[1357])""").containsMatchIn(m) ||
            (isHpVendor && Regex("""\b(?:10[378][AW]|MFP\s*13[1357][A-Z]*)\b""").containsMatchIn(m)) ||
            Regex("""\b(?:ML-(?:16[467]\d|186\d|201\d|216\d|25[1248]\d)|(?:SL-)?M20[27]\d|SCX-340\d)""").containsMatchIn(m)
        ) {
            return CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL
        }

        if (Regex("""LASERJET.*(?:1022|1320|P2015|P2035|P2055|M40[24]|M42[68])""").containsMatchIn(m) ||
            (isHpVendor && Regex("""\b(?:1022|1320|P2015|P2035|P2055|M40[24]|M42[68])[A-Z]*\b""").containsMatchIn(m)) ||
            Regex("""\b(?:ECOSYS|FS-(?:10[23]0|1320))""").containsMatchIn(m) ||
            Regex("""RICOH.*SP\s*(?:230|311|325|3710)""").containsMatchIn(m) ||
            (isRicohVendor && Regex("""\bSP\s*(?:230|311|325|3710)""").containsMatchIn(m)) ||
            (!isBrotherInkTank && Regex("""\b(?:HL-L5\d{3}|HL-54\d\d)""").containsMatchIn(m))
        ) {
            return CanonModelProfile.PCL5E_LASER
        }

        if (Regex("""ECOTANK|EPSON.*(?:L(?:120|130|200|210|220|310|36[05]|38[05]|405|455|565)|L[13456]\d{3}|ET-\d{4})""").containsMatchIn(m) ||
            Regex("""\b(?:L(?:120|130|200|210|220|310|36[05]|38[05]|405|455|565)|L111\d|L12[15]\d|L31[0156]\d|L32[0156]\d|L35[56]\d|L41[56]\d|L426\d|L519\d|L529\d|ET-[1234]\d{3})\b""").containsMatchIn(m) ||
            (isEpsonVendor && Regex("""\bL\d{3,4}""").containsMatchIn(m))
        ) {
            return CanonModelProfile.EPSON_ECOTANK_L3210
        }

        return when {
            !isUnsupportedUfriiModel &&
                Regex("""\bLBP[-\s]?(?:2900B?|3000|3010|3018|3050|3100|3108|3150|6000|6018)\b""").containsMatchIn(m) ->
                CanonModelProfile.CANON_LBP2900_CAPT
            Regex("""\b(?:G[1234]0[2367]\d|G[56]\d\d|E3[346]\d\d|TS(?:[23]\d\d|3[34567]\d\d)|TR4[567]\d\d)\b""").containsMatchIn(m) ->
                CanonModelProfile.CANON_PIXMA_G3020_NCCE
            Regex("""MP28\d""").containsMatchIn(m) -> CanonModelProfile.MP287
            Regex("""\bG[1234]0[01]\d\b""").containsMatchIn(m) -> CanonModelProfile.G2000_G2010
            Regex("""IP27\d\d|MP2[57]\d|MP49\d|MX[34]\d\d""").containsMatchIn(m) -> CanonModelProfile.IP2700
            Regex("""MP23\d""").containsMatchIn(m) -> CanonModelProfile.MP230
            Regex("""MG2[45]\d\d|P20\d""").containsMatchIn(m) -> CanonModelProfile.MG2400
            Regex("""\b(?:MG29\d\d|MG30\d\d|E4[678]\d)\b""").containsMatchIn(m) -> CanonModelProfile.MG2900
            Regex("""E31\d\d|TS31\d\d""").containsMatchIn(m) -> CanonModelProfile.E3100
            else -> null
        }
    }
}
