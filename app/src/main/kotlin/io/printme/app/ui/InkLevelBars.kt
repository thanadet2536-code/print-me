// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.ui.theme.PrintMeStatusColors
import io.printme.canonbjl.InkChannelBarInfo
import io.printme.canonbjl.InkTelemetryFormatter
import io.printme.canonbjl.InkVisualLevel

@Composable
fun StatusDot(
    color: Color,
    modifier: Modifier = Modifier,
    sizeDp: Int = 10,
) {
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
fun InkLevelBars(
    inkStatuses: Map<String, String>,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val bars = InkTelemetryFormatter.toBars(inkStatuses)
    if (bars.isEmpty()) return

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val useColumns = compact && maxWidth.value / LocalDensity.current.fontScale >= 260f
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (useColumns) {
                bars.chunked(2).forEach { rowBars ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowBars.forEach { bar ->
                            InkChannelBarItem(bar = bar, compact = true, modifier = Modifier.weight(1f))
                        }
                        if (rowBars.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                bars.forEach { bar ->
                    InkChannelBarItem(bar = bar, compact = false, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun InkChannelBarItem(
    bar: InkChannelBarInfo,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val channelBaseColor = when (bar.channelCode.uppercase()) {
        "BK", "PGBK", "PBK", "K", "TONER" -> if (isDark) Color(0xFFE2E8F0) else Color(0xFF1F2937)
        "C" -> Color(0xFF0284C7)
        "M" -> Color(0xFFDB2777)
        "Y" -> Color(0xFFCA8A04)
        "CL", "COLOR" -> Color(0xFF0B4F8C)
        else -> MaterialTheme.colorScheme.primary
    }

    val unknownSlate = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8)
    val barColor = when (bar.visualLevel) {
        InkVisualLevel.OUT, InkVisualLevel.MISSING -> PrintMeStatusColors.ErrorRed
        InkVisualLevel.LOW -> PrintMeStatusColors.WarningAmber
        InkVisualLevel.UNKNOWN -> unknownSlate
        InkVisualLevel.PERCENTAGE, InkVisualLevel.NORMAL -> channelBaseColor
    }

    val statusTextColor = when (bar.visualLevel) {
        InkVisualLevel.OUT, InkVisualLevel.MISSING -> PrintMeStatusColors.ErrorRed
        InkVisualLevel.LOW -> PrintMeStatusColors.WarningAmber
        InkVisualLevel.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
        InkVisualLevel.PERCENTAGE, InkVisualLevel.NORMAL -> MaterialTheme.colorScheme.onSurface
    }

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val stripeColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
    val barShape = RoundedCornerShape(999.dp)
    val showErrorTrackBorder =
        (bar.visualLevel == InkVisualLevel.OUT || bar.visualLevel == InkVisualLevel.MISSING) &&
            bar.fillFraction <= 0.05f

    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp),
            ) {
                StatusDot(
                    color = channelBaseColor,
                    sizeDp = if (compact) 7 else 9,
                )
                Text(
                    text = bar.labelThai,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (compact) 1 else Int.MAX_VALUE,
                    overflow = if (compact) TextOverflow.Ellipsis else TextOverflow.Clip,
                )
            }

            if (!compact && (bar.visualLevel == InkVisualLevel.LOW || bar.visualLevel == InkVisualLevel.OUT || bar.visualLevel == InkVisualLevel.MISSING)) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(
                        alpha = if (bar.visualLevel == InkVisualLevel.LOW) 0.5f else 1f,
                    ),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = bar.statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = statusTextColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            } else {
                Text(
                    text = bar.statusText,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = statusTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        val trackModifier = Modifier
            .fillMaxWidth()
            .height(if (compact) 7.dp else 10.dp)
            .clip(barShape)
            .background(trackColor)
            .let { base ->
                if (showErrorTrackBorder) {
                    base.border(1.dp, PrintMeStatusColors.ErrorRed.copy(alpha = 0.7f), barShape)
                } else {
                    base
                }
            }

        Box(modifier = trackModifier) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val fraction = bar.fillFraction.coerceIn(0f, 1f)
                val fillW = size.width * fraction
                when {
                    bar.visualLevel == InkVisualLevel.UNKNOWN -> {
                        val indicatorW = fillW.coerceAtLeast(size.height)
                        drawRoundRect(
                            color = barColor.copy(alpha = 0.75f),
                            size = Size(width = indicatorW, height = size.height),
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                        )
                        val step = size.height * 1.15f
                        var x = -size.height
                        while (x < indicatorW) {
                            drawLine(
                                color = stripeColor,
                                start = Offset(x, size.height),
                                end = Offset(x + size.height, 0f),
                                strokeWidth = size.height * 0.28f,
                            )
                            x += step
                        }
                        // Subtle dashed markers along the remaining unknown track
                        var dashX = indicatorW + size.height * 0.7f
                        while (dashX + size.height < size.width) {
                            drawLine(
                                color = barColor.copy(alpha = 0.35f),
                                start = Offset(dashX, size.height / 2f),
                                end = Offset(dashX + size.height * 0.6f, size.height / 2f),
                                strokeWidth = size.height * 0.25f,
                            )
                            dashX += size.height * 1.3f
                        }
                    }
                    fraction > 0f -> {
                        val drawW = fillW.coerceAtLeast(size.height * 0.75f)
                        drawRoundRect(
                            color = barColor,
                            size = Size(width = drawW, height = size.height),
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                        )
                    }
                }
            }
        }
    }
}
