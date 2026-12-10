// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.BuildConfig
import io.printme.app.prefs.PrintHistoryRecord
import io.printme.app.prefs.PrintMePreferences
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

@OptIn(ExperimentalMaterial3Api::class)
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
    var section by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    var historyExpanded by rememberSaveable { mutableStateOf(false) }
    val isGithubUpdaterEnabled = BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported

    BackHandler(enabled = section != null) { section = null }

    if (showDiagnostics && activePrinter != null) {
        DiagnosticsDialog(
            printer = activePrinter,
            protocolOverride = protocolOverrides[activePrinter.deviceKey] ?: MaintenanceProtocol.AUTO,
            latestStatus = jobState.latestStatus,
            onDismiss = { showDiagnostics = false },
        )
    }

    if (showProfileDialog && activePrinter != null) {
        val context = LocalContext.current
        val profileOverride = remember(context, activePrinter.deviceKey) {
            PrintMePreferences(context).getProfileOverride(activePrinter.deviceKey)
        }
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text("โปรไฟล์รุ่นเครื่องพิมพ์") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "รุ่นที่ตรวจพบ: " + activePrinter.detected.profile.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    ProfileOptionRow("ใช้รุ่นที่ตรวจพบ (แนะนำ)", selected = profileOverride == null) {
                        onSelectProfileOverride(activePrinter, null)
                        showProfileDialog = false
                    }
                    CanonModelProfile.entries.forEach { profile ->
                        ProfileOptionRow(profile.displayName, selected = profileOverride == profile) {
                            onSelectProfileOverride(activePrinter, profile)
                            showProfileDialog = false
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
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
                navigationIcon = {
                    if (section != null) {
                        IconButton(onClick = { section = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับไปหน้าตั้งค่า")
                        }
                    }
                },
                title = {
                    Text(section?.title ?: "ตั้งค่า", modifier = Modifier.semantics { heading() })
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(bottom = contentPadding.calculateBottomPadding()),
            contentAlignment = Alignment.TopCenter,
        ) {
            key(section) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (section) {
                        null -> {
                            SettingsMenuItem(
                                section = SettingsSection.PRINTER,
                                summary = activePrinter?.detected?.modelName ?: "เชื่อมต่อผ่าน USB",
                                onClick = { section = SettingsSection.PRINTER },
                            )
                            SettingsMenuItem(
                                section = SettingsSection.DEFAULTS,
                                summary = "กระดาษ สี คุณภาพ ลำดับหน้า และขอบกระดาษ",
                                onClick = { section = SettingsSection.DEFAULTS },
                            )
                            SettingsMenuItem(
                                section = SettingsSection.ANDROID,
                                summary = "บริการพิมพ์ของ Android และแบตเตอรี่",
                                onClick = { section = SettingsSection.ANDROID },
                            )
                            SettingsMenuItem(
                                section = SettingsSection.HISTORY,
                                summary = if (printHistory.isEmpty()) "ยังไม่มีประวัติงานพิมพ์" else "${printHistory.size} รายการ",
                                onClick = { section = SettingsSection.HISTORY },
                            )
                            SettingsMenuItem(
                                section = SettingsSection.ABOUT,
                                summary = if (isGithubUpdaterEnabled && availableUpdateBadge != null) {
                                    "มีอัปเดต " + availableUpdateBadge.tagName
                                } else {
                                    "เวอร์ชัน v" + BuildConfig.VERSION_NAME
                                },
                                onClick = { section = SettingsSection.ABOUT },
                            )
                        }
                        SettingsSection.PRINTER -> PrinterSettings(
                            activePrinter = activePrinter,
                            printersCount = printers.size,
                            jobState = jobState,
                            onOpenPrinterSelector = onOpenPrinterSelector,
                            onShowProfile = { showProfileDialog = true },
                            onShowDiagnostics = { showDiagnostics = true },
                            onSwitchSmartInstall = onSwitchSmartInstall,
                        )
                        SettingsSection.DEFAULTS -> DefaultPrintSettings(activePrinter, options, onUpdateOptions)
                        SettingsSection.ANDROID -> AndroidSettings(
                            isBatteryUnrestricted, onOpenBatterySettings, onOpenPrintSettings,
                        )
                        SettingsSection.HISTORY -> PrintHistorySettings(
                            printHistory = printHistory,
                            historyExpanded = historyExpanded,
                            onExpand = { historyExpanded = !historyExpanded },
                            onClear = { showClearHistoryConfirm = true },
                        )
                        SettingsSection.ABOUT -> AboutSettings(
                            isGithubUpdaterEnabled, availableUpdateBadge, onOpenUpdateDialog,
                        )
                    }
                }
            }
        }
    }
}

private enum class SettingsSection(val title: String, val icon: ImageVector) {
    PRINTER("เครื่องพิมพ์", Icons.Default.Usb),
    DEFAULTS("ค่าเริ่มต้นการพิมพ์", Icons.Default.Tune),
    ANDROID("การตั้งค่า Android", Icons.Default.Settings),
    HISTORY("ประวัติงานพิมพ์", Icons.Default.History),
    ABOUT("เกี่ยวกับและอัปเดต", Icons.Default.SystemUpdate),
}

@Composable
private fun SettingsMenuItem(section: SettingsSection, summary: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(section.icon, contentDescription = null, modifier = Modifier.padding(10.dp).size(22.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(section.title, style = MaterialTheme.typography.titleSmall)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProfileOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun SettingsToggleRow(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Switch)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun PrinterSettings(
    activePrinter: ConnectedPrinterUi?,
    printersCount: Int,
    jobState: ActivePrintJobState,
    onOpenPrinterSelector: () -> Unit,
    onShowProfile: () -> Unit,
    onShowDiagnostics: () -> Unit,
    onSwitchSmartInstall: (ConnectedPrinterUi) -> Unit,
) {
    val latestStatus = jobState.latestStatus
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
                    isNcce || latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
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
                                isSmartInstall -> "อยู่ในโหมด HP Smart Install"
                                isNcce -> "ยังไม่รองรับในเวอร์ชันนี้ • ${activePrinter.effectiveProfile.displayName}"
                                !activePrinter.hasPermission -> "รออนุญาตให้ PrintMe ใช้ USB"
                                latestStatus != null -> latestStatus.humanMessage
                                else -> "เชื่อมต่อผ่าน USB"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when {
                                isNcce || latestStatus?.isError == true -> MaterialTheme.colorScheme.error
                                isSmartInstall -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                Text(
                    "เชื่อมต่อ " + printersCount + " เครื่อง · " + activePrinter.effectiveProfile.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "โปรโตคอล " + protocolSubtitle(activePrinter.effectiveProfile.protocolFamily),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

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
                Text(if (activePrinter == null) "เชื่อมต่อเครื่องพิมพ์" else "เลือกเครื่องพิมพ์")
            }

            if (activePrinter != null) {
                TextButton(
                    onClick = onShowProfile,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("เลือกโปรไฟล์รุ่น")
                }
                TextButton(
                    onClick = onShowDiagnostics,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("ดูข้อมูลวินิจฉัย USB")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DefaultPrintSettings(
    activePrinter: ConnectedPrinterUi?,
    options: PrintOptions,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
) {
    val supportsColor = activePrinter?.effectiveProfile?.supportsColor ?: true
    val supportsQuietMode = activePrinter?.effectiveProfile?.supportsQuietMode ?: true
    val protocolFamily = activePrinter?.effectiveProfile?.protocolFamily
    val isEpsonEscpr = protocolFamily == PrinterProtocolFamily.EPSON_ESCPR
    val isHpZjStream = protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2
    val isHpPcl3Gui2 = protocolFamily == PrinterProtocolFamily.HP_PCL3GUI2

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "การตั้งค่าจะถูกบันทึกอัตโนมัติ และปรับได้อีกครั้งก่อนส่งพิมพ์",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                                    isHpPcl3Gui2 -> "ปกติ (Normal 600 DPI)"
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
                                    isHpPcl3Gui2 -> "ละเอียดสูง (Best 600 DPI)"
                                    else -> "คมชัด 600 DPI"
                                },
                            )
                        },
                    )
                }
            }

            HorizontalDivider()

            if (supportsQuietMode) {
                SettingsToggleRow(
                    title = "พิมพ์เงียบ",
                    description = "ลดเสียงกลไกของเครื่องพิมพ์",
                    checked = options.quietMode,
                    onCheckedChange = { checked -> onUpdateOptions { it.copy(quietMode = checked) } },
                )
            }
            SettingsToggleRow(
                title = "พิมพ์ย้อนกลับ (Reverse)",
                description = "พิมพ์จากหน้าสุดท้ายไปหน้าแรก เพื่อให้หน้า 1 อยู่บนสุด (เปิดเป็นค่าเริ่มต้นใน Canon G2000/G2010)",
                checked = options.reverseOrder,
                onCheckedChange = { checked -> onUpdateOptions { it.copy(reverseOrder = checked) } },
            )
            SettingsToggleRow(
                title = "เว้นขอบล่าง 20 มม.",
                description = "ช่วยให้ข้อความท้ายหน้าพิมพ์ได้ครบใน Canon G2000/G2010",
                checked = options.safeBottomMargin,
                onCheckedChange = { checked -> onUpdateOptions { it.copy(safeBottomMargin = checked) } },
            )
        }
    }
}

@Composable
private fun AndroidSettings(
    isBatteryUnrestricted: Boolean,
    onOpenBatterySettings: () -> Unit,
    onOpenPrintSettings: () -> Unit,
) {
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
                Text(if (isBatteryUnrestricted) "เปิดการตั้งค่าแบตเตอรี่" else "อนุญาตใช้แบตเตอรี่ไม่จำกัด")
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
                Text("เปิดการตั้งค่าการพิมพ์")
            }
            Text(
                "เปิดบริการ PrintMe ในการตั้งค่าการพิมพ์ เพื่อสั่งพิมพ์จากแอปที่รองรับการพิมพ์ของ Android",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PrintHistorySettings(
    printHistory: List<PrintHistoryRecord>,
    historyExpanded: Boolean,
    onExpand: () -> Unit,
    onClear: () -> Unit,
) {
    val formatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "งานพิมพ์ในเครื่อง (" + printHistory.size + ")",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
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
                            contentDescription = if (rec.success) "พิมพ์สำเร็จ" else "พิมพ์ไม่สำเร็จ",
                            modifier = Modifier.size(18.dp),
                            tint = if (rec.success) PrintMeStatusColors.ReadyGreen else PrintMeStatusColors.ErrorRed,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                rec.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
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
                        onClick = onExpand,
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
                HorizontalDivider()
                TextButton(
                    onClick = onClear,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("ล้างประวัติทั้งหมด", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun AboutSettings(
    isGithubUpdaterEnabled: Boolean,
    availableUpdateBadge: ReleaseInfo?,
    onOpenUpdateDialog: () -> Unit,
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
                Icon(Icons.Default.Print, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "PrintMe v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (isGithubUpdaterEnabled) {
                            "รุ่น GitHub อัปเดตได้จากในแอป"
                        } else {
                            "รุ่นออฟไลน์ ใช้งานได้โดยไม่ขอสิทธิ์อินเทอร์เน็ต"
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
                            "มีอัปเดตใหม่ ${availableUpdateBadge.tagName}"
                        isGithubUpdaterEnabled -> "ตรวจสอบอัปเดตจาก GitHub"
                        else -> "ดูวิธีอัปเดตแบบออฟไลน์"
                    },
                )
            }
        }
    }
}

private fun protocolSubtitle(family: PrinterProtocolFamily): String = when (family) {
    PrinterProtocolFamily.CANON_BJRASTER3 -> "Canon BJRaster3"
    PrinterProtocolFamily.CANON_IVEC_PWG -> "PWG-over-IVEC"
    PrinterProtocolFamily.HP_ZJSTREAM_Z2 -> "HP ZjStream"
    PrinterProtocolFamily.HP_PCL3GUI2 -> "HP PCL3GUI2 (Ink Tank 315 / Smart Tank)"
    PrinterProtocolFamily.EPSON_ESCPR -> "Epson ESC/P-R"
    PrinterProtocolFamily.BROTHER_BRLASER -> "brlaser 1030m"
    PrinterProtocolFamily.BROTHER_INKTANK_BRJPC -> "Brother InkTank BRJPC (T500W/T300)"
    PrinterProtocolFamily.BROTHER_INKTANK_PWG -> "Brother InkTank PWG (T420W/T520W)"
    PrinterProtocolFamily.SAMSUNG_QPDL -> "QPDL / SPL"
    PrinterProtocolFamily.GENERIC_PCL5E -> "PCL 5e"
    PrinterProtocolFamily.CANON_CAPT -> "Canon CAPT Hi-SCoA (LBP2900/3000/6000)"
}
