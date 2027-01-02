# Phase 3 — Media Engine

**Status: Complete at source level (2027-01-02)**

This phase closes the end-to-end media path used by the active Android editor. It is a source-level implementation record, not a build, runtime, codec-compatibility, or device-performance certification.

## 1. Import and metadata probing

The active editor sends user-selected URIs through `EditorCoordinator.importMedia`. The Android adapter copies the selected content into the project media store using a temporary file and atomic rename, then registers the resulting path with the native session. Import work runs away from the Compose/UI thread.

`concat-host::media::probe` delegates file inspection to `concat-media::probe` (FFmpeg/libavformat). It classifies supported still, video, and audio media and records the available container duration, displayed dimensions, frame rate and exact fraction, video/audio codecs, every audio stream and its stream index, color range, and HDR signal. The project media record retains this probe metadata so the bin remains descriptive when a source file is temporarily unavailable.

The source color-range tag now survives the full path from FFmpeg's `VideoStream` through `MediaSummary`, `NewMedia`, AddMedia/FillSlot/ReplaceClipMedia, and the canonical `MediaItem`. An absent tag remains absent and follows the decoder's documented auto/default interpretation; full and limited range are not silently conflated. Duplicate path imports reuse the existing media identity.

The existing editor import busy state and error presentation remain the user-facing feedback for import/probe operations. A failed probe or failed copy is surfaced as an import error rather than registering a misleading bin item.

## 2. Decoder and Android adapter boundaries

The Rust media layer owns FFmpeg-facing operations:
- `probe` describes media streams and timing.
- `Decoder` / `DecodeOptions` provide scaled, seekable video and still-image frame reads.
- `AudioDecoder` streams audio samples for analysis.
- `ReaderPool` shares warm readers and source facts across frame requests.
- The native frame/filmstrip/still/waveform exports are consumed through the Android application adapters.

The active Android path is:

`EditorScreen → EditorViewModel → EditorCoordinator / PreviewCoordinator / ThumbnailCoordinator → Legacy*Coordinator → MobileSession / native frame services`

The legacy adapter remains the deliberate boundary around the native session. UI widgets receive immutable editor presentations and Android bitmaps; they do not own FFmpeg decoders, reader pools, or native session objects.

Preview rendering, still/filmstrip generation, waveform extraction, and import/probe work are dispatched through their application-owned worker dispatchers. Compose preview effects use a conflated playhead stream so rapid input is coalesced while decode stays off the UI thread. A cancelled effect cannot publish its result after its coroutine scope is cancelled; a synchronous FFmpeg call already underway may still run to completion before the worker returns.

## 3. Scheduling, cancellation, and bounded memory

`concat-media::prefetch` owns a priority worker scheduler. Playback frames outrank filmstrips, posters, waveforms, artwork, and proxy generation. A worker is kept available for foreground work; proxy generation runs at most one job at a time. The playback cursor queues at most eight future frame instants. A seek or direction change invalidates stale playback jobs, and a worker checks the cursor generation before and after decoding before pinning a result.

The `ReaderPool` bounds warm readers and uses separate byte-budgeted LRU caches for source and treated frames. A frame larger than the cache budget is returned without being retained. Cache bytes and reader/prefetch statistics are available from the engine. Audio peaks are generated incrementally: decoded samples are folded into min/max buckets and discarded, rather than accumulated as a full decoded audio file.

Cancellation is cooperative and deliberately described at the correct boundary:
- Superseded playback-prefetch jobs are invalidated and cannot publish/pin stale frames.
- Cancelled UI preview coroutines discard their late result. A synchronous FFmpeg frame decode already inside a native call cannot be interrupted mid-call; it is allowed to return to the worker boundary.
- Proxy jobs check an atomic cancellation flag between decoded frames and again before publishing the completed temporary file. Cancellation removes the partial output. A cancelled task is kept in the task registry until its worker has actually finished, so cache cleanup cannot remove a file still being written.

The playback prefetch horizon, worker count, proxy concurrency, reader count, decoded-frame cache budgets, waveform output bucket count, and media byte-read cap are all bounded. Background scheduler lanes retain priority ordering; this phase does not claim a fixed upper bound on every caller-created background job submitted to those lanes.

## 4. Thumbnail and waveform derivatives

The engine exposes filmstrips, still-frame extraction, and waveform requests through the existing native frame API. The Android `ThumbnailCoordinator` routes those operations to its dedicated worker dispatcher.

Waveform extraction streams the selected audio stream into min/max peaks at a fixed 1,000 buckets per second. The project cache stores the peak pyramid so repeated timeline redraws do not decode the full audio again. The FFI clamps a display request to at most 4,096 buckets. Stills and filmstrips use the frame decoder and the media artwork cache path; errors return through the coordinator instead of leaking a decoder to the UI.

## 5. Playback proxies

A video larger than Full HD is eligible for a proxy. The proxy dimensions preserve aspect ratio, use even dimensions, and reduce the long side to one quarter of the source with a 960-pixel floor when the source is large enough. The cache identity includes source path and file metadata plus color-range and HDR/SDR attributes, so replacing a source or changing its signal interpretation does not reuse an unrelated proxy.

Generation is submitted to the scheduler's single-worker Proxy priority. The writer decodes the source and writes a reduced copy to a temporary `.part.mp4` path; the finished file is renamed into place only after the encode completes. SDR and HDR sources take their corresponding encode paths. On completion, the reader pool adopts the proxy as a stand-in for that source; frame requests retain the source path and timeline time, while the pool resolves the source to the proxy path. An unreadable or missing proxy is forgotten and the original source is read instead.

The active editor's playback preference defaults to enabled and is persisted in local app settings. The compact Proxy menu exposes:
- Enable/disable playback proxies (disabling cancels project-owned queued/running generation).
- Overall and per-media states: not needed, waiting, queued, generating, ready, failed, cancelled, or disabled.
- Failure details, retry for a failed/cancelled source, retry-all, and cancel-generation actions.

The setting applies to moving preview requests. Paused/still monitor frames and export continue to use the original source. Scrub reads may use an already available scrub/proxy stand-in through the reader-pool selection policy; they retain the original media identity and requested timeline time.

## 6. Source-level closeout and remaining verification

The Phase 3 source scope is implemented:
- Media import and metadata probing are connected to the active editor path.
- Decoder and derivative work remains behind application/native adapters.
- Playback scheduling, reader limits, frame-cache eviction, and streamed waveform generation are present.
- Proxy generation, retry/cancel state, source mapping, and a user-visible preference/status menu are connected end to end.
- Import errors and proxy-generation failures have user-visible feedback and recovery paths.
- No UI widget owns a media decoder.

**Not verified in this phase:** Gradle/Rust compilation, unit/integration tests, Android APK execution, actual-device codec support, device memory/performance under long projects, and real cancellation latency while a codec call is blocked. The current proxy UI reports stages and errors, not percentage or ETA. These checks remain deferred to Phase 11 as required by the project testing policy.
