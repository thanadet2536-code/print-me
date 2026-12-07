// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MaintenanceScreen(
    printers: List<ConnectedPrinterUi>,
    activePrinter: ConnectedPrinterUi? = printers.firstOrNull(),
    jobState: ActivePrintJobState,
    selectedProtocol: MaintenanceProtocol,
    quietModeEnabled: Boolean,
    deepCleanRestRemainingSec: Long,
    deepCleanCount24h: Int,
    maintenanceHistory: List<MaintenanceRecord>,
    onBack: () -> Unit,
    onRefreshUsb: () -> Unit,
    onOpenPrinterSelector: () -> Unit = {},
    onSelectProtocol: (ConnectedPrinterUi, MaintenanceProtocol) -> Unit,
    onRunMaintenance: (ConnectedPrinterUi, MaintenanceAction, InkGroup) -> Unit,
    onCancelJob: (String?) -> Unit,
    onClearQueue: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val isNcceUnsupported = activePrinter != null && CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected)
    val canSendUsb = activePrinter != null && !isNcceUnsupported
    var selectedInkGroup by remember { mutableStateOf(InkGroup.ALL) }
    var showDeepCleanConfirm by remember { mutableStateOf(false) }
    var guideExpanded by remember { mutableStateOf(activePrinter == null) }
    var fallbackGuideProfile by remember { mutableStateOf(CanonModelProfile.G2000_G2010) }
    var fallbackGuideModelHint by remember { mutableStateOf("G2010") }

    val statusDotColor = when {
        activePrinter == null -> PrintMeStatusColors.ErrorRed
        isNcceUnsupported || jobState.latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
        !activePrinter.hasPermission -> PrintMeStatusColors.WarningAmber
        else -> PrintMeStatusColors.ReadyGreen
    }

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
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                    }
                },
                title = {
                    Column {
                        Text("ศูนย์บำรุงรักษาเครื่องพิมพ์", fontWeight = FontWeight.Bold)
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
                                activePrinter?.let { "${it.detected.modelName} (${it.effectiveProfile.displayName})" }
                                    ?: "ไม่ได้เชื่อมต่อเครื่องพิมพ์ • แตะเพื่อเชื่อมต่อ",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canSendUsb && activePrinter?.hasPermission == true) {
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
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
                                "เสียบสาย USB OTG เพื่อส่งคำสั่งล้างหัวพิมพ์และอ่านระดับหมึกสด",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            "หากเครื่องพิมพ์ค้างหรือเชื่อมต่อ USB ไม่ได้ สามารถเปิดดู 'คู่มือกดปุ่มหน้าเครื่อง / นับไฟกระพริบ' ด้านล่างได้ทันที",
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
                                "เครื่องรุ่นนี้ใช้โปรโตคอล NCCe รุ่นใหม่ (ยังไม่รองรับคำสั่ง USB ในเวอร์ชันนี้)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                "เครื่องที่เชื่อมต่อ (${activePrinter!!.detected.modelName}) ใช้โปรโตคอล NCCe จึงยังไม่สามารถส่งคำสั่งบำรุงรักษาแบบ BJRaster3 หรือ IVEC XML รุ่นก่อนผ่าน USB ได้ เพื่อป้องกันการส่งไบต์ที่ไม่เข้ากัน กรุณาใช้คู่มือกดปุ่มหน้าเครื่องด้านล่างแทนจนกว่า Phase 3 จะรองรับ PWG-over-IVEC",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            // Live Status & Ink Telemetry Card
            LiveTelemetryCard(
                canSendUsb = canSendUsb,
                jobState = jobState,
                onRefreshStatus = {
                    if (activePrinter != null && canSendUsb) {
                        onRunMaintenance(activePrinter, MaintenanceAction.STATUS_REFRESH, InkGroup.ALL)
                    }
                },
            )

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
                                String.format(Locale.US, "พักหัวพิมพ์หลัง Deep Clean: เหลืออีก %02d:%02d นาที", mins, secs),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                "ระบบล็อกปุ่มล้างหัวพิมพ์ขั้นลึกชั่วคราวจนกว่าจะครบ 10 นาที เพื่อให้หมึกไหลเข้าหัวพิมพ์และลดความร้อนก่อนสั่งซ้ำ",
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
                                "คำเตือน: วันนี้ล้างหัวพิมพ์ขั้นลึกแล้ว $deepCleanCount24h ครั้ง (ในรอบ 24 ชม.)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                "การล้างขั้นลึกบ่อยเกินไปทำให้สิ้นเปลืองหมึกและเร่งให้แผ่นซับหมึกทิ้งเต็ม (Error 5B00) ควรพิมพ์ Nozzle Check เพื่อตรวจหัวพิมพ์ก่อน",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            // Protocol Selector
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("โปรโตคอลคำสั่งบำรุงรักษา", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MaintenanceProtocol.entries.forEach { protocol ->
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
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "โปรโตคอลที่ใช้อยู่ตอนนี้: ${resolvedProtocol.displayName}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // Ink Group Selector
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "เลือกกลุ่มหมึกสำหรับล้างหัวพิมพ์ (Cleaning)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InkGroup.entries.forEach { group ->
                            FilterChip(
                                selected = selectedInkGroup == group,
                                onClick = { selectedInkGroup = group },
                                label = { Text(group.displayName) },
                            )
                        }
                    }
                }
            }

            Text(
                "ชุดคำสั่งบำรุงรักษาเครื่องพิมพ์",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            // 1. Nozzle Check
            val nozzleSupported = CanonMaintenance.isActionSupported(MaintenanceAction.NOZZLE_CHECK, resolvedProtocol)
            MaintenanceActionCard(
                title = MaintenanceAction.NOZZLE_CHECK.displayName,
                subtitle = "ใช้เวลา ~${MaintenanceAction.NOZZLE_CHECK.estimatedSeconds} วินาที • ต้องใส่กระดาษธรรมดา A4 อย่างน้อย 1 แผ่น เพื่อพิมพ์ตารางเช็กเส้นหมึกขาด/สีเพี้ยน",
                buttonLabel = "พิมพ์ลายเช็กหัวพิมพ์",
                icon = Icons.Default.Print,
                enabled = canSendUsb && nozzleSupported,
                prominent = true,
                unsupportedReason = CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.NOZZLE_CHECK, resolvedProtocol),
                onClick = {
                    activePrinter?.let { onRunMaintenance(it, MaintenanceAction.NOZZLE_CHECK, InkGroup.ALL) }
                },
            )

            // 2. Regular Cleaning
            val cleanRegularSupported = CanonMaintenance.isActionSupported(MaintenanceAction.CLEAN_REGULAR, resolvedProtocol)
            MaintenanceActionCard(
                title = MaintenanceAction.CLEAN_REGULAR.displayName,
                subtitle = "ใช้เวลา ~${MaintenanceAction.CLEAN_REGULAR.estimatedSeconds} วินาที • กลุ่มหมึก: ${selectedInkGroup.displayName} • แก้ปัญหาเส้นขาดเล็กน้อย",
                buttonLabel = "ล้างหัวพิมพ์ปกติ (~65 วิ)",
                icon = Icons.Default.CleaningServices,
                enabled = canSendUsb && cleanRegularSupported,
                prominent = true,
                unsupportedReason = CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.CLEAN_REGULAR, resolvedProtocol),
                onClick = {
                    activePrinter?.let { onRunMaintenance(it, MaintenanceAction.CLEAN_REGULAR, selectedInkGroup) }
                },
            )

            // 3. Deep Cleaning
            val deepCleanSupported = CanonMaintenance.isActionSupported(MaintenanceAction.CLEAN_DEEP, resolvedProtocol)
            val deepCleanButtonLabel = if (deepCleanRestRemainingSec > 0L) {
                val mins = deepCleanRestRemainingSec / 60L
                val secs = deepCleanRestRemainingSec % 60L
                String.format(Locale.US, "พักหัวพิมพ์อีก %02d:%02d นาที", mins, secs)
            } else {
                "ล้างหัวพิมพ์ขั้นลึก (~150 วิ)"
            }
            MaintenanceActionCard(
                title = MaintenanceAction.CLEAN_DEEP.displayName,
                subtitle = "ใช้เวลา ~${MaintenanceAction.CLEAN_DEEP.estimatedSeconds} วินาที • กลุ่มหมึก: ${selectedInkGroup.displayName} • ใช้หมึกสูงมาก ใช้เมื่อล้างปกติแล้วยังไม่ออก (มีระบบล็อกพักหัวพิมพ์ 10 นาที)",
                buttonLabel = deepCleanButtonLabel,
                icon = Icons.Default.WaterDrop,
                enabled = canSendUsb && deepCleanSupported && deepCleanRestRemainingSec <= 0L,
                prominent = true,
                isWarning = true,
                unsupportedReason = CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.CLEAN_DEEP, resolvedProtocol),
                onClick = { showDeepCleanConfirm = true },
            )

            // 4. Roller Cleaning
            val rollerSupported = CanonMaintenance.isActionSupported(MaintenanceAction.ROLLER_CLEAN, resolvedProtocol)
            val rollerUnsupportedReason = CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.ROLLER_CLEAN, resolvedProtocol)
            MaintenanceActionCard(
                title = MaintenanceAction.ROLLER_CLEAN.displayName,
                subtitle = "ใช้เวลา ~${MaintenanceAction.ROLLER_CLEAN.estimatedSeconds} วินาที • ต้องใส่กระดาษธรรมดา A4 อย่างน้อย 1 แผ่น เพื่อล้างฝุ่นลูกยางป้อนกระดาษ",
                buttonLabel = if (rollerSupported) "ล้างลูกยางดึงกระดาษ" else "ไม่รองรับผ่าน USB (ใช้ปุ่มหน้าเครื่องแทน)",
                icon = Icons.Default.Build,
                enabled = canSendUsb && rollerSupported,
                unsupportedReason = rollerUnsupportedReason,
                onClick = {
                    activePrinter?.let { onRunMaintenance(it, MaintenanceAction.ROLLER_CLEAN, InkGroup.ALL) }
                },
            )

            // 5. Bottom Plate Cleaning
            val bottomPlateSupported = CanonMaintenance.isActionSupported(MaintenanceAction.BOTTOM_PLATE_CLEAN, resolvedProtocol)
            val bottomPlateUnsupportedReason = CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.BOTTOM_PLATE_CLEAN, resolvedProtocol)
            MaintenanceActionCard(
                title = MaintenanceAction.BOTTOM_PLATE_CLEAN.displayName,
                subtitle = "ใช้เวลา ~${MaintenanceAction.BOTTOM_PLATE_CLEAN.estimatedSeconds} วินาที • ทิป: พับกระดาษ A4 ครึ่งแผ่นตามขวางแล้วคลี่ออก ใส่ในถาดด้านหลังเพื่อซับคราบหมึกแผ่นรองรางกระดาษ",
                buttonLabel = if (bottomPlateSupported) "เช็ดคราบหมึกแผ่นรอง" else "ไม่รองรับผ่าน USB (ใช้ปุ่มหน้าเครื่องแทน)",
                icon = Icons.Default.CleaningServices,
                enabled = canSendUsb && bottomPlateSupported,
                unsupportedReason = bottomPlateUnsupportedReason,
                onClick = {
                    activePrinter?.let { onRunMaintenance(it, MaintenanceAction.BOTTOM_PLATE_CLEAN, InkGroup.ALL) }
                },
            )

            // 6. Quiet Mode Toggle Card
            val quietOnSupported = CanonMaintenance.isActionSupported(MaintenanceAction.QUIET_MODE_ON, resolvedProtocol)
            val quietOffSupported = CanonMaintenance.isActionSupported(MaintenanceAction.QUIET_MODE_OFF, resolvedProtocol)
            val quietUnsupportedReason =
                CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.QUIET_MODE_ON, resolvedProtocol)
                    ?: CanonMaintenance.unsupportedActionReasonThai(MaintenanceAction.QUIET_MODE_OFF, resolvedProtocol)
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
                                "โหมดพิมพ์เงียบ (Quiet Mode / SetSilent)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "สถานะค่าเริ่มต้นในแอป: ${if (quietModeEnabled) "เปิดอยู่" else "ปิดอยู่"} • สั่งเปิด/ปิดถาวรบนเครื่องพิมพ์ผ่าน BJL",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!quietUnsupportedReason.isNullOrBlank()) {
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
                                Text(
                                    quietUnsupportedReason,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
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

            // Expandable Hardware Physical Button / Blink Code Guide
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

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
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
                                    "คู่มือกดปุ่มหน้าเครื่อง / นับไฟกระพริบ / โค้ดจอ",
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
                                "เลือกดูคู่มือตามตระกูลเครื่อง:",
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
                                    label = { Text("G2000 / G1000 (นับไฟ)") },
                                )
                                FilterChip(
                                    selected = fallbackGuideProfile == CanonModelProfile.MP287,
                                    onClick = {
                                        fallbackGuideProfile = CanonModelProfile.MP287
                                        fallbackGuideModelHint = "MP287"
                                    },
                                    label = { Text("MP287 / MP280") },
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

            // Recent Maintenance History
            MaintenanceHistoryCard(history = maintenanceHistory)
        }
    }
}

@Composable
private fun LiveTelemetryCard(
    canSendUsb: Boolean,
    jobState: ActivePrintJobState,
    onRefreshStatus: () -> Unit,
) {
    val status = jobState.latestStatus

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "สถานะเครื่องพิมพ์ & ระดับหมึกสด",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            if (status == null) {
                Text(
                    "กดปุ่ม 'อ่านสถานะ / ระดับหมึกสด' เพื่อดึงรหัสข้อผิดพลาด (Support Code), ระดับหมึก (CIR/CTK) และสถานะซับหมึกจากเครื่องพิมพ์",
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
                                "แจ้งเตือนแผ่นซับหมึกทิ้ง (Ink Absorber ${status.supportCode ?: "1700/5B00"}) — หลีกเลี่ยงการล้างขั้นลึกซ้ำ และเตรียมตรวจเช็ก/เปลี่ยนแผ่นซับหมึก",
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
                    Text(
                        "ระดับหมึกที่เครื่องพิมพ์รายงาน:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    InkLevelBars(
                        inkStatuses = status.inkStatuses,
                        compact = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "หมายเหตุ MegaTank (G1000/G2000/G2010): เครื่องวัดจากตัวนับหยดหมึกซอฟต์แวร์ กรุณาดูระดับน้ำหมึกจริงที่ช่องใสหน้าเครื่องประกอบด้วย",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = onRefreshStatus,
                enabled = canSendUsb,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("อ่านสถานะ / ระดับหมึกสด")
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
    unsupportedReason: String? = null,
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
            if (!unsupportedReason.isNullOrBlank()) {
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
                        Text(unsupportedReason, style = MaterialTheme.typography.bodySmall)
                    }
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
                    "การล้างหัวพิมพ์ขั้นลึก (Deep Cleaning) ใช้เวลาประมาณ 2.5 นาที และใช้ปริมาณหมึกมากเป็นพิเศษ (กลุ่มหมึก: ${inkGroup.displayName}) พร้อมทั้งพ่นหมึกลงแผ่นซับหมึกทิ้ง",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (restRemainingSec > 0L) {
                    val mins = restRemainingSec / 60L
                    val secs = restRemainingSec % 60L
                    Text(
                        String.format(
                            Locale.US,
                            "⚠️ ขณะนี้ยังไม่ครบเวลาพักหัวพิมพ์ 10 นาที (เหลืออีก %02d:%02d นาที) ระบบล็อกไม่ให้ส่งคำสั่งซ้ำจนกว่าจะครบเวลา",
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
                        "⚠️ คุณสั่งล้างขั้นลึกไปแล้ว $deepCleanCount24h ครั้งใน 24 ชม. ล่าสุด หากล้างซ้ำบ่อยเกินไปอาจทำให้ซับหมึกเต็มเร็ว (Error 5B00)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "แนะนำให้ลองพิมพ์ลายเช็กหัวพิมพ์ (Nozzle Check) หรือล้างปกติก่อน หากยังขาดค่อยใช้โหมดนี้",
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
private fun MaintenanceHistoryCard(history: List<MaintenanceRecord>) {
    val formatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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

            if (history.isEmpty()) {
                Text(
                    "ยังไม่มีประวัติการบำรุงรักษาในเครื่อง",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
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
                                rec.actionTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val verifyTag = if (rec.success) {
                                if (rec.verified) "ยืนยันจากเครื่อง" else "ส่งคำสั่งแล้ว (รุ่นนี้ไม่ยืนยันกลับ)"
                            } else {
                                "ไม่สำเร็จ"
                            }
                            Text(
                                "${rec.printerName} • ${rec.protocolUsed} • $verifyTag • ${formatter.format(Date(rec.timestampMs))}",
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
