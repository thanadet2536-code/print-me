// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.usb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.DetectedPrinterInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class ConnectedPrinterUi(
    val device: UsbDevice,
    val hasPermission: Boolean,
    val detected: DetectedPrinterInfo,
    val effectiveProfile: CanonModelProfile,
    val interfaces: List<UsbInterfaceReport>,
    val isSmartInstallMode: Boolean = false,
) {
    val deviceKey: String
        get() = "${device.vendorId}_${device.productId}_${detected.serial.ifBlank { "noserial" }}"
}

class UsbPrinterMonitor(
    private val context: Context,
    private val profileLookup: (deviceKey: String) -> CanonModelProfile?,
) {
    private val appContext = context.applicationContext
    private val _printers = MutableStateFlow<List<ConnectedPrinterUi>>(emptyList())
    val printers: StateFlow<List<ConnectedPrinterUi>> = _printers.asStateFlow()

    private val ioDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val scopeLock = Any()
    private var monitorScope: CoroutineScope = createScope()
    private val refreshSeq = AtomicLong(0L)
    private var registered = false

    private fun createScope(): CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED,
                UsbManager.ACTION_USB_DEVICE_DETACHED,
                CanonUsbTransport.ACTION_USB_PERMISSION -> {
                    requestRefresh()
                }
            }
        }
    }

    fun start() {
        synchronized(scopeLock) {
            if (!monitorScope.isActive) {
                monitorScope = createScope()
            }
            if (!registered) {
                val filter = IntentFilter().apply {
                    addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                    addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                    addAction(CanonUsbTransport.ACTION_USB_PERMISSION)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    appContext.registerReceiver(receiver, filter)
                }
                registered = true
            }
        }
        requestRefresh()
    }

    fun stop() {
        synchronized(scopeLock) {
            if (registered) {
                try {
                    appContext.unregisterReceiver(receiver)
                } catch (_: Exception) {
                }
                registered = false
            }
            monitorScope.cancel()
        }
    }

    fun requestRefresh() {
        val seq = refreshSeq.incrementAndGet()
        val scope = synchronized(scopeLock) { monitorScope }
        if (!scope.isActive) return
        scope.launch {
            val result = probeConnectedPrinters()
            if (seq == refreshSeq.get()) {
                _printers.value = result
            }
        }
    }

    suspend fun refresh() {
        val seq = refreshSeq.incrementAndGet()
        val result = withContext(ioDispatcher) {
            probeConnectedPrinters()
        }
        if (seq == refreshSeq.get()) {
            _printers.value = result
        }
    }

    fun refreshSync() {
        val seq = refreshSeq.incrementAndGet()
        val result = probeConnectedPrinters()
        if (seq == refreshSeq.get()) {
            _printers.value = result
        }
    }

    private fun probeConnectedPrinters(): List<ConnectedPrinterUi> {
        val mgr = CanonUsbTransport.usbManager(appContext)
        val devices = CanonUsbTransport.listConnectedPrinters(appContext)
        val activeCacheKeys = devices.map { CanonUsbTransport.cacheKey(it) }.toSet()
        CanonUsbTransport.clearDisconnectedCache(activeCacheKeys)
        return devices.map { dev ->
            val hasPerm = mgr.hasPermission(dev)
            val (detected, ifaces) = CanonUsbTransport.probePrinterInfo(appContext, dev)
            val key = "${dev.vendorId}_${dev.productId}_${detected.serial.ifBlank { "noserial" }}"
            val override = profileLookup(key)
            val smartInstall = CanonUsbTransport.isHpSmartInstallDevice(dev)
            ConnectedPrinterUi(
                device = dev,
                hasPermission = hasPerm,
                detected = detected,
                effectiveProfile = override ?: detected.profile,
                interfaces = ifaces,
                isSmartInstallMode = smartInstall,
            )
        }
    }
}
