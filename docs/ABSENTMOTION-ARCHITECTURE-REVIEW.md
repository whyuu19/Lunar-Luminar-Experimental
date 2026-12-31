# AbsentMotion Architecture Review for Lunar Luminar

**Status:** Research completed; implementation not started.  
**Scope:** Architecture comparison of [Comett1225/AbsentMotion](https://github.com/Comett1225/AbsentMotion) and the current Android/Rust integration in Lunar Luminar.  
**Target device for profiling:** Xiaomi Mi 12. Findings below are source-code observations, not claims of measured runtime results on that device.

## Executive summary

AbsentMotion's apparent strength is not one magical renderer. Its source shows a reliability-oriented system built around serialized graphics ownership, latest-request-wins preview scheduling, explicit GPU validation and recovery, bounded media/cache work, adaptive preview quality, and export verification.

Lunar already has useful media-engine foundations: reader pooling, byte-budgeted frame caches, prioritized prefetching, proxy/scrub copies, hardware decode with fallback, a cap on MediaCodec reader seats, idle decoder cleanup, and a dedicated cancellable export path.

The largest integration gap found in this review is the **optional GPU monitor path in the Android host**: the feature is not enabled by the current Android crate dependency, and the Android bridge constructs the CPU/RGBA monitor rather than supplying a wgpu device and queue to the GPU monitor. The current bridge exposes RGBA bytes that Kotlin copies into a Bitmap. This finding is specific to that monitor path; it does not mean every GPU-capable component in the project is necessarily inactive.

**Recommendation:** preserve Lunar's Rust media architecture. Adopt AbsentMotion's reliability patterns selectively, and only connect a GPU preview path after Android surface/device ownership, UI lifecycle, and fallback behavior are designed together.

## 1. What AbsentMotion does well

### 1.1 One owner for graphics work

The Android engine uses a dedicated engine thread to serialize graphics-engine operations. Preview requests are coalesced: only the latest pending view is retained, and an atomic guard prevents posting an unbounded number of render tasks. This avoids spending time rendering obsolete timeline states after rapid scrubbing or gestures.

The engine also uses generation/lifecycle tracking when recovering or rebuilding graphics state. Old asynchronous results can be rejected rather than being allowed to overwrite a newer preview.

**Pattern worth adopting:** one clear owner for graphics state, latest-request-wins scheduling, and generation tokens for rejecting stale results.

### 1.2 GPU validation and recovery

AbsentMotion checks GPU backends with a deterministic test image, remembers outcomes by device/build identity, and can avoid a backend that previously failed. Its engine thread also contains recovery/retry behavior and can reattach surfaces after rebuilding the engine.

The separate Vulkan probe is isolated and bounded rather than allowing repeated crashes to loop indefinitely.

**Pattern worth adopting:** validate before relying on a backend, persist a conservative device-specific result, bound retries, and retain a known-good fallback. Do not copy a hardware blacklist or retry constants blindly.

### 1.3 Video-to-GPU handoff

Its media path can send MediaCodec output to an ImageReader PRIVATE surface, obtain HardwareBuffer-backed images, and hand them to the native renderer. Fence/lifetime handling protects buffers while asynchronous GPU work is still using them.

This reduces unnecessary CPU pixel conversion/copying on the preview path, but it introduces strict ownership and resource-lifetime requirements.

**Pattern worth investigating:** a Surface/HardwareBuffer import path for preview, with explicit fences, close/release behavior, and a tested fallback. It is not a drop-in replacement for Lunar's present RGBA interface.

### 1.4 Adaptive preview quality

AbsentMotion adjusts preview resolution/quality using observed render duration and playback/scrub mode. Expensive interactions can temporarily use a cheaper preview; quality can rise again when the renderer has headroom.

**Pattern worth adopting:** measure frame time and adapt preview quality from observed performance, rather than assuming one fixed resolution is ideal for every project and device state.

### 1.5 Bounded caches and dependency-aware invalidation

Its preview cache has memory/disk budgets, LRU-style eviction, asynchronous decode work, playhead prioritization, and epoch/generation checks. It also tracks dependencies so a change can invalidate affected time ranges instead of indiscriminately discarding all cached frames.

**Pattern worth adopting:** explicit byte budgets, stale-result rejection, timeline-aware priorities, and dependency-aware invalidation. Keep cache policy centralized and observable.

### 1.6 Thermal-aware export and output verification

AbsentMotion observes Android thermal state/headroom and changes export pacing under heat. Its export verification checks output tracks/duration and decodes representative frames from the produced file.

**Pattern worth adopting:** use platform thermal signals as input to a conservative export controller, and validate the exported file rather than relying only on a successful encoder return code.

## 2. What Lunar already has

The reviewed Lunar source contains several important foundations that should be preserved:

- A Rust media reader pool and byte-budgeted source/treated-frame caches.
- Prioritized prefetch work for playback and other media consumers.
- Proxy/scrub-copy support in the media path.
- Hardware decoding with software fallback, a bounded MediaCodec reader-seat count, and cleanup of idle decoders.
- A dedicated export path with progress and cancellation.
- A wgpu compositor implementation in the rendering crate.

The goal is not to replace this with a second media engine. Improvements should build on the existing Rust model and keep one clear owner for GPU device/queue and Android surface lifetimes.

## 3. Key integration gap: Android preview GPU monitor

The reviewed source indicates:

1. `concat-host` exposes an optional `gpu` feature, but the Android crate's dependency does not enable it.
2. The Android bridge initializes `concat_host::preview::Monitor::new()`, not the GPU constructor that receives a wgpu device and queue.
3. The monitor's GPU texture access is behind the optional feature.
4. The Android bridge exposes a `Picture` containing RGBA bytes; Kotlin copies those bytes into an Android Bitmap.

This means the optional GPU monitor route is not wired through the current Android host initialization. Enabling a Cargo feature alone would not complete the integration: the Android app must create/manage the device and queue, pass compatible surface/frame ownership into the host, and handle resize, pause/resume, surface loss, context/device loss, and fallback.

### Required design before enabling it

- Define exactly which layer owns the wgpu device, queue, and render thread.
- Define the Android surface lifecycle and how it maps to the Rust monitor lifecycle.
- Prevent concurrent unsynchronized queue/device access.
- Coalesce preview requests so obsolete frames do not accumulate.
- Reject stale async completions with a generation token.
- Keep the current RGBA/Bitmap route as a fallback until GPU preview passes device tests.
- Add GPU initialization diagnostics and a bounded recovery/fallback policy.

## 4. Recommended implementation order

### P0 — Correctness and preview scheduling

1. Add latest-request-wins preview scheduling at the Android-to-engine boundary. A single-thread dispatcher by itself is not proof that queued obsolete requests are coalesced.
2. Add a generation/version token so results from an earlier project state, seek, surface, or engine instance cannot replace a newer frame.
3. Make graphics ownership explicit before connecting the optional GPU monitor.
4. Keep the existing preview route available as a fallback during rollout.

### P1 — GPU preview integration prototype

1. Prototype the Android Surface/Texture path with the existing wgpu renderer.
2. Measure copies, frame time, memory, and stability against the current RGBA/Bitmap route.
3. Only investigate HardwareBuffer import once ownership, fences, and image release are correct.
4. Enable the path by default only after repeatable device tests; otherwise keep it opt-in or fall back automatically.

### P2 — Adaptive quality and thermal control

1. Measure preview frame duration and adjust preview scale/quality with hysteresis to avoid rapid oscillation.
2. Treat playback, scrubbing, and paused high-quality inspection as distinct modes.
3. Use Android thermal status/headroom as signals for export pacing or quality choices; do not hard-code AbsentMotion's specific thresholds or delays.
4. Ensure export cancellation and progress remain responsive while throttling.

### P3 — Cache and export hardening

1. Review Lunar cache budgets against actual memory pressure and project complexity.
2. Add dependency-aware invalidation only where the project model can describe dependencies reliably.
3. Consider persistent GPU pipeline cache only after the GPU backend has a stable device identity/version scheme.
4. Add output verification for stream metadata, duration, and representative decoded frames.

## 5. Mandatory feature-to-UI rule

**An engine feature is not complete merely because its backend code exists. Any capability that a user is expected to invoke or control must have a discoverable UI entry point and visible feedback.**

For a feature such as proxy media, the end-to-end delivery must include the relevant pieces:

- A clear UI action to generate, rebuild, select, enable, or disable the proxy, as appropriate to the feature.
- User-facing settings only where a real choice is needed (for example, proxy quality or storage policy).
- Progress, current state, and failure feedback.
- A way to tell whether the editor is using the original media or the proxy.
- Correct behavior when media is missing, generation is cancelled, the project is reopened, or the proxy becomes stale.
- Tests or a manual verification checklist covering UI action → app state → engine operation → visible result.

The exact controls depend on the feature; do not add meaningless buttons just to expose internal implementation details. But do not ship a user-facing capability as hidden engine-only functionality either.

**Definition of done:** the feature can be discovered and operated from the interface, its state is understandable, its engine behavior is verified, and its failure/cancellation paths are handled.

## 6. Device validation plan

Use the Xiaomi Mi 12 as an important target, but do not assume one successful build or one short preview proves stability. Compare the old and new preview paths using repeatable projects:

- Rapid scrubbing and repeated seeking.
- Playback while decoding multiple source clips.
- Projects with overlays, effects, text, and transitions.
- Repeated surface pause/resume and orientation/activity recreation where applicable.
- Long preview sessions while observing memory growth and thermal state.
- Export cancellation, export under thermal pressure, and verification of the finished file.

Track at least preview frame-time percentiles, stale frames discarded, dropped/late frames, peak memory, decoder fallback counts, GPU recovery/fallback counts, export duration, and output-verification failures.

No runtime benchmark or device stress test was performed as part of this source review. Record measured results before claiming an optimization is faster or more stable.

## 7. Licensing and reuse

AbsentMotion identifies its license as Apache-2.0; Lunar Luminar is AGPL-3.0-or-later. This review records architectural ideas and does not copy AbsentMotion source code.

Prefer independent implementations of the patterns described here. Before copying any source code, review compatibility and preserve required license, copyright, NOTICE, and modification notices. Also review the licenses of any additional dependencies.

## 8. Source references

### AbsentMotion

- [EngineThread.kt](https://github.com/Comett1225/AbsentMotion/blob/main/android/src/main/kotlin/app/absentmotion/engine/EngineThread.kt)
- [GpuCheck.kt](https://github.com/Comett1225/AbsentMotion/blob/main/android/src/main/kotlin/app/absentmotion/engine/GpuCheck.kt)
- [NativeEngine.kt](https://github.com/Comett1225/AbsentMotion/blob/main/android/src/main/kotlin/app/absentmotion/engine/NativeEngine.kt)
- [Preview.kt](https://github.com/Comett1225/AbsentMotion/blob/main/shared/kotlin/app/absentmotion/ui/editor/Preview.kt)
- [PreviewCache.kt](https://github.com/Comett1225/AbsentMotion/blob/main/shared/kotlin/app/absentmotion/editor/PreviewCache.kt)
- [PreviewDependencies.kt](https://github.com/Comett1225/AbsentMotion/blob/main/shared/kotlin/app/absentmotion/editor/PreviewDependencies.kt)
- [DecodedFrames.kt](https://github.com/Comett1225/AbsentMotion/blob/main/shared/kotlin/app/absentmotion/media/DecodedFrames.kt)
- [ThermalMonitor.kt](https://github.com/Comett1225/AbsentMotion/blob/main/shared/kotlin/app/absentmotion/export/ThermalMonitor.kt)
- [ExportVerify.kt](https://github.com/Comett1225/AbsentMotion/blob/main/android/src/main/kotlin/app/absentmotion/export/ExportVerify.kt)
- [LICENSE](https://github.com/Comett1225/AbsentMotion/blob/main/LICENSE)

### Lunar Luminar

- [concat-host/Cargo.toml](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/concat-host/Cargo.toml)
- [concat-host preview monitor](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/concat-host/src/preview.rs)
- [capcraft-android/Cargo.toml](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/capcraft-android/Cargo.toml)
- [Android Rust bridge](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/capcraft-android/src/lib.rs)
- [Android engine bridge](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/capcraft-android/android/app/src/main/java/io/github/artcraftandroid/capcraft/engine/Engine.kt)
- [media prefetch scheduler](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/concat-media/src/prefetch.rs)
- [media reader pool](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/concat-media/src/pool.rs)
- [hardware decoder path](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/concat-media/src/hardware.rs)
- [GPU compositor](https://github.com/whyuu19/Lunar-Luminar/blob/main/src/crates/concat-render/src/compositor.rs)

### Android platform references

- [PowerManager thermal status and thermal headroom](https://developer.android.com/reference/android/os/PowerManager)
- [HardwareBuffer](https://developer.android.com/reference/android/hardware/HardwareBuffer)
- [ImageReader](https://developer.android.com/reference/android/media/ImageReader)
- [MediaCodec](https://developer.android.com/reference/android/media/MediaCodec)
