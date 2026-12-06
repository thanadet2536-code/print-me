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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class ConnectedPrinterUi(
    val device: UsbDevice,
    val hasPermission: Boolean,
    val detected: DetectedPrinterInfo,
    val effectiveProfile: CanonModelProfile,
    val interfaces: List<UsbInterfaceReport>,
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

    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED,
                UsbManager.ACTION_USB_DEVICE_DETACHED,
                CanonUsbTransport.ACTION_USB_PERMISSION -> {
                    refreshSync()
                }
            }
        }
    }

    fun start() {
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
        refreshSync()
    }

    fun stop() {
        if (registered) {
            try {
                appContext.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            registered = false
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        refreshSync()
    }

    fun refreshSync() {
        val mgr = CanonUsbTransport.usbManager(appContext)
        val devices = CanonUsbTransport.listConnectedPrinters(appContext)
        val activeCacheKeys = devices.map { CanonUsbTransport.cacheKey(it) }.toSet()
        CanonUsbTransport.clearDisconnectedCache(activeCacheKeys)
        _printers.value = devices.map { dev ->
            val hasPerm = mgr.hasPermission(dev)
            val (detected, ifaces) = CanonUsbTransport.probePrinterInfo(appContext, dev)
            val key = "${dev.vendorId}_${dev.productId}_${detected.serial.ifBlank { "noserial" }}"
            val override = profileLookup(key)
            ConnectedPrinterUi(
                device = dev,
                hasPermission = hasPerm,
                detected = detected,
                effectiveProfile = override ?: detected.profile,
                interfaces = ifaces,
            )
        }
    }
}
