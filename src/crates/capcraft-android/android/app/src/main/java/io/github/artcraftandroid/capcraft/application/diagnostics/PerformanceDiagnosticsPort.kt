package io.github.artcraftandroid.capcraft.application.diagnostics

/** UI-safe diagnostic read model; no engine/runtime types cross this boundary. */
data class PerformanceDiagnosticsPresentation(
    val device: String,
    val androidApi: Int,
    val previewMetrics: List<Pair<String, String>>,
    val deviceMetrics: List<Pair<String, String>>,
    val exportMetrics: List<Pair<String, String>>,
    val report: String,
)

interface PerformanceDiagnosticsPort {
    fun snapshot(): PerformanceDiagnosticsPresentation
}
