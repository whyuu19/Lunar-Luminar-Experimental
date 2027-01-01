package io.github.artcraftandroid.capcraft.engine.api

/**
 * Application-level ownership boundary for engine services.
 *
 * The Android composition root will provide one runtime per application process. Editor sessions
 * are opened/closed explicitly; runtime shutdown releases shared workers and native resources.
 */
interface EngineRuntime : AutoCloseable {
    val editor: EditorEngine
    val media: MediaEngine
    val preview: PreviewEngine
    val export: ExportEngine

    override fun close()
}

/** Dependency-injection seam for the Android application layer; no global singleton is required. */
fun interface EngineRuntimeProvider {
    fun provide(): EngineRuntime
}
