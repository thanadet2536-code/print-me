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
    val ReadyGreen: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF8EDAA3) else Color(0xFF22633D)
    val WarningAmber: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFFFFC677) else Color(0xFF885013)
    val ErrorRed: Color
        @Composable get() = MaterialTheme.colorScheme.error
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF00665B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCF2E8),
    onPrimaryContainer = Color(0xFF003A32),
    secondary = Color(0xFF4D625D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9EBE5),
    onSecondaryContainer = Color(0xFF233C35),
    tertiary = Color(0xFF85501D),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFF1D6),
    onTertiaryContainer = Color(0xFF451A03),
    error = Color(0xFFC62828),
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E5),
    onErrorContainer = Color(0xFF5F0F0F),
    background = Color(0xFFF5F8F6),
    onBackground = Color(0xFF172822),
    surface = Color(0xFFF9FCFA),
    onSurface = Color(0xFF172822),
    surfaceVariant = Color(0xFFE2ECE7),
    onSurfaceVariant = Color(0xFF43584F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F6F2),
    surfaceContainer = Color(0xFFEBF2EE),
    surfaceContainerHigh = Color(0xFFE3EDE7),
    surfaceContainerHighest = Color(0xFFDCE8E1),
    outline = Color(0xFF687D72),
    outlineVariant = Color(0xFFBBCCC2),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF83D8C6),
    onPrimary = Color(0xFF00372E),
    primaryContainer = Color(0xFF005046),
    onPrimaryContainer = Color(0xFFB5F2E4),
    secondary = Color(0xFFB4CDC4),
    onSecondary = Color(0xFF20372F),
    secondaryContainer = Color(0xFF344D44),
    onSecondaryContainer = Color(0xFFD2EAE1),
    tertiary = Color(0xFFF5B041),
    onTertiary = Color(0xFF3A1602),
    tertiaryContainer = Color(0xFF5C2E06),
    onTertiaryContainer = Color(0xFFFFF1D6),
    error = Color(0xFFF28B82),
    onError = Color(0xFF4D0A0A),
    errorContainer = Color(0xFF6E1414),
    onErrorContainer = Color(0xFFFFE5E5),
    background = Color(0xFF101916),
    onBackground = Color(0xFFE5F0E9),
    surface = Color(0xFF131E19),
    onSurface = Color(0xFFE5F0E9),
    surfaceVariant = Color(0xFF27372F),
    onSurfaceVariant = Color(0xFFB9CDC2),
    surfaceContainerLowest = Color(0xFF0C1511),
    surfaceContainerLow = Color(0xFF17231D),
    surfaceContainer = Color(0xFF1C2A23),
    surfaceContainerHigh = Color(0xFF25352C),
    surfaceContainerHighest = Color(0xFF2E4035),
    outline = Color(0xFF91A99D),
    outlineVariant = Color(0xFF425B4D),
)

private val PrintMeTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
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
    large = RoundedCornerShape(20.dp),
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
