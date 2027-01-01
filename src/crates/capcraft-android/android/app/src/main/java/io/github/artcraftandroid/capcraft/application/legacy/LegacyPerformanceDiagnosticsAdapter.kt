package io.github.artcraftandroid.capcraft.application.legacy

import android.content.Context
import io.github.artcraftandroid.capcraft.application.diagnostics.PerformanceDiagnosticsPort
import io.github.artcraftandroid.capcraft.application.diagnostics.PerformanceDiagnosticsPresentation
import io.github.artcraftandroid.capcraft.core.decoderFallbackCount
import io.github.artcraftandroid.capcraft.engine.PerformanceDiagnostics

/** Transitional adapter that keeps the legacy metrics implementation behind an app-facing port. */
class LegacyPerformanceDiagnosticsAdapter(
    private val context: Context,
) : PerformanceDiagnosticsPort {
    override fun snapshot(): PerformanceDiagnosticsPresentation {
        // UniFFI exposes Rust u64 as Kotlin ULong; convert before applying the Long fallback.
        val fallbacks: Long = runCatching { decoderFallbackCount().toLong() }.getOrDefault(0L)
        val snapshot = PerformanceDiagnostics.snapshot(context, fallbacks)
        return PerformanceDiagnosticsPresentation(
            device = snapshot.device,
            androidApi = snapshot.androidApi,
            previewMetrics = listOf(
                "Requests submitted" to snapshot.previewRequests.toString(),
                "Rendered frames" to snapshot.previewFrames.toString(),
                "Stale results discarded" to snapshot.stalePreviewRequests.toString(),
                "Failed frames" to snapshot.previewFailures.toString(),
                "Frame time p50" to formatMs(snapshot.p50Ms),
                "Frame time p95" to formatMs(snapshot.p95Ms),
                "Slowest sampled frame" to formatMs(snapshot.maxMs),
                "Playback frames skipped" to snapshot.skippedFrames.toString(),
            ),
            deviceMetrics = listOf(
                "Current process memory (PSS)" to formatMb(snapshot.currentPssMb),
                "Peak sampled process memory" to formatMb(snapshot.peakPssMb),
                "Thermal status" to snapshot.thermalStatus,
                "Decoder fallback events" to snapshot.decoderFallbackEvents.toString(),
            ),
            exportMetrics = listOf(
                "Result" to snapshot.lastExportOutcome,
                "Duration" to (snapshot.lastExportMs?.let { "%.1f s".format(it / 1000.0) } ?: "Not recorded"),
            ),
            report = PerformanceDiagnostics.report(snapshot),
        )
    }

    private fun formatMs(value: Double?): String =
        value?.let { "%.2f ms".format(it) } ?: "Not recorded"

    private fun formatMb(value: Double?): String =
        value?.let { "%.1f MB".format(it) } ?: "Not sampled"
}
