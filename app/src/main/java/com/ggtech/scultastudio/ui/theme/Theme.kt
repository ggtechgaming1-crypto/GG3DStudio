package com.ggtech.scultastudio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StudioBg = Color(0xFF0F1117)
val StudioSurface = Color(0xFF171B24)
val StudioSurfaceAlt = Color(0xFF1E2433)
val StudioBorder = Color(0xFF2B3447)
val StudioAccent = Color(0xFF38BDF8)
val StudioSuccess = Color(0xFF34D399)
val StudioError = Color(0xFFF87171)
val StudioTextPrimary = Color(0xFFE6EBF5)
val StudioTextMuted = Color(0xFF94A3B8)

private val StudioColorScheme = darkColorScheme(
    primary = StudioAccent,
    onPrimary = Color(0xFF061622),
    background = StudioBg,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioSurfaceAlt,
    onSurfaceVariant = StudioTextMuted,
    error = StudioError,
    outline = StudioBorder
)

@Composable
fun GG3DStudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioColorScheme,
        content = content
    )
}
