package com.opensource.desocial.util

import java.util.Locale

fun formatDuration(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val seconds = clamped % 60
    return if (minutes > 0) {
        String.format(Locale.US, "%dm %02ds", minutes, seconds)
    } else {
        String.format(Locale.US, "%ds", seconds)
    }
}

fun formatPauseDuration(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val days = clamped / 86_400
    val hours = (clamped % 86_400) / 3_600
    val minutes = (clamped % 3_600) / 60
    val seconds = clamped % 60
    return when {
        days > 0 -> String.format(Locale.US, "%dd %dh", days, hours)
        hours > 0 -> String.format(Locale.US, "%dh %02dm", hours, minutes)
        minutes > 0 -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
        else -> String.format(Locale.US, "%ds", seconds)
    }
}
