# Phase 2 — Android GPU Preview Integration Design

**Status:** Phase 2A architecture contract and Phase 2B Android Surface bridge implemented on `work/no-ci`. Phase 2C now creates an Android Surface-compatible wgpu adapter/device on the dedicated owner thread, configures/reconfigures the Surface, and constructs a GPU Monitor; the compositor-owned presentation blit API is also available. Preview-frame scheduling, UI surface visibility, diagnostics, and device validation remain pending. GPU preview is not active.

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

## 4. wgpu 30 device and presentation contract

The workspace pins `wgpu = 30` and uses its current unsafe raw-handle surface API. The Android native-window bridge must use the `RawHandle` target, with an `AndroidNdkWindowHandle` wrapping a non-null `ANativeWindow` pointer and no Android display handle. The native window is an acquired reference owned by the render thread. The wgpu Surface must be dropped before that reference is released; wgpu's raw-handle contract requires the underlying window to outlive the Surface.

The required initialization sequence is:

1. Receive a `Created` command on the dedicated owner thread and retain the acquired native-window reference.
2. Create an Instance for the backend attempt and a Surface from the Android NDK raw window handle.
3. Query `SurfaceCapabilities`; choose a reported format, present mode, and alpha mode, and configure only after non-zero dimensions are known.
4. Request an adapter with `compatible_surface: Some(&surface)`, then request only the features and limits needed by the compositor.
5. Build `Monitor::with_gpu(device, queue)` on this same owner thread.
6. On resize, re-query capabilities if needed and reconfigure on the owner. On destruction or replacement, stop submissions, drop the Surface, then release the native-window reference.

Vulkan and GLES attempts must be explicit and independently recoverable: a Surface belongs to the Instance that created it, so changing backend requires recreating both Instance and Surface. Do not claim that either backend is active until adapter selection and actual presentation succeed on a device.

### Android surface bootstrap

The owner thread now attempts a Vulkan surface first and then a separate GLES instance/surface attempt. Each adapter request names the exact Surface as compatible_surface; no headless adapter is accepted. The adapter's reported limits are used to request the device, and Surface::get_default_config selects a supported format, present mode, alpha mode and color space. The resulting GPU Monitor owns the Device/Queue. Resize is serialized on the owner thread and reconfigures through the Monitor-owned device. If initialization or resize fails, the GPU runtime is dropped while the native window remains correctly owned for the existing Bitmap fallback.

### Compositor queue ownership

`Monitor::with_gpu` gives the existing `WgpuCompositor` ownership of the supplied Device and Queue. Its `render_texture` operation submits to that internal queue. The host must not create another queue or submit to the same queue concurrently. The offscreen-to-surface presentation pass therefore belongs inside `concat-render`/`WgpuCompositor`, or behind a narrow API that retains compositor ownership and serializes both the composite and presentation submissions. The output surface format may differ from the compositor's `Rgba8Unorm` output and must be handled by an explicit presentation pipeline.

The GPU Monitor can be retained by the render owner and cloned for worker-side `frame_sources` preparation: source preparation uses the shared reader pool and plan cache, while `texture_of` and presentation remain owner-thread-only. The existing CPU `Context.monitor` remains the independent RGBA/Bitmap fallback.

### UI composition constraint

The current `SurfaceView` host is inserted below the Compose Bitmap image. That is appropriate only for lifecycle plumbing, not visible GPU output. Before enabling presentation, the editor must explicitly switch the preview region between the GPU surface and Bitmap fallback while preserving editor overlays, gestures, and controls. The SurfaceView/Compose stacking behavior must be verified on Android rather than assumed from source order.

`WgpuCompositor::present_texture` and `Monitor::present_texture` provide the compositor-owned offscreen-to-surface blit. `GpuSurfaceRuntime::present_sources` now performs the owner-side sequence: render decoded sources with `texture_of`, acquire the current SurfaceTexture, blit with the same compositor queue, then present. It is not yet called by a frame scheduler; no GPU frame is visible in the app at this checkpoint.

The optional `concat-host/gpu` feature is enabled only in the implementation slice that supplies a real compatible Surface, Device, Queue, and compositor-owned presentation path. A headless or fake device must not be presented as Android GPU acceleration.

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
4. Owner-side offscreen-to-surface presentation operation and one-slot latest-frame mailbox are implemented. Kotlin playback and paused/scrub scheduler paths now call `MobileSession.request_gpu_frame`; the worker prepares sources and the owner alone composites/presents. Request IDs are monotonic and session/Surface generations travel with each request.
5. Compose keeps the Bitmap fallback visible until the owner reports a successful GPU presentation, then hides only the Bitmap image; Compose editor overlays and input layers remain in the hierarchy above the SurfaceView. A failed or destroyed GPU path returns diagnostics to fallback and the Bitmap route remains available.
6. Diagnostics integration and automatic Bitmap fallback.
7. Xiaomi Mi 12 and GLES fallback comparison before promotion.
