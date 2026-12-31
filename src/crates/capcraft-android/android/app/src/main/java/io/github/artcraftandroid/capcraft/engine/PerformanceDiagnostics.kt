package io.github.artcraftandroid.capcraft.engine

import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import java.util.ArrayDeque
import java.util.Locale

/** A process-local snapshot of preview, memory, thermal and export behaviour. */
data class PerformanceSnapshot(
    val device: String,
    val androidApi: Int,
    val previewFrames: Long,
    val previewRequests: Long,
    val stalePreviewRequests: Long,
    val previewFailures: Long,
    val rendererState: String,
    val skippedFrames: Long,
    val p50Ms: Double?,
    val p95Ms: Double?,
    val maxMs: Double?,
    val currentPssMb: Double?,
    val peakPssMb: Double?,
    val thermalStatus: String,
    val decoderFallbackEvents: Long,
    val lastExportMs: Long?,
    val lastExportOutcome: String,
)

/**
 * Lightweight, in-memory diagnostics. It deliberately records no media paths,
 * filenames, project titles or media contents.
 */
object PerformanceDiagnostics {
    private const val MAX_PREVIEW_SAMPLES = 600
    private const val RUNTIME_SAMPLE_INTERVAL_MS = 2_000L
    private val lock = Any()
    private val previewMs = ArrayDeque<Double>()

    private var previewFrames = 0L
    private var previewRequests = 0L
    private var stalePreviewRequests = 0L
    private var previewFailures = 0L
    private var skippedFrames = 0L
    private var currentPssKb: Long? = null
    private var peakPssKb: Long? = null
    private var thermalStatus = "Not sampled"
    private var lastRuntimeSampleMs = 0L
    private var lastExportMs: Long? = null
    private var lastExportOutcome = "No export recorded"

    fun recordPreview(durationNanos: Long, context: Context) {
        synchronized(lock) {
            previewFrames++
            previewMs.addLast(durationNanos.coerceAtLeast(0L) / 1_000_000.0)
            while (previewMs.size > MAX_PREVIEW_SAMPLES) previewMs.removeFirst()
            sampleRuntimeLocked(context, force = false)
        }
    }

    fun recordPreviewRequest() {
        synchronized(lock) { previewRequests++ }
    }

    fun recordStalePreviewRequest() {
        synchronized(lock) { stalePreviewRequests++ }
    }

    fun recordPreviewFailure() {
        synchronized(lock) { previewFailures++ }
    }

    fun recordSkippedFrames(count: Long) {
        if (count <= 0L) return
        synchronized(lock) { skippedFrames += count }
    }

    fun recordExport(durationMs: Long, succeeded: Boolean, context: Context) {
        synchronized(lock) {
            lastExportMs = durationMs.coerceAtLeast(0L)
            lastExportOutcome = if (succeeded) "Completed" else "Failed or cancelled"
            sampleRuntimeLocked(context, force = true)
        }
    }

    fun sampleRuntime(context: Context) {
        synchronized(lock) { sampleRuntimeLocked(context, force = false) }
    }

    fun snapshot(context: Context, decoderFallbackEvents: Long, rendererState: String): PerformanceSnapshot {
        synchronized(lock) {
            sampleRuntimeLocked(context, force = true)
            val sorted = previewMs.toList().sorted()
            fun percentile(p: Double): Double? {
                if (sorted.isEmpty()) return null
                val index = kotlin.math.ceil((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
                return sorted[index]
            }
            return PerformanceSnapshot(
                device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                androidApi = Build.VERSION.SDK_INT,
                previewFrames = previewFrames,
                previewRequests = previewRequests,
                stalePreviewRequests = stalePreviewRequests,
                previewFailures = previewFailures,
                rendererState = rendererState,
                skippedFrames = skippedFrames,
                p50Ms = percentile(0.50),
                p95Ms = percentile(0.95),
                maxMs = sorted.lastOrNull(),
                currentPssMb = currentPssKb?.div(1024.0),
                peakPssMb = peakPssKb?.div(1024.0),
                thermalStatus = thermalStatus,
                decoderFallbackEvents = decoderFallbackEvents,
                lastExportMs = lastExportMs,
                lastExportOutcome = lastExportOutcome,
            )
        }
    }

    private fun sampleRuntimeLocked(context: Context, force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastRuntimeSampleMs < RUNTIME_SAMPLE_INTERVAL_MS) return
        lastRuntimeSampleMs = now

        runCatching { Debug.getPss().toLong() }.getOrNull()?.let { pss ->
            currentPssKb = pss
            peakPssKb = maxOf(peakPssKb ?: pss, pss)
        }

        thermalStatus = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            "Unavailable (Android 9 or older)"
        } else {
            val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            when (power?.currentThermalStatus ?: -1) {
                PowerManager.THERMAL_STATUS_NONE -> "None"
                PowerManager.THERMAL_STATUS_LIGHT -> "Light"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"
                else -> "Unavailable"
            }
        }
    }

    fun report(snapshot: PerformanceSnapshot): String = buildString {
        appendLine("Lunar Luminar performance diagnostics")
        appendLine("Device: ${snapshot.device}")
        appendLine("Android API: ${snapshot.androidApi}")
        appendLine("Preview requests: ${snapshot.previewRequests}")
        appendLine("Preview frames: ${snapshot.previewFrames}")
        appendLine("Stale preview requests: ${snapshot.stalePreviewRequests}")
        appendLine("Preview failures: ${snapshot.previewFailures}")
        appendLine("Renderer: ${snapshot.rendererState}")
        appendLine("Preview p50: ${snapshot.p50Ms?.let { String.format(Locale.US, "%.2f ms", it) } ?: "n/a"}")
        appendLine("Preview p95: ${snapshot.p95Ms?.let { String.format(Locale.US, "%.2f ms", it) } ?: "n/a"}")
        appendLine("Preview max: ${snapshot.maxMs?.let { String.format(Locale.US, "%.2f ms", it) } ?: "n/a"}")
        appendLine("Skipped playback frames: ${snapshot.skippedFrames}")
        appendLine("Current process PSS: ${snapshot.currentPssMb?.let { String.format(Locale.US, "%.1f MB", it) } ?: "n/a"}")
        appendLine("Peak sampled process PSS: ${snapshot.peakPssMb?.let { String.format(Locale.US, "%.1f MB", it) } ?: "n/a"}")
        appendLine("Thermal status: ${snapshot.thermalStatus}")
        appendLine("Decoder fallback events: ${snapshot.decoderFallbackEvents}")
        appendLine("Last export: ${snapshot.lastExportOutcome}")
        appendLine("Last export duration: ${snapshot.lastExportMs?.let { String.format(Locale.US, "%.1f s", it / 1000.0) } ?: "n/a"}")
        appendLine("Samples are process-local and reset when the app process restarts.")
        appendLine("No project names, media paths or media contents are collected.")
    }
}
