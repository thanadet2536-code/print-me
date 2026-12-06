// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDevice
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.printme.app.MainActivity
import io.printme.app.R
import io.printme.app.render.DocumentPrintPipeline
import io.printme.app.render.PrintSource
import io.printme.app.usb.CanonUsbTransport
import io.printme.app.usb.JobCancelledException
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.ScaleMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

data class ActivePrintJobState(
    val isRunning: Boolean = false,
    val title: String = "",
    val progressMessage: String = "",
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val printerStatusText: String? = null,
    val finishedMessage: String? = null,
    val errorMessage: String? = null,
)

object PrintJobStateHolder {
    private val _state = MutableStateFlow(ActivePrintJobState())
    val state: StateFlow<ActivePrintJobState> = _state.asStateFlow()

    internal fun update(transform: (ActivePrintJobState) -> ActivePrintJobState) {
        _state.value = transform(_state.value)
    }

    fun clearBanner() {
        _state.value = _state.value.copy(finishedMessage = null, errorMessage = null)
    }
}

class PrintJobForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private val cancelRequested = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelRequested.set(true)
            PrintJobStateHolder.update {
                it.copy(progressMessage = "กำลังยกเลิกงานพิมพ์...")
            }
            return START_NOT_STICKY
        }

        val deviceName = intent?.getStringExtra(EXTRA_DEVICE_NAME)
        val device = CanonUsbTransport.listConnectedPrinters(this).firstOrNull { it.deviceName == deviceName }
        if (device == null || !CanonUsbTransport.usbManager(this).hasPermission(device)) {
            PrintJobStateHolder.update {
                ActivePrintJobState(
                    isRunning = false,
                    errorMessage = "ไม่พบเครื่องพิมพ์ USB หรือยังไม่ได้รับสิทธิ์เข้าถึง USB",
                )
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val sourceType = intent?.getStringExtra(EXTRA_SOURCE_TYPE) ?: SOURCE_TEST
        val sourceUriStr = intent?.getStringExtra(EXTRA_SOURCE_URI)
        val sourceName = intent?.getStringExtra(EXTRA_SOURCE_NAME) ?: "เอกสาร"
        val source: PrintSource = when (sourceType) {
            SOURCE_PDF -> sourceUriStr?.let { PrintSource.PdfUri(Uri.parse(it), sourceName) } ?: PrintSource.TestPage
            SOURCE_IMAGE -> sourceUriStr?.let { PrintSource.ImageUri(Uri.parse(it), sourceName) } ?: PrintSource.TestPage
            else -> PrintSource.TestPage
        }

        val profile = CanonModelProfile.fromId(intent?.getStringExtra(EXTRA_PROFILE_ID))
            ?: CanonModelProfile.G2000_G2010
        val options = PrintOptions(
            paperSize = PaperSize.fromId(intent?.getStringExtra(EXTRA_PAPER_ID)),
            printMode = PrintMode.fromId(intent?.getStringExtra(EXTRA_MODE_ID)),
            copies = intent?.getIntExtra(EXTRA_COPIES, 1)?.coerceIn(1, 99) ?: 1,
            pageRange = intent?.getStringExtra(EXTRA_PAGE_RANGE).orEmpty(),
            scaleMode = if (intent?.getStringExtra(EXTRA_SCALE_MODE) == ScaleMode.FILL.id) ScaleMode.FILL else ScaleMode.FIT,
            rotationDegrees = intent?.getIntExtra(EXTRA_ROTATION, 0) ?: 0,
            safeBottomMargin = intent?.getBooleanExtra(EXTRA_SAFE_MARGIN, profile.defaultSafeBottomMargin)
                ?: profile.defaultSafeBottomMargin,
        )

        val notification = buildNotification(source.displayName, "กำลังเตรียมข้อมูลพิมพ์...", 0, 0)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (se: SecurityException) {
            PrintJobStateHolder.update {
                ActivePrintJobState(
                    isRunning = false,
                    errorMessage = "ไม่ได้รับสิทธิ์อุปกรณ์ USB หรืออุปกรณ์ถูกตัดการเชื่อมต่อ (${se.message ?: "SecurityException"})",
                )
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }

        cancelRequested.set(false)
        activeJob?.cancel()
        activeJob = scope.launch {
            runPrintJob(device, source, profile, options, startId)
        }
        return START_NOT_STICKY
    }

    private fun runPrintJob(
        device: UsbDevice,
        source: PrintSource,
        profile: CanonModelProfile,
        options: PrintOptions,
        startId: Int,
    ) {
        PrintJobStateHolder.update {
            ActivePrintJobState(
                isRunning = true,
                title = source.displayName,
                progressMessage = "กำลังเชื่อมต่อเครื่องพิมพ์ ${profile.displayName}...",
            )
        }

        var transport: CanonUsbTransport? = null
        try {
            transport = CanonUsbTransport.open(this, device)
            transport.onStatus = { status ->
                PrintJobStateHolder.update { it.copy(printerStatusText = status.humanMessage) }
            }
            transport.startStatusReader()
            transport.ensureListening()

            val out = transport.outputStream { cancelRequested.get() }
            DocumentPrintPipeline.streamToEncoder(
                context = this,
                source = source,
                out = out,
                profile = profile,
                options = options,
                onSync = { stage -> transport.awaitSync(stage) },
                onProgress = { cur, total, msg ->
                    PrintJobStateHolder.update {
                        it.copy(currentPage = cur, totalPages = total, progressMessage = msg)
                    }
                    updateNotification(source.displayName, msg, cur, total)
                },
                cancelled = { cancelRequested.get() },
            )

            if (cancelRequested.get()) {
                transport.cancelOnPrinter()
                PrintJobStateHolder.update {
                    it.copy(isRunning = false, errorMessage = "ยกเลิกงานพิมพ์เรียบร้อยแล้ว")
                }
            } else {
                PrintJobStateHolder.update {
                    it.copy(
                        isRunning = false,
                        finishedMessage = "ส่งงานพิมพ์ '${source.displayName}' เสร็จสมบูรณ์",
                    )
                }
            }
        } catch (_: JobCancelledException) {
            transport?.cancelOnPrinter()
            PrintJobStateHolder.update {
                it.copy(isRunning = false, errorMessage = "ยกเลิกงานพิมพ์เรียบร้อยแล้ว")
            }
        } catch (e: Exception) {
            val statusHint = transport?.lastStatus?.takeIf { it.isError }?.humanMessage
            PrintJobStateHolder.update {
                it.copy(
                    isRunning = false,
                    errorMessage = statusHint ?: "พิมพ์ไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}",
                )
            }
        } finally {
            try {
                transport?.close()
            } catch (_: Exception) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            stopSelf(startId)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "สถานะการพิมพ์ PrintMe",
                NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(ch)
        }
    }

    private fun updateNotification(title: String, text: String, page: Int, total: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(title, text, page, total))
    }

    private fun buildNotification(title: String, text: String, page: Int, total: Int): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancelPi = PendingIntent.getService(
            this,
            2,
            Intent(this, PrintJobForegroundService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_print)
            .setContentTitle("กำลังพิมพ์: $title")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(total.coerceAtLeast(1), page.coerceAtLeast(0), total <= 0)
            .setContentIntent(openPi)
            .addAction(0, "ยกเลิก", cancelPi)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "printme_jobs"
        private const val NOTIF_ID = 4201
        const val ACTION_CANCEL = "io.printme.app.action.CANCEL_PRINT"
        const val EXTRA_DEVICE_NAME = "device_name"
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_SOURCE_TYPE = "source_type"
        const val EXTRA_SOURCE_URI = "source_uri"
        const val EXTRA_SOURCE_NAME = "source_name"
        const val EXTRA_PAPER_ID = "paper_id"
        const val EXTRA_MODE_ID = "mode_id"
        const val EXTRA_COPIES = "copies"
        const val EXTRA_PAGE_RANGE = "page_range"
        const val EXTRA_SCALE_MODE = "scale_mode"
        const val EXTRA_ROTATION = "rotation"
        const val EXTRA_SAFE_MARGIN = "safe_margin"

        const val SOURCE_PDF = "pdf"
        const val SOURCE_IMAGE = "image"
        const val SOURCE_TEST = "test"

        fun startPrint(
            context: Context,
            device: UsbDevice,
            profile: CanonModelProfile,
            source: PrintSource,
            options: PrintOptions,
        ) {
            val intent = Intent(context, PrintJobForegroundService::class.java).apply {
                putExtra(EXTRA_DEVICE_NAME, device.deviceName)
                putExtra(EXTRA_PROFILE_ID, profile.id)
                when (source) {
                    is PrintSource.PdfUri -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_PDF)
                        putExtra(EXTRA_SOURCE_URI, source.uri.toString())
                        putExtra(EXTRA_SOURCE_NAME, source.displayName)
                    }
                    is PrintSource.ImageUri -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_IMAGE)
                        putExtra(EXTRA_SOURCE_URI, source.uri.toString())
                        putExtra(EXTRA_SOURCE_NAME, source.displayName)
                    }
                    is PrintSource.TestPage -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_TEST)
                        putExtra(EXTRA_SOURCE_NAME, source.displayName)
                    }
                }
                putExtra(EXTRA_PAPER_ID, options.paperSize.id)
                putExtra(EXTRA_MODE_ID, options.printMode.id)
                putExtra(EXTRA_COPIES, options.copies)
                putExtra(EXTRA_PAGE_RANGE, options.pageRange)
                putExtra(EXTRA_SCALE_MODE, options.scaleMode.id)
                putExtra(EXTRA_ROTATION, options.rotationDegrees)
                putExtra(EXTRA_SAFE_MARGIN, options.safeBottomMargin)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun requestCancel(context: Context) {
            val intent = Intent(context, PrintJobForegroundService::class.java).setAction(ACTION_CANCEL)
            context.startService(intent)
        }
    }
}
