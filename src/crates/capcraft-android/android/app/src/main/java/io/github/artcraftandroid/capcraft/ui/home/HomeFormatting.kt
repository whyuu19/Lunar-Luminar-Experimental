package io.github.artcraftandroid.capcraft.ui.home

/** Duration presentation for Home project rows; independent from engine utilities. */
internal fun homeClock(microseconds: Long): String {
    val totalSeconds = microseconds.coerceAtLeast(0L) / 1_000_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%02d:%02d".format(minutes, seconds)
}

/** Safe user-facing fallback for errors crossing the application boundary. */
internal fun safeUserMessage(error: Throwable): String =
    error.message?.takeIf { it.isNotBlank() && !it.contains("Exception") } ?: "Something went wrong."
