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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    var selectedTab by remember { mutableIntStateOf(0) }
    var diagPrinter by remember { mutableStateOf<ConnectedPrinterUi?>(null) }
    var profileDialogPrinter by remember { mutableStateOf<ConnectedPrinterUi?>(null) }

    val activeKey = selectedPrinterKey?.takeIf { key -> printers.any { it.deviceKey == key } }
        ?: printers.firstOrNull()?.deviceKey

    if (diagPrinter != null) {
        val target = diagPrinter!!
        DiagnosticsDialog(
            printer = target,
            protocolOverride = protocolOverrides[target.deviceKey] ?: MaintenanceProtocol.AUTO,
            latestStatus = if (target.deviceKey == activeKey) jobState.latestStatus else null,
            onDismiss = { diagPrinter = null },
        )
    }

    if (profileDialogPrinter != null) {
        val target = profileDialogPrinter!!
        ProfileOverrideDialog(
            printer = target,
            onSelectProfile = { profile ->
                onSelectProfileOverride(target, profile)
                profileDialogPrinter = null
            },
            onDismiss = { profileDialogPrinter = null },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                    }
                },
                title = {
                    Text("เลือกเครื่องพิมพ์", fontWeight = FontWeight.Bold)
                },
                actions = {
                    IconButton(onClick = onRefreshUsb) {
                        Icon(Icons.Default.Refresh, contentDescription = "ค้นหาเครื่องพิมพ์")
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
                    text = { Text("USB OTG") },
                    icon = { Icon(Icons.Default.Usb, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Wi-Fi (เร็วๆ นี้)") },
                    icon = { Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (selectedTab == 0) {
                    if (printers.isEmpty()) {
                        UsbEmptyStateCard(onRefreshUsb = onRefreshUsb)
                    } else {
                        printers.forEach { printer ->
                            val isSelected = printer.deviceKey == activeKey
                            SelectablePrinterCard(
                                printer = printer,
                                isSelected = isSelected,
                                jobState = jobState,
                                isProbingStatus = isProbingStatus,
                                onRefreshPrinterStatus = onRefreshPrinterStatus,
                                onSelectPrinter = { onSelectPrinter(printer) },
                                onRequestUsbPermission = { onRequestUsbPermission(printer) },
                                onSwitchSmartInstall = { onSwitchSmartInstall(printer) },
                                onOpenProfileDialog = { profileDialogPrinter = printer },
                                onOpenDiagnostics = { diagPrinter = printer },
                            )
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
private fun ProfileOverrideDialog(
    printer: ConnectedPrinterUi,
    onSelectProfile: (CanonModelProfile?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("เลือกโปรไฟล์รุ่นเครื่องพิมพ์") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "ค่าอัตโนมัติ: ${printer.detected.profile.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectProfile(null) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = false,
                        onClick = { onSelectProfile(null) },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "อัตโนมัติ (แนะนำ)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
                CanonModelProfile.entries.forEach { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectProfile(profile) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = printer.effectiveProfile == profile,
                            onClick = { onSelectProfile(profile) },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = profile.displayName,
                            style = MaterialTheme.typography.bodySmall,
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
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp, horizontal = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Smartphone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Usb,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Print,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
            }

            Text(
                "ยังไม่พบเครื่องพิมพ์ USB",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )

            OtgStepRow(
                step = "1",
                text = "เสียบสาย USB OTG ระหว่างมือถือกับเครื่องพิมพ์ Canon (MP287, G2000–G3010, G2020/G3020/TS3400, LBP2900/3000/6000), Brother InkTank (DCP-T500W/T300/T420W/T520W), Epson EcoTank (L120–L5290), Fuji Xerox, Brother Laser, HP Laser, Samsung หรือ PCL 5e",
            )
            OtgStepRow(
                step = "2",
                text = "เปิดสวิตช์เครื่องพิมพ์ให้ไฟสถานะติดปกติ",
            )
            OtgStepRow(
                step = "3",
                text = "กด 'อนุญาต' เมื่อ Android แสดงหน้าต่างขอสิทธิ์ใช้งาน USB",
            )

            Button(
                onClick = onRefreshUsb,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("ค้นหาเครื่องพิมพ์ USB")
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
            shape = CircleShape,
            modifier = Modifier.size(24.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = step,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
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
        isNcceUnsupported -> "ยังไม่รองรับในเวอร์ชันนี้"
        !printer.hasPermission -> "รออนุญาต USB"
        isSmartInstall -> "อยู่ในโหมด HP Smart Install (CD-ROM)"
        latestStatus?.isError == true -> latestStatus.humanMessage
        isMonoPrinter -> "เชื่อมต่อผ่าน USB • เลเซอร์ขาวดำพร้อมพิมพ์"
        else -> "เชื่อมต่อผ่าน USB • พร้อมพิมพ์"
    }

    OutlinedCard(
        shape = RoundedCornerShape(16.dp),
        border = if (isSelected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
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
                        text = statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                    )
                }
                if (isSelected) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = "กำลังใช้งาน",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
                            text = { Text("ข้อมูลตรวจเช็ก (Diagnostics)") },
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
                            text = "เครื่อง HP LaserJet อยู่ในโหมด HP Smart Install (จำลองไดรฟ์ติดตั้ง USB CD-ROM) จึงยังไม่เห็นพอร์ตพิมพ์ Class 7 กรุณากดอนุญาต USB แล้วกดปุ่มด้านล่างเพื่อสลับโหมด",
                            style = MaterialTheme.typography.bodySmall,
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

            if (isSelected && !isSmartInstall) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val canProbe = printer.hasPermission && !isNcceUnsupported && !jobState.isRunning && !isProbingStatus
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = latestStatus?.humanMessage
                                    ?: if (isMonoPrinter) "สถานะเครื่องและโทนเนอร์สด" else "สถานะและระดับหมึกสด",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (latestStatus?.isError == true) {
                                    PrintMeStatusColors.ErrorRed
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                            )
                            TextButton(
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
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isMonoPrinter) "อ่านสถานะ" else "อ่านหมึก")
                                }
                            }
                        }

                        if (latestStatus != null && latestStatus.inkStatuses.isNotEmpty()) {
                            InkLevelBars(
                                inkStatuses = latestStatus.inkStatuses,
                                compact = false,
                            )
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
                    Text("อนุญาตเชื่อมต่อ USB")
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
                    Text("กำลังใช้งานเครื่องนี้ ✓")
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
                        "พิมพ์ผ่าน Wi-Fi (เร็วๆ นี้)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "กำลังพัฒนาเพื่อรองรับเครื่องพิมพ์ไร้สายในเวอร์ชันถัดไป",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(
                "ตอนนี้ PrintMe เน้นการพิมพ์ตรงผ่านสาย USB OTG ที่เสถียรและไม่ขอสิทธิ์เครือข่าย สำหรับเครื่องพิมพ์ Wi-Fi ในวงเดียวกัน คุณสามารถใช้ระบบพิมพ์มาตรฐานของ Android ได้จากปุ่มด้านล่าง",
                style = MaterialTheme.typography.bodySmall,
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
