package io.github.artcraftandroid.capcraft.ui.editor.panels

/** Formats the installed/downloadable speech model size in mebibytes. */
internal fun mb(bytes: Long): String = "%.0f MB".format(bytes / 1_048_576.0)
