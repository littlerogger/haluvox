package com.littlerogger.lensphoto.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF0F0D0B)
val Panel = Color(0xFF1A1714)
val PanelHigh = Color(0xFF2A2520)
val Cream = Color(0xFFF3EBDD)
val Muted = Color(0xFFA89E8F)
val Amber = Color(0xFFF2A33C)
val Red = Color(0xFFD9432F)
val Teal = Color(0xFF3E8E7E)

private val colors = darkColorScheme(
    primary = Amber, onPrimary = Ink, secondary = Teal, onSecondary = Cream, tertiary = Red,
    background = Ink, onBackground = Cream, surface = Panel, onSurface = Cream, onSurfaceVariant = Muted,
    surfaceVariant = PanelHigh, surfaceContainer = Panel, surfaceContainerHigh = PanelHigh, surfaceContainerHighest = PanelHigh,
    secondaryContainer = Color(0xFF3A332B), onSecondaryContainer = Cream, outline = Color(0xFF4A433B), outlineVariant = Color(0xFF332D27), error = Color(0xFFFF8A75),
)

/** Letra de borda de filme, usada em números e nomes técnicos. */
val EdgePrint = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.5.sp)

@Composable
fun LensPhotoTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = colors, typography = Typography()) {
        Surface(color = Ink, contentColor = Cream, content = content)
    }
