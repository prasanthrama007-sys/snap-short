package com.snapshort.editor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Brand = Color(0xFFFF0050)
val BrandOrange = Color(0xFFFF7A00)
val Surface = Color(0xFF17171C)
val Background = Color(0xFF0F0F12)

private val colors = darkColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    secondary = BrandOrange,
    background = Background,
    surface = Surface,
    surfaceVariant = Color(0xFF24242B),
    onSurface = Color(0xFFEDEDF2),
    onSurfaceVariant = Color(0xFFA9A9B5),
)

@Composable
fun SnapShortTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
