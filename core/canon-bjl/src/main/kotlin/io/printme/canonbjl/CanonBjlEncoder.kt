// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

import java.io.OutputStream

/**
 * Streaming Canon IVEC XML + BJRaster3 PackBits encoder.
 * Outputs byte-exact setup headers verified against Gutenprint 5.3.4 for MP287 and G2000/G2010
 * while keeping RAM usage constant via 8-line multi-raster block flushing.
 */
class CanonBjlEncoder(
    private val out: OutputStream,
    private val profile: CanonModelProfile,
    private val paperSize: PaperSize,
    private val printMode: PrintMode,
    private val onSync: ((stage: String) -> Unit)? = null,
    private val quietModeOverride: Boolean? = null,
) : PageRasterEncoder {
    override val dpi: Int = printMode.dpi
    override val printableWidthPx: Int = paperSize.printableWidthPx(dpi)
    override val printableHeightPx: Int = paperSize.printableHeightPx(dpi)

    private val channelOrder: String = profile.rasterChannelOrder(printMode)
    private val channelBits: IntArray = profile.rasterChannelBits(printMode)
    private val ditherer = CmykDitherer(printableWidthPx, channelOrder, channelBits)
    private val numChannels = ditherer.numChannels
    private val hasInk = BooleanArray(numChannels)

    private val blockCap = LINES_PER_BLOCK * (PackBits.maxCompressedSize(ditherer.lineBytes.max()) + 1)
    private val blocks = Array(numChannels) { ByteArray(blockCap) }
    private val blockLens = IntArray(numChannels)

    private var pagesStarted = 0
    private var linesInBlock = 0
    private var linesDone = 0
    private var inPage = false

    override fun startJob() {
        out.write(IvecCommands.START_JOB_V1.toByteArray(Charsets.US_ASCII))
        out.flush()
        onSync?.invoke("StartJob")
        out.write(IvecCommands.MODE_SHIFT_V1.toByteArray(Charsets.US_ASCII))
        out.flush()
        onSync?.invoke("ModeShift")
    }

    override fun beginPage() {
        val first = pagesStarted++ == 0

        val bjlCmd = if (quietModeOverride != null) {
            "SetSilent=${if (quietModeOverride) "ON" else "OFF"}"
        } else {
            profile.bjlControlCommand
        }
        if (first && bjlCmd != null) {
            out.write(BJL_CONTROL_HEADER)
            out.write("BJLSTART\nControlMode=Common\n".toByteArray(Charsets.US_ASCII))
            out.write(bjlCmd.toByteArray(Charsets.US_ASCII))
            out.write("\nBJLEND\n".toByteArray(Charsets.US_ASCII))
        }
        if (first) {
            out.write(BJL_RESET_HEADER)
        }

        emitEscCmd('b', byteArrayOf(0x01))
        emitEscCmd('q', byteArrayOf(0x01))

        val escD = ByteArray(4)
        putBe16(escD, 0, dpi)
        putBe16(escD, 2, dpi)
        emitEscCmd('d', escD)

        // ESC (t: 3 header bytes + slotCount * 3 bytes
        val escT = ByteArray(3 + profile.escTSlotCount * 3)
        val tHead = profile.escTHeaderBytes(printMode)
        System.arraycopy(tHead, 0, escT, 0, 3)
        for (slotIdx in profile.escTSlotOrder.indices) {
            val (bits, levels) = profile.escTSlotSpec(profile.escTSlotOrder[slotIdx], printMode)
            val base = 3 + slotIdx * 3
            escT[base] = bits.toByte()
            escT[base + 1] = 0x00
            escT[base + 2] = levels.toByte()
        }
        emitEscCmd('t', escT)

        emitEscCmd('c', byteArrayOf(printMode.escCColorByte, MEDIA_PLAIN, printMode.escCQualityByte))

        // ESC (p: 46-byte big-endian page geometry
        val escP = ByteArray(46)
        putBe16(escP, 0, (paperSize.areaHeightPt + 1) * 5 / 6)
        putBe16(escP, 4, (paperSize.areaWidthPt + 1) * 5 / 6)
        putBe16(escP, 12, 600)
        putBe32(escP, 14, PaperSize.BORDER_LEFT_PT * 600 / 72)
        putBe32(escP, 18, PaperSize.BORDER_TOP_PT * 600 / 72)
        putBe32(escP, 22, paperSize.areaWidthPt * 600 / 72)
        putBe32(escP, 26, paperSize.areaHeightPt * 600 / 72)
        putBe32(escP, 38, paperSize.width600)
        putBe32(escP, 42, paperSize.height600)
        emitEscCmd('p', escP)

        // ESC (P: 6 or 9 bytes
        val escPaper = byteArrayOf(
            0x00,
            paperSize.escPSizeCode.toByte(),
            0x00,
            MEDIA_PLAIN,
            0x01,
            0x00,
            0x01,
            0x00,
            profile.escPLastByte,
        )
        emitEscCmd('P', escPaper, profile.escPSizeLen)

        if (profile.hasEscT) {
            emitEscCmd('T', byteArrayOf(0x03, 0x04, 0x04))
        }

        val escL = byteArrayOf(0x34, 0x00, 0x00)
        emitEscCmd('l', escL, profile.escLLen)

        if (profile.hasEscV) {
            emitEscCmd('v', byteArrayOf(0x00))
        }
        if (first && profile.hasEscWFirstPage) {
            emitEscCmd('w', byteArrayOf(0x00))
        }

        emitEscCmd('I', byteArrayOf(0x01))
        emitEscCmd('J', byteArrayOf(LINES_PER_BLOCK.toByte()))
        emitEscCmd('L', channelOrder.toByteArray(Charsets.US_ASCII))

        linesInBlock = 0
        linesDone = 0
        inPage = true
        blockLens.fill(0)
    }

    override fun addArgbLine(argb: IntArray, offset: Int, width: Int) {
        if (!inPage || linesDone >= printableHeightPx) return
        val planes = ditherer.ditherArgbLine(argb, offset, width, linesDone, hasInk)
        for (c in 0 until numChannels) {
            var written = 0
            if (hasInk[c]) {
                written = PackBits.compress(planes[c], ditherer.lineBytes[c], blocks[c], blockLens[c])
            }
            blocks[c][blockLens[c] + written] = 0x80.toByte()
            blockLens[c] += written + 1
        }
        linesDone++
        if (++linesInBlock == LINES_PER_BLOCK) {
            flushBlock()
        }
    }

    override fun addBlankLines(count: Int) {
        var remaining = minOf(count, printableHeightPx - linesDone)
        while (remaining > 0 && inPage) {
            for (c in 0 until numChannels) {
                blocks[c][blockLens[c]++] = 0x80.toByte()
            }
            linesDone++
            remaining--
            if (++linesInBlock == LINES_PER_BLOCK) {
                flushBlock()
            }
        }
    }

    override fun endPage() {
        if (!inPage) return
        if (linesDone < printableHeightPx) {
            addBlankLines(printableHeightPx - linesDone)
        }
        if (linesInBlock > 0) {
            flushBlock()
        }
        out.write(0x0C) // Form Feed
        emitEscCmd('b', byteArrayOf(0x00))
        out.flush()
        inPage = false
    }

    override fun endJob() {
        if (inPage) {
            endPage()
        }
        out.write(byteArrayOf(0x1B, '@'.code.toByte()))
        out.write(IvecCommands.END_JOB_V1.toByteArray(Charsets.US_ASCII))
        out.flush()
        onSync?.invoke("EndJob")
    }

    private fun flushBlock() {
        while (linesInBlock < LINES_PER_BLOCK) {
            for (c in 0 until numChannels) {
                blocks[c][blockLens[c]++] = 0x80.toByte()
            }
            linesInBlock++
        }
        for (c in 0 until numChannels) {
            emitEscCmd('F', blocks[c], blockLens[c])
            blockLens[c] = 0
        }
        linesInBlock = 0
    }

    private fun emitEscCmd(cmd: Char, payload: ByteArray, length: Int = payload.size) {
        val hdr = byteArrayOf(
            0x1B,
            '('.code.toByte(),
            cmd.code.toByte(),
            (length and 0xFF).toByte(),
            ((length ushr 8) and 0xFF).toByte(),
        )
        out.write(hdr)
        if (length > 0) {
            out.write(payload, 0, length)
        }
    }

    companion object {
        const val LINES_PER_BLOCK = 8
        private const val MEDIA_PLAIN: Byte = 0x00
        private val BJL_CONTROL_HEADER = byteArrayOf(0x1B, '['.code.toByte(), 'K'.code.toByte(), 0x02, 0x00, 0x00, 0x1F)
        private val BJL_RESET_HEADER = byteArrayOf(0x1B, '['.code.toByte(), 'K'.code.toByte(), 0x02, 0x00, 0x00, 0x0F)

        private fun putBe16(dst: ByteArray, off: Int, v: Int) {
            dst[off] = ((v ushr 8) and 0xFF).toByte()
            dst[off + 1] = (v and 0xFF).toByte()
        }

        private fun putBe32(dst: ByteArray, off: Int, v: Int) {
            dst[off] = ((v ushr 24) and 0xFF).toByte()
            dst[off + 1] = ((v ushr 16) and 0xFF).toByte()
            dst[off + 2] = ((v ushr 8) and 0xFF).toByte()
            dst[off + 3] = (v and 0xFF).toByte()
        }
    }
}
