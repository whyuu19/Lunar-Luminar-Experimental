package io.github.artcraftandroid.capcraft.ui.editor

import java.util.Locale

/** Formats microsecond timestamps as the editor's compact clock. */
fun clock(microseconds: Long): String {
    val totalSeconds = microseconds.coerceAtLeast(0L) / 1_000_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    } else {
        "%02d:%02d".format(Locale.ROOT, minutes, seconds)
    }
}

/** Formats a duration in microseconds for compact clip labels. */
fun seconds1(microseconds: Long): String =
    "%.1fs".format(Locale.ROOT, microseconds / 1_000_000.0)
