// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.printme.app.prefs.PrintMePreferences
import io.printme.app.render.DocumentPrintPipeline
import io.printme.app.render.PrintSource
import io.printme.app.service.ActivePrintJobState
import io.printme.app.service.PrintJobForegroundService
import io.printme.app.service.PrintJobStateHolder
import io.printme.app.update.AppUpdater
import io.printme.app.update.ReleaseInfo
import io.printme.app.update.UpdateCheckResult
import io.printme.app.update.UpdateInstallResult
import io.printme.app.usb.CanonUsbTransport
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.app.usb.UsbPrinterMonitor
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.ScaleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    private val _selectedSource = MutableStateFlow<PrintSource?>(null)
    val selectedSource: StateFlow<PrintSource?> = _selectedSource.asStateFlow()

    private val _options = MutableStateFlow(
        PrintOptions(
            paperSize = prefs.getLastSelectedPaper(),
            printMode = prefs.getLastPrintMode(),
            safeBottomMargin = prefs.getSafeBottomMargin(true),
        ),
    )
    val options: StateFlow<PrintOptions> = _options.asStateFlow()

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _previewPageIndex = MutableStateFlow(0)
    val previewPageIndex: StateFlow<Int> = _previewPageIndex.asStateFlow()

    private val _totalPages = MutableStateFlow(1)
    val totalPages: StateFlow<Int> = _totalPages.asStateFlow()

    private val _previewLoading = MutableStateFlow(false)
    val previewLoading: StateFlow<Boolean> = _previewLoading.asStateFlow()

    private val _githubRepo = MutableStateFlow(prefs.getGithubRepo(BuildConfig.DEFAULT_GITHUB_REPO))
    val githubRepo: StateFlow<String> = _githubRepo.asStateFlow()

    private val _updateUi = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateUi: StateFlow<UpdateUiState> = _updateUi.asStateFlow()

    init {
        monitor.start()
    }

    override fun onCleared() {
        monitor.stop()
        super.onCleared()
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
            updateOptions { it.copy(safeBottomMargin = profile.defaultSafeBottomMargin) }
        }
        monitor.refreshSync()
    }

    fun selectPdfUri(uri: Uri) {
        val name = DocumentPrintPipeline.queryDisplayName(appContext, uri, "document.pdf")
        selectSource(PrintSource.PdfUri(uri, name))
    }

    fun selectImageUri(uri: Uri) {
        val name = DocumentPrintPipeline.queryDisplayName(appContext, uri, "image.jpg")
        selectSource(PrintSource.ImageUri(uri, name))
    }

    fun selectTestPage() {
        selectSource(PrintSource.TestPage)
    }

    private fun selectSource(source: PrintSource) {
        PrintJobStateHolder.clearBanner()
        val activePrinter = printers.value.firstOrNull()
        if (activePrinter != null) {
            val defaultMargin = prefs.getSafeBottomMargin(activePrinter.effectiveProfile.defaultSafeBottomMargin)
            _options.value = _options.value.copy(safeBottomMargin = defaultMargin)
        }
        _selectedSource.value = source
        _previewPageIndex.value = 0
        _totalPages.value = 1
        regeneratePreview()
    }

    fun closePreview() {
        _selectedSource.value = null
        _previewBitmap.value = null
    }

    fun setPreviewPage(index: Int) {
        val clamped = index.coerceIn(0, maxOf(0, _totalPages.value - 1))
        if (clamped != _previewPageIndex.value) {
            _previewPageIndex.value = clamped
            regeneratePreview()
        }
    }

    fun updateOptions(transform: (PrintOptions) -> PrintOptions) {
        val next = transform(_options.value)
        _options.value = next
        prefs.setLastSelectedPaper(next.paperSize)
        prefs.setLastPrintMode(next.printMode)
        prefs.setSafeBottomMargin(next.safeBottomMargin)
        if (_selectedSource.value != null) {
            regeneratePreview()
        }
    }

    private fun regeneratePreview() {
        val src = _selectedSource.value ?: return
        val opts = _options.value
        val pageIdx = _previewPageIndex.value
        viewModelScope.launch {
            _previewLoading.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    DocumentPrintPipeline.renderPreview(appContext, src, pageIdx, opts)
                }
                _totalPages.value = result.totalPages
                _previewBitmap.value = result.bitmap
            } catch (e: Exception) {
                PrintJobStateHolder.update {
                    it.copy(errorMessage = "ไม่สามารถแสดงตัวอย่างเอกสารได้: ${e.message}")
                }
            } finally {
                _previewLoading.value = false
            }
        }
    }

    fun startPrint() {
        val src = _selectedSource.value ?: return
        val printer = printers.value.firstOrNull()
        if (printer == null) {
            PrintJobStateHolder.update {
                it.copy(errorMessage = "ไม่พบเครื่องพิมพ์ USB — กรุณาเสียบสาย USB OTG ก่อนสั่งพิมพ์")
            }
            return
        }
        if (!printer.hasPermission) {
            requestUsbPermission(printer)
            PrintJobStateHolder.update {
                it.copy(errorMessage = "กรุณากด 'อนุญาต' ในกล่องสิทธิ์ USB แล้วกดสั่งพิมพ์อีกครั้ง")
            }
            return
        }
        PrintJobStateHolder.clearBanner()
        PrintJobForegroundService.startPrint(
            context = appContext,
            device = printer.device,
            profile = printer.effectiveProfile,
            source = src,
            options = _options.value,
        )
    }

    fun cancelPrint() {
        PrintJobForegroundService.requestCancel(appContext)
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
        val uri: Uri? = when (action) {
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) {
            val resolvedType = type.ifBlank { appContext.contentResolver.getType(uri).orEmpty() }
            when {
                resolvedType.contains("pdf", ignoreCase = true) ||
                    uri.toString().endsWith(".pdf", ignoreCase = true) -> selectPdfUri(uri)
                resolvedType.startsWith("image/", ignoreCase = true) -> selectImageUri(uri)
            }
        }
        if (action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            refreshPrinters()
        }
    }

    fun setGithubRepo(value: String) {
        _githubRepo.value = value
        prefs.setGithubRepo(value)
    }

    fun checkForUpdate(repoInput: String) {
        val cleaned = repoInput.trim()
        setGithubRepo(cleaned)
        if (!AppUpdater.isSupported) {
            _updateUi.value = UpdateUiState.Message(
                "APK เวอร์ชัน Offline ไม่ขอสิทธิ์อินเทอร์เน็ต — แนะนำติดตั้งแอป Obtainium แล้วเพิ่มลิงก์ GitHub Repo ของคุณเพื่อกดอัปเดตได้ทันที",
                isError = false,
            )
            return
        }
        viewModelScope.launch {
            _updateUi.value = UpdateUiState.Checking
            when (val res = AppUpdater.checkLatestRelease(cleaned, BuildConfig.VERSION_NAME)) {
                is UpdateCheckResult.UpdateAvailable -> _updateUi.value = UpdateUiState.Available(res.release)
                is UpdateCheckResult.UpToDate -> _updateUi.value = UpdateUiState.UpToDate(res.latestTag)
                is UpdateCheckResult.Error -> _updateUi.value = UpdateUiState.Message(res.message, isError = true)
            }
        }
    }

    fun downloadAndInstallUpdate(release: ReleaseInfo) {
        viewModelScope.launch {
            _updateUi.value = UpdateUiState.Downloading(release, 0)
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
        _updateUi.value = UpdateUiState.Idle
    }
}
