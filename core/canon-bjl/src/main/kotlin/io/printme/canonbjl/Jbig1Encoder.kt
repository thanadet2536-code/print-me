// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * Pure-Kotlin streaming ITU-T T.82 (JBIG1) bi-level encoder configured identically to
 * Zenographics ZjStream `-z2 -P -L0` (single-layer `D=0, P=1, L0=128, MX=0, MY=0,
 * ORDER=0x03 (ILEAVE|SMID), OPTIONS=0x5C (LRLTWO|TPDON|TPBON|DPON)`).
 *
 * Uses O(bytesPerLine) memory (two scanlines + single-stripe byte buffer) and emits
 * compressed stripe bytes progressively via [onBytes].
 */
class Jbig1Encoder(
    val widthPx: Int,
    val heightPx: Int,
    val linesPerStripe: Int = DEFAULT_LINES_PER_STRIPE,
    private val onBytes: (ByteArray, Int, Int) -> Unit,
) {
    val bytesPerLine: Int = (widthPx + 7) ushr 3

    private val st = ByteArray(4096)
    private var a: Long = 0x10000L
    private var c: Long = 0L
    private var sc: Int = 0
    private var ct: Int = 11
    private var buffer: Int = -1

    private var stripeBuf = ByteArray(4096)
    private var stripeLen = 0

    private val prevRow = ByteArray(bytesPerLine)
    private var rowsEncoded = 0
    private var lineInStripe = 0
    private var stripeIndex = 0
    private var ltpOld = 0
    private var lastLtp = 0
    private var finished = false

    init {
        require(widthPx > 0) { "widthPx must be > 0" }
        require(heightPx > 0) { "heightPx must be > 0" }
        require(linesPerStripe > 0) { "linesPerStripe must be > 0" }
    }

    /**
     * Builds the 20-byte JBIG1 Bi-level Image Header (BIH).
     */
    fun buildBih(): ByteArray = byteArrayOf(
        0x00, // DL = 0
        0x00, // D = 0
        0x01, // P = 1
        0x00, // reserved = 0
        ((widthPx ushr 24) and 0xFF).toByte(),
        ((widthPx ushr 16) and 0xFF).toByte(),
        ((widthPx ushr 8) and 0xFF).toByte(),
        (widthPx and 0xFF).toByte(),
        ((heightPx ushr 24) and 0xFF).toByte(),
        ((heightPx ushr 16) and 0xFF).toByte(),
        ((heightPx ushr 8) and 0xFF).toByte(),
        (heightPx and 0xFF).toByte(),
        ((linesPerStripe ushr 24) and 0xFF).toByte(),
        ((linesPerStripe ushr 16) and 0xFF).toByte(),
        ((linesPerStripe ushr 8) and 0xFF).toByte(),
        (linesPerStripe and 0xFF).toByte(),
        0x00, // MX = 0 (required for HP LaserJet Pro M12a / P1102 firmware)
        0x00, // MY = 0
        ORDER_ILEAVE_SMID, // 0x03
        OPTIONS_Z2, // 0x5C (LRLTWO | TPDON | TPBON | DPON)
    )

    fun addRow(row: ByteArray) {
        if (finished || rowsEncoded >= heightPx) return
        require(row.size >= bytesPerLine) { "row buffer too small: ${row.size} < $bytesPerLine" }

        if (lineInStripe == 0) {
            stripeLen = 0
            val reset = stripeIndex == 0
            arithInit(reuseState = !reset)
            ltpOld = if (reset) 0 else lastLtp
        }

        val y = rowsEncoded
        var ltp = 1
        if (y > 0) {
            for (bi in 0 until bytesPerLine) {
                if (row[bi] != prevRow[bi]) {
                    ltp = 0
                    break
                }
            }
        } else {
            for (bi in 0 until bytesPerLine) {
                if (row[bi] != 0.toByte()) {
                    ltp = 0
                    break
                }
            }
        }

        arithEncode(TPB2CX, if (ltp == ltpOld) 1 else 0)
        ltpOld = ltp
        lastLtp = ltp

        if (ltp == 0) {
            var lineH1 = 0L
            var lineH2 = if (y > 0) (prevRow[0].toInt() and 0xFF).toLong() shl 8 else 0L
            var j = 0
            var bi = 0
            while (j < widthPx) {
                lineH1 = lineH1 or (row[bi].toInt() and 0xFF).toLong()
                if (y > 0 && bi + 1 < bytesPerLine) {
                    lineH2 = lineH2 or (prevRow[bi + 1].toInt() and 0xFF).toLong()
                }
                do {
                    lineH1 = lineH1 shl 1
                    lineH2 = lineH2 shl 1
                    val cx = (((lineH2 ushr 10) and 0x3F0L) or ((lineH1 ushr 9) and 0x00FL)).toInt()
                    val pix = ((lineH1 ushr 8) and 1L).toInt()
                    arithEncode(cx, pix)
                    j++
                } while ((j and 7) != 0 && j < widthPx)
                bi++
            }
        }

        System.arraycopy(row, 0, prevRow, 0, bytesPerLine)
        rowsEncoded++
        lineInStripe++

        if (lineInStripe == linesPerStripe || rowsEncoded == heightPx) {
            flushStripe()
        }
    }

    fun finish() {
        if (finished) return
        if (rowsEncoded < heightPx) {
            val blank = ByteArray(bytesPerLine)
            while (rowsEncoded < heightPx) {
                addRow(blank)
            }
        } else if (lineInStripe > 0) {
            flushStripe()
        }
        finished = true
    }

    private fun flushStripe() {
        arithFlush()
        while (stripeLen > 0 && stripeBuf[stripeLen - 1] == 0.toByte()) {
            stripeLen--
        }
        if (stripeLen > 0 && (stripeBuf[stripeLen - 1].toInt() and 0xFF) == MARKER_ESC) {
            writeStripeByte(MARKER_STUFF)
        }
        writeStripeByte(MARKER_ESC)
        writeStripeByte(MARKER_SDNORM)
        onBytes(stripeBuf, 0, stripeLen)
        lineInStripe = 0
        stripeIndex++
    }

    private fun writeStripeByte(b: Int) {
        if (stripeLen == stripeBuf.size) {
            stripeBuf = stripeBuf.copyOf(stripeBuf.size * 2)
        }
        stripeBuf[stripeLen++] = b.toByte()
    }

    private fun arithInit(reuseState: Boolean) {
        if (!reuseState) {
            st.fill(0)
        }
        c = 0L
        a = 0x10000L
        sc = 0
        ct = 11
        buffer = -1
    }

    private fun arithEncode(cx: Int, pix: Int) {
        val stVal = st[cx].toInt() and 0xFF
        val ss = stVal and 0x7F
        val lsz = LSZ_TAB[ss].toLong()

        if (((pix shl 7) xor stVal) and 0x80 != 0) {
            a -= lsz
            if (a >= lsz) {
                c += a
                a = lsz
            }
            st[cx] = ((stVal and 0x80) xor NLPS_TAB[ss]).toByte()
        } else {
            a -= lsz
            if ((a and 0xFFFF8000L) != 0L) {
                return
            }
            if (a < lsz) {
                c += a
                a = lsz
            }
            st[cx] = ((stVal and 0x80) or NMPS_TAB[ss]).toByte()
        }

        do {
            a = a shl 1
            c = c shl 1
            ct--
            if (ct == 0) {
                val temp = c ushr 19
                if ((temp and 0xFFFFFF00L) != 0L) {
                    if (buffer >= 0) {
                        buffer++
                        writeStripeByte(buffer)
                        if (buffer == MARKER_ESC) {
                            writeStripeByte(MARKER_STUFF)
                        }
                    }
                    while (sc > 0) {
                        writeStripeByte(0x00)
                        sc--
                    }
                    buffer = (temp and 0xFFL).toInt()
                } else if (temp == 0xFFL) {
                    sc++
                } else {
                    if (buffer >= 0) {
                        writeStripeByte(buffer)
                    }
                    while (sc > 0) {
                        writeStripeByte(0xFF)
                        writeStripeByte(MARKER_STUFF)
                        sc--
                    }
                    buffer = temp.toInt()
                }
                c = c and 0x7FFFFL
                ct = 8
            }
        } while (a < 0x8000L)
    }

    private fun arithFlush() {
        val temp = (a - 1L + c) and 0xFFFF0000L
        c = if (temp < c) temp + 0x8000L else temp
        c = c shl ct
        if ((c and 0xF8000000L) != 0L) {
            if (buffer >= 0) {
                val b = buffer + 1
                writeStripeByte(b)
                if (b == MARKER_ESC) {
                    writeStripeByte(MARKER_STUFF)
                }
            }
            if ((c and 0x7FFF800L) != 0L) {
                while (sc > 0) {
                    writeStripeByte(0x00)
                    sc--
                }
            }
        } else {
            if (buffer >= 0) {
                writeStripeByte(buffer)
            }
            while (sc > 0) {
                writeStripeByte(0xFF)
                writeStripeByte(MARKER_STUFF)
                sc--
            }
        }
        if ((c and 0x7FFF800L) != 0L) {
            val b1 = ((c ushr 19) and 0xFFL).toInt()
            writeStripeByte(b1)
            if (b1 == MARKER_ESC) {
                writeStripeByte(MARKER_STUFF)
            }
            if ((c and 0x7F800L) != 0L) {
                val b2 = ((c ushr 11) and 0xFFL).toInt()
                writeStripeByte(b2)
                if (b2 == MARKER_ESC) {
                    writeStripeByte(MARKER_STUFF)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_LINES_PER_STRIPE = 128
        const val ORDER_ILEAVE_SMID: Byte = 0x03
        const val OPTIONS_Z2: Byte = 0x5C

        private const val TPB2CX = 0x195
        private const val MARKER_STUFF = 0x00
        private const val MARKER_SDNORM = 0x02
        private const val MARKER_ESC = 0xFF

        // ITU-T T.82 Table 24 QM coder probability estimation tables
        private val LSZ_TAB = intArrayOf(
            0x5A1D, 0x2586, 0x1114, 0x080B, 0x03D8, 0x01DA, 0x00E5, 0x006F,
            0x0036, 0x001A, 0x000D, 0x0006, 0x0003, 0x0001, 0x5A7F, 0x3F25,
            0x2CF2, 0x207C, 0x17B9, 0x1182, 0x0CEF, 0x09A1, 0x072F, 0x055C,
            0x0406, 0x0303, 0x0240, 0x01B1, 0x0144, 0x00F5, 0x00B7, 0x008A,
            0x0068, 0x004E, 0x003B, 0x002C, 0x5AE1, 0x484C, 0x3A0D, 0x2EF1,
            0x261F, 0x1F33, 0x19A8, 0x1518, 0x1177, 0x0E74, 0x0BFB, 0x09F8,
            0x0861, 0x0706, 0x05CD, 0x04DE, 0x040F, 0x0363, 0x02D4, 0x025C,
            0x01F8, 0x01A4, 0x0160, 0x0125, 0x00F6, 0x00CB, 0x00AB, 0x008F,
            0x5B12, 0x4D04, 0x412C, 0x37D8, 0x2FE8, 0x293C, 0x2379, 0x1EDF,
            0x1AA9, 0x174E, 0x1424, 0x119C, 0x0F6B, 0x0D51, 0x0BB6, 0x0A40,
            0x5832, 0x4D1C, 0x438E, 0x3BDD, 0x34EE, 0x2EAE, 0x299A, 0x2516,
            0x5570, 0x4CA9, 0x44D9, 0x3E22, 0x3824, 0x32B4, 0x2E17, 0x56A8,
            0x4F46, 0x47E5, 0x41CF, 0x3C3D, 0x375E, 0x5231, 0x4C0F, 0x4639,
            0x415E, 0x5627, 0x50E7, 0x4B85, 0x5597, 0x504F, 0x5A10, 0x5522,
            0x59EB,
        )

        private val NMPS_TAB = intArrayOf(
            1, 2, 3, 4, 5, 6, 7, 8,
            9, 10, 11, 12, 13, 13, 15, 16,
            17, 18, 19, 20, 21, 22, 23, 24,
            25, 26, 27, 28, 29, 30, 31, 32,
            33, 34, 35, 9, 37, 38, 39, 40,
            41, 42, 43, 44, 45, 46, 47, 48,
            49, 50, 51, 52, 53, 54, 55, 56,
            57, 58, 59, 60, 61, 62, 63, 32,
            65, 66, 67, 68, 69, 70, 71, 72,
            73, 74, 75, 76, 77, 78, 79, 48,
            81, 82, 83, 84, 85, 86, 87, 71,
            89, 90, 91, 92, 93, 94, 86, 96,
            97, 98, 99, 100, 93, 102, 103, 104,
            99, 106, 107, 103, 109, 107, 111, 109,
            111,
        )

        private val NLPS_TAB = intArrayOf(
            129, 14, 16, 18, 20, 23, 25, 28,
            30, 33, 35, 9, 10, 12, 143, 36,
            38, 39, 40, 42, 43, 45, 46, 48,
            49, 51, 52, 54, 56, 57, 59, 60,
            62, 63, 32, 33, 165, 64, 65, 67,
            68, 69, 70, 72, 73, 74, 75, 77,
            78, 79, 48, 50, 50, 51, 52, 53,
            54, 55, 56, 57, 58, 59, 61, 61,
            193, 80, 81, 82, 83, 84, 86, 87,
            87, 72, 72, 74, 74, 75, 77, 77,
            208, 88, 89, 90, 91, 92, 93, 86,
            216, 95, 96, 97, 99, 99, 93, 223,
            101, 102, 103, 104, 99, 105, 106, 107,
            103, 233, 108, 109, 110, 111, 238, 112,
            240,
        )
    }
}
