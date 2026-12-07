// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.BuildConfig
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.service.ActivePrintJobState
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
    jobState: ActivePrintJobState,
    availableUpdateBadge: ReleaseInfo?,
    isBatteryUnrestricted: Boolean,
    printHistory: List<PrintHistoryRecord>,
    deepCleanRestRemainingSec: Long,
    protocolOverrides: Map<String, MaintenanceProtocol>,
    onRefreshUsb: () -> Unit,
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("PrintMe", fontWeight = FontWeight.Bold)
                        Text(
                            text = if (BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported) {
                                "v${BuildConfig.VERSION_NAME} • ไร้โฆษณา • GitHub Updater"
                            } else {
                                "v${BuildConfig.VERSION_NAME} • ไร้โฆษณา • 100% Offline"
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
                                if (availableUpdateBadge != null) {
                                    Badge()
                                }
                            },
                        ) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = "อัปเดตแอป")
                        }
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (availableUpdateBadge != null) {
                UpdateAlertBanner(
                    release = availableUpdateBadge,
                    onOpenUpdateDialog = onOpenUpdateDialog,
                )
            }

            JobStatusBanner(
                jobState = jobState,
                onCancel = onCancelPrint,
                onDismiss = onDismissJobBanner,
                onClearQueue = onClearQueue,
            )

            // USB Printer Card
            if (printers.isEmpty()) {
                NoPrinterCard(onRefreshUsb = onRefreshUsb)
            } else {
                printers.forEach { printer ->
                    ConnectedPrinterCard(
                        printer = printer,
                        onRequestPermission = { onRequestUsbPermission(printer) },
                        onSelectProfile = { onSelectProfileOverride(printer, it) },
                        onOpenDiagnostics = { diagPrinter = printer },
                    )
                }
            }

            Text(
                "เลือกสิ่งที่ต้องการพิมพ์",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ActionCard(
                    title = "เลือกไฟล์ PDF",
                    subtitle = "พิมพ์เอกสารหลายหน้า / 2-Up",
                    icon = Icons.Default.PictureAsPdf,
                    onClick = onPickPdf,
                    modifier = Modifier.weight(1f),
                )
                ActionCard(
                    title = "เลือกรูปภาพ",
                    subtitle = "JPEG / PNG / ภาพถ่าย",
                    icon = Icons.Default.Image,
                    onClick = onPickImage,
                    modifier = Modifier.weight(1f),
                )
            }

            ElevatedCard(
                onClick = onOpenIdCard,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Badge,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "ถ่ายเอกสารบัตรประชาชน (หน้า-หลัง ลง A4)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "จัดหน้าบัตรขนาดมาตรฐาน 85.6×54 มม. หรือขยาย 120% พร้อมโหมดขาวดำคมชัด (แชร์ 2 รูปเข้าแอปได้ทันที)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val maintNote = when {
                jobState.latestStatus?.isAbsorberWarning == true ->
                    "แจ้งเตือนซับหมึกใกล้เต็ม/เต็ม — แตะเพื่อดูรายละเอียด"
                jobState.latestStatus?.isInkLowOrOut == true ->
                    "แจ้งเตือนหมึกใกล้หมด/ไม่ทราบระดับ — แตะเพื่อตรวจเช็ก"
                deepCleanRestRemainingSec > 0L -> {
                    val mins = deepCleanRestRemainingSec / 60L
                    val secs = deepCleanRestRemainingSec % 60L
                    String.format(Locale.US, "กำลังนับถอยหลังพักหัวพิมพ์หลัง Deep Clean (%02d:%02d นาที)", mins, secs)
                }
                else ->
                    "เช็กหมึกสด พิมพ์ลายเช็กหัว ล้างหัวพิมพ์ปกติ/ขั้นลึก ล้างลูกยาง และคู่มือกดปุ่มหน้าเครื่อง"
            }
            ElevatedCard(
                onClick = onOpenMaintenance,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.CleaningServices,
                        contentDescription = null,
                        tint = if (jobState.latestStatus?.isAbsorberWarning == true) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "ศูนย์บำรุงรักษาเครื่องพิมพ์ (ล้างหัวพิมพ์ / เช็กหัว / ลูกยาง)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            maintNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (jobState.latestStatus?.isAbsorberWarning == true) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            ElevatedCard(
                onClick = onOpenTestPage,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Print,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("พิมพ์หน้าทดสอบ (Test Page)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "แถบสี CMYK + ไล่เฉดเทา + สเกลวัดขอบล่าง 5–25 มม. ทดสอบได้ทันทีไม่ต้องใช้ไฟล์",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Screen-off & Background Battery Card
            BatteryStatusCard(
                isBatteryUnrestricted = isBatteryUnrestricted,
                onOpenBatterySettings = onOpenBatterySettings,
            )

            // Collapsible Recent Print History
            PrintHistorySection(
                history = printHistory,
                expanded = historyExpanded,
                onToggle = { historyExpanded = !historyExpanded },
            )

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
                    if (BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported) {
                        "เช็กและอัปเดตเวอร์ชันใหม่จาก GitHub"
                    } else {
                        "ดูวิธีอัปเดตแอปอัตโนมัติ (Obtainium / รุ่น GitHub)"
                    },
                )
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

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle),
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
                        "ประวัติงานพิมพ์ล่าสุด (${history.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "ซ่อนประวัติ" else "แสดงประวัติ",
                )
            }

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                if (history.isEmpty()) {
                    Text(
                        "ยังไม่มีประวัติงานพิมพ์ในเครื่อง",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        history.forEachIndexed { idx, rec ->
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
                                    tint = if (rec.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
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
}

@Composable
private fun NoPrinterCard(onRefreshUsb: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text("ยังไม่ได้เชื่อมต่อเครื่องพิมพ์ USB", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "1. เสียบสาย USB OTG ระหว่างมือถือกับเครื่องพิมพ์ Canon (MP287, G2000, G2010 หรือรุ่นใกล้เคียง)\n2. เปิดสวิตช์เครื่องพิมพ์\n3. กด 'อนุญาต' เมื่อ Android ถามสิทธิ์ USB",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = onRefreshUsb) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("เชื่อมต่อเครื่องพิมพ์")
            }
        }
    }
}

@Composable
private fun ConnectedPrinterCard(
    printer: ConnectedPrinterUi,
    onRequestPermission: () -> Unit,
    onSelectProfile: (CanonModelProfile?) -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    var profileMenuExpanded by remember { mutableStateOf(false) }
    val isNcceUnsupported = CanonMaintenance.isUnsupportedNcceModel(printer.detected)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Usb,
                    contentDescription = null,
                    tint = if (isNcceUnsupported) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(printer.detected.modelName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        String.format(
                            Locale.US,
                            "USB 0x%04X:0x%04X • %s",
                            printer.device.vendorId,
                            printer.device.productId,
                            when {
                                isNcceUnsupported -> "ยังไม่รองรับ (NCCe)"
                                printer.hasPermission -> "พร้อมพิมพ์"
                                else -> "รออนุญาต USB"
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (printer.hasPermission && !isNcceUnsupported) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    )
                }
            }

            Text(
                "โปรไฟล์ที่ใช้: ${printer.effectiveProfile.displayName} (${printer.detected.matchedBy})",
                style = MaterialTheme.typography.bodySmall,
            )

            if (isNcceUnsupported) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "ยังไม่รองรับใน v0.2.1: เครื่องพิมพ์ที่ใช้เฉพาะโปรโตคอล NCCe (เช่น G2020/G3020/TS3400) ถูกบล็อกการสั่งพิมพ์และคำสั่งบำรุงรักษาผ่าน USB ชั่วคราว เพื่อป้องกันการส่งไบต์ที่ไม่เข้ากัน จนกว่าจะทดสอบ PWG-over-IVEC บนเครื่องจริงใน Phase 3",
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!printer.hasPermission) {
                    Button(onClick = onRequestPermission) {
                        Text("อนุญาตเชื่อมต่อ USB")
                    }
                }

                Box {
                    OutlinedButton(onClick = { profileMenuExpanded = true }) {
                        Text("เปลี่ยนโปรไฟล์รุ่น")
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

                OutlinedButton(onClick = onOpenDiagnostics) {
                    Icon(Icons.Default.Build, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Diagnostics")
                }
            }
        }
    }
}

@Composable
private fun ActionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        onClick = onClick,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(2.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
