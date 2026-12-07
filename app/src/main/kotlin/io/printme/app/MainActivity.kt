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
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import io.printme.app.ui.HomeScreen
import io.printme.app.ui.IdCardScreen
import io.printme.app.ui.MaintenanceScreen
import io.printme.app.ui.PreviewScreen
import io.printme.app.ui.PrinterSelectorScreen
import io.printme.app.ui.SettingsScreen
import io.printme.app.ui.UpdateDialog
import io.printme.app.ui.theme.PrintMeStatusColors
import io.printme.app.ui.theme.PrintMeTheme
import io.printme.app.update.AppUpdater
import io.printme.canonbjl.MaintenanceProtocol

class MainActivity : ComponentActivity() {

    private val viewModel: PrintMeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.handleIncomingIntent(intent)

        setContent {
            PrintMeTheme {
                val activeTab by viewModel.activeTab.collectAsState()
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

                var showUpdateDialog by rememberSaveable { mutableStateOf(false) }
                var pendingActionAfterNotif by remember { mutableStateOf<(() -> Unit)?>(null) }
                val screenState = rememberSaveableStateHolder()

                val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) viewModel.selectPdfUri(uri)
                }
                val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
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

                BackHandler(enabled = currentScreen != AppScreen.HOME || activeTab != AppTab.PRINT) {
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

                val hasMaintAlert = jobState.latestStatus?.isAbsorberWarning == true ||
                    jobState.latestStatus?.isInkLowOrOut == true ||
                    deepCleanRestRemainingSec > 0L
                val isGithubUpdaterEnabled = BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported
                val hasSettingsBadge = (isGithubUpdaterEnabled && availableUpdateBadge != null) || !isBatteryUnrestricted

                val effectiveScreen = if (currentScreen == AppScreen.MAINTENANCE) {
                    AppScreen.HOME
                } else {
                    currentScreen
                }

                Scaffold(
                    bottomBar = {
                        if (effectiveScreen == AppScreen.HOME) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                                NavigationBarItem(
                                    selected = activeTab == AppTab.PRINT,
                                    onClick = { viewModel.selectTab(AppTab.PRINT) },
                                    icon = { Icon(Icons.Default.Print, contentDescription = null) },
                                    label = { Text("พิมพ์") },
                                )
                                NavigationBarItem(
                                    selected = activeTab == AppTab.MAINTENANCE,
                                    onClick = { viewModel.selectTab(AppTab.MAINTENANCE) },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (hasMaintAlert) {
                                                    Badge(
                                                        modifier = Modifier.semantics {
                                                            contentDescription = "มีการแจ้งเตือนการบำรุงรักษา"
                                                        },
                                                        containerColor = if (jobState.latestStatus?.isAbsorberWarning == true) {
                                                            PrintMeStatusColors.ErrorRed
                                                        } else {
                                                            PrintMeStatusColors.WarningAmber
                                                        },
                                                    )
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Default.CleaningServices, contentDescription = null)
                                        }
                                    },
                                    label = { Text("บำรุงรักษา") },
                                )
                                NavigationBarItem(
                                    selected = activeTab == AppTab.SETTINGS,
                                    onClick = { viewModel.selectTab(AppTab.SETTINGS) },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (hasSettingsBadge) {
                                                    Badge(
                                                        modifier = Modifier.semantics {
                                                            contentDescription = "มีการตั้งค่าที่ควรตรวจสอบ"
                                                        },
                                                    )
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Default.Settings, contentDescription = null)
                                        }
                                    },
                                    label = { Text("ตั้งค่า") },
                                )
                            }
                        }
                    },
                ) { rootPadding ->
                    AnimatedContent(
                        targetState = effectiveScreen to activeTab,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(180))
                        },
                        label = "main_nav",
                    ) { (screen, tab) ->
                        when (screen) {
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
                                        onGoHome = viewModel::returnHomeFromPreview,
                                        onPageChange = viewModel::setPreviewPage,
                                        onSelectCurrentPageOnly = viewModel::selectCurrentPreviewPageOnly,
                                        onUpdateOptions = viewModel::updateOptions,
                                        onOpenPrinterSelector = viewModel::openPrinterSelectorScreen,
                                        onSwitchSmartInstall = viewModel::switchHpSmartInstall,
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
                                    onSwitchSmartInstall = viewModel::switchHpSmartInstall,
                                    onOpenPrintSettings = viewModel::openAndroidPrintSettings,
                                )
                            }
                            AppScreen.ID_CARD -> screenState.SaveableStateProvider("id_card_${tab.name}") {
                                IdCardScreen(
                                    frontUri = idCardFrontUri,
                                    backUri = idCardBackUri,
                                    onFrontUriChange = viewModel::setIdCardFrontUri,
                                    onBackUriChange = viewModel::setIdCardBackUri,
                                    onOpenPreview = viewModel::openIdCardPreview,
                                    onBack = viewModel::navigateHome,
                                )
                            }
                            AppScreen.HOME, AppScreen.MAINTENANCE -> screenState.SaveableStateProvider("tab_${tab.name}") {
                                val tabContentPadding = PaddingValues(bottom = rootPadding.calculateBottomPadding())
                                when (tab) {
                                    AppTab.PRINT -> {
                                        HomeScreen(
                                            contentPadding = tabContentPadding,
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
                                            onSwitchSmartInstall = viewModel::switchHpSmartInstall,
                                            onPickPdf = { pdfPicker.launch(arrayOf("application/pdf")) },
                                            onPickImage = {
                                                imagePicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                                )
                                            },
                                            onOpenIdCard = viewModel::openIdCardScreen,
                                            onOpenMaintenance = viewModel::openMaintenanceScreen,
                                            onOpenTestPage = viewModel::selectTestPage,
                                            onOpenPrintSettings = viewModel::openAndroidPrintSettings,
                                            onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                                            onOpenSettings = viewModel::openSettingsTab,
                                            onOpenUpdateDialog = { showUpdateDialog = true },
                                            onCancelPrint = viewModel::cancelPrint,
                                            onClearQueue = viewModel::clearPrintQueue,
                                            onDismissJobBanner = viewModel::clearJobBanner,
                                        )
                                    }
                                    AppTab.MAINTENANCE -> {
                                        val selectedProtocol = if (activePrinter != null) {
                                            protocolOverrides[activePrinter.deviceKey]
                                                ?: viewModel.getMaintenanceProtocol(activePrinter)
                                        } else {
                                            MaintenanceProtocol.AUTO
                                        }
                                        MaintenanceScreen(
                                            contentPadding = tabContentPadding,
                                            showBackButton = false,
                                            printers = printers,
                                            activePrinter = activePrinter,
                                            jobState = jobState,
                                            selectedProtocol = selectedProtocol,
                                            quietModeEnabled = options.quietMode,
                                            deepCleanRestRemainingSec = deepCleanRestRemainingSec,
                                            deepCleanCount24h = viewModel.deepCleanCount24h(),
                                            maintenanceHistory = maintenanceHistory,
                                            onBack = { viewModel.selectTab(AppTab.PRINT) },
                                            onRefreshUsb = viewModel::refreshPrinters,
                                            onOpenPrinterSelector = viewModel::openPrinterSelectorScreen,
                                            onSelectProtocol = viewModel::setMaintenanceProtocol,
                                            onSwitchSmartInstall = viewModel::switchHpSmartInstall,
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
                                    AppTab.SETTINGS -> {
                                        SettingsScreen(
                                            contentPadding = tabContentPadding,
                                            printers = printers,
                                            activePrinter = activePrinter,
                                            options = options,
                                            jobState = jobState,
                                            isBatteryUnrestricted = isBatteryUnrestricted,
                                            printHistory = printHistory,
                                            availableUpdateBadge = availableUpdateBadge,
                                            protocolOverrides = protocolOverrides,
                                            onOpenPrinterSelector = viewModel::openPrinterSelectorScreen,
                                            onSelectProfileOverride = viewModel::setProfileOverride,
                                            onSwitchSmartInstall = viewModel::switchHpSmartInstall,
                                            onUpdateOptions = viewModel::updateOptions,
                                            onOpenBatterySettings = viewModel::openBatteryOptimizationSettings,
                                            onOpenPrintSettings = viewModel::openAndroidPrintSettings,
                                            onClearPrintHistory = viewModel::clearPrintHistory,
                                            onOpenUpdateDialog = { showUpdateDialog = true },
                                        )
                                    }
                                }
                            }
                        }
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
