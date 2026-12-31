# Phase 2 — Android GPU Preview Integration Design

**Status:** Phase 2A architecture contract and Phase 2B Android Surface bridge implemented on `work/no-ci`. The bridge owns native-window references on a dedicated lifecycle thread; it does not create a wgpu device or present GPU frames. GPU preview is not yet active.

**Target device:** Xiaomi Mi 12 (Snapdragon 8 Gen 1, Adreno 730).  
**Current production path:** Rust preview monitor → RGBA bytes over UniFFI → Kotlin Bitmap → Compose image.  
**Candidate path:** existing Rust wgpu compositor → Android Surface → GPU presentation.

## 1. Source audit and decision

The repository already contains a substantial wgpu compositor in concat-render. concat-host::preview::Monitor also has a GPU constructor, Monitor::with_gpu(device, queue), and separates source preparation (frame_sources) from GPU composition (texture_of).

The Android bridge does not currently use that route. capcraft-android::init constructs Monitor::new(), its preview API returns a Picture containing RGBA bytes, and Kotlin copies those bytes into a Bitmap. The Android crate does not enable concat-host/gpu.

**Decision: keep wgpu as Lunar's one compositor.** Do not add Skia or another independent rendering stack merely to imitate another editor. Adopt the useful architectural patterns from AbsentMotion—serialized graphics ownership, explicit lifecycle, stale-generation rejection, validation, bounded recovery, and a known-good fallback—using Lunar's existing Rust engine.

Enabling a Cargo feature by itself is explicitly not an implementation: the Android host still needs a valid native window/surface, a compatible wgpu device and queue, and a presentation path.

## 2. Ownership model

One dedicated Android render thread must exclusively own:

- wgpu Instance, Android Surface, Adapter, Device, and Queue;
- surface capabilities, configuration, resize/reconfigure, and present;
- the GPU-backed preview Monitor and all calls that touch its compositor;
- device/surface teardown and recovery.

The ownership rule is stricter than merely using a single-thread coroutine dispatcher. No other thread may submit to the same queue or call the GPU monitor's texture composition method.

Decode and source preparation remain off the render thread:

1. Kotlin's latest-request-wins scheduler submits the current timeline request.
2. Rust prepares PreviewSources through Monitor::frame_sources on a worker.
3. The request carries the current project/timeline/surface generation.
4. The render owner checks that generation before composition.
5. The render owner calls Monitor::texture_of, draws the resulting texture into the acquired surface texture, submits, and presents.
6. A completion from an older generation is discarded; it must never replace a newer preview.

This preserves Phase 1's bounded scheduling and prevents obsolete decode work from turning into obsolete presentation.

## 3. Android surface bridge

The UI host is a dedicated Android `SurfaceView` embedded in the editor's preview region. Compose continues to own the visible RGBA/Bitmap image, editor controls, overlays, and layout; the SurfaceView establishes the native surface lifecycle underneath the existing preview.

Surface lifecycle callbacks are authoritative. Phase 2B now implements the callbacks and native bridge:

- `surfaceCreated`: JNI calls `ANativeWindow_fromSurface`, transfers its acquired reference to the dedicated `lunar-surface-owner` thread, and assigns a monotonically increasing generation. The owner retains the reference.
- `surfaceChanged`: enqueue dimensions with the generation; stale-generation resize events are ignored. Actual wgpu reconfiguration remains Phase 2C.
- `surfaceDestroyed`: enqueue destruction; the owner releases the acquired native-window reference exactly once after earlier commands. The bridge has no wgpu object yet, so wgpu teardown remains Phase 2C.

The JNI bridge must use Android's native-window acquire/release contract. It must not keep a borrowed pointer after the Java surface is destroyed. The native window must be released only after the wgpu surface and all in-flight use are finished.

Do not store a Surface, ANativeWindow, or wgpu surface in a process-global singleton with an ambiguous owner. Project/session state and graphics-surface state have different lifetimes.

## 4. wgpu device and presentation

After the native surface bridge exists:

- Create a wgpu surface from the valid Android native window using the Android target supported by the pinned wgpu version.
- Query surface capabilities; select only a format and present mode actually reported by the surface.
- Request an adapter compatible with that surface. Prefer the device's hardware Vulkan path when available, but retain a tested GLES-compatible fallback. Do not assume Adreno driver behavior without runtime validation.
- Request only the features and limits the compositor needs. Do not request optional features speculatively.
- Construct Monitor::with_gpu(device, queue) on the render owner after successful device creation.
- Use the existing compositor's offscreen output as the source for a small presentation pass into the acquired surface texture. The surface format may differ from the compositor's offscreen format; do not assume they are interchangeable.
- Treat timeout/outdated/lost surface errors as lifecycle events to reconfigure or recreate, not as reasons to panic.

The optional concat-host/gpu feature is enabled only in the implementation slice that supplies the real device and queue. A headless or fake device must not be presented as Android GPU acceleration.

## 5. Lifecycle and recovery state machine

Expected states:

- CPU_FALLBACK: current RGBA/Bitmap path is active.
- GPU_INITIALIZING: a valid surface exists and the render owner is creating a compatible device.
- GPU_ACTIVE: composition and presentation are succeeding.
- GPU_RECONFIGURING: size or surface configuration changed.
- GPU_RECOVERING: one bounded recreation attempt is underway.
- GPU_FALLBACK: GPU initialization, presentation, or recovery failed; the CPU path is active.

Every state transition is associated with a generation. Surface destruction, session replacement, and device recreation invalidate outstanding GPU work.

Recovery must be bounded. A failed GPU path must not enter an endless recreate loop, block the editor, or repeatedly allocate devices. After the bounded attempt fails, keep the editor usable through the current RGBA/Bitmap route and expose a diagnostic reason.

## 6. UI and diagnostics contract

GPU selection is initially automatic. A manual switch is not useful until both routes are implemented, observable, and safe to switch between. Do not add a decorative toggle.

Settings → Performance Diagnostics will report, when the runtime integration exists:

- active renderer state (CPU fallback, initializing, GPU active, reconfiguring, recovering, or GPU fallback);
- backend and adapter identity when available;
- initialization/recovery/fallback reason category;
- GPU composition and presentation frame-time percentiles;
- surface/device recovery count and frames discarded due to stale generations.

The user must be able to understand whether GPU preview is active or whether the editor has fallen back. The existing preview remains available if GPU setup fails.

## 7. Explicitly deferred: HardwareBuffer zero-copy

Do not combine the first wgpu Surface prototype with MediaCodec HardwareBuffer import. That path requires separate validation of producer/consumer fences, acquire/release ownership, image lifetime, color format, and synchronization with the render queue. First establish a correct and measurable Surface presentation path using the existing decoded frame source. Zero-copy import can be evaluated later as a separate optimization.

## 8. Promotion criteria

The GPU path is not the default merely because it initializes. Promotion requires repeatable comparison against the current Bitmap path using identical projects, preview dimensions, and interaction sequences on the Xiaomi Mi 12.

Record frame-time p50/p95/max, CPU utilization, memory, stale/dropped frames, surface recreation behavior, GPU recovery/fallback, and thermal state. Include a GLES fallback device in validation. If the GPU path does not produce a repeatable benefit or has lifecycle regressions, retain automatic CPU fallback.

No benchmark, wgpu presentation, or device validation is claimed by the Phase 2B checkpoint. The Surface host currently exists to validate ownership/lifecycle wiring in the next runtime integration phase.

## 9. Implementation order

1. Android SurfaceView host and native-window JNI ownership bridge.
2. Dedicated render-owner thread and surface-generation protocol.
3. wgpu surface/device creation and Monitor::with_gpu wiring.
4. Offscreen-to-surface presentation pass and lifecycle recovery.
5. Diagnostics integration and automatic Bitmap fallback.
6. Xiaomi Mi 12 and GLES fallback comparison before promotion.
