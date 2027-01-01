package io.github.artcraftandroid.capcraft.ui.editor

import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineClipPresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineLaneKind
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineRowPresentation

/**
 * Short names used by the existing editor UI for immutable application presentation records.
 * These are aliases of app-facing data classes, not aliases of UniFFI/native records.
 */
typealias ClipView = TimelineClipPresentation
typealias RowView = TimelineRowPresentation
typealias RowKind = TimelineLaneKind
typealias TimelineView = TimelinePresentation
