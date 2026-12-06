// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.printservice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.print.PrintAttributes
import android.print.PrintJobId
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.prefs.PrintMePreferences
import io.printme.app.render.DocumentPrintPipeline
import io.printme.app.usb.CanonUsbTransport
import io.printme.app.usb.JobCancelledException
import io.printme.app.usb.UsbSessionLock
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class PrintMeService : PrintService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cancelFlags = ConcurrentHashMap<PrintJobId, AtomicBoolean>()
    private lateinit var prefs: PrintMePreferences

    override fun onCreate() {
        super.onCreate()
        prefs = PrintMePreferences(this)
    }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        return CanonUsbDiscoverySession()
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        cancelFlags[printJob.id]?.set(true)
        if (!printJob.isStarted) {
            printJob.cancel()
        }
    }

    override fun onPrintJobQueued(printJob: PrintJob) {
        val jobId = printJob.id
        val localPrinterId = printJob.info.printerId?.localId
        val device = CanonUsbTransport.listConnectedPrinters(this)
            .firstOrNull { it.deviceName == localPrinterId }
            ?: CanonUsbTransport.listConnectedPrinters(this).firstOrNull()

        if (device == null) {
            printJob.fail("ไม่พบเครื่องพิมพ์ Canon USB — กรุณาเสียบสาย USB OTG แล้วลองใหม่")
            return
        }

        if (!CanonUsbTransport.usbManager(this).hasPermission(device)) {
            printJob.block("กรุณาเปิดแอป PrintMe เพื่อกดอนุญาตการเชื่อมต่อ USB ก่อน")
            return
        }

        val pipeFd = printJob.document.data
        if (pipeFd == null) {
            printJob.fail("ไม่พบข้อมูลเอกสารจากระบบ Android")
            return
        }

        val (detected, _) = CanonUsbTransport.probePrinterInfo(this, device)
        val devKey = "${device.vendorId}_${device.productId}_${detected.serial.ifBlank { "noserial" }}"
        val profile = prefs.getProfileOverride(devKey) ?: detected.profile
        val printerName = detected.modelName.ifBlank { profile.displayName }

        val attrs = printJob.info.attributes
        val paper = mapMediaSize(attrs.mediaSize)
        val dpiId = attrs.resolution?.id
        val want600 = dpiId != "300"
        val wantColor = attrs.colorMode != PrintAttributes.COLOR_MODE_MONOCHROME
        val printMode = when {
            wantColor && want600 -> PrintMode.STANDARD_600_COLOR
            wantColor && !want600 -> PrintMode.FAST_300_COLOR
            !wantColor && want600 -> PrintMode.STANDARD_600_MONO
            else -> PrintMode.FAST_300_MONO
        }
        val safeMargin = if (printJob.hasAdvancedOption(PrintOptionsActivity.OPT_SAFE_MARGIN)) {
            printJob.getAdvancedIntOption(PrintOptionsActivity.OPT_SAFE_MARGIN) != 0
        } else {
            prefs.getSafeBottomMargin(profile.defaultSafeBottomMargin)
        }

        val options = PrintOptions(
            paperSize = paper,
            printMode = printMode,
            copies = printJob.info.copies.coerceIn(1, 99),
            safeBottomMargin = safeMargin,
            quietMode = prefs.getQuietMode(),
        )
        val jobTitle = printJob.info.label?.takeIf { it.isNotBlank() } ?: "เอกสารจากระบบ Android"

        val cancelFlag = AtomicBoolean(false)
        cancelFlags[jobId] = cancelFlag
        printJob.start()

        serviceScope.launch {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PrintMe::SystemPrintServiceWakeLock").apply {
                setReferenceCounted(false)
            }
            var lastTotalPages = 0
            try {
                wakeLock.acquire(45 * 60 * 1000L)
                UsbSessionLock.withSession {
                    var transport: CanonUsbTransport? = null
                    try {
                        val openedTransport = CanonUsbTransport.open(this@PrintMeService, device)
                        transport = openedTransport
                        openedTransport.onStatus = { status ->
                            if (status.isPaperOut || status.isCoverOpen || status.isPaperJam) {
                                mainHandler.post {
                                    if (printJob.isStarted) {
                                        printJob.block(status.humanMessage)
                                    }
                                }
                            }
                        }
                        openedTransport.startStatusReader()
                        openedTransport.ensureListening()

                        val out = openedTransport.outputStream { cancelFlag.get() }
                        pipeFd.use { fd ->
                            DocumentPrintPipeline.streamPrintServicePipePdf(
                                context = this@PrintMeService,
                                pipeFd = fd,
                                out = out,
                                profile = profile,
                                options = options,
                                onSync = { stage -> openedTransport.awaitSync(stage) },
                                onProgress = { cur, total, _ ->
                                    if (total > 0) lastTotalPages = total
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                        mainHandler.post {
                                            if (total > 0 && printJob.isStarted) {
                                                printJob.setProgress(cur.toFloat() / total.toFloat())
                                            }
                                        }
                                    }
                                },
                                cancelled = { cancelFlag.get() },
                            )
                        }

                        val pagesInfo = if (lastTotalPages > 0) {
                            "${paper.id.uppercase()} • $lastTotalPages แผ่น"
                        } else {
                            "${paper.id.uppercase()} • ${options.copies} ชุด"
                        }

                        if (cancelFlag.get()) {
                            transport.cancelOnPrinter()
                            prefs.recordPrintHistory(
                                PrintHistoryRecord(
                                    timestampMs = System.currentTimeMillis(),
                                    title = jobTitle,
                                    printerName = printerName,
                                    pagesInfo = pagesInfo,
                                    success = false,
                                ),
                            )
                            mainHandler.post { printJob.cancel() }
                        } else {
                            prefs.recordPrintHistory(
                                PrintHistoryRecord(
                                    timestampMs = System.currentTimeMillis(),
                                    title = jobTitle,
                                    printerName = printerName,
                                    pagesInfo = pagesInfo,
                                    success = true,
                                ),
                            )
                            mainHandler.post { printJob.complete() }
                        }
                    } catch (_: JobCancelledException) {
                        transport?.cancelOnPrinter()
                        prefs.recordPrintHistory(
                            PrintHistoryRecord(
                                timestampMs = System.currentTimeMillis(),
                                title = jobTitle,
                                printerName = printerName,
                                pagesInfo = "${paper.id.uppercase()} • ${options.copies} ชุด",
                                success = false,
                            ),
                        )
                        mainHandler.post { printJob.cancel() }
                    } catch (e: Exception) {
                        val statusHint = transport?.lastStatus?.takeIf { it.isError }?.humanMessage
                        val msg = statusHint ?: "พิมพ์ไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}"
                        prefs.recordPrintHistory(
                            PrintHistoryRecord(
                                timestampMs = System.currentTimeMillis(),
                                title = jobTitle,
                                printerName = printerName,
                                pagesInfo = "${paper.id.uppercase()} • ${options.copies} ชุด",
                                success = false,
                            ),
                        )
                        mainHandler.post { printJob.fail(msg) }
                    } finally {
                        try {
                            transport?.close()
                        } catch (_: Exception) {
                        }
                    }
                }
            } finally {
                cancelFlags.remove(jobId)
                try {
                    pipeFd.close()
                } catch (_: Exception) {
                }
                try {
                    if (wakeLock.isHeld) {
                        wakeLock.release()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun mapMediaSize(size: PrintAttributes.MediaSize?): PaperSize = when (size?.id) {
        PrintAttributes.MediaSize.NA_LETTER.id -> PaperSize.LETTER
        PrintAttributes.MediaSize.NA_INDEX_4X6.id -> PaperSize.PHOTO_4X6
        else -> PaperSize.A4
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private inner class CanonUsbDiscoverySession : PrinterDiscoverySession() {
        private var receiverRegistered = false
        private val knownDevices = mutableMapOf<String, UsbDevice>()

        private val usbReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refreshPrinters()
            }
        }

        override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
            if (!receiverRegistered) {
                val filter = IntentFilter().apply {
                    addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                    addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                    addAction(CanonUsbTransport.ACTION_USB_PERMISSION)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    registerReceiver(usbReceiver, filter)
                }
                receiverRegistered = true
            }
            refreshPrinters()
        }

        override fun onStopPrinterDiscovery() {
            if (receiverRegistered) {
                try {
                    unregisterReceiver(usbReceiver)
                } catch (_: Exception) {
                }
                receiverRegistered = false
            }
        }

        override fun onValidatePrinters(printerIds: MutableList<PrinterId>) {
            refreshPrinters()
        }

        override fun onStartPrinterStateTracking(printerId: PrinterId) {
            refreshPrinters()
        }

        override fun onStopPrinterStateTracking(printerId: PrinterId) {}

        override fun onDestroy() {
            onStopPrinterDiscovery()
        }

        private fun refreshPrinters() {
            val devices = CanonUsbTransport.listConnectedPrinters(this@PrintMeService)
            val newIds = devices.map { it.deviceName }.toSet()
            val removed = knownDevices.keys.filter { it !in newIds }.map { generatePrinterId(it) }
            if (removed.isNotEmpty()) {
                removePrinters(removed)
                knownDevices.keys.removeAll(removed.map { it.localId }.toSet())
            }

            val updated = mutableListOf<PrinterInfo>()
            for (dev in devices) {
                knownDevices[dev.deviceName] = dev
                updated.add(buildPrinterInfo(dev))
            }
            if (updated.isNotEmpty()) {
                addPrinters(updated)
            }
        }

        private fun buildPrinterInfo(dev: UsbDevice): PrinterInfo {
            val printerId = generatePrinterId(dev.deviceName)
            val (detected, _) = CanonUsbTransport.probePrinterInfo(this@PrintMeService, dev)
            val devKey = "${dev.vendorId}_${dev.productId}_${detected.serial.ifBlank { "noserial" }}"
            val profile = prefs.getProfileOverride(devKey) ?: detected.profile

            val caps = PrinterCapabilitiesInfo.Builder(printerId)
                .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                .addMediaSize(PrintAttributes.MediaSize.NA_INDEX_4X6, false)
                .addResolution(PrintAttributes.Resolution("300", "300 DPI (เร็ว)", 300, 300), false)
                .addResolution(PrintAttributes.Resolution("600", "600 DPI (คมชัด)", 600, 600), true)
                .setColorModes(
                    PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
                    PrintAttributes.COLOR_MODE_COLOR,
                )
                .setMinMargins(PrintAttributes.Margins(139, 125, 139, 208))
                .build()

            val hasPerm = CanonUsbTransport.usbManager(this@PrintMeService).hasPermission(dev)
            val status = if (hasPerm) PrinterInfo.STATUS_IDLE else PrinterInfo.STATUS_UNAVAILABLE
            val desc = if (hasPerm) {
                "USB • ${profile.displayName}"
            } else {
                "ยังไม่ได้อนุญาต USB (เปิดแอป PrintMe เพื่ออนุญาต)"
            }

            return PrinterInfo.Builder(printerId, detected.modelName, status)
                .setDescription(desc)
                .setCapabilities(caps)
                .build()
        }
    }
}
