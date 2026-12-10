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
import android.print.PageRange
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
import io.printme.app.usb.PrinterTargetIdentity
import io.printme.app.usb.UsbSessionLock
import io.printme.canonbjl.CanonCaptModelVariant
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelDetector
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintJobCalculator
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.PrinterProtocolFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class PrintMeService : PrintService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cancelFlags = ConcurrentHashMap<PrintJobId, AtomicBoolean>()
    private val discoveredTargets = ConcurrentHashMap<String, PrinterTargetIdentity>()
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
        val targetIdentity = localPrinterId?.let { discoveredTargets[it] } ?: run {
            val connected = CanonUsbTransport.listConnectedPrinters(this)
            val matchedDev = if (localPrinterId != null) {
                connected.firstOrNull { it.deviceName == localPrinterId }
            } else {
                connected.singleOrNull()
            }
            matchedDev?.let { dev ->
                val (det, _) = CanonUsbTransport.probePrinterInfo(this, dev)
                PrinterTargetIdentity(
                    vendorId = dev.vendorId,
                    productId = dev.productId,
                    serial = det.serial,
                    lastDeviceName = dev.deviceName,
                )
            }
        }

        if (targetIdentity == null) {
            printJob.fail("ไม่พบเครื่องพิมพ์ USB เป้าหมาย — กรุณาเสียบสาย USB OTG แล้วลองใหม่")
            return
        }

        val pipeFd = printJob.document.data
        if (pipeFd == null) {
            printJob.fail("ไม่พบข้อมูลเอกสารจากระบบ Android")
            return
        }

        val preflightDevice = CanonUsbTransport.resolveTargetDevice(this, targetIdentity)
        if (preflightDevice == null) {
            try {
                pipeFd.close()
            } catch (_: Exception) {
            }
            printJob.fail("ไม่พบเครื่องพิมพ์ USB เป้าหมาย — กรุณาเสียบสาย USB OTG แล้วลองใหม่")
            return
        }

        if (CanonUsbTransport.isHpSmartInstallDevice(preflightDevice)) {
            try {
                pipeFd.close()
            } catch (_: Exception) {
            }
            printJob.block("เครื่อง HP LaserJet อยู่ในโหมด Smart Install — กรุณาเปิดแอป PrintMe เพื่อสลับเป็นโหมดเครื่องพิมพ์ก่อน")
            return
        }

        if (!CanonUsbTransport.usbManager(this).hasPermission(preflightDevice)) {
            try {
                pipeFd.close()
            } catch (_: Exception) {
            }
            printJob.block("กรุณาเปิดแอป PrintMe เพื่อกดอนุญาตการเชื่อมต่อ USB ก่อน")
            return
        }

        val (preflightDetected, _) = CanonUsbTransport.probePrinterInfo(this, preflightDevice)
        if (CanonMaintenance.isUnsupportedNcceModel(preflightDetected)) {
            try {
                pipeFd.close()
            } catch (_: Exception) {
            }
            printJob.fail(
                CanonMaintenance.unsupportedModelReasonThai(preflightDetected)
                    ?: "เครื่องรุ่นนี้ (${preflightDetected.modelName}) ยังไม่รองรับในเวอร์ชันนี้",
            )
            return
        }

        val preflightDevKey = "${preflightDevice.vendorId}_${preflightDevice.productId}_${preflightDetected.serial.ifBlank { "noserial" }}"
        val preflightProfile = prefs.getProfileOverride(preflightDevKey) ?: preflightDetected.profile

        val attrs = printJob.info.attributes
        val paper = mapMediaSize(attrs.mediaSize)
        val dpiId = attrs.resolution?.id
        val want600 = dpiId != "300"
        val wantColor = attrs.colorMode != PrintAttributes.COLOR_MODE_MONOCHROME
        val hasExplicitSafeOpt = printJob.hasAdvancedOption(PrintOptionsActivity.OPT_SAFE_MARGIN)
        val explicitSafeOpt = if (hasExplicitSafeOpt) {
            printJob.getAdvancedIntOption(PrintOptionsActivity.OPT_SAFE_MARGIN) != 0
        } else {
            false
        }
        val hasExplicitReverseOpt = printJob.hasAdvancedOption(PrintOptionsActivity.OPT_REVERSE_ORDER)
        val explicitReverseOpt = if (hasExplicitReverseOpt) {
            printJob.getAdvancedIntOption(PrintOptionsActivity.OPT_REVERSE_ORDER) != 0
        } else {
            false
        }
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
            var printerName = preflightDetected.modelName.ifBlank { preflightProfile.displayName }
            try {
                wakeLock.acquire(WAKELOCK_TIMEOUT_MS)
                UsbSessionLock.withSession {
                    val device = CanonUsbTransport.resolveTargetDevice(this@PrintMeService, targetIdentity)
                    if (device == null) {
                        mainHandler.post {
                            printJob.fail("ไม่พบเครื่องพิมพ์ USB เป้าหมาย — กรุณาเสียบสาย USB OTG แล้วลองใหม่")
                        }
                        return@withSession
                    }
                    if (CanonUsbTransport.isHpSmartInstallDevice(device)) {
                        mainHandler.post {
                            printJob.block("เครื่อง HP LaserJet อยู่ในโหมด Smart Install — กรุณาเปิดแอป PrintMe เพื่อสลับเป็นโหมดเครื่องพิมพ์ก่อน")
                        }
                        return@withSession
                    }
                    if (!CanonUsbTransport.usbManager(this@PrintMeService).hasPermission(device)) {
                        mainHandler.post {
                            printJob.block("กรุณาเปิดแอป PrintMe เพื่อกดอนุญาตการเชื่อมต่อ USB ก่อน")
                        }
                        return@withSession
                    }

                    var (detected, _) = CanonUsbTransport.probePrinterInfo(this@PrintMeService, device)
                    if (CanonMaintenance.isUnsupportedNcceModel(detected)) {
                        val reason = CanonMaintenance.unsupportedModelReasonThai(detected)
                            ?: "เครื่องรุ่นนี้ (${detected.modelName}) ยังไม่รองรับในเวอร์ชันนี้"
                        mainHandler.post {
                            printJob.fail(reason)
                        }
                        return@withSession
                    }

                    var transport: CanonUsbTransport? = null
                    try {
                        val openedTransport = CanonUsbTransport.open(
                            this@PrintMeService,
                            device,
                            preflightProfile.protocolFamily,
                        )
                        transport = openedTransport

                        if (detected.rawDeviceId.isEmpty()) {
                            val rawDevId = try {
                                openedTransport.readDeviceId()
                            } catch (_: Exception) {
                                ""
                            }
                            if (rawDevId.isNotEmpty()) {
                                detected = CanonModelDetector.detect(
                                    vendorId = device.vendorId,
                                    productId = device.productId,
                                    deviceId = rawDevId,
                                    fallbackProductName = device.productName.orEmpty(),
                                )
                                UsbSessionLock.putCachedInfo(CanonUsbTransport.cacheKey(device), detected)
                            }
                        }

                        val devKey = "${device.vendorId}_${device.productId}_${detected.serial.ifBlank { targetIdentity.serial }.ifBlank { "noserial" }}"
                        val profile = prefs.getProfileOverride(devKey) ?: detected.profile
                        printerName = detected.modelName.ifBlank { profile.displayName }

                        if (CanonMaintenance.isUnsupportedNcceModel(detected)) {
                            val reason = CanonMaintenance.unsupportedModelReasonThai(detected)
                                ?: "เครื่องรุ่นนี้ ($printerName) ยังไม่รองรับในเวอร์ชันนี้"
                            mainHandler.post {
                                printJob.fail(reason)
                            }
                            return@withSession
                        }

                        val requestedPageRanges: List<IntRange> = printJob.info.pages
                            ?.map { pageRange -> pageRange.start..pageRange.end }
                            .orEmpty()
                        val safeMargin = if (hasExplicitSafeOpt) {
                            explicitSafeOpt
                        } else {
                            prefs.getSafeBottomMarginForDevice(devKey, profile.defaultSafeBottomMargin)
                        }
                        val reverseOrder = if (hasExplicitReverseOpt) {
                            explicitReverseOpt
                        } else {
                            prefs.getReverseOrderForDevice(devKey, profile.defaultReverseOrder)
                        }
                        val effectiveMode = PrintJobCalculator.resolvePrintMode(
                            isColor = wantColor && profile.supportsColor,
                            dpi = if (want600) 600 else 300,
                        )
                        val options = PrintOptions(
                            paperSize = paper,
                            printMode = effectiveMode,
                            copies = printJob.info.copies.coerceIn(1, 99),
                            safeBottomMargin = safeMargin,
                            quietMode = if (profile.supportsQuietMode) prefs.getQuietMode() else false,
                            reverseOrder = reverseOrder,
                        )

                        openedTransport.onStatus = { status ->
                            if (status.isPaperOut || status.isCoverOpen || status.isPaperJam) {
                                mainHandler.post {
                                    if (printJob.isStarted) {
                                        printJob.block(status.humanMessage)
                                    }
                                }
                            } else if (!status.isError) {
                                mainHandler.post {
                                    if (printJob.isBlocked) {
                                        printJob.start()
                                    }
                                }
                            }
                        }
                        openedTransport.startStatusReader()
                        openedTransport.prepareForPrintJob(
                            cancelled = { cancelFlag.get() },
                        )

                        val isCapt = profile.protocolFamily == PrinterProtocolFamily.CANON_CAPT
                        val out = if (isCapt) ByteArrayOutputStream(0) else openedTransport.outputStream { cancelFlag.get() }
                        pipeFd.use { fd ->
                            DocumentPrintPipeline.streamPrintServicePipePdf(
                                context = this@PrintMeService,
                                pipeFd = fd,
                                out = out,
                                profile = profile,
                                options = options,
                                requestedPageRanges = requestedPageRanges,
                                onSync = if (profile.protocolFamily == PrinterProtocolFamily.CANON_BJRASTER3 ||
                                    profile.protocolFamily == PrinterProtocolFamily.CANON_IVEC_PWG
                                ) {
                                    { stage -> openedTransport.awaitSync(stage) }
                                } else {
                                    null
                                },
                                captChannel = if (isCapt) openedTransport.createCaptChannel { cancelFlag.get() } else null,
                                captVariant = if (isCapt) {
                                    CanonModelDetector.resolveCaptVariant(device.productId, detected.modelName)
                                } else {
                                    CanonCaptModelVariant.LBP2900
                                },
                                onProgress = { cur, total, _ ->
                                    if (total > 0) lastTotalPages = total
                                    try {
                                        wakeLock.acquire(WAKELOCK_TIMEOUT_MS)
                                    } catch (_: Exception) {
                                    }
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

                        if (!cancelFlag.get()) {
                            openedTransport.awaitPrinterIdleAfterJob(
                                maxWaitMs = 45_000L,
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
                                pagesInfo = "${paper.id.uppercase()} • ${printJob.info.copies.coerceIn(1, 99)} ชุด",
                                success = false,
                            ),
                        )
                        mainHandler.post { printJob.cancel() }
                    } catch (e: Exception) {
                        if (cancelFlag.get()) {
                            transport?.cancelOnPrinter()
                            prefs.recordPrintHistory(
                                PrintHistoryRecord(
                                    timestampMs = System.currentTimeMillis(),
                                    title = jobTitle,
                                    printerName = printerName,
                                    pagesInfo = "${paper.id.uppercase()} • ${printJob.info.copies.coerceIn(1, 99)} ชุด",
                                    success = false,
                                ),
                            )
                            mainHandler.post { printJob.cancel() }
                        } else {
                            val statusHint = transport?.lastStatus?.takeIf { it.isError }?.humanMessage
                            val msg = statusHint ?: "พิมพ์ไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}"
                            prefs.recordPrintHistory(
                                PrintHistoryRecord(
                                    timestampMs = System.currentTimeMillis(),
                                    title = jobTitle,
                                    printerName = printerName,
                                    pagesInfo = "${paper.id.uppercase()} • ${printJob.info.copies.coerceIn(1, 99)} ชุด",
                                    success = false,
                                ),
                            )
                            mainHandler.post { printJob.fail(msg) }
                        }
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
                removed.forEach {
                    knownDevices.remove(it.localId)
                    discoveredTargets.remove(it.localId)
                }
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
            discoveredTargets[printerId.localId] = PrinterTargetIdentity(
                vendorId = dev.vendorId,
                productId = dev.productId,
                serial = detected.serial,
                lastDeviceName = dev.deviceName,
            )
            val devKey = "${dev.vendorId}_${dev.productId}_${detected.serial.ifBlank { "noserial" }}"
            val profile = prefs.getProfileOverride(devKey) ?: detected.profile
            val isSmartInstall = CanonUsbTransport.isHpSmartInstallDevice(dev)

            val capsBuilder = PrinterCapabilitiesInfo.Builder(printerId)
                .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
                .addMediaSize(PrintAttributes.MediaSize.NA_INDEX_4X6, false)

            when {
                !profile.supportsColor -> {
                    val highResLabel = if (profile.protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2) {
                        "600 DPI (FastRes 1200)"
                    } else {
                        "600 DPI (คมชัด)"
                    }
                    capsBuilder
                        .addResolution(PrintAttributes.Resolution("300", "ประหยัดผงหมึก (EconoMode)", 300, 300), false)
                        .addResolution(PrintAttributes.Resolution("600", highResLabel, 600, 600), true)
                        .setColorModes(
                            PrintAttributes.COLOR_MODE_MONOCHROME,
                            PrintAttributes.COLOR_MODE_MONOCHROME,
                        )
                        .setMinMargins(PrintAttributes.Margins(157, 157, 157, 157))
                }
                profile.protocolFamily == PrinterProtocolFamily.EPSON_ESCPR -> {
                    capsBuilder
                        .addResolution(PrintAttributes.Resolution("300", "มาตรฐาน (360 DPI)", 360, 360), false)
                        .addResolution(PrintAttributes.Resolution("600", "ละเอียดสูง (Epson High Quality)", 360, 360), true)
                        .setColorModes(
                            PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
                            PrintAttributes.COLOR_MODE_COLOR,
                        )
                        .setMinMargins(PrintAttributes.Margins(118, 118, 118, 118))
                }
                profile.protocolFamily == PrinterProtocolFamily.HP_PCL3GUI2 -> {
                    capsBuilder
                        .addResolution(PrintAttributes.Resolution("300", "ปกติ (Normal 600 DPI)", 600, 600), false)
                        .addResolution(PrintAttributes.Resolution("600", "ละเอียดสูง (Best 600 DPI)", 600, 600), true)
                        .setColorModes(
                            PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
                            PrintAttributes.COLOR_MODE_COLOR,
                        )
                        .setMinMargins(PrintAttributes.Margins(117, 117, 117, 570))
                }
                else -> {
                    capsBuilder
                        .addResolution(PrintAttributes.Resolution("300", "300 DPI (เร็ว)", 300, 300), false)
                        .addResolution(PrintAttributes.Resolution("600", "600 DPI (คมชัด)", 600, 600), true)
                        .setColorModes(
                            PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
                            PrintAttributes.COLOR_MODE_COLOR,
                        )
                        .setMinMargins(PrintAttributes.Margins(139, 125, 139, 208))
                }
            }
            val caps = capsBuilder.build()

            val hasPerm = CanonUsbTransport.usbManager(this@PrintMeService).hasPermission(dev)
            val isNcceUnsupported = CanonMaintenance.isUnsupportedNcceModel(detected)
            val status = if (hasPerm && !isNcceUnsupported && !isSmartInstall) {
                PrinterInfo.STATUS_IDLE
            } else {
                PrinterInfo.STATUS_UNAVAILABLE
            }
            val desc = when {
                isSmartInstall -> "อยู่ในโหมด HP Smart Install (เปิดแอป PrintMe เพื่อสลับเป็นโหมดเครื่องพิมพ์)"
                isNcceUnsupported -> CanonMaintenance.unsupportedModelReasonThai(detected) ?: "รุ่นเครื่องนี้ยังไม่รองรับในเวอร์ชันนี้"
                hasPerm -> "USB • ${profile.displayName}"
                else -> "ยังไม่ได้อนุญาต USB (เปิดแอป PrintMe เพื่ออนุญาต)"
            }

            return PrinterInfo.Builder(printerId, detected.modelName, status)
                .setDescription(desc)
                .setCapabilities(caps)
                .build()
        }
    }

    companion object {
        private const val WAKELOCK_TIMEOUT_MS = 30 * 60 * 1000L
    }
}
