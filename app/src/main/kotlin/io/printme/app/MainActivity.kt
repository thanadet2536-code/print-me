// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.printme.app.ui.HomeScreen
import io.printme.app.ui.IdCardScreen
import io.printme.app.ui.MaintenanceScreen
import io.printme.app.ui.PreviewScreen
import io.printme.app.ui.PrinterSelectorScreen
import io.printme.app.ui.UpdateDialog
import io.printme.app.ui.theme.PrintMeTheme
import io.printme.canonbjl.MaintenanceProtocol

class MainActivity : ComponentActivity() {

    private val viewModel: PrintMeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.handleIncomingIntent(intent)

        setContent {
            PrintMeTheme {
                val currentScreen by viewModel.currentScreen.collectAsState()
                val printers by viewModel.printers.collectAsState()
                val selectedPrinterKey by viewModel.selectedPrinterKey.collectAsState()
                val jobState by viewModel.jobState.collectAsState()
                val isProbingStatus by viewModel.isProbingStatus.collectAsState()
                val selectedSource by viewModel.selectedSource.collectAsState()
                val options by viewModel.options.collectAsState()
                val previewBitmap by viewModel.previewBitmap.collectAsState()
                val previewLoading by viewModel.previewLoading.collectAsState()
                val isEnqueueing by viewModel.isEnqueueing.collectAsState()
                val previewPageIndex by viewModel.previewPageIndex.collectAsState()
                val totalPages by viewModel.totalPages.collectAsState()
                val rawPageCount by viewModel.rawPageCount.collectAsState()
                val githubRepo by viewModel.githubRepo.collectAsState()
                val updateUi by viewModel.updateUi.collectAsState()
                val availableUpdateBadge by viewModel.availableUpdateBadge.collectAsState()
                val autoCheckUpdates by viewModel.autoCheckUpdates.collectAsState()
                val isBatteryUnrestricted by viewModel.isBatteryUnrestricted.collectAsState()
                val maintenanceHistory by viewModel.maintenanceHistory.collectAsState()
                val printHistory by viewModel.printHistory.collectAsState()
                val deepCleanRestRemainingSec by viewModel.deepCleanRestRemainingSec.collectAsState()
                val protocolOverrides by viewModel.protocolOverrides.collectAsState()
                val idCardFrontUri by viewModel.idCardFrontUri.collectAsState()
                val idCardBackUri by viewModel.idCardBackUri.collectAsState()

                val activePrinter = viewModel.resolveActivePrinter(printers)

                var showUpdateDialog by remember { mutableStateOf(false) }
                var pendingActionAfterNotif by remember { mutableStateOf<(() -> Unit)?>(null) }

                val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) viewModel.selectPdfUri(uri)
                }
                val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) viewModel.selectImageUri(uri)
                }
                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) {
                    pendingActionAfterNotif?.invoke()
                    pendingActionAfterNotif = null
                }

                val runWithNotifPermission: (() -> Unit) -> Unit = { action ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        pendingActionAfterNotif = action
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        action()
                    }
                }

                val triggerPrint: () -> Unit = {
                    runWithNotifPermission { viewModel.startPrint() }
                }

                BackHandler(enabled = currentScreen != AppScreen.HOME) {
                    viewModel.navigateHome()
                }

                if (showUpdateDialog) {
                    UpdateDialog(
                        initialRepo = githubRepo,
                        uiState = updateUi,
                        availableBadge = availableUpdateBadge,
                        autoCheckUpdates = autoCheckUpdates,
                        onToggleAutoCheck = viewModel::setAutoCheckUpdates,
                        onCheck = viewModel::checkForUpdate,
                        onInstall = viewModel::downloadAndInstallUpdate,
                        onOpenInstallPermission = viewModel::openInstallUnknownSources,
                        onDismiss = {
                            showUpdateDialog = false
                            viewModel.resetUpdateState()
                        },
                    )
                }

                when (currentScreen) {
                    AppScreen.PREVIEW -> {
                        val activeSource = selectedSource
                        if (activeSource != null) {
                            PreviewScreen(
                                source = activeSource,
                                options = options,
                                previewBitmap = previewBitmap,
                                previewLoading = previewLoading,
                                pageIndex = previewPageIndex,
                                totalPages = totalPages,
                                rawPageCount = rawPageCount,
                                printers = printers,
                                activePrinter = activePrinter,
                                jobState = jobState,
                                isEnqueueing = isEnqueueing,
                                onBack = viewModel::closePreview,
                                onPageChange = viewModel::setPreviewPage,
                                onUpdateOptions = viewModel::updateOptions,
                                onOpenPrinterSelector = viewModel::openPrinterSelectorScreen,
                                onPrint = triggerPrint,
                                onCancelPrint = viewModel::cancelPrint,
                                onClearQueue = viewModel::clearPrintQueue,
                                onDismissBanner = viewModel::clearJobBanner,
                            )
                        } else {
                            LaunchedEffect(Unit) {
                                viewModel.navigateHome()
                            }
                        }
                    }
                    AppScreen.PRINTER_SELECT -> {
                        PrinterSelectorScreen(
                            printers = printers,
                            selectedPrinterKey = selectedPrinterKey,
                            jobState = jobState,
                            isProbingStatus = isProbingStatus,
                            protocolOverrides = protocolOverrides,
                            onBack = viewModel::closePrinterSelectorScreen,
                            onRefreshUsb = viewModel::refreshPrinters,
                            onRefreshPrinterStatus = { viewModel.probeActivePrinterStatus(force = true) },
                            onSelectPrinter = viewModel::selectPrinter,
                            onRequestUsbPermission = viewModel::requestUsbPermission,
                            onSelectProfileOverride = viewModel::setProfileOverride,
                            onOpenPrintSettings = viewModel::openAndroidPrintSettings,
                        )
                    }
                    AppScreen.MAINTENANCE -> {
                        val selectedProtocol = if (activePrinter != null) {
                            protocolOverrides[activePrinter.deviceKey] ?: viewModel.getMaintenanceProtocol(activePrinter)
                        } else {
                            MaintenanceProtocol.AUTO
                        }
                        MaintenanceScreen(
                            printers = printers,
                            activePrinter = activePrinter,
                            jobState = jobState,
                            selectedProtocol = selectedProtocol,
                            quietModeEnabled = options.quietMode,
                            deepCleanRestRemainingSec = deepCleanRestRemainingSec,
                            deepCleanCount24h = viewModel.deepCleanCount24h(),
                            maintenanceHistory = maintenanceHistory,
                            onBack = viewModel::navigateHome,
                            onRefreshUsb = viewModel::refreshPrinters,
                            onOpenPrinterSelector = viewModel::openPrinterSelectorScreen,
                            onSelectProtocol = viewModel::setMaintenanceProtocol,
                            onRunMaintenance = { printer, action, inkGroup ->
                                runWithNotifPermission {
                                    viewModel.runMaintenance(printer, action, inkGroup)
                                }
                            },
                            onCancelJob = viewModel::cancelPrint,
                            onClearQueue = viewModel::clearPrintQueue,
                            onDismissBanner = viewModel::clearJobBanner,
                        )
                    }
                    AppScreen.ID_CARD -> {
                        IdCardScreen(
                            frontUri = idCardFrontUri,
                            backUri = idCardBackUri,
                            onFrontUriChange = viewModel::setIdCardFrontUri,
                            onBackUriChange = viewModel::setIdCardBackUri,
                            onOpenPreview = viewModel::openIdCardPreview,
                            onBack = viewModel::navigateHome,
                        )
                    }
                    AppScreen.HOME -> {
                        HomeScreen(
                            printers = printers,
                            activePrinter = activePrinter,
                            jobState = jobState,
                            isProbingStatus = isProbingStatus,
                            availableUpdateBadge = availableUpdateBadge,
                            isBatteryUnrestricted = isBatteryUnrestricted,
                            printHistory = printHistory,
                            deepCleanRestRemainingSec = deepCleanRestRemainingSec,
                            protocolOverrides = protocolOverrides,
                            onRefreshUsb = viewModel::refreshPrinters,
                            onRefreshPrinterStatus = { viewModel.probeActivePrinterStatus(force = true) },
                            onOpenPrinterSelector = viewModel::openPrinterSelectorScreen,
                            onRequestUsbPermission = viewModel::requestUsbPermission,
                            onSelectProfileOverride = viewModel::setProfileOverride,
                            onPickPdf = { pdfPicker.launch(arrayOf("application/pdf")) },
                            onPickImage = { imagePicker.launch(arrayOf("image/*")) },
                            onOpenIdCard = viewModel::openIdCardScreen,
                            onOpenMaintenance = viewModel::openMaintenanceScreen,
                            onOpenTestPage = viewModel::selectTestPage,
                            onOpenPrintSettings = viewModel::openAndroidPrintSettings,
                            onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                            onOpenUpdateDialog = { showUpdateDialog = true },
                            onCancelPrint = viewModel::cancelPrint,
                            onClearQueue = viewModel::clearPrintQueue,
                            onDismissJobBanner = viewModel::clearJobBanner,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPrinters()
        viewModel.probeActivePrinterStatus(force = false)
        viewModel.refreshBatteryStatus()
        viewModel.refreshHistories()
    }
}
