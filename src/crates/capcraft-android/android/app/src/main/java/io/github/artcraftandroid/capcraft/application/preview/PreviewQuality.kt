package io.github.artcraftandroid.capcraft.application.preview

/**
 * Maximum short-side pixel count for interactive preview frames.
 *
 * This is a local preview preference only. It never changes project dimensions
 * or export configuration. MAX preserves the editor's previous 1080px cap.
 */
enum class PreviewQuality(
    val maxShortSide: Int,
    val label: String,
    val description: String,
) {
    PERFORMANCE(360, "360p", "Fastest preview, lowest decode and compositor load."),
    BALANCED(540, "540p", "Balanced playback quality and responsiveness."),
    HIGH(720, "720p", "Higher detail for editing and paused inspection."),
    MAX(1080, "1080p", "Maximum preview detail; export quality is unchanged.");

    companion object {
        fun fromStorage(value: String?): PreviewQuality =
            values().firstOrNull { it.name == value } ?: MAX
    }
}
