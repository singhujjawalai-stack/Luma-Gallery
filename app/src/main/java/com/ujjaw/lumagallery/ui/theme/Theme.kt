package com.ujjaw.lumagallery.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Minimal dark palette for Luma. Every screen should use these values
 * (or the matching hex literals) instead of inventing new colors.
 */
object Luma {
    val Bg = Color(0xFF000000)
    val Card = Color(0xFF15151B)
    val Surface = Color(0xFF1A1A20)
    val Line = Color(0xFF23232B)
    val Text = Color(0xFFFFFFFF)
    val Muted = Color(0xFF9A9FAE)
    val Accent = Color(0xFF9DB8FF)
    val Danger = Color(0xFFFF5A5A)
}

private val DarkScheme = darkColorScheme(
    primary = Luma.Accent,
    onPrimary = Color.Black,
    secondary = Color(0xFFB9A6FF),
    background = Luma.Bg,
    onBackground = Luma.Text,
    surface = Luma.Card,
    onSurface = Luma.Text,
    surfaceVariant = Luma.Surface,
    onSurfaceVariant = Luma.Muted,
    outline = Luma.Line
)

private val LumaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun LumaTheme(content: @Composable () -> Unit) {
    // The gallery is designed dark only. This keeps dialogs and menus
    // consistent even when the phone is in light mode.
    @Suppress("UNUSED_VARIABLE")
    val ignored = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = DarkScheme,
        shapes = LumaShapes,
        content = content
    )
}
