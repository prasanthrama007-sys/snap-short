package com.snapshort.editor.ui

import java.util.Locale

fun formatMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0) / 1000)
    val tenths = (ms.coerceAtLeast(0) % 1000) / 100
    return String.format(Locale.US, "%d:%02d.%d", totalSec / 60, totalSec % 60, tenths)
}

fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"
