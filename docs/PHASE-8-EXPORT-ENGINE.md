# Phase 8 — Export Engine

**Status: Complete at source level (2027-01-02)**

Phase 8 establishes the full-timeline export path as an offline job. Video and GIF output consume one immutable project-derived request and render independently of the interactive preview surface, playback clock, and preview frame caches. The Android UI keeps the existing export controls and now reports the work being performed, cancellation, publication, and the final output.

This is a source-level implementation closeout. It is not a claim that the current revision has compiled or that export has been exercised on a device.

## Architecture and ownership

The Android application enters through the `ExportCoordinator` port. The transitional `LegacyExportCoordinator` adapts that port to the native UniFFI export API and the existing foreground service. This adapter remains intentionally isolated until the Phase 10 migration/cleanup pass; export rendering itself no longer uses the legacy preview renderer.

Before a worker is launched, `MobileSession.export_snapshot()` acquires the project session lock and creates an owned `concat_export::ExportRequest`. The snapshot includes the flattened clips, evaluated project/timeline settings, output dimensions and rate, title layers, and generated background clips. The worker uses only that captured request; it does not read a later live edit from the session while encoding. An active export remains protected by the native single-flight exporter, with an RAII job handle and a cancellation flag.

The offline export host builds and evaluates the canonical timeline and frame plans through the shared project/composition semantics. It owns its export compositor and decoding/encoding work. It does not call `MobileSession.frame()`, `Monitor.frame()`, or the interactive preview cache. Preview quality and playback scheduling therefore do not limit final video/GIF output.

## Video pipeline

The final video path is:

1. Render frames from the immutable request into a sibling temporary video file.
2. Mix the timeline's audible clip sources and sound-effect buses into an encoded audio file when the project has sound.
3. Mux the already-encoded picture and sound streams without another lossy video pass.
4. Check cancellation and rename the completed sibling file to the requested output path.

The renderer reports stage progress while producing frames. The audio mixer now has a progress-and-cancellation API: it reports the number of mixed samples and checks cancellation while sources are opened, filter output is drained, and decoder inputs are fed. The muxer checks cancellation between packet operations and before writing its trailer. The host performs one final cancellation check immediately before the output rename, so a late cancellation is not reported as success.

If no audible source exists, the rendered video is finalized without creating an unnecessary audio mix or mux pass. The native export job cleans its video, audio, and mux scratch files on both success and failure. The Android bridge reports stage changes separately from the normalized progress fraction.

## GIF pipeline

GIF output uses the same snapshot and offline export host rather than asking the preview monitor for individual frames. It first renders a silent intermediate MP4 at the requested GIF dimensions and frame rate, then sequentially decodes that completed file and writes the GIF frames. Audio-only and sound-treatment clips are excluded, and embedded audio in visual clips is disabled for this silent format.

The GIF conversion loop checks cancellation between decoded frames and emits its own final-stage progress. A cancelled or failed job removes the partial GIF and intermediate render. A completed job removes the intermediate file and returns the finished GIF path for Android publication.

## Settings and destination validation

The existing export sheet remains the user-facing settings entry point:

- Video: resolution, frame rate, and bitrate.
- GIF: output size and frame rate.
- Photo: capture the still frame at the playhead.

The Kotlin `ExportRunRequest` checks safe filenames, the matching extension, supported video/GIF resolution and frame-rate choices, and bitrate bounds. The native `ExportSettings` and GIF entry points repeat the supported configuration checks at the engine boundary. The native export-path helper rejects blank names, path separators, control characters, multiple path components, and unsupported file extensions.

Single-photo export remains a bounded still-image operation through the existing still-frame port. It uses the current playhead and does not represent the full-timeline video/GIF execution path. Its MediaStore write now follows the same safe publication principles as the video/GIF path.

## Android progress, cancellation, and publication

The export result screen now exposes the native stages as readable labels (preparing, rendering, mixing audio, finalizing video, and GIF frame encoding), along with progress. Cancel is a state transition: the screen stays open until the native job reports completion/cancellation rather than navigating away while the worker is still running. A cancelled job shows a retry/close result. Failures expose their message and a retry action.

Publishing is a distinct, non-cancellable UI stage after the native worker completes. The result screen writes through MediaStore using a pending row:

1. Insert the destination row with `IS_PENDING=1`.
2. Require a valid output stream and copy the completed file.
3. Require the row update that clears `IS_PENDING` to succeed.
4. Only then delete the app-cache source file and report success.

If any copy/finalization step fails, the partial MediaStore row is deleted and the completed cache file is kept for recovery. The success screen shows filename, file size, and destination folder, and exposes Share/Open actions. The foreground service's final notification is updated after gallery publication succeeds or fails, rather than claiming that a file was saved before the copy completed.

## Source-level completion mapping

| Phase 8 work item | Implementation |
|---|---|
| Stable export snapshot/configuration | `ExportSettings`, `ExportJobSnapshot`, `MobileSession.export_snapshot()` |
| Validation | Kotlin `ExportRunRequest`, native export/GIF validation, safe `export_path()` |
| Offline video rendering | `concat_host::export::run` with an export-owned compositor and request |
| Audio mixing/encoding | `mix_to_file_with_progress_and_cancel()` |
| Video/audio mux | `mux_with_cancel()` and final cancellation guard before rename |
| GIF rendering | Offline MP4 render followed by sequential frame decode/GIF encode |
| Progress/cancellation/cleanup | Native stage listener, sample/frame progress, single-flight job, cancellation checks, scratch cleanup |
| Export UI/result | Existing settings sheet, stage-aware progress, cancel/retry, publication state, details, Share/Open |
| Safe destination publishing | Transactional MediaStore rows, partial-row cleanup, preserve source on failure |

## Deferred Phase 11 verification

No Gradle build, Rust build, unit/integration tests, generated UniFFI binding check, APK build, device export, benchmark, or CI workflow was run while implementing this phase. The following remain explicit Phase 11 checks:

- Generated UniFFI callback compatibility after adding the native `on_stage` callback.
- Android encoder availability and behavior for H.264/HEVC, mux/trailer correctness, container playback, and exact audio/video end alignment.
- GIF frame dimensions, frame count/timing, color conversion, file validity, and memory use on long projects.
- Cancellation during render, audio decode/mix, mux packet IO, GIF conversion, and immediately before final rename.
- MediaStore success/failure behavior and pending-row cleanup across supported Android API levels, including low-storage and interrupted-copy conditions.
- Audio/effect parity between playback and final export, and sustained performance/memory use.
- End-to-end UI behavior for photo/video/GIF settings, stage notifications, cancel, retry, backgrounding, and Share/Open.

The last recorded successful Android build was Run #23 on commit `c1802af`, before the Phase 7/8 source increments. It is historical evidence for that earlier commit and does not validate this Phase 8 implementation.

## Phase 10 boundary

The Android `LegacyExportCoordinator` remains a thin migration adapter because the wider editor session owner is still in transition. Phase 8 closes the export path and UI contract without broadening scope into Phase 10's removal of obsolete adapters and integration freeze.
