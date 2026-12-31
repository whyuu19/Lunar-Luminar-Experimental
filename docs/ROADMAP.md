# Lunar Luminar — Engine Reliability & Performance Roadmap

This roadmap translates the AbsentMotion architecture review into staged work for Lunar Luminar. It is a plan, not a claim that the listed improvements are already implemented.

**Target validation device:** Xiaomi Mi 12.  
**Current status:** Phase 1 committed; Phase 2A design and Phase 2B Android Surface/native-window ownership bridge implemented on work/no-ci. Phase 2C includes a compositor-owned surface blit primitive with cached target-format pipelines; Android Surface/device creation and frame scheduling integration remain pending.  
**Architecture rule:** preserve the Rust media foundation and avoid enabling an optional GPU path before Android device/queue/surface ownership is complete.

## Non-negotiable delivery rule: engine feature ↔ UI

A user-facing capability must be implemented end to end. If an engine feature requires user action or configuration, the app must expose a discoverable control for it and show its state.

For each such feature, verify:

- UI entry point/action exists and is reachable in the relevant workflow.
- Required choices/settings are available and have sensible defaults.
- Progress, success, failure, cancellation, and current state are visible where applicable.
- The UI action reaches the intended engine operation.
- The resulting engine state is reflected back in the UI.
- Reopen, stale-data, missing-file, and cancellation cases are handled.
- Tests or a written manual verification checklist cover the complete path.

Example: adding or improving proxy support requires the corresponding UI flow to generate/rebuild/use a proxy and communicate its state. Backend code alone does not complete the feature. Do not add decorative controls for internal details that need no user choice.

## Phase 0 — Baseline and observability

**Status:** Instrumentation implemented; Xiaomi Mi 12 baseline capture pending. Phase 1 implementation has been added, but the Phase 0 baseline remains uncollected.

- Added **Settings → Performance diagnostics** with preview frame-time p50/p95/max, preview failures, skipped playback frames, sampled process PSS/current peak, Android thermal status, decoder fallback events, and last export duration/result.
- Preview metrics are sampled at the Android frame-to-Bitmap boundary; export metrics cover the native export until its completion callback. Runtime memory and thermal samples are rate-limited to at most one sample every two seconds.
- Added a process-local Rust counter for explicit MediaCodec/hardware decoder fallback events and exposed it through UniFFI.
- Diagnostics keep no media filenames, project titles, file paths, or media content. Metrics reset when the app process restarts.
- Stale preview requests are explicitly marked **not measured yet**; Phase 1 will add generation-token/request accounting rather than reporting a misleading zero.
- The repeatable Xiaomi Mi 12 benchmark procedure and a blank results sheet live in [PERFORMANCE-BASELINE.md](PERFORMANCE-BASELINE.md). Real device values must be collected from the installed build; source inspection cannot substitute for a phone run.

**Exit criteria:** fill the Xiaomi Mi 12 baseline results from the diagnostics screen using the repeatable test scenarios, then record the app/build version and test conditions. Do not claim a speed or stability improvement from this phase alone.

## Phase 1 — Preview scheduling and lifecycle correctness (P0)

**Status:** Core implementation committed; CI/unit-test and Xiaomi Mi 12 validation pending.

- Conflate paused/scrub preview updates before dispatch, then use latest-action cancellation so only the newest pending playhead request is submitted.
- Add request-generation tickets. Project/session, timeline revision, preview dimensions, and playback-mode changes invalidate outstanding results; stale native completions are discarded before Bitmap conversion/publication.
- During playback, discard a decoded frame if the audio playhead has already passed its target frame; retain one-frame look-ahead when it is still useful.
- Keep `Threads.preview` as the single serial Kotlin preview lane. The native `Monitor` remains CPU/RGBA-backed and thread-safe; no Android GPU device/queue is created in this phase.
- Cancel superseded queued audio seeks so rapid scrubbing cannot leave a backlog of obsolete seek jobs.
- Add preview-request/stale-result counters to Settings → Performance diagnostics and the copyable report.
- Add unit tests for generation ownership, effect invalidation, and exactly-once stale accounting. Add the Xiaomi Mi 12 manual checklist in [PHASE-1-DEVICE-TEST.md](PHASE-1-DEVICE-TEST.md).

**Exit criteria:** CI unit tests and debug APK build pass; on-device rapid scrubbing, paused edits, playback, fullscreen resizing, background/foreground, and reopen tests show no stale frame replacing a newer state; preview work remains serial and pending input is latest-only.

**Validation note:** Phase 0 device measurements are still pending. Phase 1's code work proceeds independently, but no before/after performance claim is made until the Mi 12 baseline and Phase 1 test checklist are recorded.

## Phase 2 — Android GPU preview integration (P0 prototype)

**Status:** Phase 2A architecture contract completed and documented on work/no-ci. No GPU feature is enabled in the Android binary yet. The existing RGBA/Bitmap route remains the only active Android preview path.

### Phase 2A — Ownership and lifecycle contract (completed)

- Confirmed the existing concat-render wgpu compositor and concat-host::preview::Monitor::with_gpu(device, queue) are reusable; a second renderer is not required.
- Confirmed the Android bridge currently creates Monitor::new(), exports RGBA pixels through UniFFI, and Kotlin copies them into a Bitmap. Merely enabling the Cargo gpu feature would not create an Android surface or a valid device/queue.
- Defined one dedicated Android render thread as the sole owner of the wgpu Instance, Surface, Adapter, Device, Queue, surface configuration, and GPU monitor. Preview decode/source preparation may run on workers; GPU composition and presentation must return to the owner thread.
- Defined Surface availability/destruction and generation changes as explicit lifecycle events. Results from an old surface/device generation must be discarded.
- Kept the current RGBA/Bitmap monitor as the guaranteed fallback. GPU initialization, surface configuration, or device-loss failures must switch to fallback without blocking editor interaction.
- Deferred HardwareBuffer/MediaCodec zero-copy import: it has additional fence and buffer-release contracts and is not a prerequisite for the first wgpu surface prototype.

### Phase 2B — Android Surface bridge (implemented; runtime GPU pending)

- Added an Android `SurfaceView` host inside the editor preview region while retaining the existing Compose Bitmap preview above it.
- Added JNI `surfaceCreated`/`surfaceChanged`/`surfaceDestroyed` callbacks. `ANativeWindow_fromSurface` returns an acquired reference transferred to the dedicated `lunar-surface-owner` thread; the owner serializes generations, resize events, and exactly-once release.
- The owner thread currently manages native-window lifetime only. It does not create a wgpu device, submit commands, or present frames; those belong to Phase 2C.

### Phase 2C — wgpu device and presentation

- Added `WgpuCompositor::present_texture` and `Monitor::present_texture`: surface blits use the compositor-owned queue and cache one render pipeline per target format. This is a presentation primitive, not yet wired to Android Surface lifecycle or preview scheduling.

**Implementation audit update:** the workspace pins `wgpu = 30`; the Android crate currently has no GPU feature enabled. `concat-host/gpu` enables the existing compositor and is the only intended route. The exact Android raw-window path is `SurfaceTargetUnsafe::RawHandle` with `RawWindowHandle::AndroidNdk(AndroidNdkWindowHandle::new(...))`; the native window must remain acquired until its wgpu Surface has been dropped.

- Implemented Android surface bootstrap on the dedicated owner thread: try Vulkan first, then a fresh GLES Instance/Surface attempt; request an adapter compatible with that exact Surface; use get_default_config from the adapter's supported capabilities; configure at low frame latency; construct the GPU Monitor on the same device/queue.
- Surface resize reconfigures through the Monitor-owned device. On init/resize failure the GPU runtime is dropped and the existing Bitmap path remains available.
- Added the owner-side `present_sources` operation: it calls `texture_of`, acquires the current SurfaceTexture, blits through `Monitor::present_texture`, and presents without a CPU readback. It is deliberately not scheduled yet; the next slice must add a bounded/latest-frame worker-to-owner request channel and invalidate requests by session and surface generation.
- Create the wgpu Surface on the render-owner thread using the pinned wgpu 30 raw-handle API; query capabilities and select only reported formats, present modes, and alpha modes.
- Request an adapter with `compatible_surface` set. Treat Vulkan and GLES as separate backend attempts, each with a surface created from the corresponding Instance; do not assume the Mi 12 driver or fallback backend succeeds without runtime evidence.
- `Monitor::with_gpu(device, queue)` owns the compositor's device/queue internally. `WgpuCompositor::render_texture` submits its own work to that queue. Therefore the final surface presentation pass must be implemented inside `concat-render` (or through a deliberately exposed compositor-owned API); do not create a second queue or submit concurrently from the host.
- Keep the GPU Monitor on the render owner. Its clone may prepare `PreviewSources` on worker threads, while `texture_of` and the eventual compositor-owned presentation operation run only on the owner thread. Keep the existing CPU `Context.monitor` as the independent RGBA/Bitmap fallback.
- Destroy the wgpu Surface before releasing the acquired `ANativeWindow`; resize, replacement, and destruction commands must be serialized with presentation and invalidated by generation.
- Resolve the SurfaceView/Compose stacking contract before enabling GPU output: the current host is inserted beneath the Compose Bitmap image, so a visible GPU route needs an explicit, verified switch between GPU surface and Bitmap fallback without hiding editor overlays or controls.
- Handle resize/reconfigure, pause/resume, surface loss, device loss, and one bounded recovery attempt before fallback.

### Phase 2D — User-visible state and fallback

**Status:** In progress — native renderer lifecycle state is exposed in Performance Diagnostics. The Kotlin scheduler submits current-playhead frames through the bounded mailbox; the Bitmap image is hidden only after the owner confirms a successful GPU presentation. SurfaceView stacking and lifecycle recovery still require device validation.

- Expose CPU fallback, GPU initializing, GPU surface/device ready, and GPU initialization/reconfigure fallback states to Kotlin diagnostics. GPU-ready must never be labelled GPU-active before a frame has actually been presented.
- Added a one-slot latest-frame mailbox and a coalesced owner-thread wake-up. `MobileSession.request_gpu_frame` prepares `PreviewSources` on the caller's preview worker and transfers them with session/request/Surface generations; only the Surface owner calls GPU composition and presentation. The Kotlin scheduler now submits current-frame requests through this API; playback look-ahead remains CPU/Bitmap-only so it cannot present a future frame early.
- The existing Kotlin playback and paused/scrub preview paths now submit GPU source requests with monotonically increasing request IDs plus session and Surface generations. The Bitmap path remains active while the first GPU frame is pending or if GPU initialization/presentation fails; after the owner reports a successful presentation, Compose hides the Bitmap layer while keeping editor overlays above the SurfaceView.
- Remaining: verify SurfaceView composition on device, tighten invalidation at session/revision boundaries, and validate recovery/fallback under real Surface lifecycle changes.
- Add backend/adapter identity, failure category, recovery count, and GPU frame timing when actual presentation telemetry exists.
- Preserve the Bitmap route as the visible fallback; do not add a decorative GPU toggle.

### Phase 2E — Device validation and promotion

- Compare the GPU path with the current RGBA/Bitmap path on Xiaomi Mi 12 and at least one GLES fallback device.
- Measure frame-time percentiles, CPU time, memory, dropped/stale frames, surface recovery, and thermal behavior using the same projects and preview sizes.
- Promote GPU preview to default only when the measurements show a repeatable benefit and lifecycle/fallback behavior is reliable.

**Exit criteria:** a real Android surface presents frames from the existing wgpu compositor; the render owner is unambiguous; all surface/device lifecycle cases recover or fall back; diagnostics report the active path; target-device measurements justify promotion.

## Phase 3 — Adaptive preview quality and thermal-aware export (P1)

**Status:** Planned.

- Adapt preview resolution/quality using measured render duration and current interaction mode.
- Use hysteresis to avoid quality oscillation.
- Keep playback, scrubbing, and paused inspection policies separate.
- Use Android thermal signals to pace export conservatively; do not transplant another app's thresholds or delay values blindly.
- Preserve export progress and cancellation responsiveness while throttling.

**Exit criteria:** better sustained responsiveness under load without unacceptable quality or export regressions.

## Phase 4 — Cache and export hardening (P1/P2)

**Status:** Planned.

- Audit current cache budgets and eviction behavior under large projects and memory pressure.
- Add dependency-aware invalidation only where dependencies are represented reliably in the project model.
- Consider a persistent GPU pipeline cache after the GPU backend/device identity is stable.
- Verify exported tracks, duration, and representative decoded frames.
- Test cancellation, low-storage, malformed media, and decoder fallback paths.

**Exit criteria:** bounded memory behavior and export verification that catches invalid output.

## Phase 5 — Feature completeness and UI integration

**Status:** Ongoing acceptance requirement for every new feature; feature-specific work is not yet scheduled.

- Review engine capabilities that currently lack a discoverable UI entry point.
- For each user-facing capability, implement the relevant tool/panel/button, settings, status, and error states.
- Include accessibility labels and sensible disabled/loading states.
- Verify UI → state/model → engine → result → UI feedback.
- Do not mark a capability complete while it is reachable only through hidden engine code or debug-only calls.

**Exit criteria:** every shipped user-facing engine capability has a complete and testable user workflow.

## Implementation constraints

1. Preserve Lunar's existing Rust reader pool, prefetch scheduling, proxy/scrub-copy support, decoder fallback, and export architecture unless measurements show a specific defect.
2. Do not replace wgpu with another renderer wholesale just because AbsentMotion uses Skia. Borrow design patterns, not an unnecessary second rendering stack.
3. Do not turn on the optional GPU feature without passing the required device/queue and surface integration.
4. Do not copy magic constants such as cache sizes, decoder counts, retry limits, or thermal delays without measuring them on supported devices.
5. Do not claim improved stability or speed without before/after measurements.
6. Preserve project licensing and third-party notices. The architecture review describes patterns and does not import AbsentMotion source code.

## Related documentation

- [AbsentMotion architecture review](ABSENTMOTION-ARCHITECTURE-REVIEW.md)
- [Phase 2 Android GPU integration design](PHASE-2-ANDROID-GPU-DESIGN.md)
- [Project README](../README.md)
