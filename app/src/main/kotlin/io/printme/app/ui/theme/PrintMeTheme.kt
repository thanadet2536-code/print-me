// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object PrintMeStatusColors {
    val ReadyGreen = Color(0xFF1B873F)
    val WarningAmber = Color(0xFFD97706)
    val ErrorRed = Color(0xFFC62828)
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B4F8C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6F8),
    onPrimaryContainer = Color(0xFF062747),
    secondary = Color(0xFF0E7A5F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3F3EA),
    onSecondaryContainer = Color(0xFF043226),
    tertiary = Color(0xFFB45309),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFF1D6),
    onTertiaryContainer = Color(0xFF451A03),
    error = Color(0xFFC62828),
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E5),
    onErrorContainer = Color(0xFF5F0F0F),
    background = Color(0xFFF5F7FA),
    onBackground = Color(0xFF111827),
    surface = Color.White,
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFE9EEF5),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFF1F5F9),
    surfaceContainerHigh = Color(0xFFE9EEF5),
    surfaceContainerHighest = Color(0xFFE2E8F0),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7CB6F2),
    onPrimary = Color(0xFF042240),
    primaryContainer = Color(0xFF133A63),
    onPrimaryContainer = Color(0xFFD6E6F8),
    secondary = Color(0xFF4FD1A9),
    onSecondary = Color(0xFF032A1E),
    secondaryContainer = Color(0xFF0B4A3A),
    onSecondaryContainer = Color(0xFFD3F3EA),
    tertiary = Color(0xFFF5B041),
    onTertiary = Color(0xFF3A1602),
    tertiaryContainer = Color(0xFF5C2E06),
    onTertiaryContainer = Color(0xFFFFF1D6),
    error = Color(0xFFF28B82),
    onError = Color(0xFF4D0A0A),
    errorContainer = Color(0xFF6E1414),
    onErrorContainer = Color(0xFFFFE5E5),
    background = Color(0xFF0F141C),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF141B24),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF212B38),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF0B1017),
    surfaceContainerLow = Color(0xFF141B24),
    surfaceContainer = Color(0xFF19222D),
    surfaceContainerHigh = Color(0xFF222D3B),
    surfaceContainerHighest = Color(0xFF2B3849),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF334155),
)

private val PrintMeTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
)

private val PrintMeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun PrintMeTheme(content: @Composable () -> Unit) {
    // Fixed brand colors: dynamic wallpaper colors would override the
    // PrintMe identity and can hurt contrast of status colors.
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        typography = PrintMeTypography,
        shapes = PrintMeShapes,
        content = content,
    )
}
