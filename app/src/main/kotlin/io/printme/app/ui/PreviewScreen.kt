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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.filled.ZoomIn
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
    val configuration = LocalConfiguration.current
    val compactHeight = configuration.screenHeightDp < 540
    val showQuickControls = !compactHeight && configuration.screenWidthDp / configuration.fontScale >= 330

    var showSettingsSheet by rememberSaveable(source) { mutableStateOf(false) }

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
        activePrinter == null -> "ยังไม่ได้เชื่อมต่อ"
        isNcceUnsupported -> "${activePrinter.detected.modelName} • รุ่นนี้ยังไม่รองรับ"
        !activePrinter.hasPermission -> "${activePrinter.detected.modelName} • ต้องอนุญาต USB"
        isSmartInstall -> "${activePrinter.detected.modelName} • อยู่ในโหมด HP Smart Install"
        jobState.latestStatus?.isError == true -> "${activePrinter.detected.modelName} • ตรวจสอบสถานะเครื่อง"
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
                isWaitingForPreview = previewLoading && previewBitmap == null,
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
                            text = "ตัวอย่างก่อนพิมพ์",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = source.displayName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (compactHeight) {
                        IconButton(onClick = onOpenPrinterSelector) {
                            Icon(Icons.Default.Print, contentDescription = "เลือกเครื่องพิมพ์ • $printerStatusText")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (showQuickControls) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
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
                                        label = { Text("ขาวดำ") },
                                    )
                                }
                                CopyStepper(
                                    options.copies,
                                    onUpdateOptions,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                            }
                        }

                        Surface(
                            onClick = { showSettingsSheet = true },
                            shape = MaterialTheme.shapes.small,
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
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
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
                                Column(
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        "ตั้งค่าการพิมพ์",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (pageSummary is PageSelectionSummary.Invalid) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = (pageSummary as? PageSelectionSummary.Invalid)?.errorMessage
                                            ?: PrintJobCalculator.oneLineSummary(options, isPdf),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (pageSummary is PageSelectionSummary.Invalid) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(Icons.AutoMirrored.Filled.NavigateNext, contentDescription = null)
                            }
                        }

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
                        )
                    }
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

            if (!compactHeight) {
                Surface(
                    onClick = onOpenPrinterSelector,
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusDot(color = statusDotColor)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("เครื่องพิมพ์", style = MaterialTheme.typography.labelMedium)
                            Text(
                                printerStatusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(if (activePrinter == null) "เลือก" else "เปลี่ยน", style = MaterialTheme.typography.labelLarge)
                    }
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
                            CanonMaintenance.unsupportedModelReasonThai(activePrinter.detected)
                                ?: "เครื่องพิมพ์รุ่นนี้ยังไม่รองรับในเวอร์ชันนี้",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            } else if (isSmartInstall) {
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
                    .padding(horizontal = if (compactHeight) 8.dp else 16.dp, vertical = 4.dp)
                    .clip(MaterialTheme.shapes.large)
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
                                Surface(shape = MaterialTheme.shapes.medium) {
                                    CircularProgressIndicator(modifier = Modifier.padding(12.dp).size(28.dp))
                                }
                            } else if (previewBitmap == null) {
                                Surface(shape = MaterialTheme.shapes.small) {
                                    Text(
                                        "แสดงตัวอย่างไม่ได้",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(8.dp),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }

                    if (!compactHeight && options.safeBottomMargin && options.paperSize != PaperSize.PHOTO_4X6) {
                        Text(
                            text = "เส้นประ = แนวขอบปลอดภัย (ไม่พิมพ์ลงกระดาษ)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            textAlign = TextAlign.Center,
                        )
                    }

                    if (totalPages > 1 || previewBitmap != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                            shadowElevation = 2.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.padding(bottom = 6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                if (totalPages > 1) {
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
                                if (previewBitmap != null) {
                                    val isZoomed = zoomScale > 1.05f
                                    IconButton(
                                        onClick = {
                                            zoomScale = if (isZoomed) 1f else 2f
                                            panOffset = Offset.Zero
                                        },
                                    ) {
                                        Icon(
                                            if (isZoomed) Icons.Default.Refresh else Icons.Default.ZoomIn,
                                            contentDescription = if (isZoomed) "คืนขนาดเดิม" else "ขยายตัวอย่าง",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CopyStepper(
    copies: Int,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { onUpdateOptions { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) } },
                enabled = copies > 1,
            ) {
                Icon(Icons.Default.Remove, contentDescription = "ลดจำนวนชุด")
            }
            Text(
                text = "$copies ชุด",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            IconButton(
                onClick = { onUpdateOptions { it.copy(copies = (it.copies + 1).coerceAtMost(99)) } },
                enabled = copies < 99,
            ) {
                Icon(Icons.Default.Add, contentDescription = "เพิ่มจำนวนชุด")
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
) {
    val ctaModifier = Modifier.fillMaxWidth()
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
                    Text("สลับเป็นโหมดเครื่องพิมพ์", textAlign = TextAlign.Center)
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
                    Text("กำลังเตรียมไฟล์เข้าคิว…", textAlign = TextAlign.Center)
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
                    Text("กำลังโหลดตัวอย่าง…", textAlign = TextAlign.Center)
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
                    Text("แก้ไขช่วงหน้า", textAlign = TextAlign.Center)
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
    isWaitingForPreview: Boolean,
    isRunningOtherJob: Boolean,
    onSelectCurrentPageOnly: () -> Unit,
    onUpdateOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onPrintFromSheet: () -> Unit,
    onSwitchSmartInstallFromSheet: () -> Unit,
    onOpenPrinterSelectorFromSheet: () -> Unit,
    onDone: () -> Unit,
) {
    var customPageRangeMode by rememberSaveable(source) { mutableStateOf(options.pageRange.isNotBlank()) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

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
            Column(Modifier.weight(1f)) {
                Text(
                    text = "ตั้งค่าการพิมพ์",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = source.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
            val isHpPcl3Gui2 = protocolFamily == PrinterProtocolFamily.HP_PCL3GUI2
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

            // 4. Copies Stepper
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("จำนวนชุด", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                CopyStepper(options.copies, onUpdateOptions)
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

            // 6b. Reverse Page Order (PDF)
            if (isPdf) {
                SettingsToggleRow(
                    title = "พิมพ์ย้อนกลับ (Reverse)",
                    description = "พิมพ์จากหน้าสุดท้ายไปหน้าแรก เพื่อให้หน้า 1 อยู่บนสุด (แนะนำสำหรับ G2000/G2010)",
                    checked = options.reverseOrder,
                    onCheckedChange = { checked -> onUpdateOptions { it.copy(reverseOrder = checked) } },
                )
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
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { advancedExpanded = !advancedExpanded }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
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
                !isNcceUnsupported && !isEnqueueing && !isWaitingForPreview && pageSummary is PageSelectionSummary.Valid -> {
                    Button(
                        onClick = onPrintFromSheet,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Icon(if (activePrinter.hasPermission) Icons.Default.Print else Icons.Default.Usb, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (activePrinter.hasPermission) {
                                PrintJobCalculator.printButtonLabel(pageSummary, isPdf, isRunningOtherJob)
                            } else {
                                "อนุญาต USB เพื่อพิมพ์"
                            },
                        )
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
