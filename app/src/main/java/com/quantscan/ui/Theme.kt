package com.quantscan.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object QuantColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF0D0F14)
    val SurfaceElevated = Color(0xFF151821)
    val Border = Color(0xFF232836)
    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFF98A1B3)
    val Accent = Color(0xFF8B5CF6)
    val Positive = Color(0xFF00D09C)
    val Negative = Color(0xFFFF5C6C)
    val Warning = Color(0xFFFFB020)
}

private val DarkColorScheme = darkColorScheme(
    primary = QuantColors.Accent,
    onPrimary = Color.White,
    secondary = QuantColors.Positive,
    onSecondary = Color.Black,
    error = QuantColors.Negative,
    background = QuantColors.Background,
    onBackground = QuantColors.TextPrimary,
    surface = QuantColors.Surface,
    onSurface = QuantColors.TextPrimary,
    surfaceVariant = QuantColors.SurfaceElevated,
    onSurfaceVariant = QuantColors.TextSecondary,
    outline = QuantColors.Border
)

private val QuantTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = QuantColors.TextPrimary),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = QuantColors.TextPrimary),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = QuantColors.TextPrimary),
    bodySmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Normal, color = QuantColors.TextSecondary),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = QuantColors.TextSecondary)
)

@Composable
fun QuantScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = QuantTypography,
        content = content
    )
}
