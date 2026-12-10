// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import io.printme.canonbjl.CanonCaptEncoder
import io.printme.canonbjl.CanonCaptModelVariant
import io.printme.canonbjl.CanonCaptStatusParser
import io.printme.canonbjl.CanonModelDetector
import io.printme.canonbjl.CanonPrinterStatus
import io.printme.canonbjl.CaptPacketChannel
import io.printme.canonbjl.CaptPackets
import io.printme.canonbjl.DetectedPrinterInfo
import io.printme.canonbjl.EpsonRemoteCommands
import io.printme.canonbjl.EpsonStatusFeed
import io.printme.canonbjl.HpPcl3Gui2Commands
import io.printme.canonbjl.HpPjlCommands
import io.printme.canonbjl.HpPjlStatusFeed
import io.printme.canonbjl.IvecCommands
import io.printme.canonbjl.IvecStatusFeed
import io.printme.canonbjl.PrinterProtocolFamily
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock

class JobCancelledException : IOException("ผู้ใช้ยกเลิกงานพิมพ์")

object UsbSessionLock {
    val lock = ReentrantLock()

    @Volatile
    var isBusy: Boolean = false

    private val cachedInfo = ConcurrentHashMap<String, DetectedPrinterInfo>()

    internal fun getCachedInfo(key: String): DetectedPrinterInfo? = cachedInfo[key]

    internal fun putCachedInfo(key: String, info: DetectedPrinterInfo) {
        cachedInfo[key] = info
    }

    fun clearDisconnectedCache(activeKeys: Set<String>) {
        cachedInfo.keys.retainAll(activeKeys)
    }

    inline fun <T> withSession(block: () -> T): T {
        lock.lock()
        val isTopLevel = lock.holdCount == 1
        if (isTopLevel) isBusy = true
        return try {
            block()
        } finally {
            if (isTopLevel) isBusy = false
            lock.unlock()
        }
    }
}

data class UsbInterfaceReport(
    val interfaceId: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    val hasOutBulk: Boolean,
    val hasInBulk: Boolean,
)

data class PrinterTargetIdentity(
    val vendorId: Int,
    val productId: Int,
    val serial: String,
    val lastDeviceName: String,
)

data class MaintenanceExecutionResult(
    val lastStatus: CanonPrinterStatus?,
    val verifiedByPrinter: Boolean,
)

/**
 * Direct USB OTG transport for USB printer-class interfaces (Class 7, Subclass 1).
 * Supports Canon IVEC XML / BJRaster3 / PWG-over-IVEC / CAPT, Epson ESC/P-R, HP PJL / ZjStream,
 * brlaser (Fuji Xerox / Brother), Brother InkTank (BRJPC / PWG), Samsung/HP QPDL, and PCL 5e
 * protocols, plus switching HP Smart Install virtual CD-ROM devices into USB Printer Class mode.
 * Uses queued UsbRequest direct ByteBuffers instead of bulkTransfer() for page streams so
 * printer pauses never drop or corrupt partial chunks.
 */
class CanonUsbTransport private constructor(
    val device: UsbDevice,
    private val conn: UsbDeviceConnection,
    private val iface: UsbInterface,
    private val epOut: UsbEndpoint,
    private val epIn: UsbEndpoint?,
    private val usbManager: UsbManager,
    private val protocolFamily: PrinterProtocolFamily,
) : Closeable {

    private val isPjlFamily: Boolean
        get() = protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2 ||
            protocolFamily == PrinterProtocolFamily.HP_PCL3GUI2 ||
            protocolFamily == PrinterProtocolFamily.BROTHER_BRLASER ||
            protocolFamily == PrinterProtocolFamily.BROTHER_INKTANK_PWG ||
            protocolFamily == PrinterProtocolFamily.BROTHER_INKTANK_BRJPC ||
            protocolFamily == PrinterProtocolFamily.SAMSUNG_QPDL ||
            protocolFamily == PrinterProtocolFamily.GENERIC_PCL5E

    private val ivecFeed = IvecStatusFeed()
    private val hpPjlFeed = HpPjlStatusFeed(
        tonerLabel = when (protocolFamily) {
            PrinterProtocolFamily.HP_ZJSTREAM_Z2 -> "HP 79A (CF279A)"
            PrinterProtocolFamily.HP_PCL3GUI2 -> "HP GT51 / GT53 + GT52 (CMYK)"
            PrinterProtocolFamily.BROTHER_BRLASER -> "CT202137 / TN-1000 / TN-2360"
            PrinterProtocolFamily.BROTHER_INKTANK_PWG,
            PrinterProtocolFamily.BROTHER_INKTANK_BRJPC,
            -> "BT6000BK / BTD60BK + BT5000C/M/Y"
            PrinterProtocolFamily.SAMSUNG_QPDL -> "HP 107A / MLT-D101S / D111S"
            PrinterProtocolFamily.GENERIC_PCL5E -> "ผงหมึกเลเซอร์ PCL 5e"
            PrinterProtocolFamily.CANON_BJRASTER3,
            PrinterProtocolFamily.CANON_IVEC_PWG,
            PrinterProtocolFamily.EPSON_ESCPR,
            PrinterProtocolFamily.CANON_CAPT,
            -> "HP 79A (CF279A)"
        },
    )
    private val epsonFeed = EpsonStatusFeed()

    @Volatile
    var lastStatus: CanonPrinterStatus? = null
        private set

    @Volatile
    private var lastStatusAtMs: Long = 0L

    @Volatile
    private var reading = false
    private var statusThread: Thread? = null
    private var syncLatch: CountDownLatch? = null
    private var outReq: UsbRequest? = null

    var onStatus: ((CanonPrinterStatus) -> Unit)? = null

    private fun feedStatus(buf: ByteArray, length: Int): List<CanonPrinterStatus> =
        when (protocolFamily) {
            PrinterProtocolFamily.HP_ZJSTREAM_Z2,
            PrinterProtocolFamily.HP_PCL3GUI2,
            PrinterProtocolFamily.BROTHER_BRLASER,
            PrinterProtocolFamily.BROTHER_INKTANK_PWG,
            PrinterProtocolFamily.BROTHER_INKTANK_BRJPC,
            PrinterProtocolFamily.SAMSUNG_QPDL,
            PrinterProtocolFamily.GENERIC_PCL5E,
            -> hpPjlFeed.feed(buf, length)
            PrinterProtocolFamily.EPSON_ESCPR -> epsonFeed.feed(buf, length)
            PrinterProtocolFamily.CANON_BJRASTER3,
            PrinterProtocolFamily.CANON_IVEC_PWG,
            -> ivecFeed.feed(buf, length)
            PrinterProtocolFamily.CANON_CAPT -> emptyList()
        }

    fun readDeviceId(): String {
        val buf = ByteArray(1024)
        val index = (iface.id shl 8) or iface.alternateSetting
        var n = conn.controlTransfer(0xA1, 0, 0, index, buf, buf.size, 5000)
        if (n < 2 && device.configurationCount > 0) {
            val cfgId = device.getConfiguration(0).id
            n = conn.controlTransfer(0xA1, 0, cfgId, index, buf, buf.size, 5000)
        }
        if (n < 2) return ""
        var len = ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
        if (len > n || len < 2) len = n
        return String(buf, 2, len - 2, Charsets.ISO_8859_1).trim('\u0000', ' ')
    }

    fun softReset() {
        conn.controlTransfer(0x21, 2, 0, iface.id, null, 0, 5000)
    }

    fun startStatusReader() {
        if (protocolFamily == PrinterProtocolFamily.CANON_CAPT) return
        val inEp = epIn ?: return
        if (reading) return
        reading = true
        statusThread = Thread({
            val buf = ByteArray(maxOf(inEp.maxPacketSize, 4096))
            while (reading) {
                val n = try {
                    conn.bulkTransfer(inEp, buf, buf.size, 500)
                } catch (_: Exception) {
                    -1
                }
                if (n > 0) {
                    val statuses = feedStatus(buf, n)
                    for (st in statuses) {
                        lastStatus = st
                        lastStatusAtMs = System.currentTimeMillis()
                        syncLatch?.countDown()
                        onStatus?.invoke(st)
                    }
                } else {
                    if (isPjlFamily) {
                        val pending = hpPjlFeed.flushPending()
                        for (st in pending) {
                            lastStatus = st
                            lastStatusAtMs = System.currentTimeMillis()
                            syncLatch?.countDown()
                            onStatus?.invoke(st)
                        }
                    }
                    try {
                        Thread.sleep(150)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }, "printme-usb-status").apply {
            isDaemon = true
            start()
        }
    }

    fun stopStatusReader() {
        reading = false
        statusThread?.join(1500)
        statusThread = null
    }

    fun requestStatus() {
        val bytes = when (protocolFamily) {
            PrinterProtocolFamily.HP_ZJSTREAM_Z2,
            PrinterProtocolFamily.HP_PCL3GUI2,
            PrinterProtocolFamily.BROTHER_BRLASER,
            PrinterProtocolFamily.BROTHER_INKTANK_PWG,
            PrinterProtocolFamily.BROTHER_INKTANK_BRJPC,
            PrinterProtocolFamily.SAMSUNG_QPDL,
            PrinterProtocolFamily.GENERIC_PCL5E,
            -> HpPjlCommands.INFO_STATUS.toByteArray(Charsets.US_ASCII)
            PrinterProtocolFamily.EPSON_ESCPR -> EpsonRemoteCommands.STATUS_QUERY
            PrinterProtocolFamily.CANON_BJRASTER3,
            PrinterProtocolFamily.CANON_IVEC_PWG,
            -> IvecCommands.GET_STATUS.toByteArray(Charsets.US_ASCII)
            PrinterProtocolFamily.CANON_CAPT -> CaptPackets.encode(CaptPackets.CHKXSTATUS)
        }
        conn.bulkTransfer(epOut, bytes, bytes.size, 2000)
    }

    fun createCaptChannel(
        @Suppress("UNUSED_PARAMETER") expectedVariant: CanonCaptModelVariant? = null,
        cancelled: () -> Boolean,
    ): CaptPacketChannel = object : CaptPacketChannel {
        private val captOut = outputStream(cancelled)

        override fun isCancelled(): Boolean = cancelled()

        override fun send(packet: ByteArray) {
            if (cancelled()) throw JobCancelledException()
            captOut.write(packet)
            captOut.flush()
        }

        override fun sendRecv(packet: ByteArray): ByteArray {
            if (cancelled()) throw JobCancelledException()
            if (!usbManager.deviceList.containsKey(device.deviceName)) {
                throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
            }
            val outDeadline = System.currentTimeMillis() + 15_000L
            var outOff = 0
            while (outOff < packet.size) {
                if (cancelled()) throw JobCancelledException()
                if (!usbManager.deviceList.containsKey(device.deviceName)) {
                    throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
                }
                val written = try {
                    conn.bulkTransfer(epOut, packet, outOff, packet.size - outOff, 500)
                } catch (_: Exception) {
                    -1
                }
                if (written > 0) {
                    outOff += written
                } else if (System.currentTimeMillis() >= outDeadline) {
                    throw IOException("ส่งคำสั่ง Canon CAPT ผ่าน USB เกินเวลาที่กำหนด (15 วินาที)")
                }
            }

            val inEp = epIn ?: throw IOException("ไม่พบ Bulk IN Endpoint บนเครื่องพิมพ์ Canon CAPT")
            val maxPkt = maxOf(inEp.maxPacketSize, 64)
            val chunkBuf = ByteArray(maxOf(maxPkt, 4096))
            var replyBuf = ByteArray(maxOf(maxPkt, 4096))
            var totalRead = 0
            var expectingSplit = false
            var lastProgressAt = System.currentTimeMillis()
            val deadline = System.currentTimeMillis() + 15_000L

            while (System.currentTimeMillis() < deadline) {
                if (cancelled()) throw JobCancelledException()
                if (!usbManager.deviceList.containsKey(device.deviceName)) {
                    throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
                }
                val n = try {
                    conn.bulkTransfer(inEp, chunkBuf, chunkBuf.size, 500)
                } catch (_: Exception) {
                    -1
                }
                if (n > 0) {
                    if (totalRead + n > replyBuf.size) {
                        replyBuf = replyBuf.copyOf(maxOf(replyBuf.size * 2, totalRead + n).coerceAtMost(65536))
                    }
                    val copyLen = minOf(n, replyBuf.size - totalRead)
                    if (copyLen > 0) {
                        System.arraycopy(chunkBuf, 0, replyBuf, totalRead, copyLen)
                        totalRead += copyLen
                    }
                    lastProgressAt = System.currentTimeMillis()

                    if (totalRead >= 6) {
                        val expected = CaptPackets.parseExpectedReplySize(replyBuf[2], replyBuf[3], totalRead)
                        if (totalRead >= expected) {
                            break
                        }
                        if (!expectingSplit) {
                            expectingSplit = (totalRead == 6 || totalRead % 64 == 6 || totalRead % maxPkt == 0)
                        }
                        if (!expectingSplit) {
                            break
                        }
                    }
                } else if (totalRead >= 6 && System.currentTimeMillis() - lastProgressAt >= 1500L) {
                    break
                }
            }

            if (totalRead < 6) {
                throw IOException("ไม่ได้รับข้อมูลตอบกลับจากเครื่องพิมพ์ Canon CAPT ($totalRead ไบต์)")
            }

            val reply = replyBuf.copyOf(totalRead)
            val sentCmd = if (packet.size >= 2) CaptPackets.word(packet[0], packet[1]) else 0
            val replyCmd = CaptPackets.word(reply[0], reply[1])
            if (replyCmd == CaptPackets.CHKXSTATUS || replyCmd == CaptPackets.CHKSTATUS ||
                sentCmd == CaptPackets.CHKXSTATUS || sentCmd == CaptPackets.CHKSTATUS
            ) {
                val status = CanonCaptStatusParser.parseToCanonPrinterStatus(reply, sentCmd)
                lastStatus = status
                lastStatusAtMs = System.currentTimeMillis()
                onStatus?.invoke(status)
            }
            return reply
        }
    }

    fun queryStatusOnce(timeoutMs: Long = 1200L): CanonPrinterStatus? {
        if (epIn == null) return null
        if (protocolFamily == PrinterProtocolFamily.CANON_CAPT) {
            return try {
                createCaptChannel { false }.sendRecv(CaptPackets.encode(CaptPackets.CHKXSTATUS))
                lastStatus
            } catch (_: Exception) {
                lastStatus
            }
        }
        requestStatus()
        awaitSync("QuickProbe", timeoutMs)
        return lastStatus
    }

    /**
     * Waits briefly for a status/acknowledgement reply after StartJob / ModeShift / EndJob / Probe.
     * Returns immediately if the printer replies; falls through gracefully after timeout
     * on older models that do not emit intermediate replies.
     */
    fun awaitSync(stage: String, timeoutMs: Long = 1200L) {
        if (epIn == null) return
        val latch = CountDownLatch(1)
        syncLatch = latch
        if (reading) {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } else {
            val buf = ByteArray(maxOf(epIn.maxPacketSize, 4096))
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val n = conn.bulkTransfer(epIn, buf, buf.size, 350)
                if (n > 0) {
                    val parsed = feedStatus(buf, n)
                    if (parsed.isNotEmpty()) {
                        lastStatus = parsed.last()
                        lastStatusAtMs = System.currentTimeMillis()
                        parsed.forEach { onStatus?.invoke(it) }
                        break
                    }
                } else if (isPjlFamily) {
                    val pending = hpPjlFeed.flushPending()
                    if (pending.isNotEmpty()) {
                        lastStatus = pending.last()
                        lastStatusAtMs = System.currentTimeMillis()
                        pending.forEach { onStatus?.invoke(it) }
                        break
                    }
                }
            }
        }
        syncLatch = null
    }

    fun ensureListening() {
        prepareForPrintJob(cancelled = { false })
    }

    fun prepareForPrintJob(
        cancelled: () -> Boolean,
        onWaitingBusy: ((CanonPrinterStatus) -> Unit)? = null,
    ) {
        if (epIn == null) return
        if (protocolFamily == PrinterProtocolFamily.CANON_CAPT) {
            try {
                queryStatusOnce(1200L)
            } catch (_: Exception) {
            }
            return
        }
        try {
            requestStatus()
        } catch (_: Exception) {
        }
        awaitSync("PreJob", 800L)

        val deadline = System.currentTimeMillis() + 60_000L
        while (System.currentTimeMillis() < deadline) {
            if (cancelled()) throw JobCancelledException()
            if (!usbManager.deviceList.containsKey(device.deviceName)) {
                throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
            }
            val st = lastStatus
            if (st == null || !st.isBusy || st.isError) {
                return
            }
            onWaitingBusy?.invoke(st)
            try {
                Thread.sleep(1000L)
            } catch (_: InterruptedException) {
                if (cancelled()) throw JobCancelledException()
                return
            }
            if (cancelled()) throw JobCancelledException()
            if (!usbManager.deviceList.containsKey(device.deviceName)) {
                throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
            }
            try {
                requestStatus()
            } catch (_: Exception) {
            }
            awaitSync("PreJobPoll", 400L)
        }
    }

    fun awaitPrinterIdleAfterJob(
        maxWaitMs: Long = 45_000L,
        cancelled: () -> Boolean,
        onWaiting: ((CanonPrinterStatus) -> Unit)? = null,
    ) {
        if (epIn == null || protocolFamily == PrinterProtocolFamily.CANON_CAPT) return
        val isPjl = isPjlFamily
        var lastPollAtMs = System.currentTimeMillis()
        if (!isPjl) {
            try {
                requestStatus()
            } catch (_: Exception) {
            }
            awaitSync("PostJob", 1000L)
        } else {
            awaitSync("PostJob", 1200L)
        }
        if (lastStatus == null) return

        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            val st = lastStatus
            if (st == null || !st.isBusy || st.isError) {
                return
            }
            if (cancelled()) throw JobCancelledException()
            if (!usbManager.deviceList.containsKey(device.deviceName)) {
                throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
            }
            onWaiting?.invoke(st)
            try {
                Thread.sleep(1000L)
            } catch (_: InterruptedException) {
                if (cancelled()) throw JobCancelledException()
                return
            }
            if (cancelled()) throw JobCancelledException()
            if (!usbManager.deviceList.containsKey(device.deviceName)) {
                throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
            }
            val now = System.currentTimeMillis()
            if (!isPjl || now - lastPollAtMs >= 5000L) {
                lastPollAtMs = now
                try {
                    requestStatus()
                } catch (_: Exception) {
                }
                awaitSync("PostJobPoll", 400L)
            } else {
                awaitSync("PostJobPoll", 350L)
            }
        }
    }

    private fun isStatusBusy(status: CanonPrinterStatus): Boolean =
        status.isBusy ||
            status.state.equals("Busy", ignoreCase = true) ||
            status.state.equals("Processing", ignoreCase = true) ||
            status.state.equals("Cleaning", ignoreCase = true)

    fun executeMaintenancePayload(
        payload: ByteArray,
        waitSeconds: Int,
        isStatusOnly: Boolean = false,
        cancelled: () -> Boolean,
        onPayloadSent: (() -> Unit)? = null,
        onTick: (elapsedSec: Int, status: CanonPrinterStatus?) -> Unit,
    ): MaintenanceExecutionResult {
        startStatusReader()
        val initialStatusAtMs = lastStatusAtMs

        if (isStatusOnly) {
            if (protocolFamily == PrinterProtocolFamily.CANON_CAPT) {
                try {
                    queryStatusOnce(1200L)
                } catch (_: Exception) {
                }
            } else {
                requestStatus()
            }
        } else {
            val out = outputStream(cancelled)
            var offset = 0
            while (offset < payload.size) {
                if (cancelled()) throw JobCancelledException()
                val chunk = minOf(4096, payload.size - offset)
                out.write(payload, offset, chunk)
                offset += chunk
            }
            out.flush()
        }
        onPayloadSent?.invoke()

        val totalWaitMs = waitSeconds.coerceAtLeast(1) * 1000L
        val startMs = System.currentTimeMillis()
        var lastPollMs = startMs
        var lastTickSec = -1
        var lastTickStatusAtMs = initialStatusAtMs
        var sawBusy = false
        var sawFreshReply = false

        while (true) {
            if (cancelled()) throw JobCancelledException()
            if (!usbManager.deviceList.containsKey(device.deviceName)) {
                throw IOException("สาย USB เครื่องพิมพ์หลุดการเชื่อมต่อระหว่างบำรุงรักษา")
            }

            val now = System.currentTimeMillis()
            val elapsedMs = now - startMs
            val elapsedSec = (elapsedMs / 1000L).toInt()
            val status = lastStatus
            val statusTimestamp = lastStatusAtMs
            if (statusTimestamp > initialStatusAtMs) {
                sawFreshReply = true
            }

            if (elapsedSec != lastTickSec || statusTimestamp != lastTickStatusAtMs) {
                lastTickSec = elapsedSec
                lastTickStatusAtMs = statusTimestamp
                onTick(elapsedSec, status)
            }

            if (status != null) {
                val printerBusy = isStatusBusy(status)
                if (printerBusy) {
                    sawBusy = true
                }

                if (isStatusOnly && sawFreshReply && elapsedMs >= 1000L) {
                    break
                }
                if (!isStatusOnly && sawBusy && !printerBusy && elapsedMs >= 4000L) {
                    break
                }
            }

            if (elapsedMs >= totalWaitMs) {
                break
            }

            if (now - lastPollMs >= 2000L) {
                lastPollMs = now
                try {
                    if (protocolFamily == PrinterProtocolFamily.CANON_CAPT && isStatusOnly) {
                        queryStatusOnce(1200L)
                    } else {
                        requestStatus()
                    }
                } catch (_: Exception) {
                }
            }

            try {
                Thread.sleep(250L)
            } catch (_: InterruptedException) {
                if (cancelled()) throw JobCancelledException()
                break
            }
        }

        val finalStatus = lastStatus
        if (lastStatusAtMs > initialStatusAtMs) {
            sawFreshReply = true
        }
        val finalBusy = finalStatus != null && isStatusBusy(finalStatus)
        val verified = (isStatusOnly && sawFreshReply) || (!isStatusOnly && sawBusy && !finalBusy)
        return MaintenanceExecutionResult(
            lastStatus = finalStatus,
            verifiedByPrinter = verified,
        )
    }

    fun cancelOnPrinter() {
        try {
            if (protocolFamily == PrinterProtocolFamily.CANON_CAPT) {
                try {
                    val variant = CanonModelDetector.resolveCaptVariant(
                        device.productId,
                        device.productName.orEmpty(),
                    )
                    val ch = createCaptChannel { false }
                    ch.send(CaptPackets.encode(CaptPackets.GPIO, CanonCaptEncoder.gpioInitFor(variant)))
                    ch.send(CaptPackets.encode(CaptPackets.JOB_END, byteArrayOf(0x00, 0x00)))
                } catch (_: Exception) {
                }
                softReset()
                return
            }
            softReset()
            val bytes = when (protocolFamily) {
                PrinterProtocolFamily.HP_ZJSTREAM_Z2,
                PrinterProtocolFamily.BROTHER_BRLASER,
                PrinterProtocolFamily.BROTHER_INKTANK_PWG,
                PrinterProtocolFamily.BROTHER_INKTANK_BRJPC,
                PrinterProtocolFamily.SAMSUNG_QPDL,
                PrinterProtocolFamily.GENERIC_PCL5E,
                -> HpPjlCommands.END_JOB.toByteArray(Charsets.US_ASCII)
                PrinterProtocolFamily.HP_PCL3GUI2 -> HpPcl3Gui2Commands.CANCEL_FLUSH
                PrinterProtocolFamily.EPSON_ESCPR -> EpsonRemoteCommands.CANCEL_RESET
                PrinterProtocolFamily.CANON_BJRASTER3 -> IvecCommands.cancelJob().toByteArray(Charsets.US_ASCII)
                PrinterProtocolFamily.CANON_IVEC_PWG -> IvecCommands.cancelJob(jobId = "00000002").toByteArray(Charsets.US_ASCII)
                PrinterProtocolFamily.CANON_CAPT -> return
            }
            conn.bulkTransfer(epOut, bytes, bytes.size, 3000)
            Thread.sleep(1200)
            softReset()
        } catch (_: Exception) {
        }
    }

    fun outputStream(cancelled: () -> Boolean): OutputStream = object : OutputStream() {
        private val chunkSize = 16384
        private val directBuf = ByteBuffer.allocateDirect(chunkSize)

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var pos = off
            val end = off + len
            while (pos < end) {
                if (cancelled()) throw JobCancelledException()
                val count = minOf(chunkSize, end - pos)
                directBuf.clear()
                directBuf.put(b, pos, count)
                directBuf.flip()
                pos += transferBuffer(directBuf, cancelled)
            }
        }
    }

    private fun transferBuffer(buf: ByteBuffer, cancelled: () -> Boolean): Int {
        val req = outReq ?: UsbRequest().also {
            if (!it.initialize(conn, epOut)) {
                throw IOException("ไม่สามารถเตรียมช่องส่งข้อมูล USB ได้")
            }
            outReq = it
        }
        val expected = buf.remaining()
        if (!req.queue(buf)) {
            throw IOException("เครื่องพิมพ์หลุดการเชื่อมต่อระหว่างส่งข้อมูล")
        }
        var lastProgressMs = System.currentTimeMillis()
        var wasRecoverablePause = false
        var pauseRecoveryGranted = false
        while (true) {
            val completed = try {
                conn.requestWait(1000)
            } catch (_: TimeoutException) {
                null
            }
            if (completed === req) {
                val rawPos = buf.position()
                val sent = if (rawPos in 1..expected) rawPos else expected
                if (sent > 0) {
                    lastProgressMs = System.currentTimeMillis()
                }
                return sent
            }
            if (completed == null) {
                val curDev = usbManager.deviceList[device.deviceName]
                if (curDev == null || curDev.vendorId != device.vendorId || curDev.productId != device.productId) {
                    req.cancel()
                    try {
                        conn.requestWait(500)
                    } catch (_: Exception) {
                    }
                    throw IOException("สาย USB เครื่องพิมพ์ถูกถอดออก")
                }
                if (cancelled()) {
                    req.cancel()
                    try {
                        conn.requestWait(1000)
                    } catch (_: Exception) {
                    }
                    throw JobCancelledException()
                }
                val st = lastStatus
                if (st != null && st.isError && !st.isPaperOut && !st.isCoverOpen) {
                    req.cancel()
                    try {
                        conn.requestWait(500)
                    } catch (_: Exception) {
                    }
                    throw IOException(st.humanMessage)
                }
                val isRecoverablePause = st?.isPaperOut == true || st?.isCoverOpen == true
                if (isRecoverablePause) {
                    wasRecoverablePause = true
                } else if (wasRecoverablePause && !pauseRecoveryGranted) {
                    lastProgressMs = System.currentTimeMillis()
                    pauseRecoveryGranted = true
                }
                val stallLimitMs = if (isRecoverablePause) 5 * 60_000L else 90_000L
                if (System.currentTimeMillis() - lastProgressMs > stallLimitMs) {
                    req.cancel()
                    try {
                        conn.requestWait(500)
                    } catch (_: Exception) {
                    }
                    try {
                        softReset()
                    } catch (_: Exception) {
                    }
                    throw IOException(
                        st?.takeIf { it.isError }?.humanMessage
                            ?: "เครื่องพิมพ์หยุดรับข้อมูลเกินกำหนด (${stallLimitMs / 1000} วินาที)",
                    )
                }
            }
        }
    }

    override fun close() {
        stopStatusReader()
        try {
            outReq?.close()
        } catch (_: Exception) {
        }
        outReq = null
        try {
            conn.releaseInterface(iface)
        } catch (_: Exception) {
        }
        try {
            conn.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val ACTION_USB_PERMISSION = "io.printme.app.USB_PERMISSION"

        fun cacheKey(device: UsbDevice): String =
            "${device.deviceName}_${device.vendorId}_${device.productId}"

        fun clearDisconnectedCache(activeKeys: Set<String>) {
            UsbSessionLock.clearDisconnectedCache(activeKeys)
        }

        fun usbManager(context: Context): UsbManager =
            context.getSystemService(Context.USB_SERVICE) as UsbManager

        fun findPrinterInterface(device: UsbDevice): UsbInterface? {
            var best: UsbInterface? = null
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass != UsbConstants.USB_CLASS_PRINTER) continue
                if (iface.interfaceSubclass != 1) continue
                // Skip IPP-over-USB protocol 4 if a standard bulk interface (1 or 2) exists,
                // unless protocol 4 is the only printer interface available.
                if (best == null) {
                    best = iface
                } else {
                    val bestScore = interfaceScore(best.interfaceProtocol)
                    val curScore = interfaceScore(iface.interfaceProtocol)
                    if (curScore > bestScore) best = iface
                }
            }
            return best
        }

        private fun interfaceScore(protocol: Int): Int = when (protocol) {
            2 -> 3 // Bi-directional IEEE-1284.4/USB Printer (preferred)
            1 -> 2 // Uni-directional
            4 -> 1 // IPP-over-USB
            else -> 0
        }

        fun inspectInterfaces(device: UsbDevice): List<UsbInterfaceReport> =
            (0 until device.interfaceCount).map { idx ->
                val iface = device.getInterface(idx)
                var hasOut = false
                var hasIn = false
                for (eIdx in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(eIdx)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_OUT) hasOut = true
                        if (ep.direction == UsbConstants.USB_DIR_IN) hasIn = true
                    }
                }
                UsbInterfaceReport(
                    interfaceId = iface.id,
                    interfaceClass = iface.interfaceClass,
                    interfaceSubclass = iface.interfaceSubclass,
                    interfaceProtocol = iface.interfaceProtocol,
                    hasOutBulk = hasOut,
                    hasInBulk = hasIn,
                )
            }

        fun inferProtocolFamily(device: UsbDevice): PrinterProtocolFamily {
            UsbSessionLock.getCachedInfo(cacheKey(device))?.profile?.protocolFamily?.let { return it }
            return CanonModelDetector.detect(
                vendorId = device.vendorId,
                productId = device.productId,
                deviceId = "",
                fallbackProductName = device.productName.orEmpty(),
            ).profile.protocolFamily
        }

        fun findMassStorageInterface(device: UsbDevice): UsbInterface? {
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE && iface.interfaceSubclass == 6) {
                    return iface
                }
            }
            return null
        }

        fun isHpSmartInstallDevice(device: UsbDevice): Boolean =
            device.vendorId == CanonModelDetector.HP_VENDOR_ID &&
                device.productId in CanonModelDetector.HP_ZJSTREAM_PRO_PIDS &&
                findPrinterInterface(device) == null &&
                findMassStorageInterface(device) != null

        fun switchHpSmartInstallToPrinterMode(context: Context, device: UsbDevice): Boolean {
            val mgr = usbManager(context)
            if (!mgr.hasPermission(device)) return false
            val iface = findMassStorageInterface(device) ?: return false

            var outEp: UsbEndpoint? = null
            var inEp: UsbEndpoint? = null
            for (i in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(i)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
            }
            val bulkOut = outEp ?: return false

            val acquired = try {
                UsbSessionLock.lock.tryLock(500, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                return false
            }
            if (!acquired) return false

            return try {
                val conn = mgr.openDevice(device) ?: return false
                try {
                    if (!conn.claimInterface(iface, true)) return false
                    // Standard usb_modeswitch SCSI CBW for HP Smart Install virtual CD-ROM eject/switch
                    val cbw = ByteArray(31).apply {
                        this[0] = 0x55
                        this[1] = 0x53
                        this[2] = 0x42
                        this[3] = 0x43
                        this[4] = 0x12
                        this[5] = 0x34
                        this[6] = 0x56
                        this[7] = 0x78
                        this[14] = 0x06
                        this[15] = 0xD0.toByte()
                    }
                    val sent = conn.bulkTransfer(bulkOut, cbw, cbw.size, 3000)
                    if (sent == cbw.size && inEp != null) {
                        try {
                            conn.bulkTransfer(inEp, ByteArray(13), 13, 1000)
                        } catch (_: Exception) {
                        }
                    }
                    sent == cbw.size
                } finally {
                    try {
                        conn.releaseInterface(iface)
                    } catch (_: Exception) {
                    }
                    try {
                        conn.close()
                    } catch (_: Exception) {
                    }
                }
            } finally {
                UsbSessionLock.lock.unlock()
            }
        }

        fun isSupportedUsbPrinter(device: UsbDevice): Boolean =
            findPrinterInterface(device) != null || isHpSmartInstallDevice(device)

        fun listConnectedPrinters(context: Context): List<UsbDevice> =
            usbManager(context).deviceList.values
                .filter { findPrinterInterface(it) != null || isHpSmartInstallDevice(it) }
                .sortedBy { it.deviceName }

        fun requestPermission(context: Context, device: UsbDevice) {
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            val pi = PendingIntent.getBroadcast(
                context,
                device.deviceId,
                intent,
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            usbManager(context).requestPermission(device, pi)
        }

        fun open(
            context: Context,
            device: UsbDevice,
            protocolFamily: PrinterProtocolFamily = inferProtocolFamily(device),
        ): CanonUsbTransport {
            val mgr = usbManager(context)
            if (!mgr.hasPermission(device)) {
                throw IOException("ยังไม่ได้รับอนุญาตเข้าถึงอุปกรณ์ USB")
            }
            val iface = findPrinterInterface(device)
                ?: throw IOException("ไม่พบ USB Printer Class Interface (Class 7)")
            var outEp: UsbEndpoint? = null
            var inEp: UsbEndpoint? = null
            for (i in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(i)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                if (ep.direction == UsbConstants.USB_DIR_OUT && outEp == null) outEp = ep
                if (ep.direction == UsbConstants.USB_DIR_IN && inEp == null) inEp = ep
            }
            val bulkOut = outEp ?: throw IOException("ไม่พบ Bulk OUT Endpoint บนเครื่องพิมพ์")
            val conn = mgr.openDevice(device) ?: throw IOException("ไม่สามารถเปิดการเชื่อมต่อ USB ได้")
            if (!conn.claimInterface(iface, true)) {
                conn.close()
                throw IOException("ไม่สามารถ Claim USB Printer Interface ได้")
            }
            return CanonUsbTransport(device, conn, iface, bulkOut, inEp, mgr, protocolFamily)
        }

        fun probePrinterInfo(context: Context, device: UsbDevice): Pair<DetectedPrinterInfo, List<UsbInterfaceReport>> {
            val ifaces = inspectInterfaces(device)
            val mgr = usbManager(context)
            val key = cacheKey(device)
            val cached = UsbSessionLock.getCachedInfo(key)

            if (cached != null && cached.rawDeviceId.isNotEmpty()) {
                return cached to ifaces
            }

            if (UsbSessionLock.isBusy || isHpSmartInstallDevice(device)) {
                val info = cached ?: CanonModelDetector.detect(
                    vendorId = device.vendorId,
                    productId = device.productId,
                    deviceId = "",
                    fallbackProductName = device.productName.orEmpty(),
                )
                return info to ifaces
            }

            var rawDevId = ""
            if (mgr.hasPermission(device) && UsbSessionLock.lock.tryLock()) {
                try {
                    if (!UsbSessionLock.isBusy && !isHpSmartInstallDevice(device)) {
                        open(context, device).use { transport ->
                            rawDevId = transport.readDeviceId()
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    UsbSessionLock.lock.unlock()
                }
            }

            val detected = CanonModelDetector.detect(
                vendorId = device.vendorId,
                productId = device.productId,
                deviceId = rawDevId,
                fallbackProductName = device.productName.orEmpty(),
            )
            if (rawDevId.isNotEmpty()) {
                UsbSessionLock.putCachedInfo(key, detected)
            }
            return detected to ifaces
        }

        fun probeQuickStatus(
            context: Context,
            device: UsbDevice,
            protocolFamily: PrinterProtocolFamily = inferProtocolFamily(device),
            timeoutMs: Long = 1200L,
        ): CanonPrinterStatus? {
            if (!usbManager(context).hasPermission(device) ||
                UsbSessionLock.isBusy ||
                isHpSmartInstallDevice(device)
            ) {
                return null
            }
            val acquired = try {
                UsbSessionLock.lock.tryLock(250, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                return null
            }
            if (!acquired) return null
            return try {
                if (UsbSessionLock.isBusy || isHpSmartInstallDevice(device)) {
                    null
                } else {
                    open(context, device, protocolFamily).use { it.queryStatusOnce(timeoutMs) }
                }
            } catch (_: Exception) {
                null
            } finally {
                UsbSessionLock.lock.unlock()
            }
        }

        fun resolveTargetDevice(context: Context, target: PrinterTargetIdentity): UsbDevice? {
            val candidates = listConnectedPrinters(context).filter {
                it.vendorId == target.vendorId && it.productId == target.productId
            }
            if (candidates.isEmpty()) return null

            if (target.serial.isNotBlank()) {
                for (dev in candidates) {
                    val cachedSerial = UsbSessionLock.getCachedInfo(cacheKey(dev))?.serial
                    if (!cachedSerial.isNullOrBlank() && cachedSerial.equals(target.serial, ignoreCase = true)) {
                        return dev
                    }
                    val usbSerial = try {
                        dev.serialNumber
                    } catch (_: SecurityException) {
                        null
                    } catch (_: Exception) {
                        null
                    }
                    if (!usbSerial.isNullOrBlank() && usbSerial.equals(target.serial, ignoreCase = true)) {
                        return dev
                    }
                }

                val mgr = usbManager(context)
                for (dev in candidates) {
                    if (isHpSmartInstallDevice(dev)) continue
                    val key = cacheKey(dev)
                    val cached = UsbSessionLock.getCachedInfo(key)
                    if (cached != null && cached.rawDeviceId.isNotEmpty()) continue
                    if (!mgr.hasPermission(dev)) continue

                    var lockedHere = false
                    val canProbe = when {
                        UsbSessionLock.lock.isHeldByCurrentThread -> true
                        !UsbSessionLock.isBusy && UsbSessionLock.lock.tryLock() -> {
                            lockedHere = true
                            true
                        }
                        else -> false
                    }
                    if (!canProbe) continue

                    try {
                        val rawDevId = try {
                            open(context, dev).use { it.readDeviceId() }
                        } catch (_: Exception) {
                            ""
                        }
                        if (rawDevId.isNotEmpty()) {
                            val detected = CanonModelDetector.detect(
                                vendorId = dev.vendorId,
                                productId = dev.productId,
                                deviceId = rawDevId,
                                fallbackProductName = dev.productName.orEmpty(),
                            )
                            UsbSessionLock.putCachedInfo(key, detected)
                            if (detected.serial.equals(target.serial, ignoreCase = true)) {
                                return dev
                            }
                        }
                    } finally {
                        if (lockedHere) {
                            UsbSessionLock.lock.unlock()
                        }
                    }
                }
                return null
            }

            return candidates.firstOrNull { it.deviceName == target.lastDeviceName }
                ?: if (candidates.size == 1) candidates[0] else null
        }
    }
}
