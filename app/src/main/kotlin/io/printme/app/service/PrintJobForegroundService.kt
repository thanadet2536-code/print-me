// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDevice
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.printme.app.MainActivity
import io.printme.app.R
import io.printme.app.prefs.MaintenanceRecord
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.prefs.PrintMePreferences
import io.printme.app.render.DocumentPrintPipeline
import io.printme.app.render.PrintSource
import io.printme.app.usb.CanonUsbTransport
import io.printme.app.usb.JobCancelledException
import io.printme.app.usb.UsbSessionLock
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.CanonPrinterStatus
import io.printme.canonbjl.InkGroup
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.MaintenanceAction
import io.printme.canonbjl.MaintenanceProtocol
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
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

data class QueuedJobSummary(
    val jobId: String,
    val title: String,
    val subtitle: String,
    val isMaintenance: Boolean,
)

data class ActivePrintJobState(
    val isRunning: Boolean = false,
    val title: String = "",
    val progressMessage: String = "",
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val printerStatusText: String? = null,
    val finishedMessage: String? = null,
    val errorMessage: String? = null,
    val activeJobId: String? = null,
    val isMaintenanceJob: Boolean = false,
    val queuedJobs: List<QueuedJobSummary> = emptyList(),
    val wakeLockHeld: Boolean = false,
    val latestStatus: CanonPrinterStatus? = null,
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

    private sealed interface PendingJob {
        val jobId: String
        val deviceName: String
        val profile: CanonModelProfile
        val summary: QueuedJobSummary

        data class Print(
            override val jobId: String,
            override val deviceName: String,
            override val profile: CanonModelProfile,
            val source: PrintSource,
            val options: PrintOptions,
            override val summary: QueuedJobSummary,
        ) : PendingJob

        data class Maintenance(
            override val jobId: String,
            override val deviceName: String,
            override val profile: CanonModelProfile,
            val action: MaintenanceAction,
            val inkGroup: InkGroup,
            val protocolOverride: MaintenanceProtocol,
            override val summary: QueuedJobSummary,
        ) : PendingJob
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = ConcurrentLinkedQueue<PendingJob>()
    private val queueLock = Any()
    private var consumerJob: Job? = null
    private var activePendingJobId: String? = null
    private var lastStartId: Int = 0
    private val cancelRequested = AtomicBoolean(false)
    private lateinit var prefs: PrintMePreferences
    @Volatile
    private var activeWakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = PrintMePreferences(this)
        ensureChannels()
        scope.launch {
            SpoolManager.pruneStaleSpoolFiles(this@PrintJobForegroundService)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        synchronized(queueLock) {
            lastStartId = startId
        }

        if (intent == null) {
            synchronized(queueLock) {
                if (queue.isEmpty() && consumerJob?.isActive != true) {
                    stopSelf(startId)
                }
            }
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_CANCEL -> {
                handleCancelAction(intent.getStringExtra(EXTRA_JOB_ID))
                return START_NOT_STICKY
            }
            ACTION_CLEAR_QUEUE -> {
                handleClearQueueAction()
                return START_NOT_STICKY
            }
        }

        val pendingJob = parsePendingJob(intent)
        val initialTitle = PrintJobStateHolder.state.value.let { st ->
            if (st.isRunning && st.title.isNotBlank()) st.title else pendingJob.summary.title
        }
        val initialMsg = PrintJobStateHolder.state.value.let { st ->
            if (st.isRunning && st.progressMessage.isNotBlank()) st.progressMessage else "กำลังเตรียมคิวงาน..."
        }
        val notification = buildProgressNotification(
            title = initialTitle,
            text = initialMsg,
            page = PrintJobStateHolder.state.value.currentPage,
            total = PrintJobStateHolder.state.value.totalPages,
            isMaintenance = PrintJobStateHolder.state.value.isMaintenanceJob,
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (se: SecurityException) {
            if (pendingJob is PendingJob.Print) {
                SpoolManager.cleanupSpoolSource(this, pendingJob.source)
            }
            PrintJobStateHolder.update {
                it.copy(
                    isRunning = false,
                    errorMessage = "ไม่ได้รับสิทธิ์อุปกรณ์ USB หรืออุปกรณ์ถูกตัดการเชื่อมต่อ (${se.message ?: "SecurityException"})",
                )
            }
            synchronized(queueLock) {
                if (queue.isEmpty() && consumerJob?.isActive != true) {
                    stopSelf(startId)
                }
            }
            return START_NOT_STICKY
        }

        synchronized(queueLock) {
            queue.add(pendingJob)
            syncQueueStateLocked()
            if (consumerJob?.isActive != true) {
                consumerJob = scope.launch { processQueue() }
            }
        }
        return START_NOT_STICKY
    }

    private fun handleCancelAction(targetJobId: String?) {
        var removedPending: PendingJob? = null
        var shouldStopIfIdle = false
        synchronized(queueLock) {
            if (targetJobId == null || targetJobId == activePendingJobId) {
                if (activePendingJobId != null) {
                    cancelRequested.set(true)
                    PrintJobStateHolder.update {
                        it.copy(progressMessage = "กำลังยกเลิกงาน...")
                    }
                } else {
                    shouldStopIfIdle = queue.isEmpty() && consumerJob?.isActive != true
                }
            } else {
                val it = queue.iterator()
                while (it.hasNext()) {
                    val item = it.next()
                    if (item.jobId == targetJobId) {
                        it.remove()
                        removedPending = item
                        break
                    }
                }
                syncQueueStateLocked()
                shouldStopIfIdle = queue.isEmpty() && activePendingJobId == null && consumerJob?.isActive != true
            }
        }
        val cleanupTarget = removedPending
        if (cleanupTarget is PendingJob.Print) {
            SpoolManager.cleanupSpoolSource(this, cleanupTarget.source)
        }
        if (shouldStopIfIdle) {
            stopSelf(lastStartId)
        }
    }

    private fun handleClearQueueAction() {
        val removed = mutableListOf<PendingJob>()
        var shouldStopIfIdle = false
        synchronized(queueLock) {
            while (true) {
                val item = queue.poll() ?: break
                removed.add(item)
            }
            syncQueueStateLocked()
            shouldStopIfIdle = activePendingJobId == null && consumerJob?.isActive != true
        }
        for (item in removed) {
            if (item is PendingJob.Print) {
                SpoolManager.cleanupSpoolSource(this, item.source)
            }
        }
        if (shouldStopIfIdle) {
            stopSelf(lastStartId)
        }
    }

    private fun syncQueueStateLocked() {
        val snapshots = queue.map { it.summary }
        PrintJobStateHolder.update { it.copy(queuedJobs = snapshots) }
    }

    private fun parsePendingJob(intent: Intent): PendingJob {
        val jobId = intent.getStringExtra(EXTRA_JOB_ID)?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString()
        val deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty()
        val profile = CanonModelProfile.fromId(intent.getStringExtra(EXTRA_PROFILE_ID))
            ?: CanonModelProfile.G2000_G2010
        val jobKind = intent.getStringExtra(EXTRA_JOB_KIND) ?: KIND_PRINT

        if (jobKind == KIND_MAINTENANCE) {
            val action = MaintenanceAction.fromId(intent.getStringExtra(EXTRA_MAINT_ACTION))
            val inkGroup = InkGroup.fromId(intent.getStringExtra(EXTRA_MAINT_INK_GROUP))
            val protocolOverride = MaintenanceProtocol.fromId(intent.getStringExtra(EXTRA_MAINT_PROTOCOL))
            return PendingJob.Maintenance(
                jobId = jobId,
                deviceName = deviceName,
                profile = profile,
                action = action,
                inkGroup = inkGroup,
                protocolOverride = protocolOverride,
                summary = QueuedJobSummary(
                    jobId = jobId,
                    title = action.displayName,
                    subtitle = "${inkGroup.displayName} • ${protocolOverride.displayName}",
                    isMaintenance = true,
                ),
            )
        }

        val sourceType = intent.getStringExtra(EXTRA_SOURCE_TYPE) ?: SOURCE_TEST
        val sourceUriStr = intent.getStringExtra(EXTRA_SOURCE_URI)
        val sourceName = intent.getStringExtra(EXTRA_SOURCE_NAME) ?: "เอกสาร"
        val source: PrintSource = when (sourceType) {
            SOURCE_PDF -> sourceUriStr?.let { PrintSource.PdfUri(Uri.parse(it), sourceName) } ?: PrintSource.TestPage
            SOURCE_IMAGE -> sourceUriStr?.let { PrintSource.ImageUri(Uri.parse(it), sourceName) } ?: PrintSource.TestPage
            SOURCE_ID_CARD -> sourceUriStr?.let {
                PrintSource.IdCardSheet(
                    frontUri = Uri.parse(it),
                    backUri = intent.getStringExtra(EXTRA_BACK_URI)?.let { b -> Uri.parse(b) },
                    scalePercent = intent.getIntExtra(EXTRA_ID_SCALE, 100),
                    highContrastMono = intent.getBooleanExtra(EXTRA_ID_MONO, false),
                    displayName = sourceName,
                )
            } ?: PrintSource.TestPage
            else -> PrintSource.TestPage
        }

        val options = PrintOptions(
            paperSize = PaperSize.fromId(intent.getStringExtra(EXTRA_PAPER_ID)),
            printMode = PrintMode.fromId(intent.getStringExtra(EXTRA_MODE_ID)),
            copies = intent.getIntExtra(EXTRA_COPIES, 1).coerceIn(1, 99),
            pageRange = intent.getStringExtra(EXTRA_PAGE_RANGE).orEmpty(),
            scaleMode = if (intent.getStringExtra(EXTRA_SCALE_MODE) == ScaleMode.FILL.id) ScaleMode.FILL else ScaleMode.FIT,
            rotationDegrees = intent.getIntExtra(EXTRA_ROTATION, 0),
            safeBottomMargin = intent.getBooleanExtra(EXTRA_SAFE_MARGIN, profile.defaultSafeBottomMargin),
            quietMode = intent.getBooleanExtra(EXTRA_QUIET_MODE, false),
            layoutMode = LayoutMode.fromId(intent.getStringExtra(EXTRA_LAYOUT_MODE)),
        )

        val subtitle = "${options.paperSize.displayName} • ${options.printMode.displayName} • ${options.copies} ชุด"
        return PendingJob.Print(
            jobId = jobId,
            deviceName = deviceName,
            profile = profile,
            source = source,
            options = options,
            summary = QueuedJobSummary(
                jobId = jobId,
                title = source.displayName,
                subtitle = subtitle,
                isMaintenance = false,
            ),
        )
    }

    private fun processQueue() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PrintMe::UsbJobWakeLock").apply {
            setReferenceCounted(false)
        }
        activeWakeLock = wakeLock
        try {
            wakeLock.acquire(45 * 60 * 1000L)
            PrintJobStateHolder.update { it.copy(wakeLockHeld = true) }

            while (true) {
                val nextJob = synchronized(queueLock) {
                    val polled = queue.poll()
                    activePendingJobId = polled?.jobId
                    syncQueueStateLocked()
                    polled
                } ?: break

                when (nextJob) {
                    is PendingJob.Print -> executePrintJob(nextJob)
                    is PendingJob.Maintenance -> executeMaintenanceJob(nextJob)
                }
            }
        } finally {
            try {
                if (wakeLock.isHeld) {
                    wakeLock.release()
                }
            } catch (_: Exception) {
            }
            activeWakeLock = null
            PrintJobStateHolder.update {
                it.copy(
                    isRunning = false,
                    activeJobId = null,
                    wakeLockHeld = false,
                )
            }
            synchronized(queueLock) {
                if (queue.isEmpty()) {
                    consumerJob = null
                    activePendingJobId = null
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    } else {
                        @Suppress("DEPRECATION")
                        stopForeground(true)
                    }
                    stopSelf(lastStartId)
                } else {
                    consumerJob = scope.launch { processQueue() }
                }
            }
        }
    }

    private fun executePrintJob(job: PendingJob.Print) {
        cancelRequested.set(false)
        PrintJobStateHolder.update {
            it.copy(
                isRunning = true,
                activeJobId = job.jobId,
                isMaintenanceJob = false,
                title = job.source.displayName,
                currentPage = 0,
                totalPages = 0,
                progressMessage = "กำลังเชื่อมต่อเครื่องพิมพ์ ${job.profile.displayName}...",
                finishedMessage = null,
                errorMessage = null,
            )
        }
        updateNotification(job.source.displayName, "กำลังเชื่อมต่อเครื่องพิมพ์...", 0, 0, isMaintenance = false)

        val device = CanonUsbTransport.listConnectedPrinters(this).firstOrNull { it.deviceName == job.deviceName }
            ?: CanonUsbTransport.listConnectedPrinters(this).firstOrNull()
        if (device == null || !CanonUsbTransport.usbManager(this).hasPermission(device)) {
            val err = "ไม่พบเครื่องพิมพ์ USB หรือยังไม่ได้รับสิทธิ์เข้าถึง USB"
            prefs.recordPrintHistory(
                PrintHistoryRecord(
                    timestampMs = System.currentTimeMillis(),
                    title = job.source.displayName,
                    printerName = job.profile.displayName,
                    pagesInfo = "${job.options.paperSize.id.uppercase()} • ${job.options.copies} ชุด",
                    success = false,
                ),
            )
            PrintJobStateHolder.update {
                it.copy(isRunning = false, activeJobId = null, errorMessage = err)
            }
            postAlertNotification("พิมพ์ไม่สำเร็จ", err)
            SpoolManager.cleanupSpoolSource(this, job.source)
            return
        }

        val (detected, _) = CanonUsbTransport.probePrinterInfo(this, device)
        val printerName = detected.modelName.ifBlank { job.profile.displayName }
        var lastTotalPages = 0
        var lastAlertMsg: String? = null

        try {
            UsbSessionLock.withSession {
                var transport: CanonUsbTransport? = null
                try {
                    val openedTransport = CanonUsbTransport.open(this, device)
                    transport = openedTransport
                    openedTransport.onStatus = { status ->
                        PrintJobStateHolder.update {
                            it.copy(
                                printerStatusText = status.humanMessage,
                                latestStatus = status,
                            )
                        }
                        if (status.isPaperOut || status.isCoverOpen || status.isPaperJam || status.isError) {
                            val msg = status.recoveryHint?.let { "${status.humanMessage} — $it" } ?: status.humanMessage
                            if (msg != lastAlertMsg) {
                                lastAlertMsg = msg
                                postAlertNotification("แจ้งเตือนเครื่องพิมพ์: ${job.source.displayName}", msg)
                            }
                        }
                    }
                    openedTransport.startStatusReader()
                    openedTransport.ensureListening()

                    val out = openedTransport.outputStream { cancelRequested.get() }
                    DocumentPrintPipeline.streamToEncoder(
                        context = this,
                        source = job.source,
                        out = out,
                        profile = job.profile,
                        options = job.options,
                        onSync = { stage -> openedTransport.awaitSync(stage) },
                        onProgress = { cur, total, msg ->
                            if (total > 0) lastTotalPages = total
                            PrintJobStateHolder.update {
                                it.copy(currentPage = cur, totalPages = total, progressMessage = msg)
                            }
                            updateNotification(job.source.displayName, msg, cur, total, isMaintenance = false)
                        },
                        cancelled = { cancelRequested.get() },
                    )

                    val pagesInfo = if (lastTotalPages > 0) {
                        "${job.options.paperSize.id.uppercase()} • $lastTotalPages แผ่น"
                    } else {
                        "${job.options.paperSize.id.uppercase()} • ${job.options.copies} ชุด"
                    }

                    if (cancelRequested.get()) {
                        transport.cancelOnPrinter()
                        prefs.recordPrintHistory(
                            PrintHistoryRecord(
                                timestampMs = System.currentTimeMillis(),
                                title = job.source.displayName,
                                printerName = printerName,
                                pagesInfo = pagesInfo,
                                success = false,
                            ),
                        )
                        PrintJobStateHolder.update {
                            it.copy(isRunning = false, activeJobId = null, errorMessage = "ยกเลิกงานพิมพ์เรียบร้อยแล้ว")
                        }
                        postAlertNotification("ยกเลิกงานพิมพ์", "ยกเลิกงานพิมพ์ '${job.source.displayName}' แล้ว")
                    } else {
                        prefs.recordPrintHistory(
                            PrintHistoryRecord(
                                timestampMs = System.currentTimeMillis(),
                                title = job.source.displayName,
                                printerName = printerName,
                                pagesInfo = pagesInfo,
                                success = true,
                            ),
                        )
                        val doneMsg = "ส่งงานพิมพ์ '${job.source.displayName}' เสร็จสมบูรณ์"
                        PrintJobStateHolder.update {
                            it.copy(isRunning = false, activeJobId = null, finishedMessage = doneMsg)
                        }
                        postAlertNotification("พิมพ์เสร็จสมบูรณ์", doneMsg)
                    }
                } catch (_: JobCancelledException) {
                    transport?.cancelOnPrinter()
                    prefs.recordPrintHistory(
                        PrintHistoryRecord(
                            timestampMs = System.currentTimeMillis(),
                            title = job.source.displayName,
                            printerName = printerName,
                            pagesInfo = "${job.options.paperSize.id.uppercase()} • ${job.options.copies} ชุด",
                            success = false,
                        ),
                    )
                    PrintJobStateHolder.update {
                        it.copy(isRunning = false, activeJobId = null, errorMessage = "ยกเลิกงานพิมพ์เรียบร้อยแล้ว")
                    }
                    postAlertNotification("ยกเลิกงานพิมพ์", "ยกเลิกงานพิมพ์ '${job.source.displayName}' แล้ว")
                } catch (e: Exception) {
                    val statusHint = transport?.lastStatus?.takeIf { it.isError }?.humanMessage
                    val errMsg = statusHint ?: "พิมพ์ไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}"
                    prefs.recordPrintHistory(
                        PrintHistoryRecord(
                            timestampMs = System.currentTimeMillis(),
                            title = job.source.displayName,
                            printerName = printerName,
                            pagesInfo = "${job.options.paperSize.id.uppercase()} • ${job.options.copies} ชุด",
                            success = false,
                        ),
                    )
                    PrintJobStateHolder.update {
                        it.copy(isRunning = false, activeJobId = null, errorMessage = errMsg)
                    }
                    postAlertNotification("พิมพ์ไม่สำเร็จ", errMsg)
                } finally {
                    try {
                        transport?.close()
                    } catch (_: Exception) {
                    }
                }
            }
        } finally {
            SpoolManager.cleanupSpoolSource(this, job.source)
        }
    }

    private fun executeMaintenanceJob(job: PendingJob.Maintenance) {
        cancelRequested.set(false)
        PrintJobStateHolder.update {
            it.copy(
                isRunning = true,
                activeJobId = job.jobId,
                isMaintenanceJob = true,
                title = job.action.displayName,
                currentPage = 0,
                totalPages = job.action.estimatedSeconds,
                progressMessage = "กำลังเตรียมคำสั่ง ${job.action.displayName}...",
                finishedMessage = null,
                errorMessage = null,
            )
        }
        updateNotification(
            job.action.displayName,
            "กำลังเชื่อมต่อเครื่องพิมพ์...",
            0,
            job.action.estimatedSeconds,
            isMaintenance = true,
        )

        val device = CanonUsbTransport.listConnectedPrinters(this).firstOrNull { it.deviceName == job.deviceName }
            ?: CanonUsbTransport.listConnectedPrinters(this).firstOrNull()
        if (device == null || !CanonUsbTransport.usbManager(this).hasPermission(device)) {
            val err = "ไม่พบเครื่องพิมพ์ USB หรือยังไม่ได้รับสิทธิ์เข้าถึง USB"
            prefs.recordMaintenance(
                MaintenanceRecord(
                    timestampMs = System.currentTimeMillis(),
                    printerName = job.profile.displayName,
                    actionId = job.action.id,
                    actionTitle = job.action.displayName,
                    protocolUsed = job.protocolOverride.displayName,
                    success = false,
                ),
                isDeepClean = job.action == MaintenanceAction.CLEAN_DEEP,
            )
            PrintJobStateHolder.update {
                it.copy(isRunning = false, activeJobId = null, errorMessage = err)
            }
            postAlertNotification("บำรุงรักษาไม่สำเร็จ", err)
            return
        }

        val (detected, _) = CanonUsbTransport.probePrinterInfo(this, device)
        val printerName = detected.modelName.ifBlank { job.profile.displayName }
        val resolvedProtocol = CanonMaintenance.resolveProtocol(
            profile = job.profile,
            productId = device.productId,
            modelName = printerName,
            override = job.protocolOverride,
        )
        val payload = CanonMaintenance.buildPayload(
            action = job.action,
            inkGroup = job.inkGroup,
            resolvedProtocol = resolvedProtocol,
        )
        val isDeepClean = job.action == MaintenanceAction.CLEAN_DEEP
        val isStatusOnly = job.action == MaintenanceAction.STATUS_REFRESH

        UsbSessionLock.withSession {
            var transport: CanonUsbTransport? = null
            try {
                transport = CanonUsbTransport.open(this, device)
                transport.onStatus = { status ->
                    PrintJobStateHolder.update {
                        it.copy(
                            printerStatusText = status.humanMessage,
                            latestStatus = status,
                        )
                    }
                }

                val finalStatus = transport.executeMaintenancePayload(
                    payload = payload,
                    waitSeconds = job.action.estimatedSeconds,
                    isStatusOnly = isStatusOnly,
                    cancelled = { cancelRequested.get() },
                    onTick = { elapsedSec, status ->
                        val remaining = (job.action.estimatedSeconds - elapsedSec).coerceAtLeast(0)
                        val msg = if (isStatusOnly) {
                            status?.humanMessage ?: "กำลังอ่านสถานะเครื่องพิมพ์..."
                        } else {
                            "${job.action.displayName} (${elapsedSec}/${job.action.estimatedSeconds} วิ • เหลือ ~${remaining} วิ)"
                        }
                        PrintJobStateHolder.update {
                            it.copy(
                                currentPage = elapsedSec.coerceAtMost(job.action.estimatedSeconds),
                                totalPages = job.action.estimatedSeconds,
                                progressMessage = msg,
                                printerStatusText = status?.humanMessage ?: it.printerStatusText,
                                latestStatus = status ?: it.latestStatus,
                            )
                        }
                        updateNotification(
                            job.action.displayName,
                            msg,
                            elapsedSec,
                            job.action.estimatedSeconds,
                            isMaintenance = true,
                        )
                    },
                )

                if (cancelRequested.get()) {
                    transport.cancelOnPrinter()
                    prefs.recordMaintenance(
                        MaintenanceRecord(
                            timestampMs = System.currentTimeMillis(),
                            printerName = printerName,
                            actionId = job.action.id,
                            actionTitle = job.action.displayName,
                            protocolUsed = resolvedProtocol.displayName,
                            success = false,
                        ),
                        isDeepClean = isDeepClean,
                    )
                    PrintJobStateHolder.update {
                        it.copy(isRunning = false, activeJobId = null, errorMessage = "ยกเลิกคำสั่งบำรุงรักษาแล้ว")
                    }
                } else if (!isStatusOnly && finalStatus?.isError == true) {
                    val errMsg = finalStatus.recoveryHint?.let { "${finalStatus.humanMessage} — $it" }
                        ?: finalStatus.humanMessage
                    prefs.recordMaintenance(
                        MaintenanceRecord(
                            timestampMs = System.currentTimeMillis(),
                            printerName = printerName,
                            actionId = job.action.id,
                            actionTitle = job.action.displayName,
                            protocolUsed = resolvedProtocol.displayName,
                            success = false,
                        ),
                        isDeepClean = isDeepClean,
                    )
                    PrintJobStateHolder.update {
                        it.copy(
                            isRunning = false,
                            activeJobId = null,
                            latestStatus = finalStatus,
                            errorMessage = errMsg,
                        )
                    }
                    postAlertNotification("บำรุงรักษาขัดข้อง", errMsg)
                } else {
                    if (job.action == MaintenanceAction.QUIET_MODE_ON) {
                        prefs.setQuietMode(true)
                    } else if (job.action == MaintenanceAction.QUIET_MODE_OFF) {
                        prefs.setQuietMode(false)
                    }
                    prefs.recordMaintenance(
                        MaintenanceRecord(
                            timestampMs = System.currentTimeMillis(),
                            printerName = printerName,
                            actionId = job.action.id,
                            actionTitle = job.action.displayName,
                            protocolUsed = resolvedProtocol.displayName,
                            success = true,
                        ),
                        isDeepClean = isDeepClean,
                    )
                    val doneMsg = if (isStatusOnly) {
                        finalStatus?.humanMessage ?: "ส่งคำสั่งอ่านสถานะแล้ว (รุ่นนี้ไม่รองรับการอ่านกลับผ่าน USB)"
                    } else {
                        "${job.action.displayName} เสร็จเรียบร้อย"
                    }
                    PrintJobStateHolder.update {
                        it.copy(
                            isRunning = false,
                            activeJobId = null,
                            latestStatus = finalStatus ?: it.latestStatus,
                            finishedMessage = doneMsg,
                        )
                    }
                    if (!isStatusOnly) {
                        postAlertNotification("บำรุงรักษาเสร็จสมบูรณ์", doneMsg)
                    }
                }
            } catch (_: JobCancelledException) {
                transport?.cancelOnPrinter()
                prefs.recordMaintenance(
                    MaintenanceRecord(
                        timestampMs = System.currentTimeMillis(),
                        printerName = printerName,
                        actionId = job.action.id,
                        actionTitle = job.action.displayName,
                        protocolUsed = resolvedProtocol.displayName,
                        success = false,
                    ),
                    isDeepClean = isDeepClean,
                )
                PrintJobStateHolder.update {
                    it.copy(isRunning = false, activeJobId = null, errorMessage = "ยกเลิกคำสั่งบำรุงรักษาแล้ว")
                }
            } catch (e: Exception) {
                val statusHint = transport?.lastStatus?.takeIf { it.isError }?.humanMessage
                val errMsg = statusHint ?: "ส่งคำสั่งบำรุงรักษาไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}"
                prefs.recordMaintenance(
                    MaintenanceRecord(
                        timestampMs = System.currentTimeMillis(),
                        printerName = printerName,
                        actionId = job.action.id,
                        actionTitle = job.action.displayName,
                        protocolUsed = resolvedProtocol.displayName,
                        success = false,
                    ),
                    isDeepClean = isDeepClean,
                )
                PrintJobStateHolder.update {
                    it.copy(isRunning = false, activeJobId = null, errorMessage = errMsg)
                }
                postAlertNotification("บำรุงรักษาไม่สำเร็จ", errMsg)
            } finally {
                try {
                    transport?.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val jobsChannel = NotificationChannel(
                CHANNEL_JOBS,
                "สถานะการพิมพ์ PrintMe",
                NotificationManager.IMPORTANCE_LOW,
            )
            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS,
                "แจ้งเตือนงานพิมพ์และเครื่องพิมพ์",
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            nm.createNotificationChannel(jobsChannel)
            nm.createNotificationChannel(alertsChannel)
        }
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun updateNotification(
        title: String,
        text: String,
        page: Int,
        total: Int,
        isMaintenance: Boolean,
    ) {
        if (!canPostNotifications()) return
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID, buildProgressNotification(title, text, page, total, isMaintenance))
        } catch (_: SecurityException) {
        }
    }

    private fun postAlertNotification(title: String, message: String) {
        if (!canPostNotifications()) return
        try {
            val openPi = PendingIntent.getActivity(
                this,
                3,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_stat_print)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true)
                .setContentIntent(openPi)
                .build()
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(ALERT_NOTIF_ID, notif)
        } catch (_: SecurityException) {
        }
    }

    private fun buildProgressNotification(
        title: String,
        text: String,
        page: Int,
        total: Int,
        isMaintenance: Boolean,
    ): Notification {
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
        val prefix = if (isMaintenance) "กำลังบำรุงรักษา" else "กำลังพิมพ์"
        return NotificationCompat.Builder(this, CHANNEL_JOBS)
            .setSmallIcon(R.drawable.ic_stat_print)
            .setContentTitle("$prefix: $title")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(total.coerceAtLeast(1), page.coerceAtLeast(0), total <= 0)
            .setContentIntent(openPi)
            .addAction(0, "ยกเลิก", cancelPi)
            .build()
    }

    override fun onDestroy() {
        try {
            activeWakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        } catch (_: Exception) {
        }
        activeWakeLock = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_JOBS = "printme_jobs"
        private const val CHANNEL_ALERTS = "printme_alerts"
        private const val NOTIF_ID = 4201
        private const val ALERT_NOTIF_ID = 4202
        const val ACTION_CANCEL = "io.printme.app.action.CANCEL_PRINT"
        const val ACTION_CLEAR_QUEUE = "io.printme.app.action.CLEAR_QUEUE"
        const val EXTRA_JOB_ID = "job_id"
        const val EXTRA_JOB_KIND = "job_kind"
        const val EXTRA_DEVICE_NAME = "device_name"
        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_SOURCE_TYPE = "source_type"
        const val EXTRA_SOURCE_URI = "source_uri"
        const val EXTRA_SOURCE_NAME = "source_name"
        const val EXTRA_BACK_URI = "back_uri"
        const val EXTRA_ID_SCALE = "id_scale"
        const val EXTRA_ID_MONO = "id_mono"
        const val EXTRA_PAPER_ID = "paper_id"
        const val EXTRA_MODE_ID = "mode_id"
        const val EXTRA_COPIES = "copies"
        const val EXTRA_PAGE_RANGE = "page_range"
        const val EXTRA_SCALE_MODE = "scale_mode"
        const val EXTRA_ROTATION = "rotation"
        const val EXTRA_SAFE_MARGIN = "safe_margin"
        const val EXTRA_QUIET_MODE = "quiet_mode"
        const val EXTRA_LAYOUT_MODE = "layout_mode"
        const val EXTRA_MAINT_ACTION = "maint_action"
        const val EXTRA_MAINT_INK_GROUP = "maint_ink_group"
        const val EXTRA_MAINT_PROTOCOL = "maint_protocol"

        const val KIND_PRINT = "print"
        const val KIND_MAINTENANCE = "maintenance"

        const val SOURCE_PDF = "pdf"
        const val SOURCE_IMAGE = "image"
        const val SOURCE_ID_CARD = "id_card"
        const val SOURCE_TEST = "test"

        fun startPrint(
            context: Context,
            device: UsbDevice,
            profile: CanonModelProfile,
            source: PrintSource,
            options: PrintOptions,
        ) {
            val spooled = SpoolManager.spoolSourceIfNeeded(context, source)
            val jobId = UUID.randomUUID().toString()
            val intent = Intent(context, PrintJobForegroundService::class.java).apply {
                putExtra(EXTRA_JOB_ID, jobId)
                putExtra(EXTRA_JOB_KIND, KIND_PRINT)
                putExtra(EXTRA_DEVICE_NAME, device.deviceName)
                putExtra(EXTRA_PROFILE_ID, profile.id)
                when (spooled) {
                    is PrintSource.PdfUri -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_PDF)
                        putExtra(EXTRA_SOURCE_URI, spooled.uri.toString())
                        putExtra(EXTRA_SOURCE_NAME, spooled.displayName)
                    }
                    is PrintSource.ImageUri -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_IMAGE)
                        putExtra(EXTRA_SOURCE_URI, spooled.uri.toString())
                        putExtra(EXTRA_SOURCE_NAME, spooled.displayName)
                    }
                    is PrintSource.IdCardSheet -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_ID_CARD)
                        putExtra(EXTRA_SOURCE_URI, spooled.frontUri.toString())
                        spooled.backUri?.let { putExtra(EXTRA_BACK_URI, it.toString()) }
                        putExtra(EXTRA_ID_SCALE, spooled.scalePercent)
                        putExtra(EXTRA_ID_MONO, spooled.highContrastMono)
                        putExtra(EXTRA_SOURCE_NAME, spooled.displayName)
                    }
                    is PrintSource.TestPage -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_TEST)
                        putExtra(EXTRA_SOURCE_NAME, spooled.displayName)
                    }
                }
                putExtra(EXTRA_PAPER_ID, options.paperSize.id)
                putExtra(EXTRA_MODE_ID, options.printMode.id)
                putExtra(EXTRA_COPIES, options.copies)
                putExtra(EXTRA_PAGE_RANGE, options.pageRange)
                putExtra(EXTRA_SCALE_MODE, options.scaleMode.id)
                putExtra(EXTRA_ROTATION, options.rotationDegrees)
                putExtra(EXTRA_SAFE_MARGIN, options.safeBottomMargin)
                putExtra(EXTRA_QUIET_MODE, options.quietMode)
                putExtra(EXTRA_LAYOUT_MODE, options.layoutMode.id)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startMaintenance(
            context: Context,
            device: UsbDevice,
            profile: CanonModelProfile,
            action: MaintenanceAction,
            inkGroup: InkGroup = InkGroup.ALL,
            protocolOverride: MaintenanceProtocol = MaintenanceProtocol.AUTO,
        ) {
            val jobId = UUID.randomUUID().toString()
            val intent = Intent(context, PrintJobForegroundService::class.java).apply {
                putExtra(EXTRA_JOB_ID, jobId)
                putExtra(EXTRA_JOB_KIND, KIND_MAINTENANCE)
                putExtra(EXTRA_DEVICE_NAME, device.deviceName)
                putExtra(EXTRA_PROFILE_ID, profile.id)
                putExtra(EXTRA_MAINT_ACTION, action.id)
                putExtra(EXTRA_MAINT_INK_GROUP, inkGroup.id)
                putExtra(EXTRA_MAINT_PROTOCOL, protocolOverride.id)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun requestCancel(context: Context, jobId: String? = null) {
            val intent = Intent(context, PrintJobForegroundService::class.java).apply {
                setAction(ACTION_CANCEL)
                if (jobId != null) {
                    putExtra(EXTRA_JOB_ID, jobId)
                }
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun clearQueue(context: Context) {
            val intent = Intent(context, PrintJobForegroundService::class.java).setAction(ACTION_CLEAR_QUEUE)
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
