// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.render.PrintSource
import io.printme.app.service.ActivePrintJobState
import io.printme.app.ui.theme.PrintMeStatusColors
import io.printme.app.usb.ConnectedPrinterUi
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.PageSelectionSummary
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintJobCalculator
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
    rawPageCount: Int = totalPages,
    printers: List<ConnectedPrinterUi>,
    activePrinter: ConnectedPrinterUi? = printers.firstOrNull(),
    jobState: ActivePrintJobState,
    isEnqueueing: Boolean = false,
    onBack: () -> Unit,
    onPageChange: (Int) -> Unit,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onOpenPrinterSelector: () -> Unit = {},
    onPrint: () -> Unit,
    onCancelPrint: (String?) -> Unit,
    onClearQueue: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val isPdf = source is PrintSource.PdfUri
    val isNcceUnsupported = activePrinter != null && CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected)
    val pageSummary = PrintJobCalculator.evaluate(rawPageCount, isPdf, options)
    val paperRatio = (options.paperSize.widthPt.toFloat() / options.paperSize.heightPt.toFloat()).coerceAtLeast(0.1f)

    var showSettingsSheet by remember { mutableStateOf(false) }

    val statusDotColor = when {
        activePrinter == null -> PrintMeStatusColors.ErrorRed
        isNcceUnsupported || jobState.latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
        !activePrinter.hasPermission -> PrintMeStatusColors.WarningAmber
        else -> PrintMeStatusColors.ReadyGreen
    }
    val printerStatusText = when {
        activePrinter == null -> "ไม่ได้เชื่อมต่อเครื่องพิมพ์ • แตะเพื่อเชื่อมต่อ"
        isNcceUnsupported -> "${activePrinter.detected.modelName} • NCCe ยังไม่รองรับ"
        !activePrinter.hasPermission -> "${activePrinter.detected.modelName} • รอสิทธิ์ USB"
        else -> "${activePrinter.detected.modelName} (${activePrinter.effectiveProfile.displayName})"
    }

    if (showSettingsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = sheetState,
        ) {
            PrintSettingsSheetContent(
                source = source,
                isPdf = isPdf,
                rawPageCount = rawPageCount,
                options = options,
                pageSummary = pageSummary,
                onUpdateOptions = onUpdateOptions,
                onDone = { showSettingsSheet = false },
            )
        }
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
                        Text(
                            text = source.displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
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
                                text = printerStatusText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (activePrinter != null && !isNcceUnsupported && activePrinter.hasPermission) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    statusDotColor
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 1-Line Settings Summary Bar
                    Surface(
                        onClick = { showSettingsSheet = true },
                        shape = RoundedCornerShape(12.dp),
                        color = if (pageSummary is PageSelectionSummary.Invalid) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (pageSummary is PageSelectionSummary.Invalid) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Default.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (pageSummary is PageSelectionSummary.Invalid) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            Text(
                                text = PrintJobCalculator.oneLineSummary(options, isPdf),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (pageSummary is PageSelectionSummary.Invalid) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "ตั้งค่า",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    // Primary CTA Bar
                    PreviewPrimaryCtaBar(
                        activePrinter = activePrinter,
                        isNcceUnsupported = isNcceUnsupported,
                        isEnqueueing = isEnqueueing,
                        previewLoading = previewLoading,
                        previewBitmap = previewBitmap,
                        pageSummary = pageSummary,
                        isPdf = isPdf,
                        jobState = jobState,
                        onOpenPrinterSelector = onOpenPrinterSelector,
                        onOpenSettings = { showSettingsSheet = true },
                        onPrint = onPrint,
                        onCancelPrint = onCancelPrint,
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val hasJobBanner = jobState.isRunning ||
                jobState.finishedMessage != null ||
                jobState.errorMessage != null ||
                jobState.queuedJobs.isNotEmpty()
            if (hasJobBanner) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    JobStatusBanner(
                        jobState = jobState,
                        onCancel = onCancelPrint,
                        onDismiss = onDismissBanner,
                        onClearQueue = onClearQueue,
                    )
                }
            }

            if (isNcceUnsupported) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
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
                            "เครื่องรุ่นนี้ใช้โปรโตคอล NCCe รุ่นใหม่ (เช่น G2020/G3020/TS3400) จึงถูกบล็อกการสั่งพิมพ์แบบ BJRaster3 ในเวอร์ชันนี้ เพื่อป้องกันเครื่องรับไบต์ผิดพลาด (รอโปรโตคอล PWG-over-IVEC ใน Phase 3)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Full-Screen Document Preview Area
            val currentPageState by rememberUpdatedState(pageIndex)
            val totalPagesState by rememberUpdatedState(totalPages)
            val onPageChangeState by rememberUpdatedState(onPageChange)

            val swipeModifier = if (totalPages > 1) {
                Modifier.pointerInput(totalPages > 1) {
                    var dragDeltaX = 0f
                    val thresholdPx = 48.dp.toPx()
                    detectHorizontalDragGestures(
                        onDragStart = { dragDeltaX = 0f },
                        onDragCancel = { dragDeltaX = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragDeltaX += dragAmount
                        },
                        onDragEnd = {
                            if (dragDeltaX <= -thresholdPx && currentPageState + 1 < totalPagesState) {
                                onPageChangeState(currentPageState + 1)
                            } else if (dragDeltaX >= thresholdPx && currentPageState > 0) {
                                onPageChangeState(currentPageState - 1)
                            }
                            dragDeltaX = 0f
                        },
                    )
                }
            } else {
                Modifier
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .then(swipeModifier),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val paperModifier = if (maxHeight > 0.dp && maxWidth / maxHeight > paperRatio) {
                        Modifier
                            .fillMaxHeight()
                            .aspectRatio(paperRatio, matchHeightConstraintsFirst = true)
                    } else {
                        Modifier
                            .fillMaxWidth(0.92f)
                            .aspectRatio(paperRatio, matchHeightConstraintsFirst = false)
                    }

                    Box(
                        modifier = paperModifier
                            .shadow(4.dp, RoundedCornerShape(4.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                    color = Color(0x800B4F8C),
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
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        shadowElevation = 2.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            IconButton(
                                onClick = { onPageChange(pageIndex - 1) },
                                enabled = pageIndex > 0,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.NavigateBefore,
                                    contentDescription = "หน้าก่อนหน้า",
                                )
                            }
                            Text(
                                text = "หน้า ${pageIndex + 1} / $totalPages",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                            IconButton(
                                onClick = { onPageChange(pageIndex + 1) },
                                enabled = pageIndex + 1 < totalPages,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.NavigateNext,
                                    contentDescription = "หน้าถัดไป",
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
private fun PreviewPrimaryCtaBar(
    activePrinter: ConnectedPrinterUi?,
    isNcceUnsupported: Boolean,
    isEnqueueing: Boolean,
    previewLoading: Boolean,
    previewBitmap: Bitmap?,
    pageSummary: PageSelectionSummary,
    isPdf: Boolean,
    jobState: ActivePrintJobState,
    onOpenPrinterSelector: () -> Unit,
    onOpenSettings: () -> Unit,
    onPrint: () -> Unit,
    onCancelPrint: (String?) -> Unit,
) {
    val ctaContent: @Composable (Modifier) -> Unit = { ctaModifier ->
        when {
            activePrinter == null -> {
                Button(
                    onClick = onOpenPrinterSelector,
                    enabled = true,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    Icon(Icons.Default.Usb, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("เชื่อมต่อเครื่องพิมพ์", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            isNcceUnsupported -> {
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    Text(
                        "รุ่น NCCe ยังไม่รองรับในเวอร์ชันนี้",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            isEnqueueing -> {
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("กำลังเตรียมไฟล์เข้าคิว...", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            previewLoading && previewBitmap == null -> {
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("กำลังโหลดตัวอย่าง...", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            pageSummary is PageSelectionSummary.Invalid -> {
                Button(
                    onClick = onOpenSettings,
                    enabled = true,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "ช่วงหน้าไม่ถูกต้อง — แตะแก้ไข",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            !activePrinter.hasPermission -> {
                val countSuffix = PrintJobCalculator.printButtonLabel(pageSummary, isPdf).removePrefix("พิมพ์เลย • ")
                Button(
                    onClick = onPrint,
                    enabled = true,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    Icon(Icons.Default.Usb, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "ขอสิทธิ์ USB • $countSuffix",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> {
                Button(
                    onClick = onPrint,
                    enabled = true,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    Icon(
                        imageVector = if (jobState.isRunning) {
                            Icons.AutoMirrored.Filled.PlaylistAdd
                        } else {
                            Icons.Default.Print
                        },
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        PrintJobCalculator.printButtonLabel(
                            summary = pageSummary,
                            isPdf = isPdf,
                            isRunningOtherJob = jobState.isRunning,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (jobState.isRunning) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ctaContent(Modifier.weight(1f))
            OutlinedButton(
                onClick = { onCancelPrint(jobState.activeJobId) },
                modifier = Modifier.heightIn(min = 56.dp),
            ) {
                Text("ยกเลิกงาน", maxLines = 1)
            }
        }
    } else {
        ctaContent(Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrintSettingsSheetContent(
    source: PrintSource,
    isPdf: Boolean,
    rawPageCount: Int,
    options: PrintOptions,
    pageSummary: PageSelectionSummary,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onDone: () -> Unit,
) {
    var customPageRangeMode by remember(source) { mutableStateOf(options.pageRange.isNotBlank()) }
    var advancedExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(options.pageRange) {
        if (options.pageRange.isNotBlank()) {
            customPageRangeMode = true
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "ตั้งค่าการพิมพ์",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onDone) {
                Text("เสร็จสิ้น")
            }
        }
        HorizontalDivider()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. Paper Size
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("กระดาษ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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

            // 2. Color
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("สี", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = options.printMode.isColor,
                        onClick = {
                            onUpdateOptions {
                                it.copy(printMode = PrintJobCalculator.resolvePrintMode(true, it.printMode.dpi))
                            }
                        },
                        label = { Text("สี") },
                    )
                    FilterChip(
                        selected = !options.printMode.isColor,
                        onClick = {
                            onUpdateOptions {
                                it.copy(printMode = PrintJobCalculator.resolvePrintMode(false, it.printMode.dpi))
                            }
                        },
                        label = { Text("ขาวดำ") },
                    )
                }
            }

            // 3. Quality
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("คุณภาพ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = options.printMode.dpi < 600,
                        onClick = {
                            onUpdateOptions {
                                it.copy(printMode = PrintJobCalculator.resolvePrintMode(it.printMode.isColor, 300))
                            }
                        },
                        label = { Text("เร็ว 300 DPI") },
                    )
                    FilterChip(
                        selected = options.printMode.dpi >= 600,
                        onClick = {
                            onUpdateOptions {
                                it.copy(printMode = PrintJobCalculator.resolvePrintMode(it.printMode.isColor, 600))
                            }
                        },
                        label = { Text("คมชัด 600 DPI") },
                    )
                }
            }

            // 4. Copies Stepper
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
                    ) {
                        Text("-")
                    }
                    Text(
                        text = "${options.copies}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    OutlinedButton(
                        onClick = { onUpdateOptions { it.copy(copies = (it.copies + 1).coerceAtMost(99)) } },
                        enabled = options.copies < 99,
                    ) {
                        Text("+")
                    }
                }
            }

            // 5. Pages to Print (PDF)
            if (isPdf && (rawPageCount > 1 || options.pageRange.isNotBlank())) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("หน้าที่จะพิมพ์", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !customPageRangeMode,
                            onClick = {
                                customPageRangeMode = false
                                if (options.pageRange.isNotBlank()) {
                                    onUpdateOptions { it.copy(pageRange = "") }
                                }
                            },
                            label = { Text("ทุกหน้า (1–$rawPageCount)") },
                        )
                        FilterChip(
                            selected = customPageRangeMode,
                            onClick = { customPageRangeMode = true },
                            label = { Text("ระบุช่วงหน้า") },
                        )
                    }
                    if (customPageRangeMode) {
                        OutlinedTextField(
                            value = options.pageRange,
                            onValueChange = { text -> onUpdateOptions { it.copy(pageRange = text) } },
                            label = { Text("ช่วงหน้า (1–$rawPageCount)") },
                            placeholder = { Text("เช่น 1-3, 5") },
                            singleLine = true,
                            isError = pageSummary is PageSelectionSummary.Invalid,
                            supportingText = {
                                when (pageSummary) {
                                    is PageSelectionSummary.Invalid -> Text(pageSummary.errorMessage)
                                    is PageSelectionSummary.Valid -> Text("เลือก ${pageSummary.selectedPageCount} จาก $rawPageCount หน้า")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // 6. Pages per Sheet (PDF)
            if (isPdf && (rawPageCount > 1 || options.layoutMode == LayoutMode.TWO_UP)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("การจัดหน้าต่อแผ่น", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = options.layoutMode == LayoutMode.SINGLE,
                            onClick = { onUpdateOptions { it.copy(layoutMode = LayoutMode.SINGLE) } },
                            label = { Text("ปกติ (1 หน้า/แผ่น)") },
                        )
                        FilterChip(
                            selected = options.layoutMode == LayoutMode.TWO_UP,
                            onClick = { onUpdateOptions { it.copy(layoutMode = LayoutMode.TWO_UP) } },
                            label = { Text("2 หน้าแผ่นเดียว") },
                        )
                    }
                }
            }

            // 7. Scale on Paper
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ขนาดบนกระดาษ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = options.scaleMode == ScaleMode.FIT,
                        onClick = { onUpdateOptions { it.copy(scaleMode = ScaleMode.FIT) } },
                        label = { Text("พอดีหน้า") },
                    )
                    FilterChip(
                        selected = options.scaleMode == ScaleMode.FILL,
                        onClick = { onUpdateOptions { it.copy(scaleMode = ScaleMode.FILL) } },
                        label = { Text("เต็มพื้นที่พิมพ์") },
                    )
                }
            }

            // 8. Quiet Mode
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                ) {
                    Text(
                        "พิมพ์เงียบ (Quiet Mode)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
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

            // 9. Collapsible Advanced Section (collapsed by default)
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "ค่าขั้นสูง",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        imageVector = if (advancedExpanded) {
                            Icons.Default.KeyboardArrowUp
                        } else {
                            Icons.Default.KeyboardArrowDown
                        },
                        contentDescription = if (advancedExpanded) "ซ่อนค่าขั้นสูง" else "แสดงค่าขั้นสูง",
                    )
                }

                if (advancedExpanded) {
                    if (options.paperSize != PaperSize.PHOTO_4X6) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            ) {
                                Text(
                                    "ขอบล่างปลอดภัย (Safe Bottom Margin)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "เว้นขอบล่าง 20 มม. (กรอบเส้นประ) ป้องกันข้อความท้ายหน้าขาดบน G2000 / G2010 / G1010",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = options.safeBottomMargin,
                                onCheckedChange = { checked ->
                                    onUpdateOptions { it.copy(safeBottomMargin = checked) }
                                },
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "หมุนหน้าเอกสาร",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0, 90, 180, 270).forEach { deg ->
                                FilterChip(
                                    selected = options.rotationDegrees == deg,
                                    onClick = { onUpdateOptions { it.copy(rotationDegrees = deg) } },
                                    label = { Text("${deg}°") },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}
