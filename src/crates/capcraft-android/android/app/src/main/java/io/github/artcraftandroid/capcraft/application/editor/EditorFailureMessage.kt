package io.github.artcraftandroid.capcraft.application.editor

import io.github.artcraftandroid.capcraft.core.MobileException

/** Converts application/native failures into concise user-facing editor messages. */
val Throwable.editorUserMessage: String
    get() = when (this) {
        is MobileException -> message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
        else -> message?.takeIf { it.isNotBlank() && !it.contains("Exception") } ?: "Something went wrong."
    }
