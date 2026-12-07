// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.prefs.MaintenanceRecord
import io.printme.app.service.ActivePrintJobState
import io.printme.app.ui.theme.PrintMeStatusColors
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.InkGroup
import io.printme.canonbjl.MaintenanceAction
import io.printme.canonbjl.MaintenanceProtocol
import io.printme.canonbjl.PrinterProtocolFamily
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun MaintenanceScreen(
    contentPadding: PaddingValues = PaddingValues(0.dp),
    showBackButton: Boolean = false,
    printers: List<ConnectedPrinterUi>,
    activePrinter: ConnectedPrinterUi? = printers.firstOrNull(),
    jobState: ActivePrintJobState,
    selectedProtocol: MaintenanceProtocol,
    quietModeEnabled: Boolean,
    deepCleanRestRemainingSec: Long,
    deepCleanCount24h: Int,
    maintenanceHistory: List<MaintenanceRecord>,
    onBack: () -> Unit = {},
    onRefreshUsb: () -> Unit,
    onOpenPrinterSelector: () -> Unit = {},
    onSelectProtocol: (ConnectedPrinterUi, MaintenanceProtocol) -> Unit,
    onSwitchSmartInstall: (ConnectedPrinterUi) -> Unit = {},
    onRunMaintenance: (ConnectedPrinterUi, MaintenanceAction, InkGroup) -> Unit,
    onCancelJob: (String?) -> Unit,
    onClearQueue: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val isNcceUnsupported = activePrinter != null && CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected)
    val isSmartInstall = activePrinter?.isSmartInstallMode == true
    val canSendUsb = activePrinter != null && !isNcceUnsupported && !isSmartInstall
    var selectedInkGroup by remember { mutableStateOf(InkGroup.ALL) }
    var showDeepCleanConfirm by remember { mutableStateOf(false) }
    var advancedProtocolExpanded by remember { mutableStateOf(false) }
    var historyExpanded by remember { mutableStateOf(false) }
    var fallbackGuideProfile by remember { mutableStateOf(CanonModelProfile.G2000_G2010) }
    var fallbackGuideModelHint by remember { mutableStateOf("G2010") }

    val resolvedProtocol = if (activePrinter != null) {
        CanonMaintenance.resolveProtocol(
            profile = activePrinter.effectiveProfile,
            productId = activePrinter.device.productId,
            modelName = activePrinter.detected.modelName,
            override = selectedProtocol,
        )
    } else {
        CanonMaintenance.resolveProtocol(
            profile = fallbackGuideProfile,
            productId = 0,
            modelName = fallbackGuideModelHint,
            override = selectedProtocol,
        )
    }
    val isLaser = resolvedProtocol == MaintenanceProtocol.HP_PJL ||
        resolvedProtocol == MaintenanceProtocol.LASER_PJL ||
        resolvedProtocol == MaintenanceProtocol.CANON_CAPT_STATUS
    val isCaptStatus = resolvedProtocol == MaintenanceProtocol.CANON_CAPT_STATUS
    val isBrotherPjl = resolvedProtocol == MaintenanceProtocol.BROTHER_PJL
    val isEpsonRemote = resolvedProtocol == MaintenanceProtocol.EPSON_REMOTE
    var guideExpanded by remember(activePrinter?.deviceKey, isLaser, isBrotherPjl) {
        mutableStateOf(activePrinter == null || isLaser || isBrotherPjl)
    }

    val guide = if (activePrinter != null) {
        CanonMaintenance.guideFor(
            profile = activePrinter.effectiveProfile,
            productId = activePrinter.device.productId,
            modelName = activePrinter.detected.modelName,
        )
    } else {
        CanonMaintenance.guideFor(
            profile = fallbackGuideProfile,
            productId = 0,
            modelName = fallbackGuideModelHint,
        )
    }

    val coroutineScope = rememberCoroutineScope()
    val guideRequester = remember { BringIntoViewRequester() }

    val statusDotColor = when {
        activePrinter == null -> PrintMeStatusColors.ErrorRed
        isNcceUnsupported || jobState.latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
        !activePrinter.hasPermission || isSmartInstall -> PrintMeStatusColors.WarningAmber
        else -> PrintMeStatusColors.ReadyGreen
    }

    val openHardwareGuide: () -> Unit = {
        guideExpanded = true
        coroutineScope.launch {
            guideRequester.bringIntoView()
        }
    }

    if (showDeepCleanConfirm && activePrinter != null) {
        DeepCleanConfirmDialog(
            inkGroup = selectedInkGroup,
            restRemainingSec = deepCleanRestRemainingSec,
            deepCleanCount24h = deepCleanCount24h,
            onConfirm = {
                showDeepCleanConfirm = false
                onRunMaintenance(activePrinter, MaintenanceAction.CLEAN_DEEP, selectedInkGroup)
            },
            onDismiss = { showDeepCleanConfirm = false },
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                        }
                    }
                },
                title = {
                    Column {
                        Text("บำรุงรักษา", fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenPrinterSelector)
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusDot(color = statusDotColor, sizeDp = 8)
                            Text(
                                activePrinter?.detected?.modelName
                                    ?: "ไม่ได้เชื่อมต่อเครื่องพิมพ์ • แตะเพื่อเชื่อมต่อ",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canSendUsb && activePrinter.hasPermission) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    statusDotColor
                                },
                            )
                        }
                    }
                },
                actions = {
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
                .padding(bottom = contentPadding.calculateBottomPadding())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            JobStatusBanner(
                jobState = jobState,
                onCancel = onCancelJob,
                onDismiss = onDismissBanner,
                onClearQueue = onClearQueue,
            )

            if (activePrinter == null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "เสียบสาย USB OTG เพื่อส่งคำสั่งดูแลรักษาและอ่านสถานะเครื่อง",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            "หากยังไม่ได้ต่อเครื่อง สามารถเลือกดูคู่มือหน้าเครื่องหรือไฟ LED ด้านล่างได้ทันที",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = onOpenPrinterSelector,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.Usb, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("เชื่อมต่อเครื่องพิมพ์")
                        }
                    }
                }
            }

            if (isNcceUnsupported) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "เครื่องรุ่นนี้ยังไม่รองรับคำสั่งล้างหัวผ่าน USB ในเวอร์ชันนี้",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                CanonMaintenance.unsupportedModelReasonThai(activePrinter!!.detected)
                                    ?: "${activePrinter.detected.modelName} ใช้ระบบคำสั่งรุ่นใหม่ กรุณาใช้คู่มือกดปุ่มหน้าเครื่องด้านล่างแทน",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            } else if (isSmartInstall && activePrinter != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "เครื่อง HP LaserJet อยู่ในโหมด HP Smart Install (CD-ROM)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            "ต้องสลับพอร์ตจาก CD-ROM เป็นโหมดเครื่องพิมพ์ Class 7 ก่อนจึงจะอ่านสถานะ @PJL INFO STATUS หรือสั่งพิมพ์ได้",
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

            // 1. Live Status & Ink / Toner Telemetry Card
            LiveTelemetryCard(
                canSendUsb = canSendUsb,
                isLaser = isLaser,
                isCaptStatus = isCaptStatus,
                isBrotherPjl = isBrotherPjl,
                jobState = jobState,
                onRefreshStatus = {
                    if (activePrinter != null && canSendUsb) {
                        onRunMaintenance(activePrinter, MaintenanceAction.STATUS_REFRESH, InkGroup.ALL)
                    }
                },
            )

            if (!isLaser && !isBrotherPjl) {
                // Deep Clean Cooldown & 24h Warning Banners
                if (deepCleanRestRemainingSec > 0L) {
                    val mins = deepCleanRestRemainingSec / 60L
                    val secs = deepCleanRestRemainingSec % 60L
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    String.format(Locale.US, "พักหัวพิมพ์หลังล้างขั้นลึก: เหลือ %02d:%02d นาที", mins, secs),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Text(
                                    "ล็อกปุ่มล้างขั้นลึกชั่วคราวครบ 10 นาที เพื่อให้หมึกไหลเข้าหัวพิมพ์และลดความร้อน",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                    }
                }

                if (deepCleanCount24h >= 2) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "เตือน: วันนี้ล้างขั้นลึกแล้ว $deepCleanCount24h ครั้ง",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    "การล้างขั้นลึกบ่อยทำให้เปลืองหมึกและเร่งซับหมึกเต็ม ควรเช็กหัวพิมพ์ก่อนทุกครั้ง",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                // 2. Primary Head Maintenance Section + Compact Ink Group Row
                Text(
                    "ดูแลหัวพิมพ์",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )

                if (!isEpsonRemote) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        InkGroup.entries.forEach { group ->
                            val shortLabel = when (group) {
                                InkGroup.ALL -> "ทุกสี"
                                InkGroup.BLACK -> "หมึกดำ"
                                InkGroup.COLOR -> "หมึกสี"
                            }
                            FilterChip(
                                selected = selectedInkGroup == group,
                                onClick = { selectedInkGroup = group },
                                label = { Text(shortLabel) },
                            )
                        }
                    }
                }

                val nozzleSupported = CanonMaintenance.isActionSupported(MaintenanceAction.NOZZLE_CHECK, resolvedProtocol)
                MaintenanceActionCard(
                    title = "พิมพ์ลายเช็กหัวพิมพ์",
                    subtitle = "ใช้ ~${MaintenanceAction.NOZZLE_CHECK.estimatedSeconds} วิ • ใส่ A4 1 แผ่นเพื่อตรวจเส้นหมึกขาด",
                    buttonLabel = "พิมพ์ลายเช็กหัวพิมพ์",
                    icon = Icons.Default.Print,
                    enabled = canSendUsb && nozzleSupported,
                    prominent = true,
                    onClick = {
                        activePrinter?.let { onRunMaintenance(it, MaintenanceAction.NOZZLE_CHECK, InkGroup.ALL) }
                    },
                )

                val cleanRegularSupported = CanonMaintenance.isActionSupported(MaintenanceAction.CLEAN_REGULAR, resolvedProtocol)
                MaintenanceActionCard(
                    title = "ล้างหัวพิมพ์ปกติ",
                    subtitle = if (isEpsonRemote) {
                        "ใช้ ~1–2 นาที • ล้างหัวพิมพ์ทุกสี (BK/C/M/Y) • แก้เส้นขาดเล็กน้อย"
                    } else {
                        "ใช้ ~1 นาที • หมึก: ${selectedInkGroup.displayName} • แก้เส้นขาดเล็กน้อย"
                    },
                    buttonLabel = "ล้างหัวพิมพ์ปกติ",
                    icon = Icons.Default.CleaningServices,
                    enabled = canSendUsb && cleanRegularSupported,
                    prominent = true,
                    onClick = {
                        activePrinter?.let { onRunMaintenance(it, MaintenanceAction.CLEAN_REGULAR, selectedInkGroup) }
                    },
                )

                val deepCleanSupported = CanonMaintenance.isActionSupported(MaintenanceAction.CLEAN_DEEP, resolvedProtocol)
                val deepCleanButtonLabel = if (deepCleanRestRemainingSec > 0L) {
                    val mins = deepCleanRestRemainingSec / 60L
                    val secs = deepCleanRestRemainingSec % 60L
                    String.format(Locale.US, "พักหัวพิมพ์อีก %02d:%02d นาที", mins, secs)
                } else {
                    "ล้างหัวพิมพ์ขั้นลึก (~2.5 นาที)"
                }
                if (deepCleanSupported) {
                    MaintenanceActionCard(
                        title = "ล้างหัวพิมพ์ขั้นลึก",
                        subtitle = "ใช้หมึกสูงมาก • ใช้เมื่อล้างปกติแล้วเส้นยังไม่ออก (มีระบบพัก 10 นาที)",
                        buttonLabel = deepCleanButtonLabel,
                        icon = Icons.Default.WaterDrop,
                        enabled = canSendUsb && deepCleanRestRemainingSec <= 0L,
                        prominent = true,
                        isWarning = true,
                        onClick = { showDeepCleanConfirm = true },
                    )
                } else if (isEpsonRemote) {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "Epson EcoTank ล้างทุกสีในโหมดล้างปกติ • หากต้องการไล่น้ำหมึกแรง (Power Cleaning) โปรดดูคำเตือนและวิธีทำในคู่มือด้านล่าง",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                val rollerSupported = CanonMaintenance.isActionSupported(MaintenanceAction.ROLLER_CLEAN, resolvedProtocol)
                val bottomPlateSupported = CanonMaintenance.isActionSupported(MaintenanceAction.BOTTOM_PLATE_CLEAN, resolvedProtocol)
                val quietOnSupported = CanonMaintenance.isActionSupported(MaintenanceAction.QUIET_MODE_ON, resolvedProtocol)
                val quietOffSupported = CanonMaintenance.isActionSupported(MaintenanceAction.QUIET_MODE_OFF, resolvedProtocol)

                // 3. Secondary Paper Feed & Quiet Mode Section
                Text(
                    when {
                        isEpsonRemote -> "ปุ่มกดหน้าเครื่อง & คำแนะนำเพิ่มเติม"
                        !quietOnSupported && !quietOffSupported -> "การป้อนกระดาษ & แผ่นรอง"
                        else -> "การป้อนกระดาษ & โหมดเงียบ"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )

                if (!rollerSupported && !bottomPlateSupported && !quietOnSupported) {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "ปุ่มบำรุงรักษาบนตัวเครื่องพิมพ์",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (isEpsonRemote) {
                                    "เครื่องพิมพ์ Epson EcoTank สามารถกดปุ่ม Stop (สามเหลี่ยมสีแดง) หน้าเครื่องเพื่อเช็กหัวพิมพ์/ล้างหัวพิมพ์ รวมถึงตั้งโหมดพิมพ์เงียบรายชิ้นงานในหน้าตั้งค่าการพิมพ์ได้"
                                } else {
                                    "เครื่องพิมพ์รุ่นนี้สั่งล้างลูกยางดึงกระดาษ (เลข 6), เช็ดแผ่นรองรางกระดาษ (เลข 7) และโหมดเงียบได้จากปุ่มบนตัวเครื่องโดยตรง"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = openHardwareGuide,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isEpsonRemote) "ดูคู่มือปุ่มกด & ไฟเตือน Epson L3210" else "ดูวิธีกดปุ่มหน้าเครื่อง (เลข 6 / เลข 7)")
                            }
                        }
                    }
                } else {
                    if (rollerSupported) {
                        MaintenanceActionCard(
                            title = "ล้างลูกยางดึงกระดาษ",
                            subtitle = "ใช้ ~90 วิ • ใส่กระดาษ A4 1 แผ่นเพื่อทำความสะอาดลูกยาง",
                            buttonLabel = "ล้างลูกยางดึงกระดาษ",
                            icon = Icons.Default.Build,
                            enabled = canSendUsb,
                            onClick = {
                                activePrinter?.let { onRunMaintenance(it, MaintenanceAction.ROLLER_CLEAN, InkGroup.ALL) }
                            },
                        )
                    }

                    if (bottomPlateSupported) {
                        MaintenanceActionCard(
                            title = "เช็ดคราบหมึกแผ่นรอง",
                            subtitle = "พับ A4 ครึ่งแผ่นตามขวางแล้วคลี่ออกใส่ถาดหลัง เพื่อซับคราบหมึก",
                            buttonLabel = "เช็ดคราบหมึกแผ่นรอง",
                            icon = Icons.Default.CleaningServices,
                            enabled = canSendUsb,
                            onClick = {
                                activePrinter?.let { onRunMaintenance(it, MaintenanceAction.BOTTOM_PLATE_CLEAN, InkGroup.ALL) }
                            },
                        )
                    }

                    if (quietOnSupported || quietOffSupported) {
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (quietModeEnabled) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "โหมดพิมพ์เงียบถาวรบนเครื่อง",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "ค่าเริ่มต้นในแอป: ${if (quietModeEnabled) "เปิดอยู่" else "ปิดอยู่"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = {
                                            activePrinter?.let { onRunMaintenance(it, MaintenanceAction.QUIET_MODE_ON, InkGroup.ALL) }
                                        },
                                        enabled = canSendUsb && quietOnSupported,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Text("เปิดพิมพ์เงียบ")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            activePrinter?.let { onRunMaintenance(it, MaintenanceAction.QUIET_MODE_OFF, InkGroup.ALL) }
                                        },
                                        enabled = canSendUsb && quietOffSupported,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Text("ปิดพิมพ์เงียบ")
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (isBrotherPjl) {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            activePrinter?.effectiveProfile?.displayName ?: guide.familyTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            guide.inkNoteThai,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Brother InkTank รองรับการอ่านสถานะผ่าน USB (PJL) — สำหรับการเช็กหัวพิมพ์และล้างหัวพิมพ์ให้กดเมนู/ปุ่มหน้าเครื่องตามคู่มือด้านล่าง",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = openHardwareGuide,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("ดูคู่มือล้างหัวพิมพ์หน้าเครื่อง Brother InkTank")
                        }
                    }
                }
            } else {
                ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            activePrinter?.effectiveProfile?.displayName ?: guide.familyTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            guide.inkNoteThai,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "เครื่องเลเซอร์ใช้ผงหมึกแห้ง จึงไม่จำเป็นต้องล้างหัวพิมพ์ — กดไอคอนรีเฟรชด้านบนเพื่อเช็กสถานะ ${if (isCaptStatus) "CAPT" else "PJL"} / โทนเนอร์",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // 4. Expandable Hardware Physical Button / Blink Code Guide
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(guideRequester),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { guideExpanded = !guideExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(
                                    when {
                                        isLaser -> "คู่มือไฟสถานะ / โทนเนอร์เครื่องเลเซอร์"
                                        isBrotherPjl -> "คู่มือปุ่มหน้าเครื่อง / ล้างหัวพิมพ์ Brother InkTank"
                                        else -> "คู่มือกดปุ่มหน้าเครื่อง / นับไฟกระพริบ"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    guide.familyTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(
                            imageVector = if (guideExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (guideExpanded) "ย่อคู่มือ" else "ขยายคู่มือ",
                        )
                    }

                    if (guideExpanded) {
                        Spacer(Modifier.height(10.dp))
                        if (activePrinter == null) {
                            Text(
                                "เลือกดูคู่มือตามรุ่นเครื่อง:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 6.dp),
                            ) {
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.G2000_G2010 && fallbackGuideModelHint == "G2010",
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.G2000_G2010
                                        fallbackGuideModelHint = "G2010"
                                    },
                                    label = { Text("G2010 / G1010 (จอ)") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.G2000_G2010 && fallbackGuideModelHint == "G2000",
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.G2000_G2010
                                        fallbackGuideModelHint = "G2000"
                                    },
                                    label = { Text("G2000 / G3000 (นับไฟ)") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.CANON_PIXMA_G3020_NCCE,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.CANON_PIXMA_G3020_NCCE
                                        fallbackGuideModelHint = "G3020"
                                    },
                                    label = { Text("G2020 / G3020 / TS3400") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.MP287,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.MP287
                                        fallbackGuideModelHint = "MP287"
                                    },
                                    label = { Text("MP287 / MP280") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.HP_LASERJET_PRO_M12A,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.HP_LASERJET_PRO_M12A
                                        fallbackGuideModelHint = "HP LaserJet Pro M12a"
                                    },
                                    label = { Text("HP M12a") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.EPSON_ECOTANK_L3210,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.EPSON_ECOTANK_L3210
                                        fallbackGuideModelHint = "Epson EcoTank L3210"
                                    },
                                    label = { Text("Epson L3210") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.FUJI_XEROX_P115B,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.FUJI_XEROX_P115B
                                        fallbackGuideModelHint = "Fuji Xerox DocuPrint P115b"
                                    },
                                    label = { Text("Fuji Xerox P115b") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.BROTHER_LASER,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.BROTHER_LASER
                                        fallbackGuideModelHint = "Brother HL-L2320D"
                                    },
                                    label = { Text("Brother Laser") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.HP_LASER_107A_SAMSUNG_SPL
                                        fallbackGuideModelHint = "HP Laser 107a"
                                    },
                                    label = { Text("HP 107a / Samsung") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.PCL5E_LASER,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.PCL5E_LASER
                                        fallbackGuideModelHint = "PCL 5e Laser"
                                    },
                                    label = { Text("PCL 5e Laser") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.BROTHER_INKTANK_T500W,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.BROTHER_INKTANK_T500W
                                        fallbackGuideModelHint = "Brother DCP-T500W"
                                    },
                                    label = { Text("Brother T500W / T300") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.BROTHER_INKTANK_T420W,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.BROTHER_INKTANK_T420W
                                        fallbackGuideModelHint = "Brother DCP-T420W"
                                    },
                                    label = { Text("Brother T420W / T520W") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.CANON_LBP2900_CAPT,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.CANON_LBP2900_CAPT
                                        fallbackGuideModelHint = "Canon LBP2900"
                                    },
                                    label = { Text("Canon LBP2900 / LBP6000") },
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = guide.inkNoteThai,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            guide.entries.forEachIndexed { idx, entry ->
                                if (idx > 0) HorizontalDivider()
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "${entry.codeOrSignal} — ${entry.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        entry.stepsThai,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Collapsible Advanced Protocol Settings (collapsed by default)
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { advancedProtocolExpanded = !advancedProtocolExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(
                                    "ตั้งค่าขั้นสูง (โหมดคำสั่ง USB)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    if (selectedProtocol == MaintenanceProtocol.AUTO) {
                                        "อัตโนมัติ (แนะนำ): ${resolvedProtocol.displayName}"
                                    } else {
                                        "กำหนดเอง: ${resolvedProtocol.displayName}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(
                            imageVector = if (advancedProtocolExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (advancedProtocolExpanded) "ย่อ" else "ขยาย",
                        )
                    }

                    if (advancedProtocolExpanded) {
                        Spacer(Modifier.height(10.dp))
                        val protocolChoices = when (activePrinter?.effectiveProfile?.protocolFamily) {
                            PrinterProtocolFamily.HP_ZJSTREAM_Z2 -> listOf(
                                MaintenanceProtocol.AUTO,
                                MaintenanceProtocol.HP_PJL,
                            )
                            PrinterProtocolFamily.BROTHER_BRLASER,
                            PrinterProtocolFamily.SAMSUNG_QPDL,
                            PrinterProtocolFamily.GENERIC_PCL5E,
                            -> listOf(
                                MaintenanceProtocol.AUTO,
                                MaintenanceProtocol.LASER_PJL,
                            )
                            PrinterProtocolFamily.BROTHER_INKTANK_PWG,
                            PrinterProtocolFamily.BROTHER_INKTANK_BRJPC,
                            -> listOf(
                                MaintenanceProtocol.AUTO,
                                MaintenanceProtocol.BROTHER_PJL,
                            )
                            PrinterProtocolFamily.CANON_CAPT -> listOf(
                                MaintenanceProtocol.AUTO,
                                MaintenanceProtocol.CANON_CAPT_STATUS,
                            )
                            PrinterProtocolFamily.EPSON_ESCPR -> listOf(
                                MaintenanceProtocol.AUTO,
                                MaintenanceProtocol.EPSON_REMOTE,
                            )
                            PrinterProtocolFamily.CANON_IVEC_PWG -> listOf(
                                MaintenanceProtocol.AUTO,
                                MaintenanceProtocol.IVEC_XML_V2,
                                MaintenanceProtocol.IVEC_XML,
                            )
                            PrinterProtocolFamily.CANON_BJRASTER3,
                            null,
                            -> listOf(
                                MaintenanceProtocol.AUTO,
                                MaintenanceProtocol.IVEC_XML,
                                MaintenanceProtocol.BJL_CLASSIC,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            protocolChoices.forEach { protocol ->
                                FilterChip(
                                    selected = selectedProtocol == protocol,
                                    onClick = {
                                        if (activePrinter != null) {
                                            onSelectProtocol(activePrinter, protocol)
                                        }
                                    },
                                    enabled = canSendUsb,
                                    label = { Text(protocol.displayName) },
                                )
                            }
                        }
                    }
                }
            }

            // 6. Recent Maintenance History (2 items + View All toggle)
            MaintenanceHistoryCard(
                history = maintenanceHistory,
                expanded = historyExpanded,
                onToggle = { historyExpanded = !historyExpanded },
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LiveTelemetryCard(
    canSendUsb: Boolean,
    isLaser: Boolean,
    isCaptStatus: Boolean = false,
    isBrotherPjl: Boolean = false,
    jobState: ActivePrintJobState,
    onRefreshStatus: () -> Unit,
) {
    val status = jobState.latestStatus

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    when {
                        isLaser -> "สถานะเครื่อง & โทนเนอร์ (${if (isCaptStatus) "CAPT" else "PJL"})"
                        isBrotherPjl -> "สถานะเครื่อง Brother InkTank (PJL)"
                        else -> "สถานะเครื่อง & ระดับหมึกสด"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(
                    onClick = onRefreshStatus,
                    enabled = canSendUsb,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "อ่านสถานะล่าสุด",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (status == null) {
                Text(
                    when {
                        isLaser -> "แตะไอคอนรีเฟรชมุมขวาเพื่ออ่านสถานะเครื่องและผงหมึกจากเครื่องพิมพ์เลเซอร์"
                        isBrotherPjl -> "แตะไอคอนรีเฟรชมุมขวาเพื่ออ่านสถานะล่าสุดจาก Brother InkTank ผ่าน USB PJL"
                        else -> "แตะไอคอนรีเฟรชมุมขวาเพื่ออ่านระดับหมึกและสถานะล่าสุดจากเครื่องพิมพ์"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    status.humanMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (status.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )

                if (status.isAbsorberWarning) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text(
                                "แจ้งเตือนแผ่นซับหมึกทิ้ง (${status.supportCode ?: "1700/5B00"}) — งดล้างขั้นลึกซ้ำ และเตรียมตรวจเช็กแผ่นซับหมึก",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                status.recoveryHint?.let { hint ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(hint, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (status.inkStatuses.isNotEmpty()) {
                    InkLevelBars(
                        inkStatuses = status.inkStatuses,
                        compact = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!isLaser) {
                        Text(
                            "หมายเหตุรุ่นแทงก์ (Canon G-Series / Epson EcoTank / Brother InkTank): กรุณาดูระดับน้ำหมึกจริงที่ช่องใสหน้าเครื่องประกอบด้วย",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MaintenanceActionCard(
    title: String,
    subtitle: String,
    buttonLabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    prominent: Boolean = false,
    isWarning: Boolean = false,
    onClick: () -> Unit,
) {
    val badgeBg = when {
        isWarning -> MaterialTheme.colorScheme.errorContainer
        prominent -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val iconTint = when {
        isWarning -> MaterialTheme.colorScheme.error
        prominent -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (prominent) 44.dp else 36.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(if (prominent) 24.dp else 20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (isWarning) {
                Button(
                    onClick = onClick,
                    enabled = enabled,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(buttonLabel)
                }
            } else if (prominent) {
                Button(
                    onClick = onClick,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(buttonLabel)
                }
            } else {
                OutlinedButton(
                    onClick = onClick,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(buttonLabel)
                }
            }
        }
    }
}

@Composable
private fun DeepCleanConfirmDialog(
    inkGroup: InkGroup,
    restRemainingSec: Long,
    deepCleanCount24h: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("ยืนยันการล้างหัวพิมพ์ขั้นลึก?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "การล้างหัวพิมพ์ขั้นลึกใช้เวลาประมาณ 2.5 นาที และใช้ปริมาณหมึกมากเป็นพิเศษ (กลุ่มหมึก: ${inkGroup.displayName})",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (restRemainingSec > 0L) {
                    val mins = restRemainingSec / 60L
                    val secs = restRemainingSec % 60L
                    Text(
                        String.format(
                            Locale.US,
                            "⚠️ ยังไม่ครบเวลาพักหัวพิมพ์ 10 นาที (เหลืออีก %02d:%02d นาที)",
                            mins,
                            secs,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (deepCleanCount24h >= 2) {
                    Text(
                        "⚠️ คุณสั่งล้างขั้นลึกไปแล้ว $deepCleanCount24h ครั้งใน 24 ชม. ล่าสุด อาจทำให้ซับหมึกเต็มเร็ว",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "แนะนำให้ลองพิมพ์ลายเช็กหัวพิมพ์หรือล้างปกติก่อน หากยังขาดค่อยใช้โหมดนี้",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = restRemainingSec <= 0L,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                Text(
                    if (restRemainingSec > 0L) {
                        val mins = restRemainingSec / 60L
                        val secs = restRemainingSec % 60L
                        String.format(Locale.US, "พักหัวพิมพ์อีก %02d:%02d", mins, secs)
                    } else {
                        "ยืนยันเริ่มล้างขั้นลึก"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ยกเลิก")
            }
        },
    )
}

@Composable
private fun MaintenanceHistoryCard(
    history: List<MaintenanceRecord>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val formatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val visible = if (expanded) history else history.take(2)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { base -> if (history.size > 2) base.clickable(onClick = onToggle) else base },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "ประวัติการบำรุงรักษา (${history.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (history.size > 2) {
                    Text(
                        text = if (expanded) "ย่อ" else "ดูทั้งหมด",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (history.isEmpty()) {
                Text(
                    "ยังไม่มีประวัติการบำรุงรักษาในเครื่อง",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                visible.forEachIndexed { idx, rec ->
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
                                rec.actionTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val verifyTag = if (rec.success) {
                                if (rec.verified) "ยืนยันจากเครื่อง" else "ส่งคำสั่งแล้ว"
                            } else {
                                "ไม่สำเร็จ"
                            }
                            Text(
                                "${rec.printerName} • $verifyTag • ${formatter.format(Date(rec.timestampMs))}",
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
