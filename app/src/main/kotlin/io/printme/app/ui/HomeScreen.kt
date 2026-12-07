// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.BuildConfig
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.service.ActivePrintJobState
import io.printme.app.ui.theme.PrintMeStatusColors
import io.printme.app.update.AppUpdater
import io.printme.app.update.ReleaseInfo
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.MaintenanceProtocol
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    contentPadding: PaddingValues = PaddingValues(0.dp),
    printers: List<ConnectedPrinterUi>,
    activePrinter: ConnectedPrinterUi? = printers.firstOrNull(),
    jobState: ActivePrintJobState,
    isProbingStatus: Boolean = false,
    availableUpdateBadge: ReleaseInfo?,
    isBatteryUnrestricted: Boolean,
    printHistory: List<PrintHistoryRecord>,
    deepCleanRestRemainingSec: Long,
    @Suppress("UNUSED_PARAMETER") protocolOverrides: Map<String, MaintenanceProtocol> = emptyMap(),
    onRefreshUsb: () -> Unit = {},
    onRefreshPrinterStatus: () -> Unit = {},
    onOpenPrinterSelector: () -> Unit = {},
    onRequestUsbPermission: (ConnectedPrinterUi) -> Unit,
    @Suppress("UNUSED_PARAMETER") onSelectProfileOverride: (ConnectedPrinterUi, CanonModelProfile?) -> Unit = { _, _ -> },
    onSwitchSmartInstall: (ConnectedPrinterUi) -> Unit = {},
    onPickPdf: () -> Unit,
    onPickImage: () -> Unit,
    onOpenIdCard: () -> Unit,
    onOpenMaintenance: () -> Unit,
    onOpenTestPage: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenPrintSettings: () -> Unit = {},
    onOpenBatterySettings: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenUpdateDialog: () -> Unit,
    onCancelPrint: (String?) -> Unit,
    onClearQueue: () -> Unit,
    onDismissJobBanner: () -> Unit,
) {
    val isGithubUpdaterEnabled = BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                        }
                        Text("PrintMe", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    if (isGithubUpdaterEnabled && availableUpdateBadge != null) {
                        IconButton(onClick = onOpenUpdateDialog) {
                            BadgedBox(badge = { Badge() }) {
                                Icon(Icons.Default.SystemUpdate, contentDescription = "อัปเดตแอป")
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(bottom = contentPadding.calculateBottomPadding())
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                JobStatusBanner(
                    jobState = jobState,
                    onCancel = onCancelPrint,
                    onDismiss = onDismissJobBanner,
                    onClearQueue = onClearQueue,
                )
                NewPrintActions(onPickPdf = onPickPdf, onPickImage = onPickImage)

                HomeSectionTitle("เครื่องพิมพ์")
                if (activePrinter == null) {
                    CompactNoPrinterCard(
                        onOpenPrinterSelector = onOpenPrinterSelector,
                        onRefreshUsb = onRefreshUsb,
                    )
                } else {
                    CompactActivePrinterCard(
                        printer = activePrinter,
                        printerCount = printers.size,
                        jobState = jobState,
                        isProbingStatus = isProbingStatus,
                        deepCleanRestRemainingSec = deepCleanRestRemainingSec,
                        onRefreshPrinterStatus = onRefreshPrinterStatus,
                        onOpenPrinterSelector = onOpenPrinterSelector,
                        onOpenMaintenance = onOpenMaintenance,
                        onRequestPermission = { onRequestUsbPermission(activePrinter) },
                        onSwitchSmartInstall = { onSwitchSmartInstall(activePrinter) },
                    )
                }

                HomeSectionTitle("เครื่องมือพิมพ์")
                ElevatedCard(
                    onClick = onOpenIdCard,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Badge,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "ถ่ายเอกสารบัตรประชาชน",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "ถ่ายรูปหรือเลือกรูป หน้า–หลัง ลง A4 แผ่นเดียว",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                OutlinedCard(
                    onClick = onOpenTestPage,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            Icons.Default.Print,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "พิมพ์หน้าทดสอบ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "เช็กสีและแนวขอบล่างก่อนพิมพ์จริง",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isGithubUpdaterEnabled && availableUpdateBadge != null) {
                    UpdateAlertBanner(
                        release = availableUpdateBadge,
                        onOpenUpdateDialog = onOpenUpdateDialog,
                    )
                }

                if (!isBatteryUnrestricted) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Default.BatteryAlert,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "เปิดสิทธิ์แบตเตอรี่ไม่จำกัด เพื่อให้พิมพ์ต่อได้ตอนปิดหน้าจอ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onOpenBatterySettings) {
                                Text("ตั้งค่า")
                            }
                        }
                    }
                }

                if (printHistory.isNotEmpty()) {
                    CompactPrintHistoryCard(
                        history = printHistory,
                        onViewAll = onOpenSettings,
                    )
                }

            }
        }
    }
}

@Composable
private fun HomeSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun NewPrintActions(onPickPdf: () -> Unit, onPickImage: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "เริ่มงานพิมพ์",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "เลือกไฟล์ แล้วดูตัวอย่างก่อนสั่งพิมพ์",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stackActions = maxWidth.value / LocalDensity.current.fontScale < 300f
            val pdfTile: @Composable (Modifier) -> Unit = { modifier ->
                ActionTile(
                    title = "พิมพ์ PDF",
                    subtitle = "เลือกไฟล์เอกสาร",
                    icon = Icons.Default.PictureAsPdf,
                    container = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                    onClick = onPickPdf,
                    modifier = modifier,
                )
            }
            val imageTile: @Composable (Modifier) -> Unit = { modifier ->
                ActionTile(
                    title = "พิมพ์รูปภาพ",
                    subtitle = "เลือกจากอัลบั้ม",
                    icon = Icons.Default.Image,
                    container = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                    onClick = onPickImage,
                    modifier = modifier,
                )
            }
            if (stackActions) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pdfTile(Modifier.fillMaxWidth())
                    imageTile(Modifier.fillMaxWidth())
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pdfTile(Modifier.weight(1f).fillMaxHeight())
                    imageTile(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun UpdateAlertBanner(
    release: ReleaseInfo,
    onOpenUpdateDialog: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Default.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "มีอัปเดตใหม่ ${release.tagName}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    release.apkName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Button(onClick = onOpenUpdateDialog) {
                Text("อัปเดต")
            }
        }
    }
}

@Composable
fun CompactJobStatusStrip(
    jobState: ActivePrintJobState,
    onCancel: (String?) -> Unit,
    onDismiss: () -> Unit,
    onGoHome: () -> Unit,
) {
    when {
        jobState.isRunning -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = jobState.progressMessage.ifBlank { "กำลังส่งข้อมูลไปเครื่องพิมพ์..." },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onGoHome) {
                            Text("หน้าหลัก")
                        }
                        TextButton(onClick = { onCancel(jobState.activeJobId) }) {
                            Text("ยกเลิก")
                        }
                    }
                    if (jobState.totalPages > 0) {
                        LinearProgressIndicator(
                            progress = { (jobState.currentPage.toFloat() / jobState.totalPages.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        jobState.finishedMessage != null -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = PrintMeStatusColors.ReadyGreen,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = jobState.finishedMessage,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onGoHome) {
                        Text("หน้าหลัก")
                    }
                    TextButton(onClick = onDismiss) {
                        Text("ปิด")
                    }
                }
            }
        }
        jobState.errorMessage != null -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = jobState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text("ปิด")
                    }
                }
            }
        }
    }
}

@Composable
fun JobStatusBanner(
    jobState: ActivePrintJobState,
    onCancel: (String?) -> Unit,
    onDismiss: () -> Unit,
    onClearQueue: (() -> Unit)? = null,
) {
    val hasBannerContent = jobState.isRunning ||
        jobState.finishedMessage != null ||
        jobState.errorMessage != null ||
        jobState.queuedJobs.isNotEmpty()
    if (!hasBannerContent) return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (jobState.isRunning) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            if (jobState.title.isNotBlank()) {
                                Text(
                                    if (jobState.isMaintenanceJob) "บำรุงรักษา: ${jobState.title}" else jobState.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                jobState.progressMessage.ifBlank { "กำลังส่งข้อมูลไปยังเครื่องพิมพ์..." },
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        TextButton(onClick = { onCancel(jobState.activeJobId) }) {
                            Text("ยกเลิก")
                        }
                    }

                    if (jobState.wakeLockHeld) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    "พิมพ์ต่อได้แม้ปิดหน้าจอ",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }

                    if (jobState.totalPages > 0) {
                        LinearProgressIndicator(
                            progress = { (jobState.currentPage.toFloat() / jobState.totalPages.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    jobState.printerStatusText?.let { st ->
                        Text(st, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else if (jobState.finishedMessage != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(10.dp))
                    Text(jobState.finishedMessage, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("ปิด") }
                }
            }
        } else if (jobState.errorMessage != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(10.dp))
                    Text(jobState.errorMessage, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("ปิด") }
                }
            }
        }

        if (jobState.queuedJobs.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "คิวรอพิมพ์ (${jobState.queuedJobs.size} งาน)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (onClearQueue != null) {
                            TextButton(onClick = onClearQueue) {
                                Icon(
                                    Icons.Default.DeleteSweep,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("ล้างคิว")
                            }
                        }
                    }
                    jobState.queuedJobs.forEachIndexed { index, q ->
                        if (index > 0) {
                            HorizontalDivider()
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${index + 1}. ${q.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = if (q.isMaintenance) {
                                    "บำรุงรักษา • ${q.subtitle}"
                                } else {
                                    q.subtitle
                                }
                                if (sub.isNotBlank()) {
                                    Text(
                                        sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            IconButton(onClick = { onCancel(q.jobId) }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "ยกเลิกงานในคิว",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactNoPrinterCard(
    onOpenPrinterSelector: () -> Unit,
    onRefreshUsb: () -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Usb, contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "ยังไม่พบเครื่องพิมพ์ USB",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "เปิดเครื่องพิมพ์ แล้วต่อสายผ่าน USB OTG",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRefreshUsb) {
                    Icon(Icons.Default.Refresh, contentDescription = "ค้นหาเครื่องพิมพ์")
                }
            }
            TextButton(
                onClick = onOpenPrinterSelector,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text("ดูวิธีเชื่อมต่อ")
                Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun CompactActivePrinterCard(
    printer: ConnectedPrinterUi,
    printerCount: Int,
    jobState: ActivePrintJobState,
    isProbingStatus: Boolean,
    deepCleanRestRemainingSec: Long,
    onRefreshPrinterStatus: () -> Unit,
    onOpenPrinterSelector: () -> Unit,
    onOpenMaintenance: () -> Unit,
    onRequestPermission: () -> Unit,
    onSwitchSmartInstall: () -> Unit = {},
) {
    val isNcceUnsupported = CanonMaintenance.isUnsupportedNcceModel(printer.detected)
    val isSmartInstall = printer.isSmartInstallMode
    val isMonoPrinter = !printer.effectiveProfile.supportsColor
    val latestStatus = jobState.latestStatus

    val statusColor = when {
        isNcceUnsupported || latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
        !printer.hasPermission || isSmartInstall -> PrintMeStatusColors.WarningAmber
        else -> PrintMeStatusColors.ReadyGreen
    }

    val statusText = when {
        isNcceUnsupported -> "ยังไม่รองรับในเวอร์ชันนี้"
        !printer.hasPermission -> "รออนุญาต USB"
        isSmartInstall -> "อยู่ในโหมด HP Smart Install (CD-ROM)"
        latestStatus?.isError == true -> latestStatus.humanMessage
        latestStatus != null && latestStatus.humanMessage.isNotBlank() -> latestStatus.humanMessage
        isMonoPrinter -> "เชื่อมต่อ USB • เลเซอร์ขาวดำพร้อมพิมพ์"
        else -> "เชื่อมต่อ USB • พร้อมพิมพ์"
    }

    val maintWarningText = when {
        latestStatus?.isAbsorberWarning == true ->
            "ซับหมึกใกล้เต็ม/เต็ม — แตะเพื่อดูวิธีดูแล"
        latestStatus?.isInkLowOrOut == true ->
            if (isMonoPrinter) {
                "ผงหมึกโทนเนอร์ใกล้หมด/ไม่พบตลับ — แตะเพื่อตรวจเช็ก"
            } else {
                "หมึกบางสีใกล้หมด — แตะเพื่อตรวจเช็ก"
            }
        printer.effectiveProfile.supportsQuietMode && deepCleanRestRemainingSec > 0L -> {
            val mins = deepCleanRestRemainingSec / 60L
            val secs = deepCleanRestRemainingSec % 60L
            String.format(Locale.US, "พักหัวพิมพ์หลัง Deep Clean (%02d:%02d นาที)", mins, secs)
        }
        else -> null
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusDot(color = statusColor, sizeDp = 12)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = printer.detected.modelName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onOpenPrinterSelector) {
                    Text(if (printerCount > 1) "เลือก ($printerCount)" else "ดูเครื่อง")
                }
            }

            if (!printer.hasPermission) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Usb, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("อนุญาตเชื่อมต่อ USB")
                }
            } else if (isSmartInstall) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "เครื่อง HP LaserJet อยู่ในโหมด HP Smart Install (จำลองเป็น CD-ROM) จึงยังรับงานพิมพ์ไม่ได้ กรุณากดปุ่มด้านล่างเพื่อสลับเป็นโหมดเครื่องพิมพ์",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Button(
                            onClick = onSwitchSmartInstall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.Usb, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("สลับเป็นโหมดเครื่องพิมพ์")
                        }
                    }
                }
            }

            if (isNcceUnsupported) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = CanonMaintenance.unsupportedModelReasonThai(printer.detected)
                            ?: "เครื่องรุ่นนี้ยังไม่รองรับการพิมพ์ผ่าน USB ในเวอร์ชันนี้",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            val inkMap = latestStatus?.inkStatuses.orEmpty()
            val canProbe = printer.hasPermission &&
                !isSmartInstall &&
                !isNcceUnsupported &&
                !jobState.isRunning &&
                !isProbingStatus
            if (!isSmartInstall && inkMap.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                if (isMonoPrinter) "สถานะผงหมึกโทนเนอร์" else "ระดับหมึก",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = onRefreshPrinterStatus,
                                enabled = canProbe,
                            ) {
                                if (isProbingStatus) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = "อ่านสถานะอีกครั้ง",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                        InkLevelBars(inkStatuses = inkMap, compact = true)
                    }
                }
            } else if (printer.hasPermission && !isSmartInstall && !isNcceUnsupported) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (isMonoPrinter) "ยังไม่อ่านสถานะเครื่อง / โทนเนอร์" else "ยังไม่อ่านระดับหมึก",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onRefreshPrinterStatus,
                            enabled = canProbe,
                        ) {
                            if (isProbingStatus) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("กำลังอ่าน...")
                            } else {
                                Text(if (isMonoPrinter) "อ่านสถานะ" else "อ่านหมึก")
                            }
                        }
                    }
                }
            }

            if (maintWarningText != null) {
                Surface(
                    onClick = onOpenMaintenance,
                    color = if (latestStatus?.isAbsorberWarning == true) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (latestStatus?.isAbsorberWarning == true) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            },
                        )
                        Text(
                            text = maintWarningText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (latestStatus?.isAbsorberWarning == true) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (latestStatus?.isAbsorberWarning == true) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    container: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = contentColor),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(26.dp))
                Icon(Icons.Default.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun CompactPrintHistoryCard(
    history: List<PrintHistoryRecord>,
    onViewAll: () -> Unit,
) {
    val formatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val visibleItems = history.take(2)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Default.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        "งานพิมพ์ล่าสุด",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.semantics { heading() },
                    )
                }
                TextButton(onClick = onViewAll) {
                    Text("ดูทั้งหมด (${history.size})")
                }
            }

            visibleItems.forEachIndexed { idx, rec ->
                if (idx > 0) HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (rec.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = if (rec.success) "สำเร็จ" else "ไม่สำเร็จ",
                        modifier = Modifier.size(18.dp),
                        tint = if (rec.success) PrintMeStatusColors.ReadyGreen else PrintMeStatusColors.ErrorRed,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            rec.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${rec.printerName} • ${rec.pagesInfo} • ${formatter.format(Date(rec.timestampMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
