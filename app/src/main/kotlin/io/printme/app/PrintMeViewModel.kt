// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.printme.app.prefs.MaintenanceRecord
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.prefs.PrintMePreferences
import io.printme.app.render.DocumentPrintPipeline
import io.printme.app.render.IdCardPhoto
import io.printme.app.render.PrintSource
import io.printme.app.service.ActivePrintJobState
import io.printme.app.service.PrintJobForegroundService
import io.printme.app.service.PrintJobStateHolder
import io.printme.app.service.SpoolManager
import io.printme.app.ui.PrintMeCameraFileProvider
import io.printme.app.update.AppUpdater
import io.printme.app.update.ReleaseInfo
import io.printme.app.update.UpdateCheckResult
import io.printme.app.update.UpdateInstallResult
import io.printme.app.usb.CanonUsbTransport
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.app.usb.PrinterTargetIdentity
import io.printme.app.usb.UsbPrinterMonitor
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.InkGroup
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.MaintenanceAction
import io.printme.canonbjl.MaintenanceProtocol
import io.printme.canonbjl.PageSelectionSummary
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintJobCalculator
import io.printme.canonbjl.PrintOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

enum class AppTab {
    PRINT,
    MAINTENANCE,
    SETTINGS,
}

enum class AppScreen {
    HOME,
    PRINTER_SELECT,
    PREVIEW,
    MAINTENANCE,
    ID_CARD,
}

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val release: ReleaseInfo) : UpdateUiState
    data class UpToDate(val latestTag: String) : UpdateUiState
    data class Downloading(val release: ReleaseInfo, val progress: Int) : UpdateUiState
    data class NeedsPermission(val release: ReleaseInfo) : UpdateUiState
    data class Message(val text: String, val isError: Boolean) : UpdateUiState
}

class PrintMeViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val prefs = PrintMePreferences(appContext)

    private val monitor = UsbPrinterMonitor(appContext) { devKey ->
        prefs.getProfileOverride(devKey)
    }

    val printers: StateFlow<List<ConnectedPrinterUi>> = monitor.printers
    val jobState: StateFlow<ActivePrintJobState> = PrintJobStateHolder.state

    private val _activeTab = MutableStateFlow(AppTab.PRINT)
    val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

    private val _currentScreen = MutableStateFlow(AppScreen.HOME)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _selectedPrinterKey = MutableStateFlow(prefs.getSelectedPrinterKey())
    val selectedPrinterKey: StateFlow<String?> = _selectedPrinterKey.asStateFlow()

    private val _selectedSource = MutableStateFlow<PrintSource?>(null)
    val selectedSource: StateFlow<PrintSource?> = _selectedSource.asStateFlow()

    private val _options = MutableStateFlow(
        PrintOptions(
            paperSize = prefs.getLastSelectedPaper(),
            printMode = prefs.getLastPrintMode(),
            scaleMode = prefs.getLastScaleMode(),
            safeBottomMargin = prefs.getSafeBottomMarginForDevice(prefs.getSelectedPrinterKey(), true),
            quietMode = prefs.getQuietMode(),
            layoutMode = prefs.getLastLayoutMode(),
            reverseOrder = prefs.getReverseOrderForDevice(prefs.getSelectedPrinterKey(), false),
        ),
    )
    val options: StateFlow<PrintOptions> = _options.asStateFlow()

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _previewPageIndex = MutableStateFlow(0)
    val previewPageIndex: StateFlow<Int> = _previewPageIndex.asStateFlow()

    private val _totalPages = MutableStateFlow(1)
    val totalPages: StateFlow<Int> = _totalPages.asStateFlow()

    private val _rawPageCount = MutableStateFlow(1)
    val rawPageCount: StateFlow<Int> = _rawPageCount.asStateFlow()

    private val _previewLoading = MutableStateFlow(false)
    val previewLoading: StateFlow<Boolean> = _previewLoading.asStateFlow()

    private val _isProbingStatus = MutableStateFlow(false)
    val isProbingStatus: StateFlow<Boolean> = _isProbingStatus.asStateFlow()

    private val _isEnqueueing = MutableStateFlow(false)
    val isEnqueueing: StateFlow<Boolean> = _isEnqueueing.asStateFlow()

    private val _githubRepo = MutableStateFlow(prefs.getGithubRepo(BuildConfig.DEFAULT_GITHUB_REPO))
    val githubRepo: StateFlow<String> = _githubRepo.asStateFlow()

    private val _updateUi = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateUi: StateFlow<UpdateUiState> = _updateUi.asStateFlow()

    private val _availableUpdateBadge = MutableStateFlow<ReleaseInfo?>(null)
    val availableUpdateBadge: StateFlow<ReleaseInfo?> = _availableUpdateBadge.asStateFlow()

    private val _autoCheckUpdates = MutableStateFlow(prefs.getAutoCheckUpdates())
    val autoCheckUpdates: StateFlow<Boolean> = _autoCheckUpdates.asStateFlow()

    private val _isBatteryUnrestricted = MutableStateFlow(checkBatteryIgnoring())
    val isBatteryUnrestricted: StateFlow<Boolean> = _isBatteryUnrestricted.asStateFlow()

    private val _maintenanceHistory = MutableStateFlow(prefs.getMaintenanceHistory())
    val maintenanceHistory: StateFlow<List<MaintenanceRecord>> = _maintenanceHistory.asStateFlow()

    private val _printHistory = MutableStateFlow(prefs.getPrintHistory())
    val printHistory: StateFlow<List<PrintHistoryRecord>> = _printHistory.asStateFlow()

    private val _deepCleanRestRemainingSec = MutableStateFlow(computeDeepCleanRemainingSec())
    val deepCleanRestRemainingSec: StateFlow<Long> = _deepCleanRestRemainingSec.asStateFlow()

    private val _protocolOverrides = MutableStateFlow<Map<String, MaintenanceProtocol>>(emptyMap())
    val protocolOverrides: StateFlow<Map<String, MaintenanceProtocol>> = _protocolOverrides.asStateFlow()

    private val _idCardFront = MutableStateFlow<IdCardPhoto?>(null)
    internal val idCardFront: StateFlow<IdCardPhoto?> = _idCardFront.asStateFlow()

    private val _idCardBack = MutableStateFlow<IdCardPhoto?>(null)
    internal val idCardBack: StateFlow<IdCardPhoto?> = _idCardBack.asStateFlow()

    private var updateCheckJob: Job? = null
    private var updateInstallJob: Job? = null
    private var deepCleanTickerJob: Job? = null
    private var previewJob: Job? = null
    private var previewSeq = 0L
    private var returnScreenAfterPrinterSelect: AppScreen? = null
    private var returnScreenAfterPreview: AppScreen = AppScreen.HOME
    private var lastActivePrinterKey: String? = null
    private var lastActivePrinterHasPerm: Boolean = false
    private val lastProbeAtMsByKey = ConcurrentHashMap<String, Long>()

    init {
        monitor.start()
        refreshBatteryStatus()
        startDeepCleanTickerIfNeeded()
        observeJobCompletions()
        observePrintersForProtocolMap()
        maybeRunSilentUpdateCheck()
        viewModelScope.launch(Dispatchers.IO) {
            SpoolManager.pruneOrphanedSpoolFiles(appContext)
            PrintMeCameraFileProvider.pruneOldCaptures(appContext)
        }
    }

    override fun onCleared() {
        monitor.stop()
        super.onCleared()
    }

    fun resolveActivePrinter(list: List<ConnectedPrinterUi> = printers.value): ConnectedPrinterUi? {
        val preferredKey = _selectedPrinterKey.value
        if (!preferredKey.isNullOrBlank()) {
            list.firstOrNull { it.deviceKey == preferredKey }?.let { return it }
        }
        return list.firstOrNull()
    }

    private fun coerceOptionsForPrinter(opts: PrintOptions, printer: ConnectedPrinterUi?): PrintOptions {
        if (printer == null) return opts
        val profile = printer.effectiveProfile
        var updated = opts
        if (!profile.supportsColor && updated.printMode.isColor) {
            updated = updated.copy(
                printMode = PrintJobCalculator.resolvePrintMode(isColor = false, dpi = updated.printMode.dpi),
            )
        }
        if (!profile.supportsQuietMode && updated.quietMode) {
            updated = updated.copy(quietMode = false)
        }
        return updated
    }

    private fun observePrintersForProtocolMap() {
        viewModelScope.launch {
            monitor.printers.collect { list ->
                if (list.isNotEmpty()) {
                    val updated = _protocolOverrides.value.toMutableMap()
                    var changed = false
                    for (printer in list) {
                        if (!updated.containsKey(printer.deviceKey)) {
                            updated[printer.deviceKey] = prefs.getMaintenanceProtocol(printer.deviceKey)
                            changed = true
                        }
                    }
                    if (changed) {
                        _protocolOverrides.value = updated
                    }
                }

                val activePrinter = resolveActivePrinter(list)
                val activeKey = activePrinter?.deviceKey
                val activeHasPerm = activePrinter?.hasPermission == true
                val keyChanged = activeKey != lastActivePrinterKey
                val permNewlyGranted = !keyChanged && !lastActivePrinterHasPerm && activeHasPerm

                if (keyChanged) {
                    lastActivePrinterKey = activeKey
                    if (!jobState.value.isRunning) {
                        PrintJobStateHolder.update {
                            it.copy(latestStatus = null, printerStatusText = null)
                        }
                    }
                    if (activePrinter != null) {
                        val resolvedMargin = prefs.getSafeBottomMarginForDevice(
                            activePrinter.deviceKey,
                            activePrinter.effectiveProfile.defaultSafeBottomMargin,
                        )
                        val resolvedReverse = prefs.getReverseOrderForDevice(
                            activePrinter.deviceKey,
                            activePrinter.effectiveProfile.defaultReverseOrder,
                        )
                        val coerced = coerceOptionsForPrinter(
                            _options.value.copy(
                                safeBottomMargin = resolvedMargin,
                                reverseOrder = resolvedReverse,
                            ),
                            activePrinter,
                        )
                        if (_options.value != coerced) {
                            _options.value = coerced
                            if (_selectedSource.value != null) {
                                regeneratePreview()
                            }
                        }
                    }
                    startDeepCleanTickerIfNeeded()
                }
                lastActivePrinterHasPerm = activeHasPerm

                if ((keyChanged || permNewlyGranted) &&
                    activePrinter != null &&
                    activePrinter.hasPermission &&
                    !activePrinter.isSmartInstallMode &&
                    !CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected)
                ) {
                    probeActivePrinterStatus(force = false)
                    if (_currentScreen.value == AppScreen.PRINTER_SELECT &&
                        returnScreenAfterPrinterSelect == AppScreen.PREVIEW &&
                        list.size == 1
                    ) {
                        closePrinterSelectorScreen()
                    }
                }
            }
        }
    }

    private fun observeJobCompletions() {
        viewModelScope.launch {
            var wasRunning = jobState.value.isRunning
            var lastFinished = jobState.value.finishedMessage
            var lastError = jobState.value.errorMessage
            jobState.collect { st ->
                val runningChanged = wasRunning != st.isRunning
                val messageChanged = st.finishedMessage != lastFinished || st.errorMessage != lastError
                if (runningChanged || messageChanged) {
                    refreshHistories()
                } else {
                    startDeepCleanTickerIfNeeded()
                }
                wasRunning = st.isRunning
                lastFinished = st.finishedMessage
                lastError = st.errorMessage
            }
        }
    }

    private fun maybeRunSilentUpdateCheck() {
        if (!BuildConfig.SELF_UPDATE_ENABLED || !AppUpdater.isSupported || !prefs.getAutoCheckUpdates()) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLastUpdateCheckMs() < AUTO_CHECK_INTERVAL_MS) return
        val repo = _githubRepo.value.trim()
        if (repo.isBlank()) return

        updateCheckJob = viewModelScope.launch {
            prefs.setLastUpdateCheckMs(now)
            when (val res = AppUpdater.checkLatestRelease(repo, BuildConfig.VERSION_NAME)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _availableUpdateBadge.value = res.release
                }
                is UpdateCheckResult.UpToDate -> {
                    _availableUpdateBadge.value = null
                }
                is UpdateCheckResult.Error -> Unit
            }
        }
    }

    private fun checkBatteryIgnoring(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: true
    }

    fun refreshBatteryStatus() {
        _isBatteryUnrestricted.value = checkBatteryIgnoring()
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings() {
        val requestIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${appContext.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            appContext.startActivity(requestIntent)
            return
        } catch (_: Exception) {
        }
        try {
            val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(fallback)
        } catch (_: Exception) {
            val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${appContext.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(appDetails)
        }
    }

    fun refreshHistories() {
        _maintenanceHistory.value = prefs.getMaintenanceHistory()
        _printHistory.value = prefs.getPrintHistory()
        startDeepCleanTickerIfNeeded()
    }

    private fun activePrinterDeviceKey(): String? = resolveActivePrinter()?.deviceKey

    fun deepCleanCount24h(): Int = prefs.getDeepCleanCountLast24h(activePrinterDeviceKey())

    private fun computeDeepCleanRemainingSec(): Long {
        val remainingMs = prefs.getRemainingDeepCleanCooldownMs(activePrinterDeviceKey())
        return if (remainingMs > 0L) (remainingMs + 999L) / 1000L else 0L
    }

    private fun startDeepCleanTickerIfNeeded() {
        val initial = computeDeepCleanRemainingSec()
        _deepCleanRestRemainingSec.value = initial
        if (initial <= 0L) {
            deepCleanTickerJob?.cancel()
            deepCleanTickerJob = null
            return
        }
        if (deepCleanTickerJob?.isActive == true) return
        deepCleanTickerJob = viewModelScope.launch {
            while (true) {
                val sec = computeDeepCleanRemainingSec()
                _deepCleanRestRemainingSec.value = sec
                if (sec <= 0L) break
                delay(1000L)
            }
        }
    }

    fun getMaintenanceProtocol(printer: ConnectedPrinterUi): MaintenanceProtocol {
        return _protocolOverrides.value[printer.deviceKey]
            ?: prefs.getMaintenanceProtocol(printer.deviceKey)
    }

    fun setMaintenanceProtocol(printer: ConnectedPrinterUi, protocol: MaintenanceProtocol) {
        prefs.setMaintenanceProtocol(printer.deviceKey, protocol)
        _protocolOverrides.value = _protocolOverrides.value + (printer.deviceKey to protocol)
    }

    fun openPrinterSelectorScreen() {
        val cur = _currentScreen.value
        if (cur != AppScreen.PRINTER_SELECT) {
            returnScreenAfterPrinterSelect = cur
        }
        _currentScreen.value = AppScreen.PRINTER_SELECT
    }

    fun closePrinterSelectorScreen() {
        val target = returnScreenAfterPrinterSelect?.takeIf { it != AppScreen.PRINTER_SELECT }
            ?: AppScreen.HOME
        returnScreenAfterPrinterSelect = null
        _currentScreen.value = target
    }

    fun selectPrinter(printer: ConnectedPrinterUi) {
        val prevActiveKey = resolveActivePrinter()?.deviceKey
        _selectedPrinterKey.value = printer.deviceKey
        prefs.setSelectedPrinterKey(printer.deviceKey)
        lastActivePrinterKey = printer.deviceKey
        lastActivePrinterHasPerm = printer.hasPermission

        val resolvedSafeMargin = prefs.getSafeBottomMarginForDevice(
            printer.deviceKey,
            printer.effectiveProfile.defaultSafeBottomMargin,
        )
        val resolvedReverse = prefs.getReverseOrderForDevice(
            printer.deviceKey,
            printer.effectiveProfile.defaultReverseOrder,
        )
        val coerced = coerceOptionsForPrinter(
            _options.value.copy(
                safeBottomMargin = resolvedSafeMargin,
                reverseOrder = resolvedReverse,
            ),
            printer,
        )
        if (_options.value != coerced) {
            _options.value = coerced
            if (_selectedSource.value != null) {
                regeneratePreview()
            }
        }
        if (!jobState.value.isRunning && prevActiveKey != printer.deviceKey) {
            PrintJobStateHolder.update { it.copy(latestStatus = null, printerStatusText = null) }
        }
        startDeepCleanTickerIfNeeded()
        probeActivePrinterStatus(force = true)

        val returnScreen = returnScreenAfterPrinterSelect
        returnScreenAfterPrinterSelect = null
        if (returnScreen != null && returnScreen != AppScreen.PRINTER_SELECT) {
            _currentScreen.value = returnScreen
        }
    }

    fun probeActivePrinterStatus(force: Boolean = false) {
        val activePrinter = resolveActivePrinter() ?: return
        if (!activePrinter.hasPermission ||
            activePrinter.isSmartInstallMode ||
            CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected) ||
            jobState.value.isRunning ||
            _isProbingStatus.value
        ) {
            return
        }
        val devKey = activePrinter.deviceKey
        val now = System.currentTimeMillis()
        val lastProbeMs = lastProbeAtMsByKey[devKey] ?: 0L
        if (!force && now - lastProbeMs < STATUS_PROBE_DEBOUNCE_MS) {
            return
        }
        if (!_isProbingStatus.compareAndSet(expect = false, update = true)) {
            return
        }
        lastProbeAtMsByKey[devKey] = now
        val protocolFamily = activePrinter.effectiveProfile.protocolFamily
        viewModelScope.launch {
            try {
                val probed = withContext(Dispatchers.IO) {
                    CanonUsbTransport.probeQuickStatus(
                        context = appContext,
                        device = activePrinter.device,
                        protocolFamily = protocolFamily,
                    )
                }
                if (probed != null && resolveActivePrinter()?.deviceKey == devKey && !jobState.value.isRunning) {
                    PrintJobStateHolder.update {
                        it.copy(
                            latestStatus = probed,
                            printerStatusText = probed.humanMessage,
                        )
                    }
                }
            } finally {
                _isProbingStatus.value = false
            }
        }
    }

    fun switchHpSmartInstall(printer: ConnectedPrinterUi) {
        if (!printer.hasPermission) {
            requestUsbPermission(printer)
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = "กรุณากด 'อนุญาต' ในกล่องสิทธิ์ USB แล้วกดสลับโหมดเครื่องพิมพ์อีกครั้ง",
                )
            }
            return
        }
        viewModelScope.launch {
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = null,
                )
            }
            val switched = withContext(Dispatchers.IO) {
                CanonUsbTransport.switchHpSmartInstallToPrinterMode(appContext, printer.device)
            }
            if (switched) {
                delay(1500L)
                monitor.refresh()
                PrintJobStateHolder.update {
                    it.copy(
                        finishedMessage = "ส่งคำสั่งสลับโหมดเครื่องพิมพ์ HP แล้ว — กำลังตรวจจับพอร์ต USB ใหม่",
                        errorMessage = null,
                    )
                }
            } else {
                PrintJobStateHolder.update {
                    it.copy(
                        finishedMessage = null,
                        errorMessage = "ไม่สามารถสลับโหมด HP Smart Install ได้ กรุณาถอดแล้วเสียบสาย USB OTG ใหม่",
                    )
                }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        returnScreenAfterPrinterSelect = null
        _activeTab.value = tab
        _currentScreen.value = AppScreen.HOME
        if (tab == AppTab.MAINTENANCE || tab == AppTab.SETTINGS) {
            refreshHistories()
            refreshBatteryStatus()
        }
    }

    fun openMaintenanceScreen() {
        returnScreenAfterPrinterSelect = null
        refreshHistories()
        _activeTab.value = AppTab.MAINTENANCE
        _currentScreen.value = AppScreen.HOME
    }

    fun openSettingsTab() {
        returnScreenAfterPrinterSelect = null
        refreshHistories()
        refreshBatteryStatus()
        _activeTab.value = AppTab.SETTINGS
        _currentScreen.value = AppScreen.HOME
    }

    fun openIdCardScreen() {
        returnScreenAfterPrinterSelect = null
        _currentScreen.value = AppScreen.ID_CARD
    }

    internal fun setIdCardFront(photo: IdCardPhoto?) {
        _idCardFront.value = photo
    }

    internal fun setIdCardBack(photo: IdCardPhoto?) {
        _idCardBack.value = photo
    }

    fun openIdCardPreview(scalePercent: Int, highContrastMono: Boolean) {
        val front = _idCardFront.value ?: return
        returnScreenAfterPreview = AppScreen.ID_CARD
        selectSource(
            PrintSource.IdCardSheet(
                frontUri = front.printUri,
                backUri = _idCardBack.value?.printUri,
                scalePercent = scalePercent,
                highContrastMono = highContrastMono,
            ),
        )
    }

    fun navigateHome() {
        when (_currentScreen.value) {
            AppScreen.PREVIEW -> closePreview()
            AppScreen.PRINTER_SELECT -> closePrinterSelectorScreen()
            AppScreen.ID_CARD -> _currentScreen.value = AppScreen.HOME
            AppScreen.MAINTENANCE -> {
                _activeTab.value = AppTab.PRINT
                _currentScreen.value = AppScreen.HOME
            }
            AppScreen.HOME -> {
                if (_activeTab.value != AppTab.PRINT) {
                    _activeTab.value = AppTab.PRINT
                }
            }
        }
    }

    fun returnHomeFromPreview() {
        returnScreenAfterPreview = AppScreen.HOME
        _activeTab.value = AppTab.PRINT
        closePreview()
    }

    fun clearPrintHistory() {
        prefs.clearPrintHistory()
        _printHistory.value = emptyList()
    }

    fun refreshPrinters() {
        viewModelScope.launch {
            monitor.refresh()
        }
    }

    fun requestUsbPermission(printer: ConnectedPrinterUi) {
        CanonUsbTransport.requestPermission(appContext, printer.device)
    }

    fun setProfileOverride(printer: ConnectedPrinterUi, profile: CanonModelProfile?) {
        prefs.setProfileOverride(printer.deviceKey, profile)
        if (profile != null) {
            prefs.setSafeBottomMarginForDevice(printer.deviceKey, profile.defaultSafeBottomMargin)
            prefs.setReverseOrderForDevice(printer.deviceKey, profile.defaultReverseOrder)
            if (printer.deviceKey == resolveActivePrinter()?.deviceKey) {
                val coerced = coerceOptionsForPrinter(
                    _options.value.copy(
                        safeBottomMargin = profile.defaultSafeBottomMargin,
                        reverseOrder = profile.defaultReverseOrder,
                    ),
                    printer.copy(effectiveProfile = profile),
                )
                _options.value = coerced
                if (_selectedSource.value != null) {
                    regeneratePreview()
                }
            }
        }
        monitor.requestRefresh()
    }

    fun selectPdfUri(uri: Uri) {
        returnScreenAfterPreview = AppScreen.HOME
        val name = DocumentPrintPipeline.queryDisplayName(appContext, uri, "document.pdf")
        selectSource(PrintSource.PdfUri(uri, name))
    }

    fun selectImageUri(uri: Uri) {
        returnScreenAfterPreview = AppScreen.HOME
        val name = DocumentPrintPipeline.queryDisplayName(appContext, uri, "image.jpg")
        selectSource(PrintSource.ImageUri(uri, name))
    }

    fun selectTestPage() {
        returnScreenAfterPreview = AppScreen.HOME
        selectSource(PrintSource.TestPage)
    }

    private fun selectSource(source: PrintSource) {
        PrintJobStateHolder.clearBanner()
        returnScreenAfterPrinterSelect = null
        val activePrinter = resolveActivePrinter()
        val defaultSafeMargin = activePrinter?.effectiveProfile?.defaultSafeBottomMargin
            ?: prefs.getSafeBottomMargin(true)
        val defaultReverse = activePrinter?.effectiveProfile?.defaultReverseOrder
            ?: prefs.getReverseOrder(false)
        val rawOptions = PrintOptions(
            paperSize = if (source is PrintSource.IdCardSheet) PaperSize.A4 else prefs.getLastSelectedPaper(),
            printMode = prefs.getLastPrintMode(),
            copies = 1,
            pageRange = "",
            scaleMode = prefs.getLastScaleMode(),
            rotationDegrees = 0,
            safeBottomMargin = prefs.getSafeBottomMarginForDevice(activePrinter?.deviceKey, defaultSafeMargin),
            quietMode = prefs.getQuietMode(),
            layoutMode = if (source is PrintSource.PdfUri) prefs.getLastLayoutMode() else LayoutMode.SINGLE,
            reverseOrder = prefs.getReverseOrderForDevice(activePrinter?.deviceKey, defaultReverse),
        )
        _options.value = coerceOptionsForPrinter(rawOptions, activePrinter)
        _selectedSource.value = source
        _currentScreen.value = AppScreen.PREVIEW
        _previewPageIndex.value = 0
        _totalPages.value = 1
        _rawPageCount.value = 1
        regeneratePreview()
    }

    fun closePreview() {
        ++previewSeq
        previewJob?.cancel()
        _previewLoading.value = false
        _selectedSource.value = null
        _previewBitmap.value = null
        _previewPageIndex.value = 0
        _totalPages.value = 1
        _rawPageCount.value = 1
        val target = returnScreenAfterPreview
        returnScreenAfterPreview = AppScreen.HOME
        _currentScreen.value = target
    }

    fun setPreviewPage(index: Int) {
        val clamped = index.coerceIn(0, maxOf(0, _totalPages.value - 1))
        if (clamped != _previewPageIndex.value) {
            _previewPageIndex.value = clamped
            regeneratePreview()
        }
    }

    fun selectCurrentPreviewPageOnly() {
        val spec = PrintJobCalculator.currentPageRangeSpec(
            rawPageCount = _rawPageCount.value,
            previewPageIndex = _previewPageIndex.value,
            options = _options.value,
        )
        updateOptions { it.copy(pageRange = spec) }
    }

    fun updateOptions(transform: (PrintOptions) -> PrintOptions) {
        val activePrinter = resolveActivePrinter()
        val prev = _options.value
        val next = coerceOptionsForPrinter(transform(prev), activePrinter)
        _options.value = next
        val src = _selectedSource.value
        if (src !is PrintSource.IdCardSheet) {
            prefs.setLastSelectedPaper(next.paperSize)
        }
        prefs.setLastPrintMode(next.printMode)
        prefs.setLastScaleMode(next.scaleMode)
        prefs.setSafeBottomMarginForDevice(activePrinterDeviceKey(), next.safeBottomMargin)
        if (next.reverseOrder != prev.reverseOrder) {
            prefs.setReverseOrderForDevice(activePrinterDeviceKey(), next.reverseOrder)
        }
        if (activePrinter == null || activePrinter.effectiveProfile.supportsQuietMode) {
            prefs.setQuietMode(next.quietMode)
        }
        if (src is PrintSource.PdfUri) {
            prefs.setLastLayoutMode(next.layoutMode)
        }
        if (src != null && PrintJobCalculator.requiresPreviewBitmapRegen(prev, next)) {
            if (next.pageRange != prev.pageRange || next.layoutMode != prev.layoutMode) {
                _previewPageIndex.value = 0
            }
            val isPageRangeOnlyEdit = next.pageRange != prev.pageRange &&
                prev.copy(pageRange = next.pageRange) == next
            regeneratePreview(debounceMs = if (isPageRangeOnlyEdit) 300L else 0L)
        }
    }

    private fun regeneratePreview(debounceMs: Long = 0L) {
        val src = _selectedSource.value ?: return
        val opts = _options.value
        val pageIdx = _previewPageIndex.value
        val seq = ++previewSeq
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            if (debounceMs > 0L) {
                delay(debounceMs)
            }
            if (seq != previewSeq) return@launch
            _previewLoading.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    DocumentPrintPipeline.renderPreview(appContext, src, pageIdx, opts)
                }
                if (seq == previewSeq) {
                    _rawPageCount.value = result.rawPageCount
                    _totalPages.value = result.totalPages
                    _previewPageIndex.value = pageIdx.coerceIn(0, maxOf(0, result.totalPages - 1))
                    _previewBitmap.value = result.bitmap
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (seq == previewSeq) {
                    PrintJobStateHolder.update {
                        it.copy(errorMessage = "ไม่สามารถแสดงตัวอย่างเอกสารได้: ${e.message}")
                    }
                }
            } finally {
                if (seq == previewSeq) {
                    _previewLoading.value = false
                }
            }
        }
    }

    fun startPrint() {
        if (_isEnqueueing.value) return
        val src = _selectedSource.value ?: return
        val printer = resolveActivePrinter()
        if (printer == null) {
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = "ไม่พบเครื่องพิมพ์ USB — กรุณาเสียบสาย USB OTG ก่อนสั่งพิมพ์",
                )
            }
            return
        }
        if (!printer.hasPermission) {
            requestUsbPermission(printer)
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = "กรุณากด 'อนุญาต' ในกล่องสิทธิ์ USB แล้วกดสั่งพิมพ์อีกครั้ง",
                )
            }
            return
        }
        if (printer.isSmartInstallMode) {
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = "เครื่อง HP LaserJet อยู่ในโหมด Smart Install (CD-ROM) — กรุณากด 'สลับเป็นโหมดเครื่องพิมพ์' ก่อนสั่งพิมพ์",
                )
            }
            return
        }
        if (CanonMaintenance.isUnsupportedNcceModel(printer.detected)) {
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = CanonMaintenance.unsupportedModelReasonThai(printer.detected)
                        ?: "เครื่องรุ่นนี้ยังไม่รองรับการพิมพ์ในเวอร์ชันนี้",
                )
            }
            return
        }
        val evaluation = PrintJobCalculator.evaluate(
            rawPageCount = _rawPageCount.value,
            isPdf = src is PrintSource.PdfUri,
            options = _options.value,
        )
        if (evaluation is PageSelectionSummary.Invalid) {
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = evaluation.errorMessage,
                )
            }
            return
        }
        PrintJobStateHolder.clearBanner()
        val optionsSnapshot = coerceOptionsForPrinter(_options.value, printer)
        val target = PrinterTargetIdentity(
            vendorId = printer.device.vendorId,
            productId = printer.device.productId,
            serial = printer.detected.serial,
            lastDeviceName = printer.device.deviceName,
        )
        viewModelScope.launch {
            _isEnqueueing.value = true
            try {
                val spooled = SpoolManager.spoolSourceStrict(appContext, src)
                PrintJobForegroundService.enqueueSpooledPrint(
                    context = appContext,
                    target = target,
                    profile = printer.effectiveProfile,
                    spooledSource = spooled,
                    options = optionsSnapshot,
                )
            } catch (e: Exception) {
                PrintJobStateHolder.update {
                    it.copy(
                        finishedMessage = null,
                        errorMessage = e.message ?: "ไม่สามารถเตรียมไฟล์เข้าคิวพิมพ์ได้ (${e.javaClass.simpleName})",
                    )
                }
            } finally {
                _isEnqueueing.value = false
            }
        }
    }

    fun runMaintenance(
        printer: ConnectedPrinterUi,
        action: MaintenanceAction,
        inkGroup: InkGroup = InkGroup.ALL,
    ) {
        if (!printer.hasPermission) {
            requestUsbPermission(printer)
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = "กรุณากด 'อนุญาต' ในกล่องสิทธิ์ USB แล้วกดสั่งบำรุงรักษาอีกครั้ง",
                )
            }
            return
        }
        if (printer.isSmartInstallMode) {
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = "เครื่อง HP LaserJet อยู่ในโหมด Smart Install (CD-ROM) — กรุณากด 'สลับเป็นโหมดเครื่องพิมพ์' ก่อน",
                )
            }
            return
        }
        if (CanonMaintenance.isUnsupportedNcceModel(printer.detected)) {
            PrintJobStateHolder.update {
                it.copy(
                    finishedMessage = null,
                    errorMessage = CanonMaintenance.unsupportedModelReasonThai(printer.detected)
                        ?: "เครื่องรุ่นนี้ยังไม่รองรับคำสั่งบำรุงรักษาผ่าน USB ในเวอร์ชันนี้",
                )
            }
            return
        }
        val protocolOverride = getMaintenanceProtocol(printer)
        val resolvedProtocol = CanonMaintenance.resolveProtocol(
            profile = printer.effectiveProfile,
            productId = printer.device.productId,
            modelName = printer.detected.modelName,
            override = protocolOverride,
        )
        if (!CanonMaintenance.isActionSupported(action, resolvedProtocol)) {
            val reason = CanonMaintenance.unsupportedActionReasonThai(action, resolvedProtocol)
                ?: "โปรโตคอล ${resolvedProtocol.displayName} ไม่รองรับคำสั่ง '${action.displayName}' ผ่าน USB"
            PrintJobStateHolder.update {
                it.copy(finishedMessage = null, errorMessage = reason)
            }
            return
        }
        PrintJobStateHolder.clearBanner()
        when (action) {
            MaintenanceAction.QUIET_MODE_ON -> {
                _options.value = _options.value.copy(quietMode = true)
                prefs.setQuietMode(true)
            }
            MaintenanceAction.QUIET_MODE_OFF -> {
                _options.value = _options.value.copy(quietMode = false)
                prefs.setQuietMode(false)
            }
            else -> Unit
        }
        val target = PrinterTargetIdentity(
            vendorId = printer.device.vendorId,
            productId = printer.device.productId,
            serial = printer.detected.serial,
            lastDeviceName = printer.device.deviceName,
        )
        PrintJobForegroundService.startMaintenance(
            context = appContext,
            target = target,
            profile = printer.effectiveProfile,
            action = action,
            inkGroup = inkGroup,
            protocolOverride = protocolOverride,
        )
    }

    fun cancelPrint(jobId: String? = null) {
        PrintJobForegroundService.requestCancel(appContext, jobId)
    }

    fun clearPrintQueue() {
        PrintJobForegroundService.clearQueue(appContext)
    }

    fun clearJobBanner() {
        PrintJobStateHolder.clearBanner()
    }

    fun openAndroidPrintSettings() {
        val intent = Intent(Settings.ACTION_PRINT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
    }

    fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        val type = intent.type.orEmpty()
        when (action) {
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                val imageUris = uris.orEmpty().filter { uri ->
                    val resolved = type.ifBlank { appContext.contentResolver.getType(uri).orEmpty() }
                    resolved.startsWith("image/", ignoreCase = true) ||
                        isImageFileName(uri.toString())
                }
                if (imageUris.isNotEmpty()) {
                    _idCardFront.value = IdCardPhoto(imageUris.first())
                    _idCardBack.value = imageUris.getOrNull(1)?.let { IdCardPhoto(it) }
                    _selectedSource.value = null
                    _previewBitmap.value = null
                    _currentScreen.value = AppScreen.ID_CARD
                }
            }
            Intent.ACTION_SEND -> {
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                routeSingleIncomingUri(uri, type)
            }
            Intent.ACTION_VIEW -> {
                routeSingleIncomingUri(intent.data, type)
            }
        }
        if (action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            refreshPrinters()
        }
    }

    private fun routeSingleIncomingUri(uri: Uri?, type: String) {
        if (uri == null) return
        val resolvedType = type.ifBlank { appContext.contentResolver.getType(uri).orEmpty() }
        when {
            resolvedType.contains("pdf", ignoreCase = true) ||
                uri.toString().endsWith(".pdf", ignoreCase = true) -> selectPdfUri(uri)
            resolvedType.startsWith("image/", ignoreCase = true) ||
                isImageFileName(uri.toString()) -> selectImageUri(uri)
        }
    }

    private fun isImageFileName(value: String): Boolean {
        val lower = value.lowercase()
        return lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") ||
            lower.endsWith(".png") ||
            lower.endsWith(".webp") ||
            lower.endsWith(".bmp")
    }

    private fun setGithubRepo(value: String) {
        val previous = normalizeGithubRepo(_githubRepo.value)
        val next = normalizeGithubRepo(value)
        if (!previous.equals(next, ignoreCase = true)) {
            _availableUpdateBadge.value = null
        }
        _githubRepo.value = value
        prefs.setGithubRepo(value)
    }

    private fun normalizeGithubRepo(value: String): String =
        value.trim().removePrefix("https://github.com/").trim('/')

    fun setAutoCheckUpdates(enabled: Boolean) {
        _autoCheckUpdates.value = enabled
        prefs.setAutoCheckUpdates(enabled)
    }

    fun checkForUpdate(repoInput: String) {
        if (updateInstallJob?.isActive == true) return
        updateCheckJob?.cancel()
        val cleaned = repoInput.trim()
        setGithubRepo(cleaned)
        if (!BuildConfig.SELF_UPDATE_ENABLED || !AppUpdater.isSupported) {
            _updateUi.value = UpdateUiState.Message(
                "APK เวอร์ชัน Offline ไม่ขอสิทธิ์อินเทอร์เน็ต — แนะนำติดตั้งแอป Obtainium แล้วเพิ่มลิงก์ GitHub Repo ของคุณเพื่อกดอัปเดตได้ทันที",
                isError = false,
            )
            return
        }
        _updateUi.value = UpdateUiState.Checking
        updateCheckJob = viewModelScope.launch {
            prefs.setLastUpdateCheckMs(System.currentTimeMillis())
            when (val res = AppUpdater.checkLatestRelease(cleaned, BuildConfig.VERSION_NAME)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _availableUpdateBadge.value = res.release
                    _updateUi.value = UpdateUiState.Available(res.release)
                }
                is UpdateCheckResult.UpToDate -> {
                    _availableUpdateBadge.value = null
                    _updateUi.value = UpdateUiState.UpToDate(res.latestTag)
                }
                is UpdateCheckResult.Error -> _updateUi.value = UpdateUiState.Message(res.message, isError = true)
            }
        }
    }

    fun downloadAndInstallUpdate(release: ReleaseInfo) {
        if (!BuildConfig.SELF_UPDATE_ENABLED || !AppUpdater.isSupported) {
            _updateUi.value = UpdateUiState.Message(
                "เวอร์ชัน Offline ไม่รองรับการดาวน์โหลดในตัว",
                isError = true,
            )
            return
        }
        if (updateCheckJob?.isActive == true || updateInstallJob?.isActive == true) return
        if (release != _availableUpdateBadge.value) return
        _updateUi.value = UpdateUiState.Downloading(release, 0)
        updateInstallJob = viewModelScope.launch {
            when (
                val res = AppUpdater.downloadAndInstall(appContext, release) { pct ->
                    _updateUi.value = UpdateUiState.Downloading(release, pct)
                }
            ) {
                is UpdateInstallResult.InstallerLaunched -> {
                    _updateUi.value = UpdateUiState.Message("กำลังเปิดหน้าติดตั้งเวอร์ชัน ${release.tagName}...", isError = false)
                }
                is UpdateInstallResult.NeedsInstallPermission -> {
                    _updateUi.value = UpdateUiState.NeedsPermission(release)
                }
                is UpdateInstallResult.Error -> {
                    _updateUi.value = UpdateUiState.Message(res.message, isError = true)
                }
            }
        }
    }

    fun openInstallUnknownSources() {
        AppUpdater.openUnknownSourcesSettings(appContext)
    }

    fun resetUpdateState() {
        val current = _updateUi.value
        if (current !is UpdateUiState.Checking && current !is UpdateUiState.Downloading) {
            _updateUi.value = UpdateUiState.Idle
        }
    }

    companion object {
        private const val AUTO_CHECK_INTERVAL_MS = 12 * 3600_000L
        private const val STATUS_PROBE_DEBOUNCE_MS = 15_000L
    }
}
