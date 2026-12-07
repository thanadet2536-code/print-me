// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.NavigateBefore
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import io.printme.canonbjl.PrinterProtocolFamily
import io.printme.canonbjl.ScaleMode
import kotlin.math.abs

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
    onGoHome: () -> Unit = onBack,
    onPageChange: (Int) -> Unit,
    onSelectCurrentPageOnly: () -> Unit = {},
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onOpenPrinterSelector: () -> Unit = {},
    onSwitchSmartInstall: (ConnectedPrinterUi) -> Unit = {},
    onPrint: () -> Unit,
    onCancelPrint: (String?) -> Unit,
    onClearQueue: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val isPdf = source is PrintSource.PdfUri
    val isNcceUnsupported = activePrinter != null && CanonMaintenance.isUnsupportedNcceModel(activePrinter.detected)
    val supportsColor = activePrinter?.effectiveProfile?.supportsColor ?: true
    val supportsQuietMode = activePrinter?.effectiveProfile?.supportsQuietMode ?: true
    val isSmartInstall = activePrinter?.isSmartInstallMode == true
    val pageSummary = PrintJobCalculator.evaluate(rawPageCount, isPdf, options)
    val paperRatio = (options.paperSize.widthPt.toFloat() / options.paperSize.heightPt.toFloat()).coerceAtLeast(0.1f)

    var showSettingsSheet by remember { mutableStateOf(false) }

    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }

    val statusDotColor = when {
        activePrinter == null -> PrintMeStatusColors.ErrorRed
        isNcceUnsupported || jobState.latestStatus?.isError == true -> PrintMeStatusColors.ErrorRed
        !activePrinter.hasPermission || isSmartInstall -> PrintMeStatusColors.WarningAmber
        else -> PrintMeStatusColors.ReadyGreen
    }
    val printerStatusText = when {
        activePrinter == null -> "ไม่ได้เชื่อมต่อเครื่องพิมพ์ • แตะเพื่อเชื่อมต่อ"
        isNcceUnsupported -> "${activePrinter.detected.modelName} • รุ่นนี้ยังไม่รองรับ"
        !activePrinter.hasPermission -> "${activePrinter.detected.modelName} • แตะเพื่ออนุญาต USB"
        isSmartInstall -> "${activePrinter.detected.modelName} • อยู่ในโหมด HP Smart Install"
        else -> activePrinter.detected.modelName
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
                pageIndex = pageIndex,
                rawPageCount = rawPageCount,
                options = options,
                pageSummary = pageSummary,
                activePrinter = activePrinter,
                isNcceUnsupported = isNcceUnsupported,
                isSmartInstall = isSmartInstall,
                supportsColor = supportsColor,
                supportsQuietMode = supportsQuietMode,
                isEnqueueing = isEnqueueing,
                isRunningOtherJob = jobState.isRunning,
                onSelectCurrentPageOnly = onSelectCurrentPageOnly,
                onUpdateOptions = onUpdateOptions,
                onPrintFromSheet = {
                    showSettingsSheet = false
                    onPrint()
                },
                onSwitchSmartInstallFromSheet = {
                    showSettingsSheet = false
                    activePrinter?.let(onSwitchSmartInstall)
                },
                onOpenPrinterSelectorFromSheet = {
                    showSettingsSheet = false
                    onOpenPrinterSelector()
                },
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
                                color = if (activePrinter != null &&
                                    !isNcceUnsupported &&
                                    !isSmartInstall &&
                                    activePrinter.hasPermission
                                ) {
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
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Quick-Toggle Strip: 1-tap Color/Mono + Copies Stepper + All Settings
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = options.printMode.isColor && supportsColor,
                            enabled = supportsColor,
                            onClick = {
                                onUpdateOptions {
                                    it.copy(
                                        printMode = PrintJobCalculator.resolvePrintMode(
                                            isColor = true,
                                            dpi = it.printMode.dpi,
                                        ),
                                    )
                                }
                            },
                            label = { Text("สี") },
                        )
                        FilterChip(
                            selected = !options.printMode.isColor || !supportsColor,
                            onClick = {
                                onUpdateOptions {
                                    it.copy(
                                        printMode = PrintJobCalculator.resolvePrintMode(
                                            isColor = false,
                                            dpi = it.printMode.dpi,
                                        ),
                                    )
                                }
                            },
                            label = { Text(if (supportsColor) "ขาวดำ" else "ขาวดำ (เลเซอร์)") },
                        )

                        Spacer(Modifier.weight(1f))

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            ) {
                                IconButton(
                                    onClick = {
                                        onUpdateOptions { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) }
                                    },
                                    enabled = options.copies > 1,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Remove,
                                        contentDescription = "ลดจำนวนชุด",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = "${options.copies} ชุด",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                IconButton(
                                    onClick = {
                                        onUpdateOptions { it.copy(copies = (it.copies + 1).coerceAtMost(99)) }
                                    },
                                    enabled = options.copies < 99,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "เพิ่มจำนวนชุด",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 1-Line Settings Summary Bar -> Opens full single Bottom Sheet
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
                                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                    text = "ตั้งค่าเพิ่ม",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    // Primary CTA Bar
                    PreviewPrimaryCtaBar(
                        activePrinter = activePrinter,
                        isNcceUnsupported = isNcceUnsupported,
                        isSmartInstall = isSmartInstall,
                        isEnqueueing = isEnqueueing,
                        previewLoading = previewLoading,
                        previewBitmap = previewBitmap,
                        pageSummary = pageSummary,
                        isPdf = isPdf,
                        jobState = jobState,
                        onOpenPrinterSelector = onOpenPrinterSelector,
                        onSwitchSmartInstall = { activePrinter?.let(onSwitchSmartInstall) },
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
            CompactJobStatusStrip(
                jobState = jobState,
                onCancel = onCancelPrint,
                onDismiss = onDismissBanner,
                onGoHome = onGoHome,
            )

            if (isNcceUnsupported && activePrinter != null) {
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
                            CanonMaintenance.unsupportedModelReasonThai(activePrinter.detected)
                                ?: "เครื่องพิมพ์รุ่นนี้ยังไม่รองรับในเวอร์ชันนี้",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            } else if (isSmartInstall && activePrinter != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            "เครื่อง HP LaserJet อยู่ในโหมด Smart Install (CD-ROM) กรุณากด 'สลับเป็นโหมดเครื่องพิมพ์' ด้านล่างก่อนสั่งพิมพ์",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Full-Screen Document Preview Area with Pinch-to-Zoom & Swipe Page Turn
            var zoomScale by remember(source, pageIndex) { mutableFloatStateOf(1f) }
            var panOffset by remember(source, pageIndex) { mutableStateOf(Offset.Zero) }

            val currentPageState by rememberUpdatedState(pageIndex)
            val totalPagesState by rememberUpdatedState(totalPages)
            val onPageChangeState by rememberUpdatedState(onPageChange)
            val currentZoomState by rememberUpdatedState(zoomScale)
            val currentPanState by rememberUpdatedState(panOffset)

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clipToBounds()
                    .pointerInput(source, pageIndex) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (currentZoomState > 1.05f) {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    zoomScale = 2.0f
                                }
                            },
                        )
                    }
                    .pointerInput(source, pageIndex, totalPages > 1) {
                        val containerW = size.width.toFloat()
                        val containerH = size.height.toFloat()
                        val swipeThresholdPx = 48.dp.toPx()
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var dragXTotal = 0f
                            var didZoomOrPan = false
                            do {
                                val event = awaitPointerEvent()
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val pointerCount = event.changes.count { it.pressed }
                                if (pointerCount > 1 || zoomChange != 1f || currentZoomState > 1.03f) {
                                    val nextZoom = (currentZoomState * zoomChange).coerceIn(1f, 3f)
                                    val nextOffset = if (nextZoom <= 1.03f) {
                                        Offset.Zero
                                    } else {
                                        val maxPanX = (containerW * (nextZoom - 1f)) / 2f
                                        val maxPanY = (containerH * (nextZoom - 1f)) / 2f
                                        Offset(
                                            x = (currentPanState.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                            y = (currentPanState.y + panChange.y).coerceIn(-maxPanY, maxPanY),
                                        )
                                    }
                                    zoomScale = nextZoom
                                    panOffset = nextOffset
                                    if (zoomChange != 1f || panChange != Offset.Zero) {
                                        didZoomOrPan = true
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } else if (totalPagesState > 1 && panChange != Offset.Zero) {
                                    dragXTotal += panChange.x
                                    if (abs(panChange.x) > abs(panChange.y)) {
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            if (!didZoomOrPan && currentZoomState <= 1.03f && totalPagesState > 1) {
                                if (dragXTotal <= -swipeThresholdPx && currentPageState + 1 < totalPagesState) {
                                    onPageChangeState(currentPageState + 1)
                                } else if (dragXTotal >= swipeThresholdPx && currentPageState > 0) {
                                    onPageChangeState(currentPageState - 1)
                                }
                            }
                        }
                    },
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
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
                                .graphicsLayer {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panOffset.x
                                    translationY = panOffset.y
                                }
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
                                    colorFilter = if (options.printMode.isColor) null else grayscaleFilter,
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

                    if (options.safeBottomMargin && options.paperSize != PaperSize.PHOTO_4X6) {
                        Text(
                            text = "เส้นประ = แนวขอบปลอดภัย (ไม่พิมพ์ลงกระดาษ)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = if (totalPages > 1) 4.dp else 10.dp),
                        )
                    }

                    if (totalPages > 1) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                            shadowElevation = 2.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.padding(bottom = 10.dp),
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

                if (zoomScale > 1.05f) {
                    Surface(
                        onClick = {
                            zoomScale = 1f
                            panOffset = Offset.Zero
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        shadowElevation = 3.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "รีเซ็ตซูม (${(zoomScale * 100).toInt()}%)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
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
    isSmartInstall: Boolean,
    isEnqueueing: Boolean,
    previewLoading: Boolean,
    previewBitmap: Bitmap?,
    pageSummary: PageSelectionSummary,
    isPdf: Boolean,
    jobState: ActivePrintJobState,
    onOpenPrinterSelector: () -> Unit,
    onSwitchSmartInstall: () -> Unit,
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
                        "รุ่นนี้ยังไม่รองรับในเวอร์ชันนี้",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            isSmartInstall -> {
                Button(
                    onClick = onSwitchSmartInstall,
                    enabled = true,
                    modifier = ctaModifier.heightIn(min = 56.dp),
                ) {
                    Icon(Icons.Default.Usb, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("สลับเป็นโหมดเครื่องพิมพ์", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        "อนุญาต USB • $countSuffix",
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
    pageIndex: Int,
    rawPageCount: Int,
    options: PrintOptions,
    pageSummary: PageSelectionSummary,
    activePrinter: ConnectedPrinterUi?,
    isNcceUnsupported: Boolean,
    isSmartInstall: Boolean,
    supportsColor: Boolean,
    supportsQuietMode: Boolean,
    isEnqueueing: Boolean,
    isRunningOtherJob: Boolean,
    onSelectCurrentPageOnly: () -> Unit,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onPrintFromSheet: () -> Unit,
    onSwitchSmartInstallFromSheet: () -> Unit,
    onOpenPrinterSelectorFromSheet: () -> Unit,
    onDone: () -> Unit,
) {
    var customPageRangeMode by remember(source) { mutableStateOf(options.pageRange.isNotBlank()) }
    var advancedExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(options.pageRange) {
        if (options.pageRange.isNotBlank()) {
            customPageRangeMode = true
        }
    }

    val currentPageSpec = remember(rawPageCount, pageIndex, options) {
        PrintJobCalculator.currentPageRangeSpec(rawPageCount, pageIndex, options)
    }
    val isCurrentPageOnlySelected = options.pageRange.trim() == currentPageSpec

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
                Text("ปิด")
            }
        }
        HorizontalDivider()

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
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

            // 3. Quality
            val protocolFamily = activePrinter?.effectiveProfile?.protocolFamily
            val isEpsonEscpr = protocolFamily == PrinterProtocolFamily.EPSON_ESCPR
            val isHpZjStream = protocolFamily == PrinterProtocolFamily.HP_ZJSTREAM_Z2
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
                            selected = isCurrentPageOnlySelected,
                            onClick = {
                                customPageRangeMode = true
                                onSelectCurrentPageOnly()
                            },
                            label = { Text("เฉพาะหน้านี้ ($currentPageSpec)") },
                        )
                        FilterChip(
                            selected = customPageRangeMode && !isCurrentPageOnlySelected,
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
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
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

            // 8. Quiet Mode (hidden when printer doesn't support it)
            if (supportsQuietMode) {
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
                            "พิมพ์เงียบ",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "ลดเสียงกลไกและการป้อนกระดาษ (เหมาะกับตอนกลางคืน)",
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
                                    "กันขอบล่างตกขอบ (รุ่น G2000/G2010)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "เว้นขอบล่าง 20 มม. (กรอบเส้นประ) ป้องกันข้อความท้ายหน้าขาด",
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
        }

        // Pinned Sheet Footer CTA
        HorizontalDivider()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            when {
                activePrinter == null -> {
                    Button(
                        onClick = onOpenPrinterSelectorFromSheet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Icon(Icons.Default.Usb, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("เชื่อมต่อเครื่องพิมพ์")
                    }
                }
                isSmartInstall -> {
                    Button(
                        onClick = onSwitchSmartInstallFromSheet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Icon(Icons.Default.Usb, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("สลับเป็นโหมดเครื่องพิมพ์")
                    }
                }
                !isNcceUnsupported && !isEnqueueing && pageSummary is PageSelectionSummary.Valid && activePrinter.hasPermission -> {
                    Button(
                        onClick = onPrintFromSheet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(PrintJobCalculator.printButtonLabel(pageSummary, isPdf, isRunningOtherJob))
                    }
                }
                else -> {
                    Button(
                        onClick = onDone,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Text("เสร็จสิ้น")
                    }
                }
            }
        }
    }
}
