// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.service.ActivePrintJobState
import io.printme.app.ui.theme.PrintMeStatusColors
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.MaintenanceProtocol

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterSelectorScreen(
    printers: List<ConnectedPrinterUi>,
    selectedPrinterKey: String?,
    jobState: ActivePrintJobState,
    isProbingStatus: Boolean = false,
    protocolOverrides: Map<String, MaintenanceProtocol>,
    onBack: () -> Unit,
    onRefreshUsb: () -> Unit,
    onRefreshPrinterStatus: () -> Unit = {},
    onSelectPrinter: (ConnectedPrinterUi) -> Unit,
    onRequestUsbPermission: (ConnectedPrinterUi) -> Unit,
    onSelectProfileOverride: (ConnectedPrinterUi, CanonModelProfile?) -> Unit,
    onSwitchSmartInstall: (ConnectedPrinterUi) -> Unit = {},
    onOpenPrintSettings: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var diagnosticsDeviceId by remember { mutableStateOf<Int?>(null) }
    var profileDeviceId by remember { mutableStateOf<Int?>(null) }

    val activeKey = selectedPrinterKey?.takeIf { key -> printers.any { it.deviceKey == key } }
        ?: printers.firstOrNull()?.deviceKey

    printers.firstOrNull { it.device.deviceId == diagnosticsDeviceId }?.let { target ->
        DiagnosticsDialog(
            printer = target,
            protocolOverride = protocolOverrides[target.deviceKey] ?: MaintenanceProtocol.AUTO,
            latestStatus = if (target.deviceKey == activeKey) jobState.latestStatus else null,
            onDismiss = { diagnosticsDeviceId = null },
        )
    }

    printers.firstOrNull { it.device.deviceId == profileDeviceId }?.let { target ->
        ProfileOverrideDialog(
            printer = target,
            onSelectProfile = { profile ->
                onSelectProfileOverride(target, profile)
                profileDeviceId = null
            },
            onDismiss = { profileDeviceId = null },
        )
    }

    val usbScrollState = rememberScrollState()
    val wifiScrollState = rememberScrollState()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                    }
                },
                title = {
                    Text("เครื่องพิมพ์", fontWeight = FontWeight.Bold)
                },
                actions = {
                    if (selectedTab == 0 && printers.isNotEmpty()) {
                        IconButton(onClick = onRefreshUsb) {
                            Icon(Icons.Default.Refresh, contentDescription = "ค้นหาเครื่องพิมพ์ USB อีกครั้ง")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { PrinterConnectionTab(Icons.Default.Usb, "สาย USB") },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { PrinterConnectionTab(Icons.Default.Wifi, "Wi-Fi") },
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .wrapContentWidth()
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .verticalScroll(if (selectedTab == 0) usbScrollState else wifiScrollState)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (selectedTab == 0) {
                    if (printers.isEmpty()) {
                        UsbEmptyStateCard(onRefreshUsb = onRefreshUsb)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "พบเครื่องพิมพ์ USB ${printers.size} เครื่อง",
                                modifier = Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "เลือกเครื่องที่ต้องการใช้ หรือแตะอ่านสถานะเพื่อเช็กเครื่องที่เลือก",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        printers.forEach { printer ->
                            key(printer.device.deviceId) {
                                SelectablePrinterCard(
                                    printer = printer,
                                    isSelected = printer.deviceKey == activeKey,
                                    jobState = jobState,
                                    isProbingStatus = isProbingStatus,
                                    onRefreshPrinterStatus = onRefreshPrinterStatus,
                                    onSelectPrinter = { onSelectPrinter(printer) },
                                    onRequestUsbPermission = { onRequestUsbPermission(printer) },
                                    onSwitchSmartInstall = { onSwitchSmartInstall(printer) },
                                    onOpenProfileDialog = { profileDeviceId = printer.device.deviceId },
                                    onOpenDiagnostics = { diagnosticsDeviceId = printer.device.deviceId },
                                )
                            }
                        }
                    }
                } else {
                    WifiPlaceholderCard(onOpenPrintSettings = onOpenPrintSettings)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PrinterConnectionTab(icon: ImageVector, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label)
    }
}

@Composable
private fun ProfileOverrideDialog(
    printer: ConnectedPrinterUi,
    onSelectProfile: (CanonModelProfile?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("โปรไฟล์เครื่องพิมพ์") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "ตอนนี้ใช้ ${printer.effectiveProfile.displayName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                FilledTonalButton(
                    onClick = { onSelectProfile(null) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("ใช้อัตโนมัติ (แนะนำ)")
                }
                Text(
                    "ตรวจพบ ${printer.detected.profile.displayName} เลือกรุ่นด้านล่างเมื่อแอปตรวจพบรุ่นไม่ตรงเท่านั้น",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                CanonModelProfile.entries.forEach { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { onSelectProfile(profile) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = profile.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("ปิด")
            }
        },
    )
}

@Composable
private fun UsbEmptyStateCard(onRefreshUsb: () -> Unit) {
    var showCompatibility by rememberSaveable { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.size(52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Usb, contentDescription = null, modifier = Modifier.size(28.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "ยังไม่พบเครื่องพิมพ์",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "เชื่อมต่อด้วยสาย USB OTG แล้วลองค้นหาอีกครั้ง",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OtgStepRow(step = "1", text = "เปิดเครื่องพิมพ์และรอจนเครื่องพร้อม")
            OtgStepRow(step = "2", text = "ต่อสาย USB จากเครื่องพิมพ์เข้ามือถือผ่านหัวแปลง OTG")
            OtgStepRow(step = "3", text = "หาก Android ขอสิทธิ์ใช้งาน USB ให้แตะอนุญาต")

            Button(
                onClick = onRefreshUsb,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("ค้นหาเครื่องพิมพ์อีกครั้ง")
            }
        }
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { showCompatibility = !showCompatibility }
                    .semantics { stateDescription = if (showCompatibility) "ขยายแล้ว" else "ย่ออยู่" }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "ตัวอย่างรุ่นที่รองรับ",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Icon(
                    if (showCompatibility) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                )
            }
            if (showCompatibility) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "Canon MP287, G2000–G3010, G2020/G3020/TS3400, LBP2900/3000/6000",
                        "HP Ink Tank 315 / 310 / 415 / 115 & Smart Tank 500 / 510",
                        "Brother InkTank DCP-T500W/T300/T420W/T520W และ Brother Laser",
                        "Epson EcoTank L120–L5290",
                        "Fuji Xerox, HP Laser, Samsung และเครื่องที่รองรับ PCL 5e",
                    ).forEach { example ->
                        Text(
                            example,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OtgStepRow(step: String, text: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = CircleShape,
            modifier = Modifier.size(26.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(step, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(top = 2.dp),
        )
    }
}

@Composable
private fun SelectablePrinterCard(
    printer: ConnectedPrinterUi,
    isSelected: Boolean,
    jobState: ActivePrintJobState,
    isProbingStatus: Boolean,
    onRefreshPrinterStatus: () -> Unit,
    onSelectPrinter: () -> Unit,
    onRequestUsbPermission: () -> Unit,
    onSwitchSmartInstall: () -> Unit = {},
    onOpenProfileDialog: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    var overflowExpanded by remember { mutableStateOf(false) }
    val isNcceUnsupported = CanonMaintenance.isUnsupportedNcceModel(printer.detected)
    val isSmartInstall = printer.isSmartInstallMode
    val isMonoPrinter = !printer.effectiveProfile.supportsColor
    val latestStatus = if (isSelected) jobState.latestStatus else null

    val statusColor = when {
        isNcceUnsupported || latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
        !printer.hasPermission || isSmartInstall -> PrintMeStatusColors.WarningAmber
        else -> PrintMeStatusColors.ReadyGreen
    }

    val statusLabel = when {
        isNcceUnsupported -> "ยังไม่รองรับเครื่องรุ่นนี้"
        !printer.hasPermission -> "ต้องอนุญาตให้แอปใช้ USB"
        isSmartInstall -> "ต้องสลับโหมด HP Smart Install"
        latestStatus?.isError == true -> "เครื่องพิมพ์แจ้งปัญหา"
        isMonoPrinter -> "เชื่อมต่อ USB · พิมพ์ขาวดำ"
        else -> "เชื่อมต่อ USB"
    }

    OutlinedCard(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.surfaceContainerLow
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = if (isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        } else {
            CardDefaults.outlinedCardBorder()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    if (isSelected) {
                        Text(
                            "เครื่องที่เลือก",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = printer.detected.modelName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusDot(color = statusColor, sizeDp = 7)
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { overflowExpanded = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "ตัวเลือกเพิ่มเติมของเครื่องพิมพ์",
                        )
                    }
                    DropdownMenu(
                        expanded = overflowExpanded,
                        onDismissRequest = { overflowExpanded = false },
                    ) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                            text = { Text("เปลี่ยนโปรไฟล์รุ่น") },
                            onClick = {
                                overflowExpanded = false
                                onOpenProfileDialog()
                            },
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Default.Build, contentDescription = null) },
                            text = { Text("ข้อมูลวินิจฉัย") },
                            onClick = {
                                overflowExpanded = false
                                onOpenDiagnostics()
                            },
                        )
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
                            ?: "เครื่องพิมพ์รุ่นนี้ยังไม่รองรับในเวอร์ชันนี้",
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
                            text = if (printer.hasPermission) {
                                "HP Smart Install ทำให้เครื่องแสดงเป็นไดรฟ์ CD-ROM ให้สลับเป็นโหมดเครื่องพิมพ์เพื่อใช้งาน"
                            } else {
                                "อนุญาต USB ก่อน แล้วสลับ HP Smart Install เป็นโหมดเครื่องพิมพ์"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        if (printer.hasPermission) {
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
            }

            if (isSelected && printer.hasPermission && !isSmartInstall && !isNcceUnsupported) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (isMonoPrinter) "สถานะและผงหมึก" else "สถานะและระดับหมึก",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = latestStatus?.humanMessage
                                ?: if (jobState.isRunning) "อ่านสถานะได้เมื่องานปัจจุบันเสร็จ" else "ยังไม่มีข้อมูลจากเครื่องพิมพ์",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (latestStatus?.isError == true) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (latestStatus != null && latestStatus.inkStatuses.isNotEmpty()) {
                            InkLevelBars(inkStatuses = latestStatus.inkStatuses, compact = false)
                        }
                        TextButton(
                            onClick = onRefreshPrinterStatus,
                            enabled = !jobState.isRunning && !isProbingStatus,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            if (isProbingStatus) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(if (isProbingStatus) "กำลังอ่านสถานะ…" else "อ่านสถานะล่าสุด")
                        }
                    }
                }
            }

            if (!printer.hasPermission) {
                Button(
                    onClick = onRequestUsbPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Usb, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("อนุญาตให้ใช้ USB")
                }
            } else if (isSelected) {
                FilledTonalButton(
                    onClick = onSelectPrinter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("ใช้เครื่องนี้ต่อ")
                }
            } else {
                Button(
                    onClick = onSelectPrinter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("เลือกใช้เครื่องนี้")
                }
            }
        }
    }
}

@Composable
private fun WifiPlaceholderCard(onOpenPrintSettings: () -> Unit) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Wifi,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "พิมพ์ผ่าน Wi-Fi",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "เปิดบริการพิมพ์ของ Android",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                "หากมือถือและเครื่องพิมพ์อยู่ในเครือข่ายเดียวกัน ให้เลือกบริการพิมพ์ที่รองรับใน Android สำหรับการพิมพ์ตรงด้วย Print Me ให้ใช้สาย USB OTG",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = onOpenPrintSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.Settings, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("เปิดตั้งค่าการพิมพ์ของ Android")
            }
        }
    }
}
