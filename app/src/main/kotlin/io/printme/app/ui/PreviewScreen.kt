// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.render.PrintSource
import io.printme.app.service.ActivePrintJobState
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.PrintOptions
import io.printme.canonbjl.ScaleMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PreviewScreen(
    source: PrintSource,
    options: PrintOptions,
    previewBitmap: Bitmap?,
    previewLoading: Boolean,
    pageIndex: Int,
    totalPages: Int,
    printers: List<ConnectedPrinterUi>,
    jobState: ActivePrintJobState,
    isEnqueueing: Boolean = false,
    onBack: () -> Unit,
    onPageChange: (Int) -> Unit,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onPrint: () -> Unit,
    onCancelPrint: (String?) -> Unit,
    onClearQueue: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val activePrinter = printers.firstOrNull()
    val isNcceUnsupported = activePrinter != null && CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected)
    val canStartPrint = activePrinter != null && !isEnqueueing && !isNcceUnsupported
    val paperRatio = options.paperSize.widthPt.toFloat() / options.paperSize.heightPt.toFloat()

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
                        Text(
                            source.displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            activePrinter?.let { "${it.detected.modelName} (${it.effectiveProfile.displayName})" }
                                ?: "ยังไม่ได้เชื่อมต่อเครื่องพิมพ์ USB",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activePrinter != null && !isNcceUnsupported) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (jobState.isRunning) {
                        Button(
                            onClick = onPrint,
                            enabled = canStartPrint,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (isEnqueueing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = LocalContentColor.current,
                                )
                            } else {
                                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    isEnqueueing -> "กำลังเตรียมไฟล์เข้าคิว..."
                                    isNcceUnsupported -> "รุ่น NCCe ยังไม่รองรับ"
                                    else -> "เพิ่มเข้าคิวพิมพ์"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { onCancelPrint(jobState.activeJobId) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("ยกเลิกงานปัจจุบัน")
                        }
                    } else {
                        Button(
                            onClick = onPrint,
                            enabled = canStartPrint,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (isEnqueueing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = LocalContentColor.current,
                                )
                            } else {
                                Icon(Icons.Default.Print, contentDescription = null)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    activePrinter == null -> "เสียบสาย USB เครื่องพิมพ์ก่อน"
                                    isNcceUnsupported -> "รุ่นนี้ใช้โปรโตคอล NCCe (ยังไม่รองรับใน v0.2.1)"
                                    isEnqueueing -> "กำลังเตรียมไฟล์เข้าคิว..."
                                    !activePrinter.hasPermission -> "ขอสิทธิ์ USB และสั่งพิมพ์"
                                    else -> if (options.pageRange.isBlank() && totalPages > 0) "สั่งพิมพ์ ${totalPages * options.copies} แผ่น" else "สั่งพิมพ์ผ่าน USB"
                                },
                            )
                        }
                    }
                }
            }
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
                onDismiss = onDismissBanner,
                onClearQueue = onClearQueue,
            )

            if (isNcceUnsupported) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            "เครื่องรุ่นนี้ใช้โปรโตคอล NCCe รุ่นใหม่ (เช่น G2020/G3020/TS3400) จึงถูกบล็อกการสั่งพิมพ์แบบ BJRaster3 ใน v0.2.1 เพื่อป้องกันเครื่องรับไบต์ผิดพลาด (รอโปรโตคอล PWG-over-IVEC ใน Phase 3)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Interactive Page Preview Box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFE9EDF2))
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.75f)
                        .aspectRatio(paperRatio)
                        .background(Color.White)
                        .border(1.dp, Color(0xFFB0BEC5)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap.asImageBitmap(),
                            contentDescription = "ตัวอย่างก่อนพิมพ์",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (options.safeBottomMargin && options.paperSize != PaperSize.PHOTO_4X6) {
                        val areaW = options.paperSize.printableWidthPx(300).toFloat()
                        val areaH = options.paperSize.printableHeightPx(300).toFloat()
                        val box = options.contentBoxPx(300)
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val leftRatio = box.left / areaW
                            val topRatio = box.top / areaH
                            val wRatio = box.width / areaW
                            val hRatio = box.height / areaH
                            drawRect(
                                color = Color(0x800F4C81),
                                topLeft = Offset(size.width * leftRatio, size.height * topRatio),
                                size = Size(size.width * wRatio, size.height * hRatio),
                                style = Stroke(
                                    width = 2f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                                ),
                            )
                        }
                    }
                    if (previewLoading) {
                        CircularProgressIndicator()
                    }
                }
            }

            if (totalPages > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onPageChange(pageIndex - 1) }, enabled = pageIndex > 0) {
                        Icon(Icons.AutoMirrored.Filled.NavigateBefore, contentDescription = "หน้าก่อนหน้า")
                    }
                    Text("หน้า ${pageIndex + 1} / $totalPages", style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { onPageChange(pageIndex + 1) }, enabled = pageIndex + 1 < totalPages) {
                        Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = "หน้าถัดไป")
                    }
                }
            }


            // One-line settings summary so the user can verify before printing
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = listOf(
                        options.paperSize.displayName,
                        options.printMode.displayName,
                        options.scaleMode.displayName,
                        "${options.copies} ชุด",
                        if (options.pageRange.isBlank()) "ทุกหน้า" else "หน้า ${options.pageRange}",
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }

            // Paper Size
            Text("ขนาดกระดาษ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaperSize.entries.forEach { paper ->
                    FilterChip(
                        selected = options.paperSize == paper,
                        onClick = { onUpdateOptions { it.copy(paperSize = paper) } },
                        label = { Text(paper.displayName) },
                    )
                }
            }

            // Print Mode (DPI & Color/Mono)
            Text("โหมดคุณภาพ & สี", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrintMode.entries.forEach { mode ->
                    FilterChip(
                        selected = options.printMode == mode,
                        onClick = { onUpdateOptions { it.copy(printMode = mode) } },
                        label = { Text(mode.displayName) },
                    )
                }
            }

            // 2-Up Layout Mode for multi-page PDFs
            if (source is PrintSource.PdfUri && (totalPages > 1 || options.layoutMode == LayoutMode.TWO_UP)) {
                Text("การจัดหน้าต่อแผ่น (Layout)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LayoutMode.entries.forEach { mode ->
                        FilterChip(
                            selected = options.layoutMode == mode,
                            onClick = { onUpdateOptions { it.copy(layoutMode = mode) } },
                            label = { Text(mode.displayName) },
                        )
                    }
                }
            }

            // Layout & Rotation
            Text("การจัดวางและหมุนหน้า", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScaleMode.entries.forEach { mode ->
                    FilterChip(
                        selected = options.scaleMode == mode,
                        onClick = { onUpdateOptions { it.copy(scaleMode = mode) } },
                        label = { Text(mode.displayName) },
                    )
                }
                OutlinedButton(
                    onClick = {
                        onUpdateOptions { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
                    },
                ) {
                    Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("หมุน ${options.rotationDegrees}°")
                }
            }

            // Copies & Page Range
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("จำนวนชุด", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { onUpdateOptions { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) } },
                        enabled = options.copies > 1,
                    ) { Text("-") }
                    Text(
                        "${options.copies}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    OutlinedButton(
                        onClick = { onUpdateOptions { it.copy(copies = (it.copies + 1).coerceAtMost(99)) } },
                    ) { Text("+") }
                }
            }

            if (source is PrintSource.PdfUri && (totalPages > 1 || options.layoutMode == LayoutMode.TWO_UP || options.pageRange.isNotBlank())) {
                val rangeLabel = if (options.layoutMode == LayoutMode.TWO_UP) {
                    "ระบุหน้า PDF (เว้นว่าง = พิมพ์ทั้งหมด)"
                } else {
                    "ระบุหน้า (เว้นว่าง = พิมพ์ทั้งหมด 1-$totalPages)"
                }
                OutlinedTextField(
                    value = options.pageRange,
                    onValueChange = { text -> onUpdateOptions { it.copy(pageRange = text) } },
                    label = { Text(rangeLabel) },
                    placeholder = { Text("เช่น 1-3, 5") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Quiet Mode (SetSilent)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("โหมดพิมพ์เงียบ (Quiet Mode / SetSilent)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "ลดเสียงกลไกและการป้อนกระดาษระหว่างพิมพ์ (เหมาะสำหรับพิมพ์ตอนกลางคืน)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = options.quietMode,
                    onCheckedChange = { checked -> onUpdateOptions { it.copy(quietMode = checked) } },
                )
            }

            if (options.paperSize != PaperSize.PHOTO_4X6) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("ขอบล่างปลอดภัย (Safe Bottom Margin)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "เว้นขอบล่าง 20 มม. (กรอบเส้นประ) ป้องกันข้อความท้ายหน้าขาดบน G2000 / G2010 / G1010",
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

            Spacer(Modifier.height(16.dp))
        }
    }
}
