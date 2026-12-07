// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import io.printme.app.ui.theme.PrintMeStatusColors
import io.printme.app.update.AppUpdater
import io.printme.app.update.ReleaseInfo
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.MaintenanceProtocol
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintJobCalculator
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.PrinterProtocolFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues = PaddingValues(0.dp),
    printers: List<ConnectedPrinterUi>,
    activePrinter: ConnectedPrinterUi?,
    options: PrintOptions,
    jobState: ActivePrintJobState,
    isBatteryUnrestricted: Boolean,
    printHistory: List<PrintHistoryRecord>,
    availableUpdateBadge: ReleaseInfo?,
    protocolOverrides: Map<String, MaintenanceProtocol>,
    onOpenPrinterSelector: () -> Unit,
    onSelectProfileOverride: (ConnectedPrinterUi, CanonModelProfile?) -> Unit,
    onSwitchSmartInstall: (ConnectedPrinterUi) -> Unit = {},
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenPrintSettings: () -> Unit,
    onClearPrintHistory: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
) {
    var showDiagnostics by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var historyExpanded by remember { mutableStateOf(false) }

    val isGithubUpdaterEnabled = BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported
    val supportsColor = activePrinter?.effectiveProfile?.supportsColor ?: true
    val supportsQuietMode = activePrinter?.effectiveProfile?.supportsQuietMode ?: true
    val formatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    if (showDiagnostics && activePrinter != null) {
        DiagnosticsDialog(
            printer = activePrinter,
            protocolOverride = protocolOverrides[activePrinter.deviceKey] ?: MaintenanceProtocol.AUTO,
            latestStatus = jobState.latestStatus,
            onDismiss = { showDiagnostics = false },
        )
    }

    if (showProfileDialog && activePrinter != null) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text("โปรไฟล์รุ่นเครื่องพิมพ์") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "ตรวจจับอัตโนมัติ: ${activePrinter.detected.profile.displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectProfileOverride(activePrinter, null)
                                showProfileDialog = false
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = false,
                            onClick = {
                                onSelectProfileOverride(activePrinter, null)
                                showProfileDialog = false
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("อัตโนมัติ (แนะนำ)", style = MaterialTheme.typography.bodyMedium)
                    }
                    CanonModelProfile.entries.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectProfileOverride(activePrinter, profile)
                                    showProfileDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = activePrinter.effectiveProfile == profile,
                                onClick = {
                                    onSelectProfileOverride(activePrinter, profile)
                                    showProfileDialog = false
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(profile.displayName, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfileDialog = false }) {
                    Text("ปิด")
                }
            },
        )
    }

    if (showClearHistoryConfirm) {
        AlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            title = { Text("ล้างประวัติงานพิมพ์ทั้งหมด?") },
            text = {
                Text(
                    "รายการประวัติงานพิมพ์ ${printHistory.size} รายการจะถูกลบออกจากเครื่อง",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryConfirm = false
                        onClearPrintHistory()
                    },
                ) {
                    Text("ล้างประวัติ")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryConfirm = false }) {
                    Text("ยกเลิก")
                }
            },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text("ตั้งค่า", fontWeight = FontWeight.Bold)
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(bottom = contentPadding.calculateBottomPadding())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Printer & Connection
            Text(
                "เครื่องพิมพ์และการเชื่อมต่อ",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (activePrinter == null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StatusDot(color = PrintMeStatusColors.ErrorRed, sizeDp = 10)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "ยังไม่ได้เชื่อมต่อเครื่องพิมพ์",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "เสียบสาย USB OTG เพื่อเริ่มใช้งาน",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        val isNcce = CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected)
                        val isSmartInstall = activePrinter.isSmartInstallMode
                        val dotColor = when {
                            isNcce || jobState.latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
                            !activePrinter.hasPermission || isSmartInstall -> PrintMeStatusColors.WarningAmber
                            else -> PrintMeStatusColors.ReadyGreen
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StatusDot(color = dotColor, sizeDp = 10)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    activePrinter.detected.modelName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    when {
                                        isSmartInstall -> "อยู่ในโหมด HP Smart Install (CD-ROM) — กดสลับโหมดด้านล่าง"
                                        isNcce -> "ยังไม่รองรับในเวอร์ชันนี้ • ${activePrinter.effectiveProfile.displayName}"
                                        else -> "โปรโตคอล: ${protocolSubtitle(activePrinter.effectiveProfile.protocolFamily)} • โปรไฟล์: ${activePrinter.effectiveProfile.displayName} • เชื่อมต่อ ${printers.size} เครื่อง"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        isNcce -> PrintMeStatusColors.ErrorRed
                                        isSmartInstall -> PrintMeStatusColors.WarningAmber
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }

                        if (isNcce) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = CanonMaintenance.unsupportedModelReasonThai(activePrinter.detected)
                                        ?: "เครื่องรุ่นนี้ยังไม่รองรับในเวอร์ชันนี้",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }

                        if (isSmartInstall) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        "เครื่อง HP LaserJet ยังแสดงเป็น USB CD-ROM (Smart Install) กดปุ่มด้านล่างเพื่อสลับเป็นโหมดเครื่องพิมพ์",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                    Button(
                                        onClick = { onSwitchSmartInstall(activePrinter) },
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
                    }

                    OutlinedButton(
                        onClick = onOpenPrinterSelector,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (activePrinter == null) "เชื่อมต่อเครื่องพิมพ์" else "เลือก / เปลี่ยนเครื่องพิมพ์")
                    }

                    if (activePrinter != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showProfileDialog = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("โปรไฟล์รุ่น", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = { showDiagnostics = true },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Diagnostics", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // 2. Default Print Settings
            Text(
                "ค่าเริ่มต้นการพิมพ์",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("ขนาดกระดาษเริ่มต้น", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PaperSize.entries.forEach { paper ->
                                val label = when (paper) {
                                    PaperSize.A4 -> "A4"
                                    PaperSize.LETTER -> "Letter"
                                    PaperSize.PHOTO_4X6 -> "4×6\""
                                }
                                FilterChip(
                                    selected = options.paperSize == paper,
                                    onClick = { onUpdateOptions { it.copy(paperSize = paper) } },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("โหมดสีเริ่มต้น", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = options.printMode.isColor && supportsColor,
                                enabled = supportsColor,
                                onClick = {
                                    onUpdateOptions {
                                        it.copy(printMode = PrintJobCalculator.resolvePrintMode(true, it.printMode.dpi))
                                    }
                                },
                                label = { Text("สี") },
                            )
                            FilterChip(
                                selected = !options.printMode.isColor || !supportsColor,
                                onClick = {
                                    onUpdateOptions {
                                        it.copy(printMode = PrintJobCalculator.resolvePrintMode(false, it.printMode.dpi))
                                    }
                                },
                                label = { Text(if (supportsColor) "ขาวดำ" else "ขาวดำ (เลเซอร์)") },
                            )
                        }
                    }

                    val protocolFamily = activePrinter?.effectiveProfile?.protocolFamily
                    val isEpsonEscpr = protocolFamily == PrinterProtocolFamily.EPSON_ESCPR
                    val isHpZjStream = protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("คุณภาพเริ่มต้น", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = options.printMode.dpi < 600,
                                onClick = {
                                    onUpdateOptions {
                                        it.copy(printMode = PrintJobCalculator.resolvePrintMode(it.printMode.isColor, 300))
                                    }
                                },
                                label = {
                                    Text(
                                        when {
                                            !supportsColor -> "ประหยัดผงหมึก (EconoMode)"
                                            isEpsonEscpr -> "มาตรฐาน (360 DPI)"
                                            else -> "เร็ว 300 DPI"
                                        },
                                    )
                                },
                            )
                            FilterChip(
                                selected = options.printMode.dpi >= 600,
                                onClick = {
                                    onUpdateOptions {
                                        it.copy(printMode = PrintJobCalculator.resolvePrintMode(it.printMode.isColor, 600))
                                    }
                                },
                                label = {
                                    Text(
                                        when {
                                            !supportsColor -> if (isHpZjStream) "คมชัด (FastRes 1200)" else "คมชัด (600 DPI)"
                                            isEpsonEscpr -> "ละเอียดสูง (High Quality)"
                                            else -> "คมชัด 600 DPI"
                                        },
                                    )
                                },
                            )
                        }
                    }

                    HorizontalDivider()

                    if (supportsQuietMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("พิมพ์เงียบ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "ลดเสียงกลไกเครื่องพิมพ์ (เหมาะกับตอนกลางคืน)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = options.quietMode,
                                onCheckedChange = { checked -> onUpdateOptions { it.copy(quietMode = checked) } },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("กันขอบล่างตกขอบ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "เว้นขอบล่าง 20 มม. ป้องกันข้อความท้ายหน้าขาดบน Canon G2000/G2010",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = options.safeBottomMargin,
                            onCheckedChange = { checked -> onUpdateOptions { it.copy(safeBottomMargin = checked) } },
                        )
                    }
                }
            }

            // 3. Background Battery & Android PrintService
            Text(
                "การทำงานเบื้องหลัง & ระบบ Android",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                PrintMeStatusColors.ReadyGreen
                            } else {
                                PrintMeStatusColors.WarningAmber
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "พิมพ์ต่อแม้ปิดหน้าจอ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (isBatteryUnrestricted) {
                                    "ตั้งค่าไม่จำกัดแบตเตอรี่เบื้องหลังเรียบร้อยแล้ว ✓"
                                } else {
                                    "ระบบยังจำกัดแบตเตอรี่อยู่ — แนะนำเปิด 'ไม่จำกัด' เพื่อไม่ให้งานพิมพ์หยุดเมื่อปิดจอ"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenBatterySettings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isBatteryUnrestricted) "ตรวจดูสิทธิ์แบตเตอรี่" else "อนุญาตใช้แบตเตอรี่ไม่จำกัด")
                    }

                    HorizontalDivider()

                    OutlinedButton(
                        onClick = onOpenPrintSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("เปิดบริการพิมพ์ของ Android (PrintService)")
                    }
                    Text(
                        "เปิด PrintMe ในตั้งค่า > การพิมพ์ เพื่อสั่งพิมพ์จาก LINE, Chrome, Gallery หรือกด 'แชร์' เข้า PrintMe ได้โดยตรง",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 4. Print History
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                            Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "ประวัติงานพิมพ์ (${printHistory.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (printHistory.isNotEmpty()) {
                            TextButton(onClick = { showClearHistoryConfirm = true }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("ล้าง")
                            }
                        }
                    }

                    if (printHistory.isEmpty()) {
                        Text(
                            "ยังไม่มีประวัติงานพิมพ์ในเครื่อง",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val visibleItems = if (historyExpanded) printHistory else printHistory.take(5)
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
                        if (printHistory.size > 5) {
                            TextButton(
                                onClick = { historyExpanded = !historyExpanded },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (historyExpanded) "ย่อรายการ" else "ดูทั้งหมด (${printHistory.size} รายการ)")
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (historyExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = null,
                                )
                            }
                        }
                    }
                }
            }

            // 5. About & Updates
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "PrintMe v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                if (isGithubUpdaterEnabled) {
                                    "รุ่น GitHub Self-Updater • ไร้โฆษณา 100%"
                                } else {
                                    "รุ่น 100% Offline • ไม่ขอสิทธิ์อินเทอร์เน็ต"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenUpdateDialog,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        BadgedBox(
                            badge = {
                                if (isGithubUpdaterEnabled && availableUpdateBadge != null) {
                                    Badge()
                                }
                            },
                        ) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = null)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                isGithubUpdaterEnabled && availableUpdateBadge != null ->
                                    "มีอัปเดตใหม่ ${availableUpdateBadge.tagName} — แตะเพื่อติดตั้ง"
                                isGithubUpdaterEnabled -> "เช็กและอัปเดตเวอร์ชันใหม่จาก GitHub"
                                else -> "วิธีอัปเดตแอป (Obtainium / รุ่น GitHub)"
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun protocolSubtitle(family: PrinterProtocolFamily): String = when (family) {
    PrinterProtocolFamily.CANON_BJRASTER3 -> "Canon BJRaster3"
    PrinterProtocolFamily.CANON_IVEC_PWG -> "PWG-over-IVEC"
    PrinterProtocolFamily.HP_ZJSTREAM_Z2 -> "HP ZjStream"
    PrinterProtocolFamily.EPSON_ESCPR -> "Epson ESC/P-R"
    PrinterProtocolFamily.BROTHER_BRLASER -> "brlaser 1030m"
    PrinterProtocolFamily.BROTHER_INKTANK_BRJPC -> "Brother InkTank BRJPC (T500W/T300)"
    PrinterProtocolFamily.BROTHER_INKTANK_PWG -> "Brother InkTank PWG (T420W/T520W)"
    PrinterProtocolFamily.SAMSUNG_QPDL -> "QPDL / SPL"
    PrinterProtocolFamily.GENERIC_PCL5E -> "PCL 5e"
    PrinterProtocolFamily.CANON_CAPT -> "Canon CAPT Hi-SCoA (LBP2900/3000/6000)"
}
