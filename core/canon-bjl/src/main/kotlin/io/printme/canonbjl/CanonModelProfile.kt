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
        displayName = "Canon PIXMA G2000 / G2010 (G1000/G1010)",
        shortDescription = "G1000 / G1010 / G2000 / G2010 (7-slot KCMY, 9-byte ESC(P+FF, ESC(v)",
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
        displayName = "Epson EcoTank L3210 / L3110 / L3250",
        shortDescription = "Epson EcoTank L3210 / L3200 / L3250 / L3260 / L3110 / L3150 / L1210 / L5290 (ESC/P-R สี/ขาวดำ)",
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
)

object CanonModelDetector {
    const val CANON_VENDOR_ID = 0x04A9
    const val HP_VENDOR_ID = 0x03F0
    const val EPSON_VENDOR_ID = 0x04B8
    val HP_ZJSTREAM_PRO_PIDS = setOf(0x942A, 0x952A, 0x002A, 0x032A)
    val EPSON_ECOTANK_PIDS = setOf(0x1188, 0x1189, 0x118A, 0x118B, 0x1142, 0x1143)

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
        val sern = fields["SERN"].orEmpty()

        val hasNcce = cmds.any { it.equals("NCCe", ignoreCase = true) }
        val hasZjs = cmds.any { it.equals("ZJS", ignoreCase = true) }
        val hasEscpr = cmds.any {
            it.startsWith("ESCPR", ignoreCase = true) ||
                it.equals("ESCPL2", ignoreCase = true)
        }
        val hasBjr3 = cmds.isEmpty() || cmds.any {
            it.equals("BJRaster3", ignoreCase = true) ||
                it.equals("IVEC", ignoreCase = true) ||
                it.equals("BJL", ignoreCase = true)
        }

        val isHpVendor = vendorId == HP_VENDOR_ID ||
            mfg.contains("HP", ignoreCase = true) ||
            mfg.contains("Hewlett", ignoreCase = true)
        val isEpsonVendor = vendorId == EPSON_VENDOR_ID ||
            mfg.contains("EPSON", ignoreCase = true)

        val (profile, source) = matchByPid(vendorId, productId)?.let { it to "USB PID 0x${productId.toString(16).uppercase()}" }
            ?: matchByModel(mdl, isHpVendor, isEpsonVendor)?.let { it to "Device ID ($mdl)" }
            ?: (
                if (hasZjs && isHpVendor) {
                    CanonModelProfile.HP_LASERJET_PRO_M12A to "Device ID (CMD:ZJS)"
                } else if (hasEscpr && isEpsonVendor) {
                    CanonModelProfile.EPSON_ECOTANK_L3210 to "Device ID (CMD:ESCPR)"
                } else if (isEpsonVendor) {
                    CanonModelProfile.EPSON_ECOTANK_L3210 to "USB VID 0x04B8 (Epson ESC/P-R)"
                } else {
                    null
                }
                )
            ?: (CanonModelProfile.G2000_G2010 to "ค่าเริ่มต้น (Canon G2000/G2010)")

        val isCanonProtocol = profile.protocolFamily == PrinterProtocolFamily.CANON_BJRASTER3
        val isHpProtocol = profile.protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2
        val isEpsonProtocol = profile.protocolFamily == PrinterProtocolFamily.EPSON_ESCPR

        return DetectedPrinterInfo(
            vendorId = vendorId,
            productId = productId,
            rawDeviceId = deviceId,
            manufacturer = mfg.ifBlank {
                when {
                    isHpVendor || isHpProtocol -> "HP"
                    isEpsonVendor || isEpsonProtocol -> "Epson"
                    else -> "Canon"
                }
            },
            modelName = mdl.ifBlank { profile.displayName },
            commands = cmds,
            serial = sern,
            profile = profile,
            matchedBy = source,
            isNewerNcceModel = isCanonProtocol && hasNcce,
            supportsBjraster3 = isCanonProtocol && hasBjr3,
            supportsZjStream = isHpProtocol || hasZjs,
            supportsEscpr = isEpsonProtocol || hasEscpr,
        )
    }

    private fun matchByPid(vendorId: Int, pid: Int): CanonModelProfile? = when {
        vendorId == HP_VENDOR_ID -> when (pid) {
            in HP_ZJSTREAM_PRO_PIDS -> CanonModelProfile.HP_LASERJET_PRO_M12A
            else -> null
        }
        vendorId == EPSON_VENDOR_ID -> when (pid) {
            in EPSON_ECOTANK_PIDS -> CanonModelProfile.EPSON_ECOTANK_L3210
            else -> null
        }
        vendorId == CANON_VENDOR_ID || vendorId == 0 -> when (pid) {
            0x1746 -> CanonModelProfile.MP287 // PIXMA MP280 / MP287
            0x1795, 0x183A, 0x1796, 0x1839, 0x181D -> CanonModelProfile.G2000_G2010 // G2000, G2010, G1000, G1010, G4000
            0x1741, 0x173A, 0x1747, 0x173E, 0x1748 -> CanonModelProfile.IP2700 // iP2700, MP250, MP270, MP490, MP495
            0x175F -> CanonModelProfile.MP230 // MP230 / MP237
            0x176C, 0x176D, 0x177C -> CanonModelProfile.MG2400 // MG2400, MG2500, P200
            0x1794, 0x180B, 0x180C -> CanonModelProfile.MG2900 // G3000, MG3000, E470
            0x183B -> CanonModelProfile.E3100
            else -> null
        }
        else -> null
    }

    private fun matchByModel(
        mdl: String,
        isHpVendor: Boolean = false,
        isEpsonVendor: Boolean = false,
    ): CanonModelProfile? {
        val m = mdl.uppercase()
        if (m.isBlank()) return null
        if (Regex("""LASERJET.*(?:M12[AW]?|P1102W?|P1566|P1606DN)""").containsMatchIn(m) ||
            (isHpVendor && Regex("""\b(?:M12[AW]?|P1102W?|P1566|P1606DN)\b""").containsMatchIn(m))
        ) {
            return CanonModelProfile.HP_LASERJET_PRO_M12A
        }
        if (Regex("""ECOTANK|EPSON.*(?:L[13456]\d{3}|ET-\d{4})""").containsMatchIn(m) ||
            Regex("""\b(?:L111\d|L12[15]\d|L31[0156]\d|L32[0156]\d|L35[56]\d|L41[56]\d|L426\d|L519\d|L529\d|ET-[1234]\d{3})\b""").containsMatchIn(m) ||
            (isEpsonVendor && Regex("""\bL\d{3,4}""").containsMatchIn(m))
        ) {
            return CanonModelProfile.EPSON_ECOTANK_L3210
        }
        return when {
            Regex("""MP28\d""").containsMatchIn(m) -> CanonModelProfile.MP287
            Regex("""G[124]0[01]\d|G2000|G2010|G1000|G1010""").containsMatchIn(m) -> CanonModelProfile.G2000_G2010
            Regex("""IP27\d\d|MP2[57]\d|MP49\d|MX[34]\d\d""").containsMatchIn(m) -> CanonModelProfile.IP2700
            Regex("""MP23\d""").containsMatchIn(m) -> CanonModelProfile.MP230
            Regex("""MG2[45]\d\d|P20\d""").containsMatchIn(m) -> CanonModelProfile.MG2400
            Regex("""MG29\d\d|MG30\d\d|E4[678]\d|G300\d""").containsMatchIn(m) -> CanonModelProfile.MG2900
            Regex("""E31\d\d|TS31\d\d""").containsMatchIn(m) -> CanonModelProfile.E3100
            else -> null
        }
    }
}
