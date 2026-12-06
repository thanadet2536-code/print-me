// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.printme.app.ui.HomeScreen
import io.printme.app.ui.PreviewScreen
import io.printme.app.ui.UpdateDialog
import io.printme.app.ui.theme.PrintMeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: PrintMeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.handleIncomingIntent(intent)

        setContent {
            PrintMeTheme {
                val printers by viewModel.printers.collectAsState()
                val jobState by viewModel.jobState.collectAsState()
                val selectedSource by viewModel.selectedSource.collectAsState()
                val options by viewModel.options.collectAsState()
                val previewBitmap by viewModel.previewBitmap.collectAsState()
                val previewLoading by viewModel.previewLoading.collectAsState()
                val previewPageIndex by viewModel.previewPageIndex.collectAsState()
                val totalPages by viewModel.totalPages.collectAsState()
                val githubRepo by viewModel.githubRepo.collectAsState()
                val updateUi by viewModel.updateUi.collectAsState()

                var showUpdateDialog by remember { mutableStateOf(false) }

                val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) viewModel.selectPdfUri(uri)
                }
                val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) viewModel.selectImageUri(uri)
                }
                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) {
                    viewModel.startPrint()
                }

                val triggerPrint: () -> Unit = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        viewModel.startPrint()
                    }
                }

                if (showUpdateDialog) {
                    UpdateDialog(
                        initialRepo = githubRepo,
                        uiState = updateUi,
                        onCheck = viewModel::checkForUpdate,
                        onInstall = viewModel::downloadAndInstallUpdate,
                        onOpenInstallPermission = viewModel::openInstallUnknownSources,
                        onDismiss = {
                            showUpdateDialog = false
                            viewModel.resetUpdateState()
                        },
                    )
                }

                val activeSource = selectedSource
                if (activeSource == null) {
                    HomeScreen(
                        printers = printers,
                        jobState = jobState,
                        onRefreshUsb = viewModel::refreshPrinters,
                        onRequestUsbPermission = viewModel::requestUsbPermission,
                        onSelectProfileOverride = viewModel::setProfileOverride,
                        onPickPdf = { pdfPicker.launch(arrayOf("application/pdf")) },
                        onPickImage = { imagePicker.launch(arrayOf("image/*")) },
                        onOpenTestPage = viewModel::selectTestPage,
                        onOpenPrintSettings = viewModel::openAndroidPrintSettings,
                        onOpenUpdateDialog = { showUpdateDialog = true },
                        onCancelPrint = viewModel::cancelPrint,
                        onDismissJobBanner = viewModel::clearJobBanner,
                    )
                } else {
                    PreviewScreen(
                        source = activeSource,
                        options = options,
                        previewBitmap = previewBitmap,
                        previewLoading = previewLoading,
                        pageIndex = previewPageIndex,
                        totalPages = totalPages,
                        printers = printers,
                        jobState = jobState,
                        onBack = viewModel::closePreview,
                        onPageChange = viewModel::setPreviewPage,
                        onUpdateOptions = viewModel::updateOptions,
                        onPrint = triggerPrint,
                        onCancelPrint = viewModel::cancelPrint,
                        onDismissBanner = viewModel::clearJobBanner,
                    )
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
    }
}
