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
import io.printme.app.usb.PrinterTargetIdentity
import io.printme.app.usb.UsbSessionLock
import io.printme.canonbjl.CanonCaptModelVariant
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelDetector
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.CanonPrinterStatus
import io.printme.canonbjl.InkGroup
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.MaintenanceAction
import io.printme.canonbjl.MaintenanceProtocol
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.PrinterProtocolFamily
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
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
        val target: PrinterTargetIdentity
        val profile: CanonModelProfile
        val summary: QueuedJobSummary

        data class Print(
            override val jobId: String,
            override val target: PrinterTargetIdentity,
            override val profile: CanonModelProfile,
            val source: PrintSource,
            val options: PrintOptions,
            override val summary: QueuedJobSummary,
        ) : PendingJob

        data class Maintenance(
            override val jobId: String,
            override val target: PrinterTargetIdentity,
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
    private val jobCancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private lateinit var prefs: PrintMePreferences
    @Volatile
    private var activeWakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = PrintMePreferences(this)
        ensureChannels()
        val persisted = QueuePersistence.load(this)
        val activeUris = persisted.flatMap { rec ->
            listOfNotNull(
                rec.sourceUri.takeIf { it.isNotBlank() },
                rec.backUri.takeIf { it.isNotBlank() },
            )
        }.toSet()
        scope.launch {
            SpoolManager.pruneOrphanedSpoolFiles(this@PrintJobForegroundService, activeUris)
        }
        if (persisted.isNotEmpty()) {
            synchronized(queueLock) {
                if (queue.isEmpty()) {
                    for (rec in persisted) {
                        val pending = rec.toPendingJob() ?: continue
                        queue.add(pending)
                        jobCancelFlags.computeIfAbsent(pending.jobId) { AtomicBoolean(false) }
                    }
                    syncQueueStateLocked()
                    if (queue.isNotEmpty() && consumerJob?.isActive != true) {
                        consumerJob = scope.launch { processQueue() }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        synchronized(queueLock) {
            lastStartId = startId
        }

        if (intent == null) {
            synchronized(queueLock) {
                if (queue.isEmpty() && activePendingJobId == null && consumerJob?.isActive != true) {
                    stopSelfResult(startId)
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
        val curState = PrintJobStateHolder.state.value
        val initialTitle = if (curState.isRunning && curState.title.isNotBlank()) {
            curState.title
        } else {
            pendingJob.summary.title
        }
        val initialMsg = if (curState.isRunning && curState.progressMessage.isNotBlank()) {
            curState.progressMessage
        } else {
            "กำลังเตรียมคิวงาน..."
        }
        val notifJobId = if (curState.isRunning && !curState.activeJobId.isNullOrBlank()) {
            curState.activeJobId
        } else {
            pendingJob.jobId
        }
        val notification = buildProgressNotification(
            title = initialTitle,
            text = initialMsg,
            page = curState.currentPage,
            total = curState.totalPages,
            isMaintenance = curState.isMaintenanceJob,
            jobId = notifJobId,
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
                if (queue.isEmpty() && activePendingJobId == null && consumerJob?.isActive != true) {
                    stopSelfResult(startId)
                }
            }
            return START_NOT_STICKY
        }

        synchronized(queueLock) {
            val alreadyPresent = pendingJob.jobId == activePendingJobId ||
                queue.any { it.jobId == pendingJob.jobId }
            if (!alreadyPresent) {
                queue.add(pendingJob)
                jobCancelFlags.computeIfAbsent(pendingJob.jobId) { AtomicBoolean(false) }
                syncQueueStateLocked()
            }
            if (pendingJob is PendingJob.Print) {
                SpoolManager.releaseInFlight(pendingJob.source)
            }
            if (consumerJob?.isActive != true) {
                consumerJob = scope.launch { processQueue() }
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun handleCancelAction(targetJobId: String?) {
        var removedPending: PendingJob? = null
        synchronized(queueLock) {
            val activeId = activePendingJobId
            if (targetJobId == null || targetJobId == activeId) {
                if (activeId != null) {
                    jobCancelFlags.computeIfAbsent(activeId) { AtomicBoolean(false) }.set(true)
                    PrintJobStateHolder.update {
                        it.copy(progressMessage = "กำลังยกเลิกงาน...")
                    }
                } else if (queue.isEmpty() && consumerJob?.isActive != true) {
                    stopSelfResult(lastStartId)
                }
            } else {
                val it = queue.iterator()
                while (it.hasNext()) {
                    val item = it.next()
                    if (item.jobId == targetJobId) {
                        it.remove()
                        removedPending = item
                        jobCancelFlags.remove(item.jobId)
                        break
                    }
                }
                syncQueueStateLocked()
                if (queue.isEmpty() && activePendingJobId == null && consumerJob?.isActive != true) {
                    stopSelfResult(lastStartId)
                }
            }
        }
        val cleanupTarget = removedPending
        if (cleanupTarget is PendingJob.Print) {
            SpoolManager.cleanupSpoolSource(this, cleanupTarget.source)
        }
    }

    private fun handleClearQueueAction() {
        val removed = mutableListOf<PendingJob>()
        synchronized(queueLock) {
            while (true) {
                val item = queue.poll() ?: break
                removed.add(item)
                jobCancelFlags.remove(item.jobId)
            }
            syncQueueStateLocked()
            if (activePendingJobId == null && consumerJob?.isActive != true) {
                stopSelfResult(lastStartId)
            }
        }
        for (item in removed) {
            if (item is PendingJob.Print) {
                SpoolManager.cleanupSpoolSource(this, item.source)
            }
        }
    }

    private fun syncQueueStateLocked() {
        val snapshots = queue.map { it.summary }
        PrintJobStateHolder.update { it.copy(queuedJobs = snapshots) }
        QueuePersistence.save(this, queue.map { it.toPersistedRecord() })
    }

    private fun parsePendingJob(intent: Intent): PendingJob {
        val jobId = intent.getStringExtra(EXTRA_JOB_ID)?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString()
        val target = PrinterTargetIdentity(
            vendorId = intent.getIntExtra(EXTRA_VENDOR_ID, 0),
            productId = intent.getIntExtra(EXTRA_PRODUCT_ID, 0),
            serial = intent.getStringExtra(EXTRA_DEVICE_SERIAL).orEmpty(),
            lastDeviceName = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty(),
        )
        val profile = CanonModelProfile.fromId(intent.getStringExtra(EXTRA_PROFILE_ID))
            ?: CanonModelProfile.G2000_G2010
        val jobKind = intent.getStringExtra(EXTRA_JOB_KIND) ?: KIND_PRINT

        if (jobKind == KIND_MAINTENANCE) {
            val action = MaintenanceAction.fromId(intent.getStringExtra(EXTRA_MAINT_ACTION))
            val inkGroup = InkGroup.fromId(intent.getStringExtra(EXTRA_MAINT_INK_GROUP))
            val protocolOverride = MaintenanceProtocol.fromId(intent.getStringExtra(EXTRA_MAINT_PROTOCOL))
            return PendingJob.Maintenance(
                jobId = jobId,
                target = target,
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
            reverseOrder = intent.getBooleanExtra(EXTRA_REVERSE_ORDER, profile.defaultReverseOrder),
        )

        val subtitle = "${options.paperSize.displayName} • ${options.printMode.displayName} • ${options.copies} ชุด"
        return PendingJob.Print(
            jobId = jobId,
            target = target,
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

    private fun PendingJob.toPersistedRecord(): PersistedJobRecord = when (this) {
        is PendingJob.Print -> {
            val (srcType, srcUri, backUri, idScale, idMono) = when (source) {
                is PrintSource.PdfUri -> SourceFields(SOURCE_PDF, source.uri.toString(), "", 100, false)
                is PrintSource.ImageUri -> SourceFields(SOURCE_IMAGE, source.uri.toString(), "", 100, false)
                is PrintSource.IdCardSheet -> SourceFields(
                    SOURCE_ID_CARD,
                    source.frontUri.toString(),
                    source.backUri?.toString().orEmpty(),
                    source.scalePercent,
                    source.highContrastMono,
                )
                is PrintSource.TestPage -> SourceFields(SOURCE_TEST, "", "", 100, false)
            }
            PersistedJobRecord(
                jobId = jobId,
                jobKind = KIND_PRINT,
                target = target,
                profileId = profile.id,
                sourceType = srcType,
                sourceUri = srcUri,
                sourceName = source.displayName,
                backUri = backUri,
                idScale = idScale,
                idMono = idMono,
                paperId = options.paperSize.id,
                modeId = options.printMode.id,
                copies = options.copies,
                pageRange = options.pageRange,
                scaleModeId = options.scaleMode.id,
                rotationDegrees = options.rotationDegrees,
                safeBottomMargin = options.safeBottomMargin,
                quietMode = options.quietMode,
                layoutModeId = options.layoutMode.id,
                reverseOrder = options.reverseOrder,
            )
        }
        is PendingJob.Maintenance -> PersistedJobRecord(
            jobId = jobId,
            jobKind = KIND_MAINTENANCE,
            target = target,
            profileId = profile.id,
            maintActionId = action.id,
            maintInkGroupId = inkGroup.id,
            maintProtocolId = protocolOverride.id,
        )
    }

    private data class SourceFields(
        val type: String,
        val uri: String,
        val backUri: String,
        val scale: Int,
        val mono: Boolean,
    )

    private fun PersistedJobRecord.toPendingJob(): PendingJob? {
        val resolvedProfile = CanonModelProfile.fromId(profileId) ?: CanonModelProfile.G2000_G2010
        if (jobKind == KIND_MAINTENANCE) {
            val action = MaintenanceAction.fromId(maintActionId)
            val inkGroup = InkGroup.fromId(maintInkGroupId)
            val protocolOverride = MaintenanceProtocol.fromId(maintProtocolId)
            return PendingJob.Maintenance(
                jobId = jobId,
                target = target,
                profile = resolvedProfile,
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

        val name = sourceName.ifBlank { "เอกสาร" }
        val source: PrintSource = when (sourceType) {
            SOURCE_PDF -> sourceUri.takeIf { it.isNotBlank() }?.let { PrintSource.PdfUri(Uri.parse(it), name) } ?: return null
            SOURCE_IMAGE -> sourceUri.takeIf { it.isNotBlank() }?.let { PrintSource.ImageUri(Uri.parse(it), name) } ?: return null
            SOURCE_ID_CARD -> sourceUri.takeIf { it.isNotBlank() }?.let {
                PrintSource.IdCardSheet(
                    frontUri = Uri.parse(it),
                    backUri = backUri.takeIf { b -> b.isNotBlank() }?.let(Uri::parse),
                    scalePercent = idScale,
                    highContrastMono = idMono,
                    displayName = name,
                )
            } ?: return null
            else -> PrintSource.TestPage
        }
        val options = PrintOptions(
            paperSize = PaperSize.fromId(paperId),
            printMode = PrintMode.fromId(modeId),
            copies = copies.coerceIn(1, 99),
            pageRange = pageRange,
            scaleMode = if (scaleModeId == ScaleMode.FILL.id) ScaleMode.FILL else ScaleMode.FIT,
            rotationDegrees = rotationDegrees,
            safeBottomMargin = safeBottomMargin,
            quietMode = quietMode,
            layoutMode = LayoutMode.fromId(layoutModeId),
            reverseOrder = reverseOrder,
        )
        val subtitle = "${options.paperSize.displayName} • ${options.printMode.displayName} • ${options.copies} ชุด"
        return PendingJob.Print(
            jobId = jobId,
            target = target,
            profile = resolvedProfile,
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

    private fun renewWakeLock() {
        val wl = activeWakeLock ?: return
        try {
            wl.acquire(WAKELOCK_TIMEOUT_MS)
        } catch (_: Exception) {
        }
        val held = try {
            wl.isHeld
        } catch (_: Exception) {
            false
        }
        PrintJobStateHolder.update { it.copy(wakeLockHeld = held) }
    }

    private fun processQueue() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PrintMe::UsbJobWakeLock").apply {
            setReferenceCounted(false)
        }
        activeWakeLock = wakeLock
        try {
            renewWakeLock()

            while (true) {
                val nextJob = synchronized(queueLock) {
                    val polled = queue.poll()
                    activePendingJobId = polled?.jobId
                    syncQueueStateLocked()
                    polled
                } ?: break

                renewWakeLock()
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
                    stopSelfResult(lastStartId)
                } else {
                    consumerJob = scope.launch { processQueue() }
                }
            }
        }
    }

    private fun executePrintJob(job: PendingJob.Print) {
        val cancelFlag = jobCancelFlags.computeIfAbsent(job.jobId) { AtomicBoolean(false) }
        setActiveSpoolUris(job.source)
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
                wakeLockHeld = activeWakeLock?.isHeld == true,
            )
        }
        updateNotification(
            title = job.source.displayName,
            text = "กำลังเชื่อมต่อเครื่องพิมพ์...",
            page = 0,
            total = 0,
            isMaintenance = false,
            jobId = job.jobId,
        )

        var lastTotalPages = 0
        var lastAlertMsg: String? = null
        var printerName = job.profile.displayName

        try {
            UsbSessionLock.withSession {
                val device = CanonUsbTransport.resolveTargetDevice(this, job.target)
                if (device == null || !CanonUsbTransport.usbManager(this).hasPermission(device)) {
                    val err = "ไม่พบเครื่องพิมพ์ USB เป้าหมาย หรือยังไม่ได้รับสิทธิ์เข้าถึง USB"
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
                        it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                    }
                    postAlertNotification("พิมพ์ไม่สำเร็จ", err)
                    return@withSession
                }

                if (CanonUsbTransport.isHpSmartInstallDevice(device)) {
                    val err = "เครื่อง HP LaserJet อยู่ในโหมด Smart Install (CD-ROM) — กรุณากด 'สลับเป็นโหมดเครื่องพิมพ์' ในหน้าหลักก่อนสั่งพิมพ์"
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
                        it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                    }
                    postAlertNotification("ต้องสลับโหมดเครื่องพิมพ์ HP", err)
                    return@withSession
                }

                var (detected, _) = CanonUsbTransport.probePrinterInfo(this, device)
                if (CanonMaintenance.isUnsupportedNcceModel(detected)) {
                    val err = CanonMaintenance.unsupportedModelReasonThai(detected)
                        ?: "เครื่องรุ่นนี้ (${detected.modelName}) ยังไม่รองรับการพิมพ์ในเวอร์ชันนี้"
                    prefs.recordPrintHistory(
                        PrintHistoryRecord(
                            timestampMs = System.currentTimeMillis(),
                            title = job.source.displayName,
                            printerName = detected.modelName.ifBlank { printerName },
                            pagesInfo = "${job.options.paperSize.id.uppercase()} • ${job.options.copies} ชุด",
                            success = false,
                        ),
                    )
                    PrintJobStateHolder.update {
                        it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                    }
                    postAlertNotification("รุ่นเครื่องไม่รองรับ", err)
                    return@withSession
                }

                var transport: CanonUsbTransport? = null
                try {
                    val openedTransport = CanonUsbTransport.open(this, device, job.profile.protocolFamily)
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
                    printerName = detected.modelName.ifBlank { job.profile.displayName }

                    if (CanonMaintenance.isUnsupportedNcceModel(detected)) {
                        val err = CanonMaintenance.unsupportedModelReasonThai(detected)
                            ?: "เครื่องรุ่นนี้ ($printerName) ยังไม่รองรับการพิมพ์ในเวอร์ชันนี้"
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
                            it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                        }
                        postAlertNotification("รุ่นเครื่องไม่รองรับ", err)
                        return@withSession
                    }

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
                    openedTransport.prepareForPrintJob(
                        cancelled = { cancelFlag.get() },
                        onWaitingBusy = { st ->
                            val waitMsg = "เครื่องพิมพ์กำลังทำงาน (${st.state.ifBlank { "Busy" }}) — รอให้พร้อมก่อนเริ่มพิมพ์..."
                            PrintJobStateHolder.update {
                                it.copy(
                                    progressMessage = waitMsg,
                                    printerStatusText = st.humanMessage,
                                    latestStatus = st,
                                )
                            }
                            updateNotification(job.source.displayName, waitMsg, 0, 0, isMaintenance = false, jobId = job.jobId)
                        },
                    )

                    val isCapt = job.profile.protocolFamily == PrinterProtocolFamily.CANON_CAPT
                    val out = if (isCapt) ByteArrayOutputStream(0) else openedTransport.outputStream { cancelFlag.get() }
                    DocumentPrintPipeline.streamToEncoder(
                        context = this,
                        source = job.source,
                        out = out,
                        profile = job.profile,
                        options = job.options,
                        onSync = if (job.profile.protocolFamily == PrinterProtocolFamily.CANON_BJRASTER3 ||
                            job.profile.protocolFamily == PrinterProtocolFamily.CANON_IVEC_PWG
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
                        onProgress = { cur, total, msg ->
                            if (total > 0) lastTotalPages = total
                            renewWakeLock()
                            PrintJobStateHolder.update {
                                it.copy(currentPage = cur, totalPages = total, progressMessage = msg)
                            }
                            updateNotification(job.source.displayName, msg, cur, total, isMaintenance = false, jobId = job.jobId)
                        },
                        cancelled = { cancelFlag.get() },
                    )

                    if (!cancelFlag.get()) {
                        openedTransport.awaitPrinterIdleAfterJob(
                            maxWaitMs = 45_000L,
                            cancelled = { cancelFlag.get() },
                            onWaiting = { st ->
                                val waitMsg = "เครื่องพิมพ์กำลังป้อนกระดาษหน้าสุดท้าย..."
                                PrintJobStateHolder.update {
                                    it.copy(
                                        progressMessage = waitMsg,
                                        printerStatusText = st.humanMessage,
                                        latestStatus = st,
                                    )
                                }
                                updateNotification(
                                    job.source.displayName,
                                    waitMsg,
                                    lastTotalPages,
                                    lastTotalPages,
                                    isMaintenance = false,
                                    jobId = job.jobId,
                                )
                            },
                        )
                    }

                    val pagesInfo = if (lastTotalPages > 0) {
                        "${job.options.paperSize.id.uppercase()} • $lastTotalPages แผ่น"
                    } else {
                        "${job.options.paperSize.id.uppercase()} • ${job.options.copies} ชุด"
                    }

                    if (cancelFlag.get()) {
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
                    if (cancelFlag.get()) {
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
                    } else {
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
                    }
                } finally {
                    try {
                        transport?.close()
                    } catch (_: Exception) {
                    }
                }
            }
        } finally {
            jobCancelFlags.remove(job.jobId)
            SpoolManager.cleanupSpoolSource(this, job.source)
            activeSpoolUriSet.clear()
        }
    }

    private fun executeMaintenanceJob(job: PendingJob.Maintenance) {
        val cancelFlag = jobCancelFlags.computeIfAbsent(job.jobId) { AtomicBoolean(false) }
        val isDeepClean = job.action == MaintenanceAction.CLEAN_DEEP
        val isStatusOnly = job.action == MaintenanceAction.STATUS_REFRESH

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
                wakeLockHeld = activeWakeLock?.isHeld == true,
            )
        }
        updateNotification(
            title = job.action.displayName,
            text = "กำลังเชื่อมต่อเครื่องพิมพ์...",
            page = 0,
            total = job.action.estimatedSeconds,
            isMaintenance = true,
            jobId = job.jobId,
        )

        var printerName = job.profile.displayName
        var protocolLabel = job.protocolOverride.displayName

        try {
            UsbSessionLock.withSession {
                val device = CanonUsbTransport.resolveTargetDevice(this, job.target)
                if (device == null || !CanonUsbTransport.usbManager(this).hasPermission(device)) {
                    val err = "ไม่พบเครื่องพิมพ์ USB เป้าหมาย หรือยังไม่ได้รับสิทธิ์เข้าถึง USB"
                    prefs.recordMaintenance(
                        MaintenanceRecord(
                            timestampMs = System.currentTimeMillis(),
                            printerName = printerName,
                            actionId = job.action.id,
                            actionTitle = job.action.displayName,
                            protocolUsed = protocolLabel,
                            success = false,
                            verified = false,
                        ),
                        isDeepClean = isDeepClean,
                    )
                    PrintJobStateHolder.update {
                        it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                    }
                    postAlertNotification("บำรุงรักษาไม่สำเร็จ", err)
                    return@withSession
                }

                if (CanonUsbTransport.isHpSmartInstallDevice(device)) {
                    val err = "เครื่อง HP LaserJet อยู่ในโหมด Smart Install (CD-ROM) — กรุณากด 'สลับเป็นโหมดเครื่องพิมพ์' ในหน้าหลักก่อน"
                    prefs.recordMaintenance(
                        MaintenanceRecord(
                            timestampMs = System.currentTimeMillis(),
                            printerName = printerName,
                            actionId = job.action.id,
                            actionTitle = job.action.displayName,
                            protocolUsed = protocolLabel,
                            success = false,
                            verified = false,
                        ),
                        isDeepClean = isDeepClean,
                    )
                    PrintJobStateHolder.update {
                        it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                    }
                    postAlertNotification("ต้องสลับโหมดเครื่องพิมพ์ HP", err)
                    return@withSession
                }

                var (detected, _) = CanonUsbTransport.probePrinterInfo(this, device)
                if (CanonMaintenance.isUnsupportedNcceModel(detected)) {
                    val err = CanonMaintenance.unsupportedModelReasonThai(detected)
                        ?: "เครื่องรุ่นนี้ (${detected.modelName}) ยังไม่รองรับคำสั่งบำรุงรักษาผ่าน USB ในเวอร์ชันนี้"
                    prefs.recordMaintenance(
                        MaintenanceRecord(
                            timestampMs = System.currentTimeMillis(),
                            printerName = detected.modelName.ifBlank { printerName },
                            actionId = job.action.id,
                            actionTitle = job.action.displayName,
                            protocolUsed = protocolLabel,
                            success = false,
                            verified = false,
                        ),
                        isDeepClean = isDeepClean,
                    )
                    PrintJobStateHolder.update {
                        it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                    }
                    postAlertNotification("รุ่นเครื่องไม่รองรับ", err)
                    return@withSession
                }

                var transport: CanonUsbTransport? = null
                try {
                    transport = CanonUsbTransport.open(this, device, job.profile.protocolFamily)
                    if (detected.rawDeviceId.isEmpty()) {
                        val rawDevId = try {
                            transport.readDeviceId()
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
                    printerName = detected.modelName.ifBlank { job.profile.displayName }

                    if (CanonMaintenance.isUnsupportedNcceModel(detected)) {
                        val err = CanonMaintenance.unsupportedModelReasonThai(detected)
                            ?: "เครื่องรุ่นนี้ ($printerName) ยังไม่รองรับคำสั่งบำรุงรักษาผ่าน USB ในเวอร์ชันนี้"
                        prefs.recordMaintenance(
                            MaintenanceRecord(
                                timestampMs = System.currentTimeMillis(),
                                printerName = printerName,
                                actionId = job.action.id,
                                actionTitle = job.action.displayName,
                                protocolUsed = protocolLabel,
                                success = false,
                                verified = false,
                            ),
                            isDeepClean = isDeepClean,
                        )
                        PrintJobStateHolder.update {
                            it.copy(isRunning = false, activeJobId = null, errorMessage = err)
                        }
                        postAlertNotification("รุ่นเครื่องไม่รองรับ", err)
                        return@withSession
                    }

                    val serialPart = detected.serial.ifBlank { job.target.serial }.ifBlank { "noserial" }
                    val devKey = "${device.vendorId}_${device.productId}_$serialPart"

                    val resolvedProtocol = CanonMaintenance.resolveProtocol(
                        profile = job.profile,
                        productId = device.productId,
                        modelName = printerName,
                        override = job.protocolOverride,
                    )
                    protocolLabel = resolvedProtocol.displayName

                    if (!CanonMaintenance.isActionSupported(job.action, resolvedProtocol)) {
                        val reason = CanonMaintenance.unsupportedActionReasonThai(job.action, resolvedProtocol)
                            ?: "โปรโตคอล ${resolvedProtocol.displayName} ไม่รองรับคำสั่ง '${job.action.displayName}' ผ่าน USB"
                        prefs.recordMaintenance(
                            MaintenanceRecord(
                                timestampMs = System.currentTimeMillis(),
                                printerName = printerName,
                                actionId = job.action.id,
                                actionTitle = job.action.displayName,
                                protocolUsed = protocolLabel,
                                success = false,
                                verified = false,
                            ),
                            isDeepClean = isDeepClean,
                        )
                        PrintJobStateHolder.update {
                            it.copy(isRunning = false, activeJobId = null, errorMessage = reason)
                        }
                        postAlertNotification("คำสั่งไม่รองรับบนโปรโตคอลนี้", reason)
                        return@withSession
                    }

                    if (isDeepClean) {
                        val remainingCooldownMs = prefs.getRemainingDeepCleanCooldownMs(devKey)
                        if (remainingCooldownMs > 0L) {
                            val remSec = (remainingCooldownMs + 999L) / 1000L
                            val mins = remSec / 60L
                            val secs = remSec % 60L
                            val errMsg = String.format(
                                Locale.US,
                                "กรุณาพักหัวพิมพ์ให้ครบ 10 นาทีก่อนสั่ง Deep Clean ซ้ำ (เหลืออีก %02d:%02d นาที)",
                                mins,
                                secs,
                            )
                            prefs.recordMaintenance(
                                MaintenanceRecord(
                                    timestampMs = System.currentTimeMillis(),
                                    printerName = printerName,
                                    actionId = job.action.id,
                                    actionTitle = job.action.displayName,
                                    protocolUsed = protocolLabel,
                                    success = false,
                                    verified = false,
                                ),
                                isDeepClean = true,
                            )
                            PrintJobStateHolder.update {
                                it.copy(isRunning = false, activeJobId = null, errorMessage = errMsg)
                            }
                            postAlertNotification("ยังไม่ครบเวลาพักหัวพิมพ์", errMsg)
                            return@withSession
                        }
                    }

                    val payload = CanonMaintenance.buildPayload(
                        action = job.action,
                        inkGroup = job.inkGroup,
                        resolvedProtocol = resolvedProtocol,
                    )

                    transport.onStatus = { status ->
                        PrintJobStateHolder.update {
                            it.copy(
                                printerStatusText = status.humanMessage,
                                latestStatus = status,
                            )
                        }
                    }

                    val execResult = transport.executeMaintenancePayload(
                        payload = payload,
                        waitSeconds = job.action.estimatedSeconds,
                        isStatusOnly = isStatusOnly,
                        cancelled = { cancelFlag.get() },
                        onPayloadSent = {
                            if (isDeepClean) {
                                prefs.markDeepCleanDispatched(devKey)
                            }
                        },
                        onTick = { elapsedSec, status ->
                            renewWakeLock()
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
                                title = job.action.displayName,
                                text = msg,
                                page = elapsedSec,
                                total = job.action.estimatedSeconds,
                                isMaintenance = true,
                                jobId = job.jobId,
                            )
                        },
                    )
                    val finalStatus = execResult.lastStatus
                    val verified = execResult.verifiedByPrinter

                    if (cancelFlag.get()) {
                        transport.cancelOnPrinter()
                        prefs.recordMaintenance(
                            MaintenanceRecord(
                                timestampMs = System.currentTimeMillis(),
                                printerName = printerName,
                                actionId = job.action.id,
                                actionTitle = job.action.displayName,
                                protocolUsed = protocolLabel,
                                success = false,
                                verified = false,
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
                                protocolUsed = protocolLabel,
                                success = false,
                                verified = verified,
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
                                protocolUsed = protocolLabel,
                                success = true,
                                verified = verified,
                            ),
                            isDeepClean = isDeepClean,
                        )
                        val doneMsg = when {
                            isStatusOnly -> finalStatus?.humanMessage
                                ?: "ส่งคำสั่งอ่านสถานะแล้ว (รุ่นนี้ไม่รองรับการอ่านกลับผ่าน USB)"
                            verified -> "${job.action.displayName} เสร็จเรียบร้อย"
                            else -> "ส่งคำสั่ง '${job.action.displayName}' แล้ว (เครื่องรุ่นนี้ไม่ส่งสถานะยืนยันกลับทาง USB — กรุณาดูไฟสถานะหน้าเครื่อง)"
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
                            protocolUsed = protocolLabel,
                            success = false,
                            verified = false,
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
                            protocolUsed = protocolLabel,
                            success = false,
                            verified = false,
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
        } finally {
            jobCancelFlags.remove(job.jobId)
        }
    }

    private fun setActiveSpoolUris(source: PrintSource) {
        activeSpoolUriSet.clear()
        when (source) {
            is PrintSource.TestPage -> Unit
            is PrintSource.PdfUri -> activeSpoolUriSet.add(source.uri.toString())
            is PrintSource.ImageUri -> activeSpoolUriSet.add(source.uri.toString())
            is PrintSource.IdCardSheet -> {
                activeSpoolUriSet.add(source.frontUri.toString())
                source.backUri?.let { activeSpoolUriSet.add(it.toString()) }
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
        jobId: String? = null,
    ) {
        if (!canPostNotifications()) return
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID, buildProgressNotification(title, text, page, total, isMaintenance, jobId))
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
        jobId: String? = null,
    ): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancelIntent = Intent(this, PrintJobForegroundService::class.java).apply {
            action = ACTION_CANCEL
            if (!jobId.isNullOrBlank()) {
                putExtra(EXTRA_JOB_ID, jobId)
            }
        }
        val cancelPi = PendingIntent.getService(
            this,
            2,
            cancelIntent,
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
        jobCancelFlags.values.forEach { it.set(true) }
        try {
            activeWakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        } catch (_: Exception) {
        }
        activeWakeLock = null
        activeSpoolUriSet.clear()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_JOBS = "printme_jobs"
        private const val CHANNEL_ALERTS = "printme_alerts"
        private const val NOTIF_ID = 4201
        private const val ALERT_NOTIF_ID = 4202
        private const val WAKELOCK_TIMEOUT_MS = 30 * 60 * 1000L

        const val ACTION_CANCEL = "io.printme.app.action.CANCEL_PRINT"
        const val ACTION_CLEAR_QUEUE = "io.printme.app.action.CLEAR_QUEUE"
        const val EXTRA_JOB_ID = "job_id"
        const val EXTRA_JOB_KIND = "job_kind"
        const val EXTRA_VENDOR_ID = "vendor_id"
        const val EXTRA_PRODUCT_ID = "product_id"
        const val EXTRA_DEVICE_SERIAL = "device_serial"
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
        const val EXTRA_REVERSE_ORDER = "reverse_order"
        const val EXTRA_MAINT_ACTION = "maint_action"
        const val EXTRA_MAINT_INK_GROUP = "maint_ink_group"
        const val EXTRA_MAINT_PROTOCOL = "maint_protocol"

        const val KIND_PRINT = "print"
        const val KIND_MAINTENANCE = "maintenance"

        const val SOURCE_PDF = "pdf"
        const val SOURCE_IMAGE = "image"
        const val SOURCE_ID_CARD = "id_card"
        const val SOURCE_TEST = "test"

        private val activeSpoolUriSet = ConcurrentHashMap.newKeySet<String>()

        internal fun activeSpoolUris(): Set<String> = activeSpoolUriSet.toSet()

        fun enqueueSpooledPrint(
            context: Context,
            target: PrinterTargetIdentity,
            profile: CanonModelProfile,
            spooledSource: PrintSource,
            options: PrintOptions,
        ) {
            val jobId = UUID.randomUUID().toString()
            val intent = Intent(context, PrintJobForegroundService::class.java).apply {
                putExtra(EXTRA_JOB_ID, jobId)
                putExtra(EXTRA_JOB_KIND, KIND_PRINT)
                putExtra(EXTRA_VENDOR_ID, target.vendorId)
                putExtra(EXTRA_PRODUCT_ID, target.productId)
                putExtra(EXTRA_DEVICE_SERIAL, target.serial)
                putExtra(EXTRA_DEVICE_NAME, target.lastDeviceName)
                putExtra(EXTRA_PROFILE_ID, profile.id)
                when (spooledSource) {
                    is PrintSource.PdfUri -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_PDF)
                        putExtra(EXTRA_SOURCE_URI, spooledSource.uri.toString())
                        putExtra(EXTRA_SOURCE_NAME, spooledSource.displayName)
                    }
                    is PrintSource.ImageUri -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_IMAGE)
                        putExtra(EXTRA_SOURCE_URI, spooledSource.uri.toString())
                        putExtra(EXTRA_SOURCE_NAME, spooledSource.displayName)
                    }
                    is PrintSource.IdCardSheet -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_ID_CARD)
                        putExtra(EXTRA_SOURCE_URI, spooledSource.frontUri.toString())
                        spooledSource.backUri?.let { putExtra(EXTRA_BACK_URI, it.toString()) }
                        putExtra(EXTRA_ID_SCALE, spooledSource.scalePercent)
                        putExtra(EXTRA_ID_MONO, spooledSource.highContrastMono)
                        putExtra(EXTRA_SOURCE_NAME, spooledSource.displayName)
                    }
                    is PrintSource.TestPage -> {
                        putExtra(EXTRA_SOURCE_TYPE, SOURCE_TEST)
                        putExtra(EXTRA_SOURCE_NAME, spooledSource.displayName)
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
                putExtra(EXTRA_REVERSE_ORDER, options.reverseOrder)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun startMaintenance(
            context: Context,
            target: PrinterTargetIdentity,
            profile: CanonModelProfile,
            action: MaintenanceAction,
            inkGroup: InkGroup = InkGroup.ALL,
            protocolOverride: MaintenanceProtocol = MaintenanceProtocol.AUTO,
        ) {
            val jobId = UUID.randomUUID().toString()
            val intent = Intent(context, PrintJobForegroundService::class.java).apply {
                putExtra(EXTRA_JOB_ID, jobId)
                putExtra(EXTRA_JOB_KIND, KIND_MAINTENANCE)
                putExtra(EXTRA_VENDOR_ID, target.vendorId)
                putExtra(EXTRA_PRODUCT_ID, target.productId)
                putExtra(EXTRA_DEVICE_SERIAL, target.serial)
                putExtra(EXTRA_DEVICE_NAME, target.lastDeviceName)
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
