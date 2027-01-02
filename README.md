# Lunar Luminar Experimental

**Product direction:** Lunar Luminar is being developed as an independent Android-first 2D video editor. It will own its product identity, UI/UX, application architecture, project model, and roadmap while selectively retaining or replacing reusable open-source components under their applicable licenses.

**Current provenance:** the repository began as a modified CapCraft Android source snapshot. It is therefore currently a fork/derivative at source level—not yet a cleanly separated independent implementation. The independent-product direction is an approved target, and the migration is ongoing; do not describe it as completed until the source, build identity, automation, and dependency boundaries have actually been migrated. See [Product identity and source provenance](docs/PRODUCT-IDENTITY-AND-PROVENANCE.md) and [UPSTREAM.md](UPSTREAM.md).

Lunar may study broad architectural principles from [AbsentMotion](https://github.com/Comett1225/AbsentMotion), but must not copy its implementation, product identity, assets, or private details. CapCut is a workflow inspiration only—not Lunar's upstream, source base, or product identity.

> **Product boundary:** Lunar is a 2D video editor. It is not a 3D animation, 3D scene, or 3D compositing application. No 3D editor, 3D camera, mesh, lighting, or 3D scene pipeline is in scope.

---

## 1. Product and engineering decisions

| Area | Decision |
|---|---|
| Product direction | Independent Android 2D video editor; familiar mobile editing workflow without adopting another product's identity |
| Architectural reference | AbsentMotion's broad engineering principles |
| Application platform | Android-first |
| Application/UI language | Kotlin |
| Engine implementation | Existing source includes Rust engine crates and Kotlin Android integration; architecture migration remains in progress |
| Graphics foundation | Custom rendering abstraction |
| Editing dimension | 2D |
| Project authority | One canonical project model |
| Time representation | Integer frame positions with rational frame rate |
| Preview/export | Shared project evaluation, separate execution and quality policies |
| Testing strategy | Avoid routine builds/tests during Phases 0–10; narrowly scoped verification may run when explicitly authorized to unblock a phase. Full final testing/stabilization remains Phase 11 |

### 1.1 What “custom rendering abstraction” means

The rendering abstraction is a Lunar-owned interface between compositing/effect logic and the underlying graphics backend. It does **not** mean that every low-level graphics primitive must be implemented from scratch.

A backend may be selected or replaced behind the abstraction after capability, device compatibility, maintenance, and performance evaluation. Engine modules must not depend directly on backend-specific types unless they are inside the backend adapter.

### 1.2 Product principles

1. Preserve Lunar's existing UI/UX and its recognizable editor workflow.
2. Keep UI presentation separate from project-domain rules and rendering implementation.
3. Use one canonical project representation; UI widgets and native objects are not independent sources of project truth.
4. Keep media probing, decoding, rendering, and encoding as distinct responsibilities.
5. Keep expensive work asynchronous, bounded, cancellable, and observable.
6. Preview responsiveness and export quality are separate policies.
7. Every user-controllable engine capability must have a visible UI entry point, controls, settings where relevant, and status/feedback.
8. Build an independently designed engine. Learn from architectural patterns, not proprietary implementation details.
9. Avoid adding features merely because the reference application has them; features must fit Lunar's 2D video-editing product direction.

---

## 2. Scope

### In scope

- Video, audio, image, text, overlay, and graphic media on a 2D timeline.
- Multi-track editing, clip selection, move, trim, split, delete, and track ordering.
- Transform properties such as position, scale, rotation, anchor, and opacity.
- 2D keyframes, interpolation, easing, and animated properties.
- Layer compositing, blend modes, masks/clipping where supported by the selected backend.
- Filters, effects, transitions, and effect parameter animation.
- Media metadata, thumbnails, waveform data, proxies, decoder management, and caches.
- Real-time preview, playback scheduling, export configuration, encoding, progress, and cancellation.
- Project persistence, autosave, recovery, undo/redo, and asset references.
- Runtime diagnostics and resource budgeting.

### Explicitly out of scope

- 3D scene editing, 3D models/meshes, 3D cameras, 3D lighting, and 3D animation pipelines.
- Replicating proprietary CapCut or AbsentMotion source code, assets, branding, or private implementation details.
- Hidden engine-only features that have no user-facing controls or feedback.
- Treating preview output as a substitute for the final export pipeline.

---

## 3. High-level architecture

The system is divided into four cooperating layers.

```text
┌──────────────────────────────────────────────────────────┐
│                    Application Layer                     │
│ Screens · Timeline UI · Preview UI · Inspector · Dialogs │
└──────────────────────────────┬───────────────────────────┘
                               │ commands / state / events
┌──────────────────────────────▼───────────────────────────┐
│                  Application Coordination                │
│ Editor Session · Command Bus · Undo/Redo · UI State      │
└──────────────────────────────┬───────────────────────────┘
                               │ domain contracts
┌──────────────────────────────▼───────────────────────────┐
│                       Core Engine                        │
│ Project · Timeline · Media · Animation · Compositing     │
│ Effects · Preview · Export · Storage · Runtime           │
└──────────────────────────────┬───────────────────────────┘
                               │ platform adapters / FFI
┌──────────────────────────────▼───────────────────────────┐
│                 Platform / Native Adapters                │
│ Android Media APIs · Files · Codec · GPU · Rust / FFI      │
└──────────────────────────────────────────────────────────┘
```

### 3.1 Responsibility boundaries

- **Application/UI:** renders state, collects user input, and presents progress/errors. It does not own timeline truth or perform media decoding.
- **Coordination:** translates user actions into commands, sequences asynchronous work, updates session state, and publishes events.
- **Core engine:** owns project semantics, time evaluation, media orchestration, 2D composition, preview/export orchestration, and storage contracts.
- **Platform/native adapters:** implement OS-specific media, file, codec, GPU, and native execution details behind stable interfaces.

### 3.2 Kotlin / native-engine boundary

The current repository contains Rust engine crates with Kotlin Android integration and native/FFI boundaries. Older Kotlin/C++ wording is stale and must not be treated as an accurate description of the current implementation. The long-term native boundary is implementation-neutral: retain or replace a backend only when its responsibilities, license, maintenance, Android compatibility, and performance justify that choice.

The boundary must be explicit:

- Use versioned, narrow interfaces rather than exposing native implementation objects to UI code.
- Pass stable identifiers and immutable request/result data across the boundary.
- Define ownership and lifetime rules for native handles and buffers.
- Avoid blocking the Android main thread on native work.
- Convert native failures into structured engine errors that Kotlin can report to the UI.
- Make cancellation, shutdown, and resource release explicit.
- Keep backend-specific types behind adapters; do not select a language or backend merely for branding.

---

## 4. Core domain model and data flow

### 4.1 Canonical project model

The project model is the single source of truth. It should describe:

- Project identity, schema version, dimensions, pixel aspect, and frame rate.
- Ordered tracks and their types.
- Clips, source asset references, source in/out ranges, timeline placement, and enable/lock state.
- 2D transform and visual/audio properties.
- Keyframe tracks and interpolation metadata.
- Effect/transition instances and serializable parameters.
- Audio routing and clip-level audio properties.
- Asset references and generated derivative metadata.

The model must be serializable and independent of Android Views, Compose widgets, native pointers, decoder instances, GPU resources, and cache entries.

### 4.2 Timebase

- Store timeline positions and durations as integer frame/tick values, not floating-point seconds.
- Represent frame rate as a rational numerator/denominator (for example, 30000/1001), not an imprecise decimal.
- Define conversion and rounding rules centrally.
- Keep source-media timestamps distinct from timeline frame positions.
- Make trim, split, snapping, and export frame-accurate.
- Define behavior for variable-frame-rate sources during probing and decoding; do not silently assume every source is constant-frame-rate.

### 4.3 Evaluation flow

```text
User Action
   ↓
UI Command
   ↓
Command / Session Coordinator
   ↓
Canonical Project Mutation
   ↓
Timeline Evaluation at requested frame
   ↓
Animation + Effect Parameter Evaluation
   ↓
Media Frame / Audio Data Resolution
   ↓
2D Layer Composition
   ↓
Preview Surface OR Export Frame Sink
```

The timeline evaluates *what should exist at a requested time*. It does not decode media or draw directly. Animation evaluates property values at that time. Media supplies decoded data. Compositing combines evaluated 2D layers. Preview and export consume the evaluated result through different execution policies.

---

## 5. Engine modules and technical contracts

### 5.1 Project Core

**Responsibilities**
- Canonical project schema and stable identifiers.
- Project creation, loading, validation, and migration.
- Track/clip/asset relationships and referential integrity.
- Immutable snapshots or equivalent safe read models for background operations.

**Contracts**
- Project mutations are explicit commands.
- Invalid references and unsupported schema versions produce structured errors.
- Serialization must not include transient decoder, GPU, thread, or cache state.
- Schema migrations must be deterministic and preserve recoverable user data.

**Deliverables**
- Domain model, validation rules, serializer, schema versioning, and migration interface.

### 5.2 Timeline Engine

**Responsibilities**
- Track ordering and clip placement.
- Insert, move, trim, split, remove, duplicate, and ripple operations where product UX requires them.
- Timeline-to-source time mapping.
- Frame-range queries and active-clip evaluation.
- Snapping and collision/overlap policies.

**Contracts**
- Operates on canonical project data.
- Uses the central integer/rational timebase.
- Returns evaluated clip/layer descriptors; never performs rendering or media decoding.
- All edit operations must define undo/redo behavior.

### 5.3 Media Engine

**Responsibilities**
- Import and asset registration.
- Metadata probing: duration, dimensions, frame rate, rotation, audio streams, and codec/container information.
- Video/audio/image decoding through platform adapters.
- Thumbnail and waveform generation.
- Proxy creation, selection, invalidation, and relinking.
- Decoder queues, bounded buffering, cache policy, and recovery from source errors.

**Contracts**
- Media operations are asynchronous and cancellable.
- Decoder output has explicit timestamp, dimensions/format, and ownership/lifetime.
- Proxy/source mapping preserves timeline and source-time correctness.
- Proxy state and generation/selection controls must be visible in the UI wherever user-configurable.
- Cache limits and queue limits are explicit; unbounded frame accumulation is prohibited.

### 5.4 Animation Engine

**Responsibilities**
- Keyframe storage for supported 2D properties.
- Interpolation (initially linear and eased curves; additional modes only when specified).
- Easing/curve evaluation and property sampling at a timeline time.
- Animated transform, opacity, effect parameters, and other approved properties.

**Contracts**
- Evaluation is deterministic for the same project snapshot and time.
- Animation produces property values; it does not own rendering.
- Interpolation metadata is serializable and schema-versioned.
- UI keyframe controls and curve editors must map to the same canonical animation data.

### 5.5 2D Compositing Engine

**Responsibilities**
- Layer ordering and visibility.
- 2D transform composition: position, scale, rotation, anchor, and opacity.
- Alpha composition and supported blend modes.
- Clip bounds, masks, and clipping where supported.
- Resolve an ordered composition graph for the requested frame.

**Contracts**
- No 3D scene graph or 3D camera pipeline.
- Composition consumes evaluated layer data and resolved media frames.
- Backend-specific drawing commands stay behind the rendering abstraction.
- Composition order is deterministic and consistent between preview and export.

### 5.6 Effects and Transitions Engine

**Responsibilities**
- Effect/transition registry and capability metadata.
- Typed parameter schemas, defaults, ranges, and serialization.
- Effect chaining and deterministic evaluation order.
- Time-dependent parameters through the Animation Engine.
- 2D filters and visual effects appropriate to a mobile video editor.

**Contracts**
- Every effect declares input/output requirements, parameter schema, supported execution paths, and resource expectations.
- Unsupported effects fail visibly or use a documented fallback; they must not silently disappear.
- User-facing effect controls must expose supported parameters and current state.
- Effect implementations must not mutate the canonical project outside explicit commands.

### 5.7 Rendering Abstraction and Backend

**Responsibilities**
- Define backend-neutral surfaces, textures/images, render targets, and composition operations.
- Manage backend resource lifetime and synchronization.
- Translate 2D composition/effect operations to the selected graphics implementation.
- Expose capability checks and graceful fallback paths.

**Contracts**
- Core domain modules must not depend on backend-specific classes.
- Backend selection remains replaceable behind the abstraction.
- GPU resources are not serialized into project files.
- Device/backend loss must produce recoverable engine state where possible.
- Backend choice is an implementation decision to be validated against Android device coverage and performance, not an assumed feature requirement.

### 5.8 Preview Engine

**Responsibilities**
- Real-time playback and seek scheduling.
- Frame request prioritization and stale-request cancellation.
- Preview quality/resolution policy.
- Bounded frame and composition caches.
- Synchronization of video, audio, and timeline position.
- Preview diagnostics and visible playback/error status.

**Contracts**
- Preview must prioritize responsiveness and avoid blocking UI interaction.
- Out-of-date frame requests must not overwrite newer seek results.
- Preview quality may be reduced independently from export quality.
- Cache invalidation must follow project/media/effect changes.
- Playback state, dropped/late frames, and recoverable errors should be observable.

### 5.9 Export Engine

**Responsibilities**
- Export configuration and capability validation.
- Snapshot/freeze of the project state used by an export job.
- Offline frame evaluation and rendering.
- Audio mixing/routing and encoding.
- Container/muxing, progress, cancellation, and finalization.
- Output validation and structured failure reporting.

**Contracts**
- Export must not depend on the preview surface or preview frame cache.
- Export uses the same project semantics/evaluation rules but its own quality and scheduling policy.
- Export jobs must be cancellable and report progress/stage.
- Project edits during export must not corrupt the job's captured snapshot.
- Export settings, progress, cancellation, and result state must be exposed in the UI.

### 5.10 Storage and Recovery

**Responsibilities**
- Project serialization and asset references.
- Atomic save strategy and autosave scheduling.
- Recovery after process termination or interrupted writes.
- Project schema migrations and backup policy.
- Cleanup of generated thumbnails, proxies, and cache data when safe.

**Contracts**
- A partially written save must not replace the last valid project.
- Transient cache data is rebuildable and separate from source assets.
- Missing assets are represented as recoverable project state, not silently discarded.
- Storage operations are asynchronous and report actionable errors.

### 5.11 Runtime Coordinator

**Responsibilities**
- Engine/session lifecycle.
- Thread and task scheduling.
- Memory/resource budgets and back-pressure.
- Cancellation propagation and shutdown ordering.
- Native handle ownership, GPU recovery, and diagnostics.
- Coordination of media, preview, and export workloads.

**Contracts**
- Main-thread work is limited to UI-safe state publication and lightweight coordination.
- Every queue/cache has a documented bound or eviction policy.
- Every long-running task has a cancellation and failure path.
- Resource release is deterministic and safe across Activity/session lifecycle changes.

---

## 6. UI/engine integration requirements

The existing Lunar UI/UX is a product asset and must be preserved while its old engine coupling is replaced.

- UI reads editor/project state through stable presentation models.
- UI sends commands; it does not directly mutate native engine objects.
- ViewModels coordinate presentation state and commands but do not become a second project database.
- Engine events update visible playback, import, proxy, effect, and export status.
- Errors must be translated into actionable user-facing messages.
- Every new user-facing engine feature must include its UI entry point, controls, settings, and status feedback in the same feature phase.
- Existing timeline layout conventions must remain intact unless a deliberate UX revision is approved. In particular, the Main Video row stays above category lanes, with a clear divider; category lanes retain their established compact height.
- Visual preservation must be checked when replacing legacy ViewModel/domain dependencies.

---

## 7. Detailed implementation roadmap

The phases below define implementation order and completion contracts. They do not imply that every phase must be a separate commit. Work may be consolidated into larger commits when that is more efficient.

### Phase 0 — Architecture foundation and legacy decoupling

**Goal:** establish stable boundaries before implementing the new engine.

**Work**
1. Audit the preserved UI and identify all imports/calls tied to removed legacy engine APIs.
2. Define module/package boundaries for app, domain, coordination, media, rendering, and native adapters.
3. Define canonical identifiers, error model, event model, cancellation model, and thread ownership rules.
4. Define implementation-neutral native/FFI boundaries, ownership, and resource-lifetime policy.
5. Define project schema/timebase contracts before timeline implementation.
6. Replace legacy ViewModel dependencies with new interfaces or temporary adapters without changing visible UI behavior.
7. Document architecture decisions and dependency direction.

**Current execution status (2027-01-01)**

The first architecture-contract slice has been added:
- Canonical domain identifiers, project format, immutable project/timeline snapshots, asset descriptors, and a deliberately 2D transform model.
- Rational frame-rate and integer-frame timebase primitives with centralized microsecond conversion.
- Backend-neutral editor/session, command, event, media, preview-frame lease, export-job, and runtime-provider contracts.
- Android/Compose types are intentionally excluded from the domain and engine API contracts.

**Phase 0 integration closeout (2027-01-02):** the earlier active-entrypoint audit is superseded by the Phase 2 implementation closeout below. The configured editor creates one `EditorWorkspaceServices` instance through `CapCraftApplication`; `EditorViewModel` consumes immutable presentation state and application ports; and `LegacyEditorCoordinator` owns and releases the single native `MobileSession`. Compose widgets do not own native sessions or media decoders. The preserved editor layout remains unchanged.

**Completion criteria**
- UI source no longer requires old engine implementation types to define its public state/commands.
- No new module depends inward on Android UI classes.
- Engine contracts and timebase rules are documented.
- UI layout and interaction behavior remain preserved.
- No implementation detail is copied from AbsentMotion.

### Phase 1 — Project Core

**Goal:** create the canonical project model.

**Work**
1. Implement project, track, clip, asset, transform, and property data types.
2. Add stable IDs and schema version.
3. Add project validation and referential-integrity checks.
4. Implement serialization/deserialization and migration hooks.
5. Add command-based mutation and snapshot/read-model strategy.
6. Define undo/redo command representation.

**Current execution status (2027-01-01)**

The first Project Core implementation slice is now in `domain/model`:
- Canonical typed project/track/clip/asset identifiers, rational project format, 2D transform, and JSON-compatible extensible properties.
- A cross-record validator reports duplicate IDs/orders, dangling asset references, incompatible media kinds, source-range violations, and warnings without repairing or deleting data.
- Immutable revision-aware project commands cover project names/properties, tracks, assets, clips, and clip transforms. Snapshot-backed undo/redo restores prior content while revisions continue increasing.
- A deterministic strict JSON document codec supports schema version 1, round-trip serialization/deserialization, and sequential one-version migration hooks.
- Project factory and application repository use cases define create/open/save over an atomic compare-and-swap document-store port.
- `ProjectWorkspace` is the single-owner aggregate for the current snapshot, command dispatch, and undo/redo; engine API commands wrap typed Project Core commands without making the domain depend on the engine API.

Phase 1 is **Complete at source level**. The durable platform store is intentionally left to Phase 9; the Project Core can already create a canonical snapshot, serialize it, decode/reopen it, validate it, and apply reversible commands through its workspace/history contracts. No executable verification was performed; that remains reserved for Phase 11. See `docs/PHASE-1-PROJECT-CORE.md`.

**Completion criteria**
- A project can be created, serialized, reopened, and validated.
- Invalid references are reported without silently deleting data.
- Domain model has no UI/native runtime dependencies.
- Mutations are traceable and reversible where supported.

### Phase 2 — Timeline Engine

**Goal:** make editing operations deterministic and frame-accurate.

**Work**
1. Implement rational frame-rate and integer-frame timebase utilities.
2. Implement track and clip queries.
3. Implement insert, move, trim, split, delete, and duplicate operations.
4. Implement source-time mapping and frame-range evaluation.
5. Implement snapping and overlap policies consistent with UI behavior.
6. Connect timeline UI actions to domain commands and visible state updates.

**Completion criteria**
- Editing operations update the canonical project model.
- Frame/time conversion follows one documented rounding policy.
- Timeline evaluation returns ordered active-layer descriptors.
- Undo/redo works for the supported edit operations.
- Timeline UI does not maintain a competing project state.

**Current execution status (2027-01-01)**

The source-level Timeline Engine core is implemented:
- The central timebase now exposes documented floor, nearest/half-up, and ceiling conversions plus exact frame-duration conversion.
- `domain/timeline` provides ordered track/clip queries, half-open frame-range evaluation, active-layer descriptors, and 1× source-frame/time mapping.
- `TimelineEditor` implements insert, move, start/end trim, split, delete, and duplicate.
- Snapping supports clip boundaries and caller-provided playhead/marker targets with deterministic tie-breaking.
- ALLOW, REJECT, and RIPPLE_FORWARD overlap policies are available.
- Each successful edit dispatches one atomic `ReplaceTrackClips` command through `ProjectWorkspace`, preserving canonical state and the existing undo/redo history.

The UI layout was not changed. This paragraph records the initial 2027-01-01 bridge snapshot and is superseded by the Phase 2 implementation closeout dated 2027-01-02 near the end of this README. The current closeout confirms canonical workspace history, application-owned mutation coordination, and the active UI boundary; it is the authoritative Phase 2 status. See `docs/PHASE-2-TIMELINE-ENGINE.md`.

### Phase 3 — Media Engine

**Goal:** establish reliable media ingestion and bounded decoding.

**Work**
1. Implement asset import and metadata probing.
2. Define decoder interfaces and Android platform adapters.
3. Implement asynchronous video/audio/image decode scheduling.
4. Implement thumbnail and waveform generation.
5. Implement bounded frame queues and cache eviction.
6. Add proxy metadata, generation, selection, and source mapping.
7. Expose import, proxy, and media-processing status in the UI.

**Completion criteria**
- Supported media can be registered and probed.
- Decode requests are asynchronous, cancellable, and bounded.
- Source/proxy mapping preserves timing and asset identity.
- Media errors and proxy states are visible and recoverable.
- No media decoder is owned by a UI widget.

**Current execution status (2027-01-02) — Complete at source level**

- URI imports are copied into the project media store through a temporary file and atomic rename, then probed off the UI thread. The media bin persists duration, kind, dimensions, rational frame-rate metadata, codecs, every audio stream, color range, and HDR/SDR signal. Duplicate source paths resolve to the existing media identity.
- The FFmpeg decoder/probe/audio-sample interfaces are used behind the native session and Android application adapters. Preview, still, filmstrip, and waveform requests run through application coordinators on dedicated worker dispatchers; Compose receives presentation data and bitmaps, never decoder instances.
- The priority scheduler reserves foreground capacity, places playback/filmstrip/poster/waveform/artwork/proxy work in distinct lanes, replaces obsolete queued playback frames when the cursor changes, and limits proxy generation to one worker at a time. The reader pool bounds warm readers; source and treated frame caches use byte-budgeted LRU eviction. Playback prefetch is limited to eight frame instants ahead.
- Waveforms are produced by streaming decoded audio into min/max buckets rather than retaining full audio samples. Project-cached peaks use a 1,000-bucket-per-second source pyramid; the UI requests a bounded number of display buckets.
- Proxy generation is now connected to playback. Large video sources are eligible above Full HD; generated files preserve the source's temporal rate, aspect ratio, and HDR/SDR path, are written to a temporary file, and are adopted into the reader pool only after completion. Requests are keyed by source identity/stat, range, and signal type. Still preview and export continue to read the original source; proxy use is confined to moving/scrubbing reader requests.
- Proxy generation exposes queued, generating, ready, failed, cancelled, disabled, and not-needed states through the native session, application coordinator, ViewModel, and editor menu. Users can enable/disable playback proxies, inspect per-media status and failure details, retry failures, and cancel generation. The preference persists locally.
- Import activity and import failures continue to use the existing editor busy/error feedback. Media decode work remains outside UI widgets.

This is a source-level implementation closeout only. No Gradle build, tests, APK generation, benchmark, device check, or CI was run. Executable verification remains deferred to Phase 11. A blocking FFmpeg decode already in progress cannot be interrupted mid-call; stale UI requests are cancelled/discarded at the coroutine boundary, and proxy writing cooperatively stops between decoded frames. Proxy progress is stage-based rather than a percentage/ETA estimate. See `docs/PHASE-3-MEDIA-ENGINE.md`.

### Phase 4 — Animation Engine

**Goal:** support animated 2D properties.

**Work**
1. Implement keyframe tracks and typed property values.
2. Implement linear interpolation and agreed easing modes.
3. Implement curve sampling and deterministic evaluation.
4. Bind transform, opacity, and approved effect parameters to animation tracks.
5. Connect keyframe creation/editing and curve controls to canonical data.

**Current execution status (2027-01-02) — Complete at source level**

- The canonical model's typed `KeyProperty` set covers scale, X/Y offset, rotation, opacity, volume, and all seven numeric mask properties. Clip keys and effect-parameter key runs persist as normalized clip fractions in the existing serialized project schema; malformed legacy key records remain safely readable through the existing wire-tolerant decoders.
- `KeyEase` stores cubic-Bezier control points and sanitizes non-finite / out-of-range X coordinates. Linear, In, Out, and In-Out presets remain available, and custom X1/Y1/X2/Y2 controls now expose the same four-point easing curve to the editor. Y handles support overshoot.
- The canonical track evaluator remains the single source for interpolation. Native session sampling now returns a typed clip property or a video-effect parameter at a requested timeline microsecond, including the clip's static fallback where no key track is active. Effect sampling resolves a stable package ID while the native session lock is held.
- Typed editor mutations now support adding/updating/removing an individual clip key, clearing a property track, and setting/removing/clearing effect-parameter keys. Effect key mutations resolve their current chain entry from the stable package ID and apply as one native command batch. The active coordinator records the resulting project snapshot in canonical history; gesture IDs group slider/Bezier drags into one user-facing Undo step.
- The Animation panel retains the existing In/Out/Combo/Loop presets and adds a Curves workspace. The clip curve editor covers 2D transform, opacity, volume, and (when present) mask position, size, rotation, roundness, and feather. It supports value editing, add/remove/clear-track actions, easing presets, and custom Bezier handles.
- The Effect Adjust panel samples each knob through the native evaluator, indicates whether a key exists at the playhead, adds/removes/clears its parameter track, draws an editable parameter curve, and exposes preset and custom easing controls. Reset removes that knob's keys before restoring its package default.
- Volume, opacity, and blend-opacity sliders now display the native sampled value and edit the current key when a property is animated; otherwise they keep the existing static-property workflow. This avoids showing a stale base value while the playhead is between keys.
- Multi-property clip-key writes use the project's atomic `Command::Batch` path. This also corrects the previous adapter route that passed a JSON array where `MobileSession.apply` expects one command object.
- All animation remains a 2D property system. No 3D scene, skeletal rig, or 3D transform model was added.

This is a source-level implementation closeout only. No Gradle/Rust build, tests, APK generation, device playback check, or CI was run. Runtime determinism, visual parity, frame pacing, and Undo/Redo behavior still require the final Phase 11 verification. See `docs/PHASE-4-ANIMATION-ENGINE.md`.

**Completion criteria**
- Property values can be sampled deterministically at any valid timeline time.
- Keyframes serialize and reload correctly.
- UI controls reflect the same values used by engine evaluation.
- Animation remains 2D and does not introduce a 3D scene model.

### Phase 5 — 2D Compositing Engine

**Goal:** compose timeline layers into a deterministic 2D frame.

**Work**
1. Define backend-neutral render surfaces and render commands.
2. Implement layer ordering, visibility, and 2D transforms.
3. Implement alpha and supported blend operations.
4. Add clipping/masking where supported by the backend.
5. Connect decoded media and evaluated properties to composition inputs.
6. Define deterministic composition order for preview and export.

**Current execution status (2027-01-02) — Complete at source level**

- The render boundary is backend-neutral: concat-core Frame is the pixel surface; concat-render FramePlan, PlannedLayer, PlannedTreatment, and Geometry describe one output instant; and concat-render Compositor is the draw contract. UI and project-domain modules do not receive WGPU handles or texture types.
- Timeline::tracks() is the canonical bottom-most-first order. plan_frame() preserves it, skips disabled/audio tracks, resolves the active clip's source time and evaluated transform/opacity/mask, and produces layers in back-to-front order. The main/base lane therefore composites beneath overlays even though it is shown first in the editor's timeline.
- Project flattening carries track visibility, crop, flips, blend, transform, opacity, mask, and effect inputs into the render model. The frame executor adds decoded media, evaluated shader passes, cutout mattes, analytic shape masks, stabilization geometry, and per-frame transition treatment before drawing.
- Geometry handles aspect fit, crop, overscan, non-uniform stretch, scale, offset, and rotation. The compositor clips transformed bounds to the output frame and samples transformed pictures without depending on UI coordinates or Compose state.
- Alpha is composited in premultiplied form in the GPU working surface. Opaque canvases resolve to opaque frames; a canvas with transparency preserves output alpha for alpha-capable consumers. Crop, image mattes, cutout mattes, and analytic masks combine as coverage.
- All 14 engine blend modes are represented in the canonical Blend model and exposed in the Blend panel: Normal, Multiply, Screen, Add, Lighten, Darken, Overlay, Hard Light, Soft Light, Color Burn, Color Dodge, Linear Burn, Difference, and Exclusion. Modes that need the current ground are rendered against a snapshot of the stack beneath them.
- Existing UI entry points cover the compositing controls: Basic/Transform for 2D placement, Blend and Opacity for blend/alpha, Mask for shape/inversion/feather/roundness/placement, and Layer/Arrange for stack ordering. Timeline visibility remains the source for whether a track enters the render plan.
- Android preview calls MobileSession.frame() → Monitor.frame() → PreviewPlan/PreviewSources; export calls render_picture(). Both use plan_frame(), the same populated FramePlan contract, and the same Compositor semantics. Preview and export may use different resolution/quality policies, not different layer rules.
- WgpuCompositor is the production compositor adapter and can use a platform software adapter when hardware GPU execution is unavailable. The CPU compositor remains a test-only reference. The Compositor::render contract was corrected to describe the alpha-preserving path instead of incorrectly stating that every frame is opaque.

This closeout recognizes and integrates the existing compositor implementation rather than creating a parallel renderer. The source audit confirms that all six work items and completion criteria are represented in the active engine-to-Android paths.

**Completion criteria**
- A frame can be composed from ordered 2D layers.
- Composition consumes evaluated data rather than UI state.
- Backend-specific types do not leak into domain modules.
- Preview and export share composition semantics.

This is a source-level implementation closeout only. No Gradle/Rust build, tests, APK generation, benchmark, device playback check, or CI was run. Existing source tests and visual/runtime parity remain for Phase 11. See docs/PHASE-5-2D-COMPOSITING-ENGINE.md.

### Phase 6 — Effects and Transitions

**Goal:** provide a modular 2D effect pipeline.

**Work**
1. Define effect/transition descriptors and registry.
2. Define typed, serializable parameter schemas.
3. Implement effect chaining and evaluation order.
4. Connect animated parameters to Animation Engine.
5. Implement initial product-priority filters/effects/transitions.
6. Add inspector controls, presets where applicable, and effect status/errors.

**Completion criteria**
- Effects can be added, configured, reordered, and removed through UI commands.
- Parameters persist in the project.
- Unsupported capabilities are reported visibly.
- Effects execute in a deterministic order and remain within 2D scope.

### Phase 7 — Preview Engine

**Goal:** provide responsive interactive playback and seeking.

**Work**
1. Implement playback clock and frame scheduling.
2. Coordinate timeline evaluation, media decode, animation, and composition.
3. Add stale-request cancellation and seek prioritization.
4. Add preview-resolution/quality controls.
5. Add bounded preview caches and invalidation.
6. Synchronize audio/video playback and publish diagnostics/status.

**Completion criteria**
- Seeking and playback use the canonical project timebase.
- Old frame requests cannot overwrite newer requests.
- UI remains responsive during preview work.
- Preview quality can be changed independently of export.
- Playback state and recoverable errors are visible.

**Current execution status (2027-01-02) — Complete at source level**

- Playback remains driven by the native audio-device clock. The Android player aligns preview requests with display vsync, maps requests to the rational project FPS timebase, prepares one frame ahead, and accounts for skipped frames rather than accumulating visual delay.
- Scrubbing uses a low-cost motion mode while the playhead is moving, then requests the exact still frame after a 150 ms quiet period. New playhead values cancel older paused/scrub UI requests; cancellation propagates through the preview adapter and cancelled results are not published.
- The player offers persistent 360p, 540p, 720p, and 1080p maximum-short-side preview profiles. These affect preview frame dimensions only; project canvas and export settings remain unchanged.
- The existing native monitor reuses bounded source/treated LRU caches, capped warm readers, priority decode workers, and eight-frame prefetch. Plan/flattened-clip caches are revision/size keyed, and Android memory-pressure callbacks clear native preview caches when running low.
- Render requests, successful frame timings, stale/cancelled requests, failures, skipped playback frames, process-memory PSS, thermal state, and decoder fallback counts feed an in-player Preview diagnostics panel. Recoverable render errors leave the last valid frame visible with Retry; a failed playback/lookahead render pauses transport.
- The preview continues to use the shared Phase 5 compositor and the native audio clock. This phase does not create a second rendering or timing system.

This is a source-level closeout only. No Gradle/Rust build, tests, APK run, benchmark, device playback check, or CI was performed for Phase 7. Kotlin/Rust/UniFFI compatibility, pacing, seek cancellation under device load, output-device recovery, memory pressure, sustained playback, and visual/audio synchronization remain Phase 11 verification items. See [Phase 7 — Preview Engine](docs/PHASE-7-PREVIEW-ENGINE.md).

### Phase 8 — Export Engine

**Goal:** produce final video/audio output independently of preview rendering.

**Work**
1. Define export job snapshot and configuration model.
2. Validate output settings and source/effect capabilities.
3. Implement offline frame evaluation and high-quality rendering.
4. Implement audio mixing and encoding path.
5. Implement video encoding and muxing through suitable Android/native adapters.
6. Add progress stages, cancellation, cleanup, and final result reporting.
7. Add export UI controls and settings.

**Completion criteria**
- Export is independent of preview surface/cache.
- Export operates on a stable project snapshot.
- Progress and cancellation work across pipeline stages.
- Output finalization and failure paths are explicit.
- UI reports success/failure and output details.

**Current execution status (2027-01-02) — Complete at source level**

- Video and GIF export capture an owned export request while the native project session is locked. The worker receives a stable flattened request; it does not read the live editor session during rendering.
- Final video rendering uses the offline export compositor and its own decoders/encoder path. It does not call the interactive preview monitor or depend on the preview surface, preview quality setting, or preview frame cache. Preview and export retain shared project semantics/composition rules.
- The video pipeline is render → audio mix → mux → final rename. Audio mixing now reports sample-based progress and checks cancellation while inputs are opened, filter output is drained, and source decoders are fed. Mux checks cancellation between packet operations and before the trailer; the export host checks once more before publishing the final file.
- GIF export now renders a silent intermediate video through the same immutable offline snapshot, then decodes that completed file into GIF frames. It no longer requests each GIF frame from the preview monitor/cache. Both intermediate and partial GIF files are removed on failure/cancel.
- Settings and paths are validated at the Kotlin and native boundaries. Output filenames reject traversal/separators and unsupported extensions. The existing export sheet controls remain in place for video resolution/FPS/bitrate and GIF size/FPS.
- The Android result screen shows the current pipeline stage and progress, waits for cancellation to finish before closing, supports retry, reports the published filename/size/folder, and shares/opens the result. MediaStore publication now uses a pending-row transaction: incomplete rows are deleted, and the source cache file is deleted only after the gallery item is finalized.
- Single-photo capture remains a deliberately separate still-image operation through the existing still-frame port. This does not change the independence guarantee for full-timeline video and GIF export. `LegacyExportCoordinator` remains the Android adapter during migration; removal of transitional ownership/adapters belongs to Phase 10.

This is a source-level closeout only. No Gradle/Rust build, tests, generated UniFFI verification, APK generation, benchmark, device export, or CI was run. Native callback generation/compatibility, codec availability and output playback, exact audio/video duration parity, GIF frame timing, cancellation under load, MediaStore behavior across Android API levels, and memory/storage failure handling remain Phase 11 verification items. See [Phase 8 — Export Engine](docs/PHASE-8-EXPORT-ENGINE.md).

### Phase 9 — Storage, Autosave, and Recovery Hardening

**Goal:** protect project integrity across normal and abnormal lifecycle events.

**Work**
1. Implement atomic project writes and autosave policy.
2. Implement crash/interruption recovery metadata.
3. Implement schema migration and backup/restore handling.
4. Implement missing-asset relink workflow.
5. Define cleanup policy for generated media and caches.
6. Expose save/recovery state and actionable storage errors.

**Completion criteria**
- Interrupted writes preserve the last valid project.
- Recoverable sessions can be restored.
- Missing assets are not silently discarded.
- Generated data can be rebuilt without damaging source media.

### Phase 10 — Implementation Closure and Integration Freeze

**Goal:** finish all planned implementation and connect the complete product before any test execution begins.

**Work**
1. Complete all remaining feature implementation from Phases 0–9.
2. Finish all UI-to-domain-to-engine-to-visible-feedback paths.
3. Perform source-level architecture review for dependency direction, ownership, cancellation, bounded queues/caches, and error propagation. This is code review only; do not execute tests or builds.
4. Reconcile preview and export so both consume the same project semantics while retaining separate quality/execution policies.
5. Remove obsolete migration adapters and unfinished legacy coupling that are no longer required.
6. Execute the approved full product rebrand: apply the selected Lunar launcher icon and establish the complete visual/product identity across Android launcher assets, app name, splash screen, UI theme, metadata, package/application identifiers where migration-safe, repository references, and documentation.
7. Update technical documentation, phase status, known limitations, and the final test matrix.
8. Freeze a candidate revision for the final verification phase.

**Approved launcher icon direction (user-provided, 2027-01-02; see [Branding Direction](docs/BRANDING-DIRECTION.md)):** use the supplied dark rounded-square icon with the violet/white stylized video mark, play triangle, orbital crescent, and sparkle as the definitive launcher identity reference. Phase 10 must derive Android adaptive-icon foreground/background and required density variants from this approved artwork, preserving legibility and safe-zone padding. Do not substitute a generic icon or redesign the mark without explicit approval.

**Completion criteria**
- Phases 0–9 are implemented and integrated.
- All planned user-facing features have their UI controls, settings, and status feedback.
- No planned core module or critical UI-to-engine workflow remains unimplemented.
- Source-level review and documentation are complete.
- The final test matrix and Android device matrix are prepared.
- The approved launcher artwork is applied consistently to Android adaptive launcher assets and documented product identity.
- App name, splash, UI branding, metadata, and repository/documentation references are reconciled without leaving contradictory legacy branding.
- Any package/application ID migration is explicitly assessed for install/update compatibility and documented before changing it.
- No build, test, APK execution, device test, benchmark, or CI workflow has been run during this phase.

### Phase 11 — Final Testing, CI, and Stabilization

**Goal:** perform the first comprehensive verification cycle only after every implementation phase is complete.

**Entry conditions**
- Phases 0–10 are marked complete.
- The implementation candidate is frozen and documented.
- The user explicitly authorizes the final testing stage.

**Work**
1. Run the Android build and the repository's configured CI workflow manually.
2. Execute unit tests for project schema, serialization, timebase, timeline commands, animation evaluation, and effect parameter handling.
3. Execute integration tests for media import/decode, proxy mapping, compositing, preview scheduling, audio synchronization, export, autosave, and recovery.
4. Execute end-to-end UI-to-engine flows and verify visible progress, settings, cancellation, and error feedback.
5. Perform Android device validation across the supported device/API matrix.
6. Profile runtime performance, frame scheduling, memory use, native resource lifetime, and long-session stability.
7. Fix failures found in this stage, then rerun affected tests and the complete required CI workflow until all required checks are green.
8. Record the exact tested commit, CI run, device/API coverage, results, and remaining limitations.

**Completion criteria**
- Android build and all required CI checks pass with green status.
- Required unit, integration, and end-to-end tests pass.
- Device validation is complete for the declared support matrix.
- No unresolved release-blocking defects remain.
- Performance/resource findings and known limitations are documented.
- The final verification report identifies the exact commit and CI run; no success is claimed without recorded evidence.

---

## 8. Cross-phase quality requirements

These requirements apply to every phase, not only the final optimization phase.

### Correctness
- Canonical project data remains the source of truth.
- Time conversions and edit operations are deterministic.
- Preview and export evaluate the same project semantics.
- Serialization preserves supported project state.

### Performance and resource safety
- Expensive media/render/export work is asynchronous.
- Queues, caches, and buffers have explicit bounds.
- Cancellation propagates to child work.
- No blocking decode/render/export work on the main thread.
- Memory and native resource ownership are explicit.

### Reliability
- Errors are structured, classified, and surfaced to the user where action is needed.
- Missing or unsupported media/effects do not silently corrupt the project.
- Save operations preserve the last valid project.
- Native/backend failures have defined cleanup and recovery behavior.

### UI integration
- User-controlled features have visible controls and status.
- Loading, progress, empty, unsupported, and error states are designed.
- Existing UI/UX is preserved unless a change is explicitly approved.
- UI presentation models do not become a second engine data store.

---

## 9. Mandatory testing deferral policy

This is a binding project workflow rule chosen by the user. The purpose is to conserve time and avoid repeatedly spending effort on intermediate builds while the architecture and features are still under construction.

### Phases 0–10: implementation only

Until every implementation phase is complete:

- Do **not** run Gradle builds, APK builds, unit tests, integration tests, instrumentation tests, device tests, benchmarks, or manual CI.
- Do **not** trigger automated CI on ordinary implementation commits.
- Keep the Android build workflow manual-only (`workflow_dispatch`) during implementation. It must not run from `push` or `pull_request` events.
- Continue implementation and source-level review. It is permitted to define test cases, assertions, test matrices, and verification contracts, but they must not be executed.
- Do not interrupt a phase to fix issues discovered by a test run, because test runs are not permitted during these phases. Fix source issues found during ordinary implementation/review as part of the relevant work.
- Keep documentation honest: code being written or reviewed is not evidence that it compiles, runs, or works on a device.

### Phase 11: the only testing stage

Testing begins only after Phases 0–10 are complete and the user authorizes Phase 11.

- Run the build and test suites, then execute the manually dispatched CI workflow.
- Carry out the full integration, UI-to-engine, device, performance, and reliability checks defined in Phase 11.
- If errors appear, fix them during Phase 11 and repeat the necessary checks.
- The testing stage is complete only when all required CI checks are green and the test/device verification report is recorded.

**Narrow, user-authorized exception currently in effect (2027-01-02):** the user explicitly authorized a manually dispatched Android Build workflow to verify the Kotlin/JVM compiler corrections after Run #22. This focused compile gate is not Phase 11 and does not authorize broad tests, device checks, benchmarks, or unrelated CI. The workflow remains manual-only; report its exact run state and do not treat a running or partially green job as a successful build.

No build/test/CI success may be claimed before the relevant checks have actually run. An automatically triggered workflow during Phases 0–10 is a process violation and must be disabled before continuing implementation.

---

## 10. Current repository status

### Repository provenance and migration status

- The repository originated from a pinned CapCraft Android source snapshot; see `UPSTREAM.md`.
- Lunar has added and modified application/domain/coordination/rendering code, but the source-tree comparison still shows substantial byte-identical upstream content. It must currently be described as a modified fork/derivative, not as fully independent.
- The independent-product direction is now the approved target. Source separation, app identity, import automation, and per-component license/provenance review remain migration work.
- Existing Kotlin UI/application integration and Rust engine crates are present. Do not describe the current engine as a hybrid Kotlin/C++ implementation.

### Current state — 2027-01-02

- **Implementation:** Phases 0–8 are complete at source level. Phase 6 exposes typed package controls and bypass/transition feedback; Phase 7 adds independent preview quality, audio-clock/vsync scheduling, latest-wins seek cancellation, bounded cache/memory trim, recoverable errors, and diagnostics; Phase 8 adds immutable offline export snapshots, independent video/GIF rendering, cancellable audio mixing/mux, staged progress, settings/path validation, transactional MediaStore publishing, and detailed result feedback. Preview and export retain shared project semantics/composition rules while using separate execution and quality paths. Generated UniFFI compatibility, device playback/export, codec and GIF output, save/reopen, native Undo/Redo, audio/video parity, and sustained memory/thermal behavior remain Phase 11 verification; canonical history reconciliation remains separately documented in the Phase 2 mutation/history audit.
- **Historical verification (Run #23; predates Phases 7–8):** [Lunar Luminar Android Build run #23](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53291495205) completed successfully on branch `main`, testing commit [`c1802af`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/c1802af1d72aab5931cf1677609cced76a72597c). It is historical evidence for that commit only and does not verify the later Phase 7/8 source changes or the current branch head.
- **Build result:** workflow conclusion **SUCCESS**; the Android arm64-v8a debug APK build and upload steps both succeeded. All 17 job steps completed successfully.
- **Artifact:** `Lunar-Luminar-debug-arm64`, 65,138,923 bytes (about 62.1 MiB), artifact ID `18464315378`. SHA-256: `6f7db5631513776b1ba75eadf35b76575992ed4d9d25eda0eda16fc61664d6c6`. The artifact expires on 2027-01-16. Download it from the [Run #23 artifacts section](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53291495205).
- **Source correction coverage:** Run #23 successfully verified the post-Run-#22 Kotlin/JVM setter correction and the follow-up Rust API documentation updates on commit `c1802af`.
- **Build/testing policy:** this successful focused manual Android build gate does not replace the broader Phase 11 test stage. Full test suites, device validation, performance testing, and final stabilization remain deferred until Phases 0–10 are complete and the user authorizes Phase 11.

### Phase tracking

| Phase | Name | Status |
|---|---|---|
| 0 | Architecture foundation and legacy decoupling | **Complete at source level** |
| 1 | Project Core | **Complete at source level** |
| 2 | Timeline Engine | **Complete at source level** |
| 3 | Media Engine | **Complete at source level** |
| 4 | Animation Engine | **Complete at source level** |
| 5 | 2D Compositing Engine | **Complete at source level** |
| 6 | Effects and Transitions | **Complete at source level** — typed controls for all eight manifest kinds across clip effects, effect layers, transitions, and audio effects; filter intensity plus typed adjustment/bypass, Volume cleaner settings, transition cut guards, missing-package feedback, and shared preview/export source path documented. Runtime verification is deferred to Phase 11; canonical history ownership/reconciliation remains separately documented in the Phase 2 mutation/history audit.
| 7 | Preview Engine | **Complete at source level** — independent preview quality, native audio-clock/vsync scheduling, latest-wins seek cancellation, bounded cache/prefetch, memory-pressure cleanup, recoverable errors, and in-player diagnostics. Runtime verification is deferred to Phase 11. |
| 8 | Export Engine | **Complete at source level** — immutable native snapshots, independent offline video/GIF rendering, cancellable audio mixing/muxing, staged progress, settings/path validation, transactional MediaStore publishing, and result/retry/cancel UI. Runtime verification is deferred to Phase 11. |
| 9 | Storage and Recovery Hardening | Planned |
| 10 | Implementation Closure and Integration Freeze | Planned |
| 11 | Final Testing, CI, and Stabilization | Deferred until Phases 0–10 are complete and the user authorizes testing |

Update this table and the relevant phase section whenever project scope, architecture, implementation status, or completion criteria change.

For Phase 6 scope, implementation increments, and completion criteria, see [Phase 6 — Effects and Transitions](docs/PHASE-6-EFFECTS-AND-TRANSITIONS.md). For Phase 7 scope and its source-level closeout, see [Phase 7 — Preview Engine](docs/PHASE-7-PREVIEW-ENGINE.md). For Phase 8's independent offline export pipelines and source-level closeout, see [Phase 8 — Export Engine](docs/PHASE-8-EXPORT-ENGINE.md).

---

## 11. Reference and originality

- [AbsentMotion repository](https://github.com/Comett1225/AbsentMotion) — studied as a public architectural reference for engine orchestration, media handling, timeline/project modeling, rendering, preview, and export concerns.
- Lunar's approved destination is an independent product with its own product scope, domain model, interfaces, code, and UI identity. This is a target-state decision, not a claim that the current source tree has already completed the separation.
- The product direction remains a 2D mobile video editor. Architectural inspiration does not imply feature parity with the reference project.


### Phase 0 progress — typed panel mutations

The editor coordinator now also owns typed operations for shape/text/layer creation, moving clips between main and overlay tracks, audio extraction, freezing a clip, and the existing main-track fill batch. The ViewModel dispatches these semantic mutations and retains selection callbacks and save scheduling; legacy session calls remain isolated in the transitional adapter. This is an incremental source migration, not a completed engine replacement.


### Phase 0 progress — legacy helper and query isolation

**Historical migration note — superseded by current source revalidation:** an earlier snapshot described direct `BasicPanel` session access. That panel has since moved its transform query behind `EditorTimelineReadCoordinator` and immutable `ClipTransformPresentation`; `EditorScreen` also uses preview-port methods instead of reading the session for frame rendering. The remaining direct native ownership is in `EditorViewModel` itself. See `docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md` for the current map.


### Phase 0 progress — ViewModel session boundary reduction

**Historical migration note — not current source status:** this earlier note claimed `EditorViewModel` no longer imported or borrowed `MobileSession` and that the generic path had moved behind `EditorCoordinator`. A fresh fetch of the configured branch contradicts that claim: the active `EditorViewModel.kt` still imports and owns `MobileSession`. The claim is explicitly withdrawn; do not use it as a Phase 0 or Phase 2 completion signal.


### Phase 0 progress — media analysis and long-running feature isolation

The photo auto-adjust histogram algorithm now lives in the application media layer and is invoked through ThumbnailCoordinator; both Smart Lighting and Video Quality Auto Adjust/Enhance use the shared media boundary. EditorViewModel no longer imports the old still-frame decoder, bitmap conversion helper, or a UI-panel algorithm.

The Video Quality panel no longer accesses vm.session for metadata, slow-motion interpolation, or flicker removal. Metadata reads use the editor coordinator; processing starts through semantic editor feature methods with UI-neutral progress/completion/failure callbacks. The legacy coordinator adapts the existing native SpeechListener and updates its timeline presentation before notifying the ViewModel. Panel controls and progress behavior remain in place.


### Phase 0 progress — transitional panel compatibility facade

**Historical migration note — superseded by the current configured-branch source revalidation (2027-01-01):** this paragraph described a different source snapshot in which `EditorViewModel.session` was a compatibility facade. The current `ui/editor/EditorViewModel.kt` again imports and stores `MobileSession?` and `TimelineView?`, opens the session itself, and keeps a `MobileSession.() -> TimelineView` edit helper. Do not use the old facade description as the current implementation state.

The temporary `LegacyEditorOperations` facade has stable object identity for Compose effect keys and is only made available while the coordinator owns an active legacy session.


### Phase 0 progress — caption count query isolation

Caption count is now exposed as a read-only `EditorCoordinator` query and consumed by the ViewModel. Legacy panel code no longer needs the operation facade just to count existing captions.


Panel metadata read migration continues: Auto Captions, Body Effects, Isolate Voice, and Motion Blur now read timeline extras through `EditorViewModel.readTimelineExtra`; Auto Captions uses the dedicated `captionCount()` query. No panel layout or user-facing control changed.


The remaining feature-state metadata reads in Other Panels and Stabilize now use `readTimelineExtra`, and Speech reads the current caption count through the dedicated coordinator query. Legacy facade use is now limited to actual legacy operations and a small number of legacy data queries such as collage/font information.


### Phase 0 progress — overlay geometry presentation migration

Mask, Custom Cutout, and Chroma/Remove Background retain their existing overlay-geometry presentation/query paths. BasicPanel has since been given a dedicated `EditorTimelineReadCoordinator` query returning immutable `ClipTransformPresentation`; its former direct `ClipBox` and engine-dispatcher access has been removed. See the latest active-entrypoint audit for exact current coverage.


BackgroundPanel now reads either a selected clip background or the project background through a coordinator query, removing another UI access to the compatibility facade. Existing background controls and edit commands are unchanged.


Collage now exposes a lightweight `CollagePresentation` query, and layout selection uses a typed coordinator mutation. Canvas ratio changes can explicitly preserve and reapply the selected collage layout within the legacy adapter; the Dock and Collage panels no longer need the transitional session facade for these actions.


The Text panel now loads project font metadata through `EditorCoordinator.readProjectFonts()` and `ProjectFontPresentation`; it no longer accesses the transitional facade for font listing. Android Typeface creation remains in the UI/platform layer, as it should.


Picker tile source frames now flow through `PreviewCoordinator.renderMediaFrame`; the legacy preview adapter owns the session call, worker dispatcher, and Bitmap conversion. `Pickers.kt` no longer borrows the session or converts the native frame itself.


Auto Reframe and Stabilize now start through semantic `EditorCoordinator` operations with `EditorProcessingCallbacks`. Their legacy adapter owns session access, command serialization, canvas resizing for Auto Reframe, and native listener conversion. The panels retain their existing shape/level selectors, progress indicators, stop controls, completion messages, and save behavior, but no longer borrow the legacy session directly.


Tracking and Camera Tracking are now coordinator-backed asynchronous editor operations. The legacy adapter owns `TrackListener` conversion, native session calls, and the global cancellation hook. The panels use `EditorProcessingCallbacks`, retain the original target coordinates, zoom, progress, cancellation controls, and completion messages, and no longer borrow the legacy session.


### Phase 0 progress — common panel action entry points

Delete, layer restacking, clip/project background changes, and loudness matching now enter the ViewModel through named semantic methods. The panel composables no longer pass generic legacy-operation lambdas for these actions. The methods still execute through the restricted transitional operation facade and LegacyEditorCoordinator; this is an incremental UI-boundary cleanup, not a claim that these operations have moved to the replacement engine. Existing panel layout and behavior are intentionally preserved.

### Phase 0 progress — typed common panel mutations

Delete clips, restack layers, set clip/project backgrounds, and toggle loudness matching now use explicit EditorMutation variants. The ViewModel dispatches these through EditorCoordinator; LegacyEditorCoordinator performs the temporary legacy API translation on the serialized command dispatcher. The panel-facing named methods and existing selection cleanup/save flow remain intact. These five operations no longer use the generic edit-lambda compatibility bridge.


### Phase 0 progress — typed transform, graph, transition and animation operations

Basic Transform now dispatches typed clip-property and keyframe updates. Graph easing uses typed keyframe updates, and transition application uses one typed multi-clip property mutation. Animation preset selection is now one composite application mutation covering key cleanup, generated keyframes, optional word-effect state, and animation metadata in a single serialized legacy-adapter batch. These paths no longer depend on the generic panel edit lambda or raw JSON command bridge; the existing controls and panel layout remain unchanged.

### Phase 0 progress — speed and caption bulk mutations

Clip speed and speed-curve presets now use typed EditorMutation variants, preserving the original legacy operation semantics and gesture grouping. Applying a caption style across multiple captions now uses the existing typed multi-clip property batch contract, with each caption's own text content retained. These editor-panel paths no longer construct raw command envelopes in Compose.

### Phase 0 progress — asynchronous feature and bulk-panel migration

The editor coordinator now owns the active paths for background removal, speech generation, auto captions/lyrics, body effects, voice isolation, motion blur, and enhancement. The associated panels consume UI-neutral progress/completion/failure callbacks and request cancellation through the ViewModel/coordinator. Beats panel session guarding now reads coordinator state. Manual caption entry and transcript range cutting use typed mutations. The remaining known legacy UI paths are Enter Captions voiceover generation, Transcript recognition and pause removal, Custom Cutout stroke/background processing, and Video Quality's combined raw command batch. The transitional panel facade/raw command bridge remains until these and the remaining preview/editor wiring are resolved.

### Phase 0 progress — typed panel and timeline interaction closure

The remaining direct panel operations were migrated: voiceover captions, transcript recognition/pause removal, smart-stroke reading, cutout strokes, Video Quality settings, clip split/duplicate/delete, trim, main-track reorder, clip move, keyframe toggle, and preview transform updates. These use typed mutations or semantic coordinator operations. The existing panel layout, preview interaction, and save/selection paths were preserved.

The unused `LegacyEditorOperations` facade was deleted, along with the ViewModel's `session`, `edit`, and `command` compatibility APIs and the raw coordinator command bridge. The collage layout algorithm moved from the UI panel file into `application/legacy/LegacyCollageLayout.kt`. Timeline and overlay presentation data types moved into `application/editor/presentation`; clock/duration formatting remains in UI.

**Historical scan — superseded by direct source inspection on 2027-01-01:** the earlier 39-panel scan is not a current guarantee. The configured source still has `vm.command(...)` calls in `PanelHost`, while some generic `vm.edit {}` call sites have since been replaced with named ViewModel actions. The current state is recorded in the active-entrypoint audit and latest Phase 2 progress notes.


### Phase 0 progress — diagnostics application boundary

Performance Diagnostics now reads an application-owned `PerformanceDiagnosticsPort` and immutable presentation model. Core decoder fallback counters and engine performance snapshot/report APIs are contained in `LegacyPerformanceDiagnosticsAdapter`; the Compose screen only renders metrics, requests refresh, and copies the preformatted report. The screen no longer imports core/engine diagnostics types directly.


The Dock's remaining Lasting Text and Auto Split actions now use explicit `SetLastingText` and `AutoSplitText` mutations. The compatibility edit/command bridge is not reintroduced.


### Phase 0 progress — Dock read-side presentation migration

Dock and Tool Search now consume application-owned `TimelineClipPresentation` and `TimelineLaneKind` instead of importing `ClipView` and `RowKind`. Clip actions are invoked through ID-based ViewModel methods; the legacy lookup is contained inside the ViewModel. The existing Dock composition, tool ordering, and selected-clip behavior are preserved. The broader ViewModel and other panels still expose legacy read-side data and remain Phase 0 work.


Arrange Layers now dispatches `ArrangeClip` through the typed mutation boundary; the stale `vm.edit { arrange(...) }` call was removed.


### Phase 0 progress — remaining lane panels on application presentation

Arrange Layers, Effect Layer, Layer Panel, and Transition now consume `TimelineClipPresentation` / `TimelineLaneKind` and application timeline presentation queries rather than UI-facing `ClipView` / `RowKind` for their lane/clip selection paths. Added `SetLayerReach` as the typed mutation for Effect Layer's scope selector. The ViewModel still contains legacy read access for remaining panels and needs a broader read-model extraction.


### Phase 0 progress — speech catalog and model download boundary

Caption/voice model catalogs, available voice metadata, and speech model downloads now flow through `EditorCoordinator`. The app contract exposes immutable `SpeechModelPresentation` / `VoicePresentation` values and progress callbacks; `LegacyEditorCoordinator` contains the previous core model/voice/download calls. Auto Captions, Enter Captions, Speech, and Transcript panels no longer call speech catalog/download APIs or depend on legacy `SpeechListener`/`TimelineView` callbacks.


### Phase 0 progress — beat detection and stabilization cancellation

Beat detection and stabilization cancellation now cross the application coordinator. `LegacyEditorCoordinator` resolves the selected media internally, runs native beat detection and returns seconds as application values; the Beats panel now consumes `TimelineClipPresentation` and no longer imports core clip/detection APIs or engine dispatchers. Stabilize cancellation is a ViewModel/coordinator operation instead of a direct native global call from the panel.


### Phase 0 progress — project media import boundary

The editor coordinator now owns URI-to-project media imports and `.cube` look staging/import. ViewModel no longer imports the engine `Media` helper for Collage, AutoCut, main-track import, audio/overlay add, look import, font import, clip replace, background image, or sticker import. The legacy adapter owns the project path, application context, content resolver access, safe-name handling, and engine file import. The UI-facing calls now pass a `Uri` through the coordinator and receive a project-owned path.


### Phase 0 progress — clip metadata read boundary

Clip JSON reads used by ViewModel helpers now go through `EditorCoordinator.readClipJson`; the legacy timeline lookup is contained in `LegacyEditorCoordinator`. This removes another direct ViewModel dependency on `ClipView.json` while preserving the existing metadata payload.


### Phase 0 progress — audio and animation panel read models

Audio Effects and Animation panels now use `TimelineClipPresentation` for selected-clip metadata, and animation loop classification uses `TimelineLaneKind` through the application timeline presentation. This removes another set of UI reads against legacy `ClipView` / `RowKind`; edit payloads continue through existing typed mutations and the coordinator metadata port.


### Phase 0 progress — background panel read model

BackgroundPanel now resolves its target clip and main lane from `TimelinePresentation` / `TimelineClipPresentation` and keys its background refresh to the presentation revision. This removes its remaining direct `TimelineView`, `ClipView`, and `RowKind` reads. Phase 0 remains in progress because EditorViewModel still owns legacy timeline mutation results and exposes several compatibility helpers; these require further boundary extraction before closure.


### Phase 0 progress — speed and blend panel presentation

The remaining selected-clip panels in `PanelHost` now use `selectedClipPresentation`; clip metadata reads use the coordinator-backed `clipJson` accessor rather than reading a JSON field from a legacy clip object. `SpeedCurveEditor` now accepts `TimelineClipPresentation`. This narrows the UI-facing legacy clip surface further, while ViewModel's own legacy timeline state and compatibility operations remain open work.


### Phase 0 progress — ID-based clip commands

EditorViewModel clip-edit commands now accept clip IDs instead of `ClipView` objects. Cleaner, lane movement, audio extraction/recovery, linkage, freeze, mirror, rotate, replace, and reverse operations dispatch through typed mutations using IDs. Beat-time presentation reads use `TimelineClipPresentation`; the Dock uses presentation clip IDs and the presentation playhead lookup. The remaining legacy `ClipView` use is limited to ViewModel-owned playhead/photo metadata helpers pending a richer read model. Phase 0 remains in progress.


### Phase 0 follow-up — Dock presentation guard

The Dock's collage entry condition now checks `timelinePresentation` instead of the legacy timeline view. UI-facing Dock and panel consumers in this batch no longer require `EditorViewModel.timeline` for their timeline-presence or dimensions checks.


### Phase 0 progress — richer timeline clip presentation

Extended `TimelineClipPresentation` with source media width and height, populated by the transitional adapter. `EditorViewModel` now uses presentation data for main-track clip lookup, playback duration bounds, beat-cache revision checks, original-size calculation, and the main-track presence guard. Its direct `ClipView` and `RowKind` imports and the legacy-typed `mainClipAtPlayhead()` return value have been removed. Existing callers continue to receive the same clip identity and metadata needed by their actions.

This was an intermediate checkpoint. It is superseded by the final Phase 0 closure recorded at the end of this README and in `docs/PHASE-0-ARCHITECTURE-FOUNDATION.md`.

### Phase 0 final closure — 2027-01-01

Phase 0 is **Complete** at the architecture-foundation and legacy-decoupling level.

- `ui/` was source-scanned across all 57 Kotlin files. No file directly imports or references `capcraft.core` or `capcraft.engine`.
- **Historical migration note — not current source status:** an earlier source pass recorded `EditorViewModel` as using `TimelinePresentation`. A fresh fetch of the configured branch contradicts that statement: the active `EditorViewModel` currently stores `TimelineView?` and performs native-session operations. Treat the latest Phase 2 active-entrypoint revalidation below as authoritative.
- UI reads for timeline clips/lanes, package metadata, font metadata, preview frames, and imported project-media markers are represented by application-owned presentation/port contracts.
- `LunarLuminarApplication` is the composition root for editor workspace services. Concrete `LegacyEditorCoordinator` selection is not performed in UI code.
- `LegacyEditorCoordinator.release()` owns session save, playback clearing, native session destruction, and reset. The owned export port is cancelled on editor close and release. `ExportScreen` also cancels an active export on Back; `PreviewRequestGate` invalidates stale frame requests when session/revision/size/playback state changes and when the screen composition is disposed.
- Legacy adapters still call the previous implementation by design. Their continued presence is not a UI dependency; replacing them is work for the upcoming engine/application implementation phases.

**Scope guard:** Phase 0 completion does not mean the new engine is already implemented, nor does it certify compilation, test success, APK behavior, device performance, or CI status. No build, test, APK run, benchmark, or CI was executed. All executable verification remains reserved for Phase 11.

### Phase 1 progress — canonical Project Core foundation

Added `ProjectSnapshot` with typed stable IDs, project format, tracks, clips, media assets, 2D transforms, and extensible JSON-compatible properties. `ProjectValidator` performs cross-record integrity checks and preserves invalid source documents for explicit reporting. `ProjectCommandProcessor` applies immutable, revision-aware commands and returns history entries; `ProjectHistory` provides snapshot-backed undo/redo without moving revision numbers backwards.

`ProjectDocumentCodec` provides deterministic JSON output, strict parsing, schema version checks, and sequential migration hooks. `ProjectFactory` creates a blank project with a stable main-video track. `ProjectRepository` defines create/open/save use cases over an atomic compare-and-swap document-store port. `ProjectWorkspace` owns one active snapshot and serializes command/history transitions, while `ProjectEditorCommand` bridges the domain command into the engine session contract. A durable platform store is not implemented in this phase; filesystem safety, recovery, and crash consistency belong to Phase 9.

Phase 1 is **Complete at source level**. The domain source imports only its own domain/time contracts and JDK types; it has no Android, Compose, native engine, or coroutine runtime dependency. The application repository and engine-session command handoff contracts are documented. Durable storage remains Phase 9, and executable verification remains Phase 11. No build, test, APK execution, benchmark, or CI was run.

### Phase 2 progress — isolated canonical timeline preflight

Timeline edit preflight now uses a disposable `ProjectWorkspace` snapshot instead of advancing the retained session mirror before the legacy backend accepts a mutation. This closes a consistency gap when a legacy/native mutation is rejected. It does **not** yet move physical timeline mutation or UI undo/redo ownership out of the legacy session; canonical history is still reset during legacy snapshot reconciliation. UI layout remains unchanged. Phase 2 stays open until canonical mutation and history ownership are transferred. No build, test, APK run, benchmark, or CI was executed.


### Phase 2 progress — result-bearing native timeline execution adapter

Split, duplicate, trim, move, and delete now pass through a dedicated `LegacyTimelineExecutionAdapter`. Each execution returns the exact refreshed native timeline and an identity delta listing native-created and native-removed clip IDs. The coordinator retains the latest receipt for canonical reconciliation instead of discarding backend-generated identity information. This is an execution-boundary extraction only: native mutation and UI undo/redo ownership remain with `MobileSession`, and canonical history is not yet authoritative. UI remains unchanged. No build, test, APK run, benchmark, or CI was executed; verification remains reserved for Phase 11.


### Phase 2 progress — complete native execution receipts

The timeline execution receipt now retains the exact pre-mutation native snapshot, normalized typed mutation, post-mutation native snapshot, operation kind, and created/removed clip-ID sets. The coordinator clears the previous receipt before each execution, preventing stale receipt reuse after a failed operation.

Created/removed ID sets are not treated as parent-child lineage: split/duplicate mapping must come from explicit backend metadata or a separately validated reconciliation algorithm. This is groundwork for canonical reconciliation, not a transfer of mutation/history ownership. Native undo/redo remains authoritative, UI remains unchanged, and no build/test/CI was run; verification remains reserved for Phase 11.


### Phase 2 progress — loss-aware legacy snapshot conversion

The legacy-to-canonical timeline snapshot converter now preserves clip metadata previously omitted: media ID, kind, path, display name, text, media duration, speed, volume, fades, keyframe timestamps, audible/muted state, effect ID, and media dimensions. Track-level `allVideos` and timeline duration are retained as namespaced canonical properties.

A canonical media asset is created and linked only when a nonblank native media ID maps consistently to a nonblank source path and a supported media kind (`video`, `audio`, or `image`). Ambiguous or incomplete mappings remain unlinked rather than guessed; clip metadata is still retained for later reconciliation.

This reduces conversion loss but does not transfer mutation/history ownership or make canonical state authoritative. UI is unchanged. No build/test/CI was run; executable verification remains reserved for Phase 11.

### Phase 2 progress — native receipt freshness and identity-delta validation

Before a native execution receipt is retained for later reconciliation, the compatibility bridge now verifies three invariants: its before-snapshot clip-ID set matches the current canonical mirror's source presentation; its created/removed ID sets exactly match the before/after native snapshots; and its declared operation matches the typed mutation. A stale or internally inconsistent receipt is discarded, while the refreshed native timeline is still published so this guard cannot suppress the actual backend result. The check validates freshness and set bookkeeping only; it does not infer split/duplicate lineage or transfer mutation/history ownership. UI remains unchanged. No build/test/CI was run; executable verification remains reserved for Phase 11.

### Phase 2 progress — stricter native receipt reconciliation guards

Receipt acceptance now compares the complete pre-mutation row presentation against the current source presentation, in addition to checking clip-ID sets. This rejects stale receipts even when the same clip IDs remain but their timeline rows or clip metadata have changed. Operation-specific invariants are also enforced: duplicate must report exactly one created ID and no removals; trim and move must not change clip identity; delete cannot claim creations and any reported removals must belong to the requested deletion set. Split remains intentionally lineage-neutral because the native backend does not yet expose explicit parent/child identity metadata. A rejected receipt is discarded without blocking publication of the native result. UI is unchanged. No build/test/CI was run; executable verification remains reserved for Phase 11.

### Phase 2 progress — explicit clip-lineage contract

The native execution receipt now has a typed `ClipLineage` record with a declared relationship kind (`SPLIT` / `DUPLICATE`), source clip ID, and backend-reported result clip IDs. The bridge validates every supplied relationship against the before/after identity sets and the typed operation: split lineage must refer to a requested source, identify at least two resulting clips, and include a newly created result; duplicate lineage must refer to the duplicated source, identify the single created duplicate, and confirm the source remains present. Duplicate source declarations and unknown result IDs are rejected. The pinned native backend exposes `TimelineView.created_id` (mapped to Kotlin `createdId` by UniFFI) as the ID minted by a creating command. The adapter now consumes that explicit result: Duplicate maps the requested source to the single backend-created clip; a Split maps source plus minted tail only when exactly one source clip was requested. Multi-source Split deliberately remains unresolved because the backend returns only one created ID for the whole command and does not identify which input produced it. The bridge requires the explicit created ID to match the exact created-ID delta and validates operation/source/result membership. No identity relationships are guessed from ID deltas. UI remains unchanged; no build/test/CI was run, with executable verification reserved for Phase 11.


### Phase 2 progress — native multi-source Split investigation and import safety

The remaining multi-source Split lineage gap has been traced to the pinned native contract: `TimelineView.created_id` exposes only one created clip ID for a batch operation, even though several source clips may be split. Lunar deliberately does not guess which source owns that ID. The safe backend change is to return an explicit per-source source-to-tail mapping from the native Split command and expose it through UniFFI; the adapter and bridge can then validate every mapping against the exact identity delta. The implementation contract is documented in [docs/PHASE-2-NATIVE-SPLIT-LINEAGE-PLAN.md](docs/PHASE-2-NATIVE-SPLIT-LINEAGE-PLAN.md).

A separate import hazard was fixed: the upstream snapshot workflow used `rsync --delete` and could erase Lunar's README and roadmap docs during a manual refresh. Its exclusions now preserve Lunar-owned documentation, upstream metadata, repository policy, and license/notice files. No native API patch has been applied yet. UI remains unchanged, and no build/test/CI was run; executable verification remains reserved for Phase 11.


## Current Phase 2 integration note

The native multi-source Split lineage contract is implemented end-to-end at source level: Rust records exact source-to-tail mappings for a batch Split, UniFFI exposes `MobileSession.splitWithLineage`, the Kotlin execution adapter consumes those mappings, and the bridge validates every created tail exactly once against the requested source IDs. The legacy `createdId` is retained only as a selection hint.

The upstream import workflow initially removed 24 Lunar-owned Kotlin application/domain files through an overly broad `rsync --delete`. Those files were restored from pre-import commit `fc763686f965d5a8d63f94a14a7207884add22c2`. Workflow exclusions now protect Lunar-owned application/domain/infrastructure overlays and all native source files carrying the lineage patch. The corrected workflow completed successfully in run `53127718524` (run #9); 23/23 targeted source-level checks passed afterward, confirming the restored Kotlin adapter/bridge/coordinator, native lineage path, and import protections remained intact.

Accepted native receipts are now applied to the canonical timeline mirror through one atomic `ReplaceTimelineState` command. Existing canonical metadata is retained by stable IDs; newly created clips inherit metadata only from explicit native lineage. Failed reconciliation triggers a full native resnapshot so the next operation cannot normalize against stale state. This creates a shadow history entry only: native MobileSession remains authoritative for physical edits and Undo/Redo, and a native history step or non-reconciled legacy mutation resynchronizes and clears the shadow journal. The atomic mirror command also rejects track additions/removals, track-configuration changes, and edits to locked tracks. UI is unchanged. No build, test, APK run, benchmark, or CI has been run; executable verification remains reserved for Phase 11. See [the implementation plan](docs/PHASE-2-NATIVE-SPLIT-LINEAGE-PLAN.md).

Latest receipt-reconciliation audit: 35/35 targeted source-level checks passed. This is not a substitute for compilation or runtime verification; all executable checks remain deferred to Phase 11.


### Phase 2 — native mutation and history ownership audit

A source audit of the Kotlin mutation dispatcher and native session transaction helpers is documented in [docs/PHASE-2-MUTATION-HISTORY-AUDIT.md](docs/PHASE-2-MUTATION-HISTORY-AUDIT.md). It confirms that only Split, Duplicate, Trim, Move, and Delete currently use the result-bearing timeline adapter. The remaining mutation families still call MobileSession directly and resynchronize the canonical mirror, clearing shadow history. Native compound gestures, main-lane packing, linked-clip follow-up, asset/project changes, and partial-failure behavior remain migration blockers. **Native MobileSession remains the sole user-facing Undo/Redo authority; no history ownership transfer is authorized yet.** UI remains unchanged. No build, test, Gradle, APK, benchmark, device check, or CI was run; executable verification remains deferred to Phase 11.


### Phase 2 — complete mutation catalogue

The first migration work item is now complete at source-audit level: [docs/PHASE-2-MUTATION-CATALOG.md](docs/PHASE-2-MUTATION-CATALOG.md) inventories the full `EditorMutation` hierarchy and the additional project-affecting `EditorCoordinator` methods outside that dispatcher. It distinguishes five receipt-backed operations from direct native, payload, batch, composite, and asynchronous processing routes. The catalogue also records unresolved gesture mapping, native side-effect reporting, asset/resource ownership, and the `SetMainClipsFill` identical-value behavior that must remain separately scoped. No executable code or UI changed. No build/test/CI/device/APK verification was run; Phase 11 gate remains in force.


### Phase 2 — application transaction envelope contract

Added `application/editor/EditorMutationTransaction.kt` as a definition-only application contract. It models transaction identity and intent, mutation origin, explicit gesture/history grouping, native and canonical revision ranges, complete-project vs timeline-only vs unavailable evidence, clip/track/asset identity deltas, explicit lineage, side-effect outcomes, and applied/rejected/partial/cancelled/rolled-back outcomes. It has no MobileSession, TimelineView, Android framework, or native-handle dependency.

The first vertical slice now emits this envelope for every sealed `EditorMutation` dispatch through `EditorMutationExecutionBoundary`; other project-affecting coordinator methods remain outside the boundary and are tracked as follow-up work. Existing five-operation receipts remain narrower and transitional; Undo/Redo remains native-owned. Eight targeted source-marker checks passed for the contract shape, but no compilation or runtime verification was performed. All builds/tests/CI/APK/device checks remain deferred until Phase 11.


### Phase 2 — application mutation execution boundary (first vertical slice)

All `EditorIntent.ApplyMutation` requests now enter `EditorMutationExecutionBoundary` before the existing `LegacyEditorCoordinator` mutation switch. The old switch remains the temporary backend executor; its command ordering, native session calls, timeline reconciliation, and user-visible behavior were not redesigned in this increment.

The boundary stamps a unique transaction ID, typed mutation intent, USER origin, native/canonical revision ranges, and any gesture token already present on the mutation. Because the current coordinator does not correlate gesture creation and `EndGesture` into a complete lifecycle, history grouping is explicitly marked `UNMAPPED`; no canonical Undo/Redo ownership is implied.

On successful dispatch, the transaction records a timeline-projection evidence object rather than claiming a complete project snapshot. The five receipt-backed Split/Duplicate/Trim/Move/Delete operations expose only a **partial** identity delta (created/removed clips and explicit lineage). Other mutation branches mark identity evidence unavailable. Assets, project resources, all modified properties, native packing/linkage side effects, and rollback state are not inferred.

On failure or cancellation, the original exception/cancellation is rethrown. The boundary records unavailable post-state evidence, unknown possible side effects, and a conservative partial/cancelled outcome; it does not claim rollback.

**Scope limit:** this first vertical slice covers the sealed `EditorMutation` dispatcher only. Direct `EditorCoordinator` operations such as mute/linkage, project resource imports, and asynchronous processing callbacks that publish timeline changes remain outside this boundary and are the next integration surface. Native `MobileSession` remains the sole user-facing Undo/Redo authority. No UI changed, and no build/test/CI/device/APK verification was run; all verification remains deferred until Phase 11.


### Phase 2 — direct coordinator and asynchronous mutation coverage

The application mutation boundary now also covers the project-scoped coordinator methods that sit outside the sealed `EditorMutation` dispatcher:

- Synchronous coordinator operations: track mute/linkage settings while a project session is active, media URI import into the project directory, look import/removal while a project session is active, font import, and transcript-pause removal.
- Callback-driven processing operations: smooth slow motion, flicker removal, auto reframe, stabilization, background removal, auto captions, auto lyrics, text speech generation, clip text-to-speech, spoken captions, smart-stroke processing, body effects, voice isolation, motion blur, enhancement, object tracking, and camera tracking.
- Cancellation methods now correlate with their operation IDs and close the corresponding pending transaction as `Cancelled` after the native cancellation call succeeds.

The boundary now has an explicit asynchronous lifecycle: `InProgress` at dispatch, then `Applied`, `PartiallyApplied`, or `Cancelled` when a terminal callback or cancellation result is observed. Callback results publish only to the project/session that created the transaction. A callback received after cancellation is recorded as `PartiallyApplied` and its timeline is still published when the same session remains active, since native cancellation does not prove that already-running work was rolled back. A stale callback from a released or replaced session is ignored. Pending work at coordinator release is recorded as uncertain/partial rather than falsely marked cancelled.

Evidence remains deliberately conservative. Coordinator resource operations record an unavailable full-project snapshot plus a typed side-effect kind. Processing callbacks record a timeline projection only when a timeline is actually returned; clip/asset identity deltas and the complete set of native processing side effects remain unavailable. A resource/catalog operation invoked without an active editor session retains its existing behavior but cannot be assigned a project identity by this project-scoped boundary.

Read-only operations such as transcription, beat detection, and catalog queries are not represented as project mutations. Speech-model downloads are recorded as SYSTEM-origin resource transactions when an editor session is active; downloads outside a project session remain unscoped. Save/close persistence lifecycle and resource operations executed outside an active project session remain separate application/resource lifecycle work rather than canonical edit-history entries.

**Still blocked:** native gesture correlation remains `UNMAPPED`; complete asset/track/property deltas and native packing/linkage side effects are not yet delivered; there is no verified rollback receipt for partial native work. Native `MobileSession` remains the sole Undo/Redo authority. UI unchanged. No build/test/CI/APK/device verification was run; all verification remains deferred until Phase 11.


### Phase 2 — active editor entry-point audit (critical wiring caveat)

An initial source audit found that the application transaction boundary lived only on the coordinator route. The active route has since been partially migrated: `EditorScreen` still constructs `EditorViewModel`, but that ViewModel now calls `CapCraftApplication.createEditorWorkspace(path)` and attaches its editor coordinator to the exact native session already opened by the ViewModel. The coordinator uses borrowed-session mode during this transition, so no second project session is opened. The ViewModel remains the temporary session owner until all UI consumers can move from `TimelineView` to immutable presentation models.

The active UI still uses compatibility gesture labels such as `speed`, `volume`, `opacity`, `fadein`, `fadeout`, `basic-x`, `basic-y`, `basic-zoom`, and `basic-rotate`. Supported property commands now become typed `EditorMutation` values through the active coordinator; `endGesture()` dispatches `EditorIntent.EndGesture`. The visible labels are still not unique IDs created at pointer begin, and the full begin/update/end/cancel lifecycle is not yet correlated to transaction records.

The transaction boundary now has **active-screen coverage for supported typed ViewModel operations**, not just coordinator-only testability. The composition root keeps the `engine` startup contract, and the active ViewModel creates `EditorWorkspaceServices` and borrows its one already-open session into `LegacyEditorCoordinator`. This is not yet full active-screen migration: some command fallbacks and platform IO remain in the ViewModel, the UI still uses `TimelineView`, and canonical history/gesture transactions remain incomplete. See [docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md](docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md) for the exact boundary and remaining gates.

No UI redesign or engine behavior was changed in this audit. No build/test/CI/APK/device verification was run; Phase 11 remains the only verification phase.


### Phase 2 — active UI port revalidation (2027-01-01)

A fresh source re-read identified the earlier wiring blocker; the subsequent active mutation migration has now closed the coordinator selection gap but not the lifecycle/read-model cutover:

- `EditorScreen` still creates `EditorViewModel.Factory(app, path)`. Inside that ViewModel, `CapCraftApplication.createEditorWorkspace(path, borrowedSessionProvider)` is now selected and attached to the one session the ViewModel already opened.
- `EditorViewModel` privately stores `MobileSession?` and retains `TimelineView?` as a compatibility read model. Its session receiver `edit(block: MobileSession.() -> TimelineView)` helper is private; recognized commands are translated to typed coordinator mutations before the private fallback.
- Playback, seek/tick/pause, Undo/Redo, save, close, and end-gesture actions now dispatch coordinator intents. Preview/cover rendering remains backed by `PreviewCoordinator`. The ViewModel still opens the session and destroys it during final cleanup because the full immutable presentation cutover is not ready.
- `BasicPanel` reads immutable transform geometry through `EditorTimelineReadCoordinator`; `PanelHost`'s identified generic edit blocks are gone. Supported timeline edits, transforms/keyframes, speed, lane transfers, media/resources, collage/AutoCut, backgrounds, captions, and other mapped actions dispatch typed mutations. Unsupported commands retain a private fallback.
- `CapCraftApplication.createEditorWorkspace` is now used by the active ViewModel and creates editor, preview, and export ports. The editor and preview ports are connected to the same borrowed session; the export screen and full session lifecycle are not yet completely port-driven.

**Cutover safety rule:** keep exactly one project session while completing the staged migration. The current compatibility owner is `EditorViewModel`; `LegacyEditorCoordinator` borrows that same instance and must not open a second one. Move the sole lifecycle into the coordinator only after all UI consumers use sufficient immutable presentation models. The 56-function/state inventory in `docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md` remains the mapping baseline.

**Phase 2 closure gates remain:** (1) the configured screen is routed through the application workspace and all editor actions have semantic application ports; (2) `ui/**` no longer depends on `MobileSession`, `TimelineView`, `ClipBox`, engine dispatchers, or native callback types; (3) preview/export/save/close/async cancellation use those ports with one session owner; (4) UI gesture IDs are generated at actual interaction boundaries and correlated through begin/continue/end/cancel; (5) every project mutation—including track/asset/resource changes, native packing/linkage side effects, composite operations, and async results—has a complete canonical transaction/reconciliation path; and (6) canonical history owns Undo/Redo without clearing or rebuilding its journal from native snapshots. Phase 2 is **not complete** until these gates are satisfied. No build, test, Gradle, APK, benchmark, device check, or CI was run; executable verification stays deferred to Phase 11.
### Phase 2 — active editor port slices (2027-01-01)

**Historical snapshot — superseded by the active coordinator mutation migration below:** these first two runtime-facing boundaries were initially the only ones wired into the configured legacy editor.

- Preview playback, scrubbing, and cover rendering in `EditorScreen` now call `EditorViewModel.renderPreviewFrame` / `saveCoverFrame`, backed by `PreviewCoordinator`. The `CapCraftApplication` factory creates a `LegacyPreviewCoordinator` whose provider borrows the existing ViewModel session; it does not open, own, or destroy another session.
- `BasicPanel` now reads an immutable `ClipTransformPresentation` through `EditorTimelineReadCoordinator`; core `ClipBox` and engine-dispatcher dependencies were removed from the panel. Its adapter also borrows the same active session.
- `PanelHost` uses named ViewModel actions, and the mapped loudness, canvas/collage, transition, keyframe, speed, transform, media/resource, and timeline operations now dispatch typed coordinator mutations. This earlier snapshot predates the active mutation routing.

**Current limitation at that earlier snapshot (superseded below):** the ViewModel then had not yet attached its active coordinator. The current ViewModel does attach it, but still owns the borrowed session and compatibility `TimelineView`; Phase 2 remains open for the remaining lifecycle, presentation, gesture, side-effect evidence, and canonical history gates.

Static source re-reads confirmed that the active `EditorScreen` no longer references `vm.session` or invokes native frame/bitmap conversion APIs; `BasicPanel` no longer imports core/engine types or reads `vm.session`; and the identified generic `vm.edit {}` blocks have been removed from `PanelHost` and the PlayBar. This is source inspection only—not compilation or runtime verification. No build, test, Gradle, APK, benchmark, device check, or CI was run; executable verification remains reserved for Phase 11.
### Phase 2 — transform panel semantic actions (2027-01-01)

`BasicPanel` now delegates transform changes and reset to `EditorViewModel.setTransformProperty()` and `resetClipTransform()`. Keyframe-vs-static behavior, normalized key position, batch reset payload, and gesture-group forwarding live in the ViewModel instead of the Compose panel. This removes BasicPanel's direct `vm.command(JSONObject(...))` mutation construction.

**Historical note — superseded by the active coordinator route:** static and keyframed transform changes now dispatch typed `SetClipTransform` / `SetClipKeyframes` mutations through `EditorCoordinator`; actual gesture transaction identity and canonical history ownership remain incomplete. No build, tests, Gradle tasks, APK run, benchmark, device check, or CI was run; executable verification remains deferred to Phase 11.
### Phase 2 — Speed panel semantic actions (2027-01-01)

`PanelHost` now calls `EditorViewModel.setClipSpeed()` and `setClipSpeedCurve()` instead of constructing the native `setClipSpeed` / `setClipSpeedCurve` JSON payloads in the composable. The speed slider keeps its existing native gesture key, and curve presets pass immutable point pairs (or `null` to clear) to the ViewModel.

These are still transitional ViewModel methods that call the legacy apply path. They are not yet dispatched through the active `EditorCoordinator` transaction boundary. Phase 2 remains open; no build, test, Gradle, APK, benchmark, device check, or CI was run.

### Phase 2 — active coordinator mutation migration (2027-01-01)

The active ViewModel now creates `EditorWorkspaceServices` through `CapCraftApplication.createEditorWorkspace(path)` and attaches `LegacyEditorCoordinator` to the same `MobileSession` already opened by that ViewModel. Borrowed-session mode prevents opening a second native session for the project. The ViewModel's session property and native receiver `edit()` helper are private.

Supported operations now dispatch typed mutations through the active coordinator, including timeline edit operations, transforms/keyframes, speed/speed-curve, clip lane transfers, audio actions, metadata/beats/linkage, canvas/background, text/shapes/layers, media import/replace/reverse, collage/AutoCut, stickers/drawings/recordings, fonts/looks, and captions. Playback, seek/tick/pause, Undo/Redo, save, close, and end-gesture actions use `EditorIntent`. All 50 declared `EditorMutation` variants have matching execution branches in `LegacyEditorCoordinator` (static source comparison only).

`EditorViewModel` remains the temporary owner of the only `MobileSession` and still stores `TimelineView` for existing UI consumers. `command()` translates recognized JSON shapes into typed mutations, while unknown/compound commands retain a private fallback. UI file-picker/input/output operations remain platform-layer responsibilities, and some async/resource operations still lack complete asset/project evidence. Gesture labels are compatibility keys, not unique pointer-session IDs. Native `MobileSession` remains the actual Undo/Redo authority; canonical history is not yet transferred.

**Status:** Phase 2 remains open. Remaining gates are complete immutable presentation coverage, coordinator-owned single-session lifecycle, zero unsupported fallback mutations, unique gesture lifecycle correlation, complete canonical mutation/side-effect receipts, and eventual canonical history ownership. No builds, tests, Gradle, APK, benchmark, device checks, or CI were run; verification remains reserved for Phase 11.

### Follow-up — export UI port (2027-01-01)

`ExportScreen` and `ExportSheet` no longer read the ViewModel's native session or call core export/frame functions directly. They use ViewModel methods backed by the workspace `ExportCoordinator` for still frames, sizing, suggested bitrate, start/cancel, and callback-driven progress/completion/failure. MediaStore publishing and sharing remain Android UI/platform responsibilities. This closes the export screen's direct native export dependency, but not the overall session/read-model migration.

Phase 2 remains open: `EditorViewModel` still owns the one borrowed `MobileSession` and exposes `TimelineView` for legacy UI consumers; not every feature/async side effect has complete canonical evidence; gesture IDs still use legacy grouping labels; and canonical history has not replaced native Undo/Redo. No build, tests, Gradle, APK, benchmark, device checks, or CI were run.

### Phase 2 — active coordinator ownership and media-port revalidation (2027-01-01)

A fresh source read confirms the active ViewModel calls `CapCraftApplication.createEditorWorkspace(path)` without a borrowed-session provider. `EditorViewModel.open()` delegates opening to `EditorCoordinator.open()`. `LegacyEditorCoordinator` opens one `MobileSession`, stores it as its owned session, and releases/destroys it on coordinator release. No second session is created by the active route.

The existing UI-facing names are aliases in `ui/editor/EditorPresentationAliases.kt`: `TimelineView` → `TimelinePresentation`, `ClipView` → `TimelineClipPresentation`, `RowView` → `TimelineRowPresentation`, and `RowKind` → `TimelineLaneKind`. The active ViewModel stores immutable presentation state from the coordinator StateFlow; it does not import or own native `MobileSession` or native `TimelineView` types. The old audit statements describing ViewModel-owned/borrowed sessions and native TimelineView storage are historical and superseded.

This increment also routes all editor URI imports through `EditorCoordinator.importMedia`, removes direct `Media.importUri` and `Threads` usage from `EditorViewModel`, and changes `Thumbs` to use the application-configured `ThumbnailCoordinator` for filmstrips, stills, and waveforms. Smart Lighting auto-adjustment now uses `ThumbnailCoordinator.autoAdjustments`. `Thumbs.configure` is implemented to match the existing `CapCraftApplication.onCreate()` composition-root call.

The remaining Phase 2 blockers are narrower but significant: native-backed `LegacyEditorCoordinator` is still the transitional execution adapter; transaction evidence for all project/resource/asset/async side effects is not complete; gesture labels are not unique begin/update/end/cancel transaction IDs; and the canonical history journal is not yet the user-facing Undo/Redo authority. Some platform file operations remain in the UI/ViewModel by design (for example, user-selected caption input/output and MediaStore publishing). No build, tests, Gradle, APK, benchmarks, device checks, or CI were run; verification remains reserved for Phase 11.

## Phase 2 implementation status — 2027-01-02

Phase 2 is **IN PROGRESS**. Recent work has strengthened typed mutation executor boundaries, partial clip/track identity evidence, compound-operation failure propagation, and UI gesture begin/end/cancel correlation. Native Undo/Redo remains authoritative; the canonical journal is not yet complete enough to replace it. Full asset/resource receipts and complete rollback evidence remain open.

See:
- [Mutation evidence catalog](docs/PHASE-2-MUTATION-CATALOG.md)
- [Mutation history audit](docs/PHASE-2-MUTATION-HISTORY-AUDIT.md)
- [Active entrypoint audit](docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md)

Builds, tests, APK generation, and CI are intentionally deferred until Phase 11.

### Additional Phase 2 work — 2027-01-02

Recent implementation also centralizes fallback failure evidence for every typed legacy dispatch, extracts mutation evidence classification from the coordinator, and preserves matching gesture IDs through slider/pointer completion and cancellation. Native follow-up errors in main-lane packing and linked clip movement now propagate; duplicate clip property/media-copy failures are no longer silently ignored.

The phase is still **IN PROGRESS**: native history remains Undo/Redo authority, and complete canonical reversible-command coverage, complete asset/resource receipts, and full rollback evidence remain outstanding. No builds, tests, APK generation, or CI were run; they remain deferred until Phase 11.


### Phase 2 — latest implementation revalidation (2027-01-02)

The earlier progress notes above are historical; this section records the current source state.

- The active editor workspace is created by CapCraftApplication. LegacyEditorCoordinator owns the single MobileSession; EditorViewModel and Compose panels consume immutable presentation records and application-facing services.
- All 50 declared EditorMutation variants have references in the dispatcher/specialized executor set. Unsupported compatibility payloads fail explicitly; no generic native-session receiver fallback is used.
- Canonical ProjectWorkspace snapshot history owns user-facing Undo/Redo. Full native project JSON is retained in canonical snapshots and restored through the one active session; native history is cleared after reconciliation.
- UI gesture IDs are generated at interaction start and correlated with updates and end/cancel. ViewModel intents now enter the shared FIFO mutex in invocation order. Non-gesture direct and async project operations are recorded as atomic history actions.
- Effect package, font metadata, media analysis, and effect preview reads now use application-facing ports. UI panels no longer import core package/media types or engine dispatchers for those paths. Local generated-file and platform recording work remains on the Android/application boundary.
- The mutation transaction journal retains a bounded recent window of 64 records because transaction evidence can include full project snapshots.

**Phase 2 remains IN PROGRESS.** The remaining blocker is exact lifecycle/rollback accounting for external files and derived assets that are not fully represented by the native project document, followed by a final source-level end-to-end audit. Full project snapshot restoration is implemented, but it is not proof that every external file is deleted or restored on Undo/Redo.

No build, test, Gradle, APK, benchmark, device check, or CI was run. All executable verification remains deferred until Phase 11.


### Phase 2 — timeline/resource boundary follow-up (2027-01-02)

Timeline-native failure snapshots and partial track/clip evidence are now owned by LegacyTimelineMutationCoordinator; LegacyEditorCoordinator delegates the operation and retains the canonical full-project transaction boundary. Project-resource transaction records now include returned IDs/paths for imported media, looks, and fonts.

The active panel paths for package catalogs, font metadata, auto-adjustment analysis, and effect preview no longer call core/native helpers directly. They use ViewModel/application ports and immutable presentation records. Local drawing, sound-effect, sticker, and font-file work uses coroutine dispatchers rather than engine worker dispatchers.

The phase remains open for the final source audit and an explicit external-file retention/cleanup policy. Canonical Undo/Redo restores the complete native project document, but external files are intentionally not deleted on undo because redo and project reuse may still reference them. No build, test, Gradle, APK, benchmark, device check, or CI was run.


### Phase 2 — implementation closeout (2027-01-02)

**Status: Complete at source level**

The Phase 2 architecture and mutation migration are complete in source:

- All 50 typed mutation variants have dispatcher/executor routes and use the canonical full-project transaction boundary.
- Canonical ProjectWorkspace history owns Undo/Redo; native session history is cleared after reconciliation.
- UI gesture IDs are generated at interaction boundaries, correlated through terminal events, and queued in callback invocation order.
- The editor UI tree uses application/ViewModel ports and immutable presentation types; no direct core/native session types or engine dispatchers remain in the UI.
- Compound/async mutation evidence, source-path/resource identities, and failure uncertainty are recorded.
- Project asset writes use safe temporary-file/rename patterns or isolated temporary imports. Undo/Redo retains project files; project deletion/trash lifecycle handles eventual removal.
- Save and cover persistence failures are surfaced rather than silently ignored.

This is a source-level implementation closeout only. As requested, executable verification (build, tests, Gradle, APK, device checks, and CI) remains deferred to Phase 11.


Phase 2 closeout hardening: the complete editor UI Kotlin tree was source-scanned for direct core/engine/native-session dependencies; none remain. Resource mutation failures retain source URI/path evidence. Media, drawing, sticker, sound-effect, and cover file writes are atomic; look-import temporaries and failed voiceover files are cleaned up. Persistence failures are surfaced to the user. The source-level Phase 2 status remains complete, with executable verification still reserved for Phase 11.


Canonical-history hardening: failed mutations that leave the native project unchanged now retain the existing canonical snapshot and Undo/Redo entries. Only observed partial native changes are committed as a new canonical state; no-op failures no longer reset history.


Final receipt detail: clip/project background JSON and timeline-extra key/value pairs are now included in mutation evidence on the relevant success/failure paths. User-facing native exception formatting is retained in the application layer, keeping the UI independent of engine helpers.


## Current implementation and CI gate — 2027-01-02

Phases 0–7 are now complete at source level. The Phase 5 compositor, Phase 6 effects/transition controls, and Phase 7 preview scheduling/quality/error/diagnostics path are integrated and documented. The focused Android build gate [Run #23](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53291495205) passed on commit `c1802af` before the latest Phase 6 and Phase 7 source increments; it is not a compile or runtime verification of those later changes. Generated UniFFI compatibility, device playback/pacing, save/reopen, native Undo/Redo, preview/export output parity, and sustained memory/thermal behavior remain Phase 11 validation work.

### Verified compiler corrections

Android build [run #21](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53288011704) exposed an incorrect `RowView` identity property. The source now uses the native `trackId` contract in [`ccf9259`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/ccf925996e8737d8649cea958b13ffc97662aa8c).

Android build [run #22](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53289670599) reached Kotlin compilation and failed because the `EditorViewModel.proxyEnabled` property setter collided with a method named `setProxyEnabled(Boolean)`. The ViewModel action was renamed to `updateProxyEnabled` in [`edfa726`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/edfa726e35fe37b635f3c609dd07c331b520b5fb), and its UI callsite was updated in [`f6d4f7e`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/f6d4f7e07587bb61550013f7b16dea991615bdf1). Rust API documentation warnings from that run were addressed in [`33e563a`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/33e563a8534045f56ed187bd81f57c62d480293a) and [`0bd437f`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/0bd437feff0d0aa09a78bdec65d39e74e1539c1c).

### Current Android build — Run #23

- **Workflow:** [Lunar Luminar Android Build — run #23](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53291495205)
- **Branch / commit:** `main` / [`c1802af1d72aab5931cf1677609cced76a72597c`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/c1802af1d72aab5931cf1677609cced76a72597c)
- **Trigger:** manual `workflow_dispatch`, started by the user.
- **Final workflow/job status:** **completed / success**.
- **Steps:** all 17 job steps completed successfully, including `Build Lunar Luminar APK` and `Upload debug APK`.
- **Artifact:** `Lunar-Luminar-debug-arm64` (65,138,923 bytes; about 62.1 MiB), ID `18464315378`, SHA-256 `6f7db5631513776b1ba75eadf35b76575992ed4d9d25eda0eda16fc61664d6c6`, expires 2027-01-16.
- **Result:** the focused Android arm64-v8a debug build and artifact upload are verified successful. This does not certify device behavior or the full Phase 11 test matrix.

Run #23 successfully verified the post-Run-#22 corrections. The downloadable artifact is available in the [Run #23 artifacts section](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53291495205).

### Gate and phase policy

- The user has authorized this focused manual Android Build CI run to verify the compiler corrections. This does not waive the project's broader test deferral policy.
- Run #23 is a successful focused compiler/build gate for commit `c1802af` and uploaded a debug APK. It predates the latest Phase 6 and Phase 7 source changes and does not verify their build/runtime behavior; these checks remain deferred to Phase 11.
- Full tests, device checks, performance benchmarks, and final stabilization remain assigned to Phase 11 after Phases 0–10 are complete and the user authorizes Phase 11.
- TinyFish wallet balance is not a blocker for this user-dispatched GitHub Actions run; status and logs are being read directly from GitHub.

See this README's [current repository status](#10-current-repository-status) and the [CI status record](docs/CI-STATUS.md) for the live verification gate.