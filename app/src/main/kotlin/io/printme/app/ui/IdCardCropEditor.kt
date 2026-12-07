// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.printme.app.render.CardPoint
import io.printme.app.render.IdCardImageProcessor
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IdCardCropEditor(
    title: String,
    bitmap: Bitmap,
    detectedCorners: List<CardPoint>?,
    processing: Boolean,
    errorMessage: String?,
    onApply: (corners: List<CardPoint>, reduceShadow: Boolean) -> Unit,
    onUseOriginal: () -> Unit,
    onCancel: () -> Unit,
    initialCorners: List<CardPoint>? = null,
    initialReduceShadow: Boolean = true,
) {
    val validDetection = remember(detectedCorners) {
        detectedCorners?.takeIf(IdCardImageProcessor::isValidCorners)
    }
    val suggestedCorners = remember(bitmap, validDetection) {
        validDetection ?: IdCardImageProcessor.defaultCorners(bitmap)
            .takeIf(IdCardImageProcessor::isValidCorners)
            ?: FULL_IMAGE_CORNERS
    }
    var coordinates by rememberSaveable {
        val corners = initialCorners?.takeIf(IdCardImageProcessor::isValidCorners) ?: suggestedCorners
        mutableStateOf(corners.toCoordinates())
    }
    val corners = remember(coordinates) {
        List(4) { index -> CardPoint(coordinates[index * 2], coordinates[index * 2 + 1]) }
    }
    var reduceShadow by rememberSaveable { mutableStateOf(initialReduceShadow) }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !processing,
            dismissOnClickOutside = false,
        ),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        IconButton(onClick = onCancel, enabled = !processing) {
                            Icon(Icons.Default.Close, contentDescription = "ยกเลิกการปรับขอบ")
                        }
                    },
                )
            },
            bottomBar = {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .toggleable(
                                    value = reduceShadow,
                                    enabled = !processing,
                                    role = Role.Switch,
                                    onValueChange = { reduceShadow = it },
                                ),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("ลดเงาอัตโนมัติ", style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = reduceShadow, onCheckedChange = null, enabled = !processing)
                        }
                        if (errorMessage != null) {
                            Text(
                                errorMessage,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = onUseOriginal, enabled = !processing) {
                                Text("ใช้รูปเดิม")
                            }
                            Button(
                                onClick = { onApply(corners, reduceShadow) },
                                enabled = !processing,
                            ) {
                                if (processing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (processing) "กำลังปรับภาพ" else "ใช้ภาพที่ปรับแล้ว")
                            }
                        }
                    }
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            ) {
                Text(
                    if (validDetection != null) "ลากจุดทั้ง 4 ให้ตรงกับมุมบัตร"
                    else "ยังจับขอบไม่ได้ ลากจุดทั้ง 4 ให้ตรงกับมุมบัตร",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                CropImage(
                    bitmap = bitmap,
                    corners = corners,
                    enabled = !processing,
                    onMoveCorner = { index, point ->
                        val candidate = corners.toMutableList().apply { this[index] = point }
                        if (IdCardImageProcessor.isValidCorners(candidate)) {
                            coordinates = candidate.toCoordinates()
                            true
                        } else {
                            false
                        }
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                TextButton(
                    onClick = { coordinates = suggestedCorners.toCoordinates() },
                    enabled = !processing && corners != suggestedCorners,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(if (validDetection != null) "ใช้ขอบอัตโนมัติ" else "คืนกรอบเริ่มต้น")
                }
            }
        }
    }
}

@Composable
private fun CropImage(
    bitmap: Bitmap,
    corners: List<CardPoint>,
    enabled: Boolean,
    onMoveCorner: (Int, CardPoint) -> Boolean,
    modifier: Modifier,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val density = LocalDensity.current
    val guideColor = MaterialTheme.colorScheme.primary
    val currentCorners by rememberUpdatedState(corners)
    val moveCorner by rememberUpdatedState(onMoveCorner)
    var focusedCorner by remember { mutableStateOf<Int?>(null) }
    BoxWithConstraints(
        modifier.clip(MaterialTheme.shapes.medium).background(Color(0xFF16181B)),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        val bounds = with(density) {
            val width = maxWidth.toPx()
            val height = maxHeight.toPx()
            val margin = min(28.dp.toPx(), min(width, height) * .18f)
            val scale = min((width - margin * 2) / bitmap.width, (height - margin * 2) / bitmap.height)
            val imageWidth = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val imageHeight = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val left = ((width - imageWidth) / 2).roundToInt().toFloat()
            val top = ((height - imageHeight) / 2).roundToInt().toFloat()
            Rect(left, top, left + imageWidth, top + imageHeight)
        }
        val hitRadius = with(density) { 30.dp.toPx() }
        Image(
            bitmap = image,
            contentDescription = "รูปบัตรที่ใช้ปรับขอบ",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .absoluteOffset { IntOffset(bounds.left.toInt(), bounds.top.toInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() }),
        )
        Canvas(
            Modifier.fillMaxSize().pointerInput(bounds, enabled, hitRadius) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val positions = currentCorners.map { it.positionIn(bounds) }
                    val index = positions.indices.minByOrNull { (positions[it] - down.position).getDistance() }
                        ?.takeIf { (positions[it] - down.position).getDistance() <= hitRadius }
                        ?: return@awaitEachGesture
                    val grabOffset = positions[index] - down.position
                    down.consume()
                    drag(down.id) { change ->
                        moveCorner(index, (change.position + grabOffset).pointIn(bounds))
                        change.consume()
                    }
                }
            },
        ) {
            val positions = corners.map { it.positionIn(bounds) }
            val outline = Path().apply { addPolygon(positions) }
            val outside = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(bounds)
                addPath(outline)
            }
            drawPath(outside, color = Color.Black.copy(alpha = .55f))
            drawPath(outline, Color.Black.copy(alpha = .8f), style = Stroke(4.dp.toPx()))
            drawPath(outline, Color.White, style = Stroke(2.dp.toPx()))
            positions.forEachIndexed { index, position ->
                drawCircle(Color.Black.copy(alpha = .7f), 11.dp.toPx(), position)
                drawCircle(Color.White, 9.dp.toPx(), position)
                drawCircle(guideColor, 6.dp.toPx(), position)
                if (focusedCorner == index) {
                    drawCircle(Color.White, 16.dp.toPx(), position, style = Stroke(2.dp.toPx()))
                }
            }
        }
        if (enabled) {
            val handleRadius = with(density) { 24.dp.toPx() }
            corners.forEachIndexed { index, corner ->
                val position = corner.positionIn(bounds)
                val adjust = { dx: Float, dy: Float ->
                    onMoveCorner(
                        index,
                        CardPoint((corner.x + dx).coerceIn(0f, 1f), (corner.y + dy).coerceIn(0f, 1f)),
                    )
                }
                Box(
                    Modifier.absoluteOffset {
                        IntOffset(
                            (position.x - handleRadius).roundToInt(),
                            (position.y - handleRadius).roundToInt(),
                        )
                    }.size(48.dp)
                        .onFocusChanged { state ->
                            if (state.isFocused) focusedCorner = index
                            else if (focusedCorner == index) focusedCorner = null
                        }
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (event.key) {
                                Key.DirectionLeft -> adjust(-CORNER_STEP, 0f)
                                Key.DirectionRight -> adjust(CORNER_STEP, 0f)
                                Key.DirectionUp -> adjust(0f, -CORNER_STEP)
                                Key.DirectionDown -> adjust(0f, CORNER_STEP)
                                else -> false
                            }
                        }
                        .focusable()
                        .semantics {
                            contentDescription = CORNER_LABELS[index]
                            customActions = listOf(
                                CustomAccessibilityAction("เลื่อนไปทางซ้าย") { adjust(-CORNER_STEP, 0f) },
                                CustomAccessibilityAction("เลื่อนไปทางขวา") { adjust(CORNER_STEP, 0f) },
                                CustomAccessibilityAction("เลื่อนขึ้น") { adjust(0f, -CORNER_STEP) },
                                CustomAccessibilityAction("เลื่อนลง") { adjust(0f, CORNER_STEP) },
                            )
                        },
                )
            }
        }
    }
}

private const val CORNER_STEP = .015f
private val CORNER_LABELS = listOf("มุมซ้ายบน", "มุมขวาบน", "มุมขวาล่าง", "มุมซ้ายล่าง")
private val FULL_IMAGE_CORNERS = listOf(CardPoint(0f, 0f), CardPoint(1f, 0f), CardPoint(1f, 1f), CardPoint(0f, 1f))

private fun List<CardPoint>.toCoordinates(): FloatArray =
    FloatArray(size * 2) { index -> if (index % 2 == 0) this[index / 2].x else this[index / 2].y }

private fun CardPoint.positionIn(bounds: Rect): Offset =
    Offset(bounds.left + x * bounds.width, bounds.top + y * bounds.height)

private fun Offset.pointIn(bounds: Rect): CardPoint = CardPoint(
    ((x - bounds.left) / bounds.width).coerceIn(0f, 1f),
    ((y - bounds.top) / bounds.height).coerceIn(0f, 1f),
)

private fun Path.addPolygon(points: List<Offset>) {
    moveTo(points.first().x, points.first().y)
    for (point in points.drop(1)) lineTo(point.x, point.y)
    close()
}
