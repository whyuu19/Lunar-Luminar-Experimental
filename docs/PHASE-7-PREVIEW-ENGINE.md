# Phase 7 — Preview Engine

**Status:** Complete at source level; runtime verification is deferred to Phase 11.  
**Branch:** `main`  
**Scope:** interactive timeline preview only. Export resolution, FPS, bitrate, render snapshot, and export scheduling remain independent.  
**Testing policy:** no builds, test suites, device checks, benchmarks, or CI during Phases 0–10 unless the user explicitly authorizes a narrowly scoped blocker check. Full validation remains Phase 11.

## 1. Objective and ownership

Phase 7 makes the existing engine-backed preview path responsive to playback and seeking without creating a second renderer or moving decode/composition work onto the Compose main thread.

The active application path is:

`EditorScreen → EditorViewModel → PreviewCoordinator → LegacyPreviewCoordinator → MobileSession.frame → Monitor.frame → concat-export preview plan/sources → Compositor`

The ViewModel owns user-facing preview preferences, the newest request state, and recoverable presentation errors. The application preview port owns the render boundary and metrics contract. The transitional adapter borrows the editor's existing `MobileSession`; it never opens a second session for the same project. Native monitor, media reader pool, scheduler, and composition remain engine-owned.

## 2. Playback clock and frame scheduling

- Native audio playback is the transport clock. `concat-host/playback.rs` advances position from the audio device's sample counter; `MobileSession.position_us()` exposes that position, and the editor refreshes it once per display frame.
- `LegacyPlaybackCoordinator` clamps seek positions, restarts completed playback from the beginning, and stops at the timeline end. `EditorViewModel` dispatches Play/Pause/Seek/PlaybackTick through the editor coordinator.
- The playback preview loop waits for display vsync, maps the native playhead to the project's rational FPS grid, and renders the frame currently due. It prepares one frame ahead while the previous frame is displayed. It skips frames that missed their display slot rather than trying to catch up and letting the picture drift behind audio.
- `MobileSession.frame()` flattens the current timeline revision and output dimensions, resolves motion mode, asks the monitor to compose the requested instant, and starts bounded decode-ahead work.
- The monitor prefetches up to eight future frame instants and opens an upcoming cut's source early where useful. The native scheduler prioritizes playback work over filmstrips, posters, waveforms, artwork, and proxy generation; background work reserves worker capacity for interactive playback.

The UI therefore follows the same native transport clock as audio; it does not run a second wall-clock playback timer.

## 3. Seeking, prioritization, and stale-result protection

Paused/scrub requests now use `snapshotFlow(...).collectLatest`. A newer playhead position cancels the previous UI request rather than waiting for the old decode and publishing an out-of-date image. The paused path also checks coroutine activity immediately before publishing a returned bitmap.

- While the finger is moving, the monitor receives `Motion.SCRUBBING` and reads the scrub copy where available; it does not queue playback prefetch.
- After a 150 ms quiet period, the editor requests `Motion.STILL` for the exact paused picture from original media.
- Playback uses `Motion.PLAYING`, with generated proxies when the independent proxy preference is enabled.
- `LegacyPreviewCoordinator` rethrows coroutine cancellation instead of swallowing it. A cancellation is recorded as a stale request; the caller never publishes the cancelled result.
- A monotonically increasing ViewModel request sequence prevents an older completion from overwriting the visible preview error state after a newer request has started.
- Media-frame/tile preview cancellation is also propagated through its thumbnail dispatcher.

Native decoder calls may finish their current blocking operation before cancellation reaches the caller. The cancelled coroutine is prevented from applying its result to the UI; cancellation is not represented as an instantaneous interruption of an FFmpeg/native decode call.

## 4. Preview quality controls

The player exposes four independent preview profiles:

| Profile | Maximum short side |
|---|---:|
| Performance | 360 px |
| Balanced | 540 px |
| High | 720 px |
| Max | 1080 px |

Max is the default and preserves the previous 1080 px preview cap. The setting is stored locally in app preferences and is available in both the normal and full-screen player. Changing it recreates the preview request at the new dimensions. It does **not** modify project canvas dimensions or any export setting.

The existing playback-proxy preference remains a separate control for reading reduced source media during motion; exact still preview reads original media and scrub preview uses the scrub copy/proxy selection defined by the engine.

## 5. Bounded caches and invalidation

The preview path reuses the engine's existing media pool rather than adding a second UI bitmap cache:

- Source frames and treated frames are held in separate byte-budgeted LRU caches. Cache identity includes source/frame/scale and the applicable treatment inputs, so a different effect chain or preview resolution does not reuse the wrong treated result.
- Warm media readers are capped; idle readers can be closed. The scheduler bounds prefetch distance and worker concurrency.
- The monitor retains a frame plan only while the clip list, output dimensions, rational frame rate, color space, and canvas remain compatible.
- `MobileSession` caches its flattened clip list by project revision and output dimensions. A project change or explicit refresh invalidates the relevant plan/flat state.
- The native `trim_memory()` path clears monitor reader/frame/plan caches. Android now invokes it from `TRIM_MEMORY_RUNNING_LOW` and stronger memory-pressure signals, not only after the UI is hidden. The next frame request repopulates the cache.
- The editor uses a fixed three-bitmap reuse ring. A reused bitmap is accepted only when its dimensions match the requested output; a quality change allocates a correctly sized frame rather than writing into a mismatched bitmap.

## 6. Status and diagnostics

- Preview rendering reports request count, successful frame count and render duration, stale/cancelled requests, and render failures through the application-facing diagnostics port.
- Playback reports skipped timeline frames to the same diagnostics store, including the final partial interval when playback pauses or the preview effect is cancelled.
- The player exposes a Preview diagnostics panel with device/API, frame request/render totals, stale results, failures, frame-time p50/p95/maximum, skipped frames, process-memory PSS, thermal state, and decoder fallback count.
- A failed frame leaves the last valid image visible and shows a recoverable message with a Retry action. A failed playback/lookahead frame pauses transport rather than allowing audio to continue indefinitely against a stale picture.
- Initial Play failures continue through the editor's existing user-facing error path. Native playback supervises/rebuilds its output stream when the system audio device changes.

The diagnostics snapshot is process-local and does not include project titles, media paths, filenames, or media contents.

## 7. Phase completion mapping

| Phase 7 requirement | Source implementation |
|---|---|
| Playback clock and frame scheduling | Native audio sample clock, `PlaybackTick`, vsync-aligned rational-FPS frame selection, one-frame lookahead |
| Coordinate timeline, decode, animation, and composition | `MobileSession.frame`, monitor plan, `concat-export` preview sources, shared compositor/evaluators |
| Stale-request cancellation and seek prioritization | `collectLatest`, coroutine cancellation propagation, activity checks, scrub/still/moving read modes |
| Preview quality independent of export | Persistent 360/540/720/1080 profiles used only for preview frame dimensions |
| Bounded caches and invalidation | Source/treated LRU, bounded warm readers/prefetch, plan/flat revision keys, Android memory trim |
| Audio/video synchronization and diagnostics | Native audio clock as master, frame-drop accounting, app-facing metrics and visible retry/status UI |

## 8. Deferred verification and limits

Phase 7 is complete **at source level**. The source audit does not prove:
- Kotlin/Rust/UniFFI compilation or generated binding compatibility for the latest changes;
- frame pacing, scrub latency, visual correctness, or audio/video sync on a real device;
- memory behavior under sustained 4K playback or low-memory pressure;
- GPU/software backend behavior, thermal throttling, or output-device reconnection on target hardware.

No build, test suite, APK run, benchmark, device check, or CI run was performed for this phase. Phase 11 must validate preview profile changes, rapid seek cancellation, playback drops, resume after memory trim, diagnostics, device audio recovery, and sustained playback on real devices.

Related architecture: [Phase 5 — 2D Compositing Engine](PHASE-5-2D-COMPOSITING-ENGINE.md), [Phase 4 — Animation Engine](PHASE-4-ANIMATION-ENGINE.md), and the Phase 11 policy in [README](../README.md).
