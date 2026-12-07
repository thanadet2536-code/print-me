// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    printers: List<ConnectedPrinterUi>,
    activePrinter: ConnectedPrinterUi? = printers.firstOrNull(),
    jobState: ActivePrintJobState,
    isProbingStatus: Boolean = false,
    availableUpdateBadge: ReleaseInfo?,
    isBatteryUnrestricted: Boolean,
    printHistory: List<PrintHistoryRecord>,
    deepCleanRestRemainingSec: Long,
    protocolOverrides: Map<String, MaintenanceProtocol>,
    onRefreshUsb: () -> Unit,
    onRefreshPrinterStatus: () -> Unit = {},
    onOpenPrinterSelector: () -> Unit = {},
    onRequestUsbPermission: (ConnectedPrinterUi) -> Unit,
    onSelectProfileOverride: (ConnectedPrinterUi, CanonModelProfile?) -> Unit,
    onPickPdf: () -> Unit,
    onPickImage: () -> Unit,
    onOpenIdCard: () -> Unit,
    onOpenMaintenance: () -> Unit,
    onOpenTestPage: () -> Unit,
    onOpenPrintSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onCancelPrint: (String?) -> Unit,
    onClearQueue: () -> Unit,
    onDismissJobBanner: () -> Unit,
) {
    var diagPrinter by remember { mutableStateOf<ConnectedPrinterUi?>(null) }
    var historyExpanded by remember { mutableStateOf(false) }

    if (diagPrinter != null) {
        val target = diagPrinter!!
        DiagnosticsDialog(
            printer = target,
            protocolOverride = protocolOverrides[target.deviceKey] ?: MaintenanceProtocol.AUTO,
            latestStatus = jobState.latestStatus,
            onDismiss = { diagPrinter = null },
        )
    }

    val isGithubUpdaterEnabled = BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("PrintMe", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (isGithubUpdaterEnabled) {
                                "ไร้โฆษณา • GitHub Updater"
                            } else {
                                "ไร้โฆษณา • 100% Offline"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenUpdateDialog) {
                        BadgedBox(
                            badge = {
                                if (isGithubUpdaterEnabled && availableUpdateBadge != null) {
                                    Badge()
                                }
                            },
                        ) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = "อัปเดตแอป")
                        }
                    }
                    IconButton(onClick = onOpenPrinterSelector) {
                        Icon(Icons.Default.Print, contentDescription = "เลือกเครื่องพิมพ์")
                    }
                    IconButton(onClick = onRefreshUsb) {
                        Icon(Icons.Default.Refresh, contentDescription = "รีเฟรช USB")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isGithubUpdaterEnabled && availableUpdateBadge != null) {
                UpdateAlertBanner(
                    release = availableUpdateBadge,
                    onOpenUpdateDialog = onOpenUpdateDialog,
                )
            }

            // Top Printer + Ink Card
            if (activePrinter == null) {
                NoPrinterCard(
                    onOpenPrinterSelector = onOpenPrinterSelector,
                    onRefreshUsb = onRefreshUsb,
                    onOpenMaintenance = onOpenMaintenance,
                )
            } else {
                ActivePrinterInkCard(
                    printer = activePrinter,
                    printerCount = printers.size,
                    jobState = jobState,
                    isProbingStatus = isProbingStatus,
                    deepCleanRestRemainingSec = deepCleanRestRemainingSec,
                    onRefreshPrinterStatus = onRefreshPrinterStatus,
                    onOpenPrinterSelector = onOpenPrinterSelector,
                    onOpenMaintenance = onOpenMaintenance,
                    onRequestPermission = { onRequestUsbPermission(activePrinter) },
                    onSelectProfile = { onSelectProfileOverride(activePrinter, it) },
                    onOpenDiagnostics = { diagPrinter = activePrinter },
                )
            }

            // Active / Queued / Completed / Error Banner right below Printer card
            JobStatusBanner(
                jobState = jobState,
                onCancel = onCancelPrint,
                onDismiss = onDismissJobBanner,
                onClearQueue = onClearQueue,
            )

            // 4 Big Action Tiles (2x2 Grid, zero ads)
            Text(
                "เลือกสิ่งที่ต้องการพิมพ์",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ActionTile(
                    title = "พิมพ์ PDF",
                    subtitle = "เอกสารหลายหน้า / 2-Up",
                    icon = Icons.Default.PictureAsPdf,
                    iconTint = MaterialTheme.colorScheme.primary,
                    iconContainer = MaterialTheme.colorScheme.primaryContainer,
                    onClick = onPickPdf,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                ActionTile(
                    title = "พิมพ์รูปภาพ",
                    subtitle = "JPG / PNG / ภาพถ่าย",
                    icon = Icons.Default.Image,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                    onClick = onPickImage,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ActionTile(
                    title = "สำเนาบัตรประชาชน",
                    subtitle = "หน้า–หลัง ลง A4",
                    icon = Icons.Default.Badge,
                    iconTint = MaterialTheme.colorScheme.tertiary,
                    iconContainer = MaterialTheme.colorScheme.tertiaryContainer,
                    onClick = onOpenIdCard,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                ActionTile(
                    title = "พิมพ์หน้าทดสอบ",
                    subtitle = "เช็กสี CMYK & ขอบล่าง",
                    icon = Icons.Default.Print,
                    iconTint = MaterialTheme.colorScheme.primary,
                    iconContainer = MaterialTheme.colorScheme.primaryContainer,
                    onClick = onOpenTestPage,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }

            // Recent Print History (up to 3 items immediately + expand/collapse toggle)
            PrintHistorySection(
                history = printHistory,
                expanded = historyExpanded,
                onToggle = { historyExpanded = !historyExpanded },
            )

            // Preserved Guardrails: Battery optimization card
            BatteryStatusCard(
                isBatteryUnrestricted = isBatteryUnrestricted,
                onOpenBatterySettings = onOpenBatterySettings,
            )

            // Android PrintService settings shortcut
            OutlinedButton(
                onClick = onOpenPrintSettings,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Settings, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("เปิดตั้งค่าการพิมพ์ของ Android (PrintService)")
            }

            Text(
                "ทิป: เปิด PrintMe ใน ตั้งค่า > การพิมพ์ ของ Android หรือกด 'แชร์' ไฟล์ PDF/รูปภาพ (หรือ 2 รูปพร้อมกันสำหรับบัตรประชาชน) จากแอป LINE, Gallery, Chrome เข้ามาที่ PrintMe ได้เลย",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = onOpenUpdateDialog,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.SystemUpdate, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isGithubUpdaterEnabled) {
                        "เช็กและอัปเดตเวอร์ชันใหม่จาก GitHub"
                    } else {
                        "ดูวิธีอัปเดตแอปอัตโนมัติ (Obtainium / รุ่น GitHub)"
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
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
                .padding(14.dp),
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
                Text("ดูอัปเดต")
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
                                    "WakeLock ทำงานปิดจอได้",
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
private fun NoPrinterCard(
    onOpenPrinterSelector: () -> Unit,
    onRefreshUsb: () -> Unit,
    onOpenMaintenance: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusDot(color = PrintMeStatusColors.ErrorRed, sizeDp = 12)
                Text(
                    "ยังไม่ได้เชื่อมต่อเครื่องพิมพ์",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                "1. เสียบสาย USB OTG ระหว่างมือถือกับเครื่องพิมพ์ Canon (MP287, G2000, G2010 หรือรุ่นใกล้เคียง)\n" +
                    "2. เปิดสวิตช์เครื่องพิมพ์ให้ไฟสถานะติดปกติ\n" +
                    "3. กด 'อนุญาต' เมื่อ Android ถามสิทธิ์ USB",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = onOpenPrinterSelector,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Icon(Icons.Default.Usb, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("เชื่อมต่อเครื่องพิมพ์")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onRefreshUsb,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("สแกน USB", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(
                    onClick = onOpenMaintenance,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("บำรุงรักษา / คู่มือ", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ActivePrinterInkCard(
    printer: ConnectedPrinterUi,
    printerCount: Int,
    jobState: ActivePrintJobState,
    isProbingStatus: Boolean,
    deepCleanRestRemainingSec: Long,
    onRefreshPrinterStatus: () -> Unit,
    onOpenPrinterSelector: () -> Unit,
    onOpenMaintenance: () -> Unit,
    onRequestPermission: () -> Unit,
    onSelectProfile: (CanonModelProfile?) -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    var profileMenuExpanded by remember { mutableStateOf(false) }
    val isNcceUnsupported = CanonMaintenance.isUnsupportedNcceModel(printer.detected)
    val latestStatus = jobState.latestStatus

    val statusColor = when {
        isNcceUnsupported || latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
        !printer.hasPermission -> PrintMeStatusColors.WarningAmber
        else -> PrintMeStatusColors.ReadyGreen
    }

    val statusText = when {
        isNcceUnsupported -> "ยังไม่รองรับในเวอร์ชันนี้ (NCCe)"
        !printer.hasPermission -> "รออนุญาต USB"
        latestStatus?.isError == true -> latestStatus.humanMessage
        latestStatus != null && latestStatus.humanMessage.isNotBlank() -> latestStatus.humanMessage
        else -> "พร้อมพิมพ์"
    }

    val maintWarningText = when {
        latestStatus?.isAbsorberWarning == true ->
            "แจ้งเตือนซับหมึกใกล้เต็ม/เต็ม — แตะบำรุงรักษาเพื่อดูรายละเอียด"
        latestStatus?.isInkLowOrOut == true ->
            "แจ้งเตือนหมึกใกล้หมด/ไม่ทราบระดับ — แตะบำรุงรักษาเพื่อตรวจเช็ก"
        deepCleanRestRemainingSec > 0L -> {
            val mins = deepCleanRestRemainingSec / 60L
            val secs = deepCleanRestRemainingSec % 60L
            String.format(Locale.US, "กำลังนับถอยหลังพักหัวพิมพ์หลัง Deep Clean (%02d:%02d นาที)", mins, secs)
        }
        else -> null
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "USB 0x%04X:0x%04X • %s",
                            printer.device.vendorId,
                            printer.device.productId,
                            statusText,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                    )
                }
            }

            Text(
                text = "โปรไฟล์ที่ใช้: ${printer.effectiveProfile.displayName} (${printer.detected.matchedBy})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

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
            }

            if (isNcceUnsupported) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "ยังไม่รองรับในเวอร์ชันนี้: เครื่องพิมพ์ที่ใช้เฉพาะโปรโตคอล NCCe (เช่น G2020/G3020/TS3400) ถูกบล็อกการสั่งพิมพ์และคำสั่งบำรุงรักษาผ่าน USB ชั่วคราว เพื่อป้องกันการส่งไบต์ที่ไม่เข้ากัน จนกว่าจะทดสอบ PWG-over-IVEC บนเครื่องจริงใน Phase 3",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else if (printer.detected.isNewerNcceModel) {
                Text(
                    "หมายเหตุ: เครื่องรุ่นนี้ประกาศคำสั่ง NCCe ร่วมกับ BJRaster3 หากพิมพ์ไม่ออกอาจต้องรอ PWG-over-IVEC ใน Phase 3",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Ink Telemetry Section
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                val inkMap = latestStatus?.inkStatuses.orEmpty()
                val canProbe = printer.hasPermission && !isNcceUnsupported && !jobState.isRunning && !isProbingStatus
                if (inkMap.isNotEmpty()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "ระดับหมึก",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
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
                                    Text("กำลังอ่าน...", style = MaterialTheme.typography.labelSmall)
                                } else {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("อ่านหมึก", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        InkLevelBars(inkStatuses = inkMap, compact = true)
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "ยังไม่อ่านระดับหมึก",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = onRefreshPrinterStatus,
                            enabled = canProbe,
                        ) {
                            if (isProbingStatus) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("กำลังอ่าน...")
                            } else {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("อ่านหมึก")
                            }
                        }
                    }
                }
            }

            if (maintWarningText != null) {
                Surface(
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
                        )
                    }
                }
            }

            // Quick Actions: Maintenance + Switch Printer + Profile + Diagnostics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onOpenMaintenance,
                    modifier = Modifier.weight(1f),
                ) {
                    if (maintWarningText != null) {
                        BadgedBox(
                            badge = {
                                Badge(
                                    containerColor = if (latestStatus?.isAbsorberWarning == true) {
                                        PrintMeStatusColors.ErrorRed
                                    } else {
                                        PrintMeStatusColors.WarningAmber
                                    },
                                )
                            },
                        ) {
                            Icon(
                                Icons.Default.CleaningServices,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        Icon(
                            Icons.Default.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("บำรุงรักษา", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onOpenPrinterSelector,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.SwapHoriz,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("เปลี่ยนเครื่อง ($printerCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { profileMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("โปรไฟล์รุ่น", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(
                        expanded = profileMenuExpanded,
                        onDismissRequest = { profileMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("อัตโนมัติ (${printer.detected.profile.displayName})") },
                            onClick = {
                                profileMenuExpanded = false
                                onSelectProfile(null)
                            },
                        )
                        CanonModelProfile.entries.forEach { profile ->
                            DropdownMenuItem(
                                text = { Text(profile.displayName) },
                                onClick = {
                                    profileMenuExpanded = false
                                    onSelectProfile(profile)
                                },
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Diagnostics", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    iconTint: Color,
    iconContainer: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.heightIn(min = 116.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = iconContainer,
                shape = CircleShape,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BatteryStatusCard(
    isBatteryUnrestricted: Boolean,
    onOpenBatterySettings: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isBatteryUnrestricted) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isBatteryUnrestricted) {
                        Icons.Default.BatteryChargingFull
                    } else {
                        Icons.Default.BatteryAlert
                    },
                    contentDescription = null,
                    tint = if (isBatteryUnrestricted) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "สถานะพิมพ์ปิดจอ & แบตเตอรี่เบื้องหลัง",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        if (isBatteryUnrestricted) {
                            "พร้อมพิมพ์ปิดจอ 100% — ไม่ถูกจำกัดแบตเตอรี่เบื้องหลัง"
                        } else {
                            "ระบบยังจำกัดแบตเตอรี่เบื้องหลังอยู่ — แนะนำตั้งเป็น 'ไม่จำกัด (Unrestricted)' เพื่อไม่ให้ Android หยุดงานพิมพ์ตอนดับหน้าจอ"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (!isBatteryUnrestricted) {
                OutlinedButton(
                    onClick = onOpenBatterySettings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("อนุญาตใช้แบตเตอรี่เบื้องหลัง (ไม่จำกัด)")
                }
            }
        }
    }
}

@Composable
private fun PrintHistorySection(
    history: List<PrintHistoryRecord>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val formatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val hasMoreThanThree = history.size > 3
    val visibleItems = if (expanded) history else history.take(3)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { base -> if (hasMoreThanThree) base.clickable(onClick = onToggle) else base },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Default.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "งานพิมพ์ล่าสุด (${history.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (hasMoreThanThree) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (expanded) "ย่อ" else "ดูทั้งหมด",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (expanded) "ซ่อนประวัติ" else "แสดงประวัติทั้งหมด",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (history.isEmpty()) {
                Text(
                    "ยังไม่มีประวัติงานพิมพ์ในเครื่อง",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleItems.forEachIndexed { idx, rec ->
                        if (idx > 0) HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (rec.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (rec.success) PrintMeStatusColors.ReadyGreen else PrintMeStatusColors.ErrorRed,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    rec.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${rec.printerName} • ${rec.pagesInfo} • ${formatter.format(Date(rec.timestampMs))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
