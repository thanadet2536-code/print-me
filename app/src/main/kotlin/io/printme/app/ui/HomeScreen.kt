// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import io.printme.app.BuildConfig
import io.printme.app.service.ActivePrintJobState
import io.printme.app.update.AppUpdater
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.canonbjl.CanonModelProfile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    printers: List<ConnectedPrinterUi>,
    jobState: ActivePrintJobState,
    onRefreshUsb: () -> Unit,
    onRequestUsbPermission: (ConnectedPrinterUi) -> Unit,
    onSelectProfileOverride: (ConnectedPrinterUi, CanonModelProfile?) -> Unit,
    onPickPdf: () -> Unit,
    onPickImage: () -> Unit,
    onOpenTestPage: () -> Unit,
    onOpenPrintSettings: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onCancelPrint: () -> Unit,
    onDismissJobBanner: () -> Unit,
) {
    var diagPrinter by remember { mutableStateOf<ConnectedPrinterUi?>(null) }

    if (diagPrinter != null) {
        DiagnosticsDialog(
            printer = diagPrinter!!,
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
                            text = if (AppUpdater.isSupported) {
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
                        Icon(Icons.Default.SystemUpdate, contentDescription = "อัปเดตแอป")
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
            JobStatusBanner(
                jobState = jobState,
                onCancel = onCancelPrint,
                onDismiss = onDismissJobBanner,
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
                    subtitle = "พิมพ์เอกสารหลายหน้า",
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

            OutlinedButton(
                onClick = onOpenPrintSettings,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Settings, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("เปิดตั้งค่าการพิมพ์ของ Android (PrintService)")
            }

            Text(
                "ทิป: เปิด PrintMe ใน ตั้งค่า > การพิมพ์ ของ Android หรือกด 'แชร์' ไฟล์ PDF/รูปภาพจากแอป LINE, Gallery, Chrome เข้ามาที่ PrintMe ได้เลย",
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
                    if (AppUpdater.isSupported) {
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
fun JobStatusBanner(
    jobState: ActivePrintJobState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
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
                    Text(
                        jobState.progressMessage.ifBlank { "กำลังพิมพ์..." },
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancel) { Text("ยกเลิก") }
                }
                if (jobState.totalPages > 0) {
                    LinearProgressIndicator(
                        progress = { jobState.currentPage.toFloat() / jobState.totalPages.toFloat() },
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
                "เสียบสาย USB OTG เข้ากับ Canon PIXMA MP287, G2000, G2010 (หรือรุ่นใกล้เคียง) และเปิดสวิตช์เครื่องพิมพ์ จากนั้นกด 'อนุญาต' เมื่อ Android ถามสิทธิ์ USB",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = onRefreshUsb) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("ค้นหาเครื่องพิมพ์ USB")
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

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(printer.detected.modelName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "USB 0x%04X:0x%04X • %s".format(
                            printer.device.vendorId,
                            printer.device.productId,
                            if (printer.hasPermission) "พร้อมพิมพ์" else "รออนุญาต USB",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (printer.hasPermission) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    )
                }
            }

            Text(
                "โปรไฟล์ที่ใช้: ${printer.effectiveProfile.displayName} (${printer.detected.matchedBy})",
                style = MaterialTheme.typography.bodySmall,
            )

            if (printer.detected.isNewerNcceModel) {
                Text(
                    "หมายเหตุ: เครื่องรุ่นนี้ประกาศคำสั่ง NCCe (Canon รุ่นใหม่ เช่น G2020/G3010) ซึ่งอาจต้องใช้โปรโตคอล PWG-over-IVEC ในเฟส 2 หากพิมพ์ไม่ออก",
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
