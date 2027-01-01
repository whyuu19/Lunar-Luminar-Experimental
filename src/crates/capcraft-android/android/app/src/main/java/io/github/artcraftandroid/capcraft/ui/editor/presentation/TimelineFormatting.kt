package io.github.artcraftandroid.capcraft.ui.editor.presentation

/** Microseconds as the timeline clock shows them: 00:07, or 1:02:03 past an hour. */
fun timelineClock(microseconds: Long): String {
    val totalSeconds = microseconds.coerceAtLeast(0L) / 1_000_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/** Clip duration label with one decimal place, such as 3.2s. */
fun timelineSeconds1(microseconds: Long): String = "%.1fs".format(microseconds / 1_000_000.0)
