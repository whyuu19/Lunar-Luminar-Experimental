# Phase 6 — Effects and Transitions

**Status:** Complete at source level; runtime verification is deferred to Phase 11.  
**Approved product direction:** independent Lunar Luminar, retaining only reviewed open-source components.  
**Testing policy:** no builds, test suites, device checks, benchmarks, or CI during Phases 0–10 unless the user explicitly authorizes a narrowly scoped blocker check. Full validation remains Phase 11.

## Goal

Make effects, filters, looks, audio effects, effect layers, and clip transitions flow through a coherent editor experience and the shared project/render pipeline. Do not create a second effects engine: extend and integrate the existing package catalogue, manifest, compositor, project model, preview, and export paths.

## Existing foundations confirmed by source inspection

- `concat-effects` provides package manifests, metadata, parameter declarations, FFmpeg-chain and WGSL backends, package catalogue/validation, and built-in packages.
- `concat-project` persists applied effects as ordered `AppliedFilter` values with enabled state, static parameters, and parameter keyframes.
- The project clip model persists an optional `transitionIn` containing transition ID, duration, and parameter map.
- `concat-render` contains the shared compositor and CPU reference transition fallback.
- Android UI already exposes effect/filter package browsing and effect parameter/keyframe editing.
- Android UI already exposes a transition browser, transition selection, duration control, and apply-to-all behavior.
- The editor application boundary exposes package metadata; a transitional legacy adapter currently supplies it. The independent-product migration remains a separate, tracked concern.

These are source-level observations, not claims of runtime validation.

## Package identity and parameter-presentation audit

A source-tree inventory at the current Phase 6 head found **250 built-in effect manifests** under `concat-effects/packages`:

- 122 package IDs use the `capcraft.` namespace.
- 128 package IDs use the `concat.` namespace.
- The catalogue's built-in author constant is `concat`; the parser and project model treat package IDs as durable identities.
- The Android catalogue presentation exposes package `name` and `category` as the card text. The package ID is also used for persisted project links and local favorites; it is not safe to mass-rename IDs as a cosmetic rebrand.
- Manifest comments/descriptions and source provenance still contain upstream references. These are provenance obligations to review, not proof that the app UI displays an upstream product name.

**Migration rule:** keep existing IDs resolvable for old projects. Any future namespace migration must add explicit aliases/replacement mappings and a tested project-file migration; do not rewrite package IDs in place or discard compatibility links. Review display names, categories, descriptions, comments, and attribution separately from stable IDs.

**Typed package parameter editors are implemented at source level for all eight manifest kinds:** `float`, `int`, `bool`, `enum`, `color`, `point`, `wheel`, and `curve`. A shared Compose editor is used by clip-effect adjustment, filter adjustment for parameters beyond the dedicated intensity slider, effect-layer adjustment, transition inspection, and the selected audio-effect settings surface. Float/Int use range- and step-aware sliders; Bool uses an exact 0/1 toggle; Enum writes the selected declared numeric value; Color edits packed RGBA channels; Point edits its documented `.x`/`.y` values; Wheel edits its unit-disc `.x`/`.y` puck and `.m` master; Curve edits up to eight dotted-key control points, preserving endpoints and letting the engine calculate monotone slopes. The editor never serializes compound values as invented scalar fields.

- [x] Extend the Rust-to-Kotlin package metadata contract with parameter kind, group, unit, animation capability, and enum choices.
- [x] Render every declared parameter kind with its documented scalar or dotted-key representation.
- [x] Use the same typed controls for clip effects, filter parameters beyond intensity, effect layers, transitions, and selected audio effects.
- [x] Respect each parameter's `animate` declaration in effect-layer controls. Float/Int retain sampled sliders and parameter graphs; animated Color/Point/Wheel/Bool/Enum expose per-channel keyframe add/remove/clear controls; Curve remains non-animatable as required by the manifest.
- [x] Write edits through the active ViewModel mutation boundary; retain the existing native project model and parameter serialization.
- [x] Surface unavailable package links in the relevant inspectors without deleting or rewriting saved project references.

This remains a source-level implementation record. No Gradle/Rust build or runtime behavior is claimed before Phase 11.



**Schema detail confirmed from `concat-effects/src/manifest.rs`:** each `Param` carries `group`, `kind`, `unit`, `animate`, `values: Vec<f64>`, and `labels: Vec<String>`. Enum choices are numeric values paired positionally with labels; Bool is stored as 0/1. Point, Wheel, and Curve use dotted keys and are compound values, not single scalars. The Android package producer is `src/crates/capcraft-android/src/frames.rs::packages`; its UniFFI `ParamInfo` record is the generated Kotlin source for `core.packages(kind)`. 

**Parameter serialization contract:** every parameter is stored numerically. Color is one packed RGBA number; Point uses `key.x`/`key.y`; Wheel uses `key.x`/`key.y`/`key.m`; Curve uses up to eight `key.n.x`/`key.n.y` pairs. The UI writes those exact representations. Curve endpoints are locked, added points are seeded on the current curve, and removed interior points are deleted as paired dotted keys; a malformed curve with fewer than two stored points is reseeded cleanly before adding a control point. Runtime validation of UI/renderer parity remains assigned to Phase 11.


**Audio-specific behavior:** the Volume inspector exposes editable settings for Noise Reduction (`concat.denoise`) and Enhance Voice (`concat.enhance-voice`). The separate Loudness adjustment control intentionally remains an automatic, cross-clip operation: the native session measures the selected source clip and writes the resulting `concat.loudness` target to every sounding clip in one undo step. It is not a manually adjustable per-clip target slider.

### Rust/UniFFI boundary trace — resolved

The producer has been located at `src/crates/capcraft-android/src/frames.rs::packages`. It constructs `PackageInfo` and `ParamInfo` and is the function exported by UniFFI as `core.packages(kind)`. The previous Kotlin adapter copied only six scalar fields, which was the exact metadata loss point. The Rust `ParamType` enum is Serde-only and is therefore mapped explicitly to stable lowercase strings in `ParamInfo`; no assumption is made that the Serde enum itself crosses UniFFI.

The source-level fix extends `ParamInfo` with kind, group, unit, animate, enum values, and enum labels, then carries them through `PackageParameterPresentation` and `LegacyEditorCoordinator`. The shared Compose parameter editor consumes this metadata on all package control surfaces. Compound kinds use their documented numeric/dotted-key layouts; no generated binding fields or unsupported serialization shapes are guessed.

- [x] Trace the actual producer/export for `core.packages(kind)` and its generated Kotlin binding.
- [x] Add a UniFFI-safe parameter presentation record for kind, enum values/labels, group, unit, and animation capability.
- [x] Propagate the typed record through the legacy adapter and application presentation model.
- [x] Add shared controls for Float, Int, Bool, Enum, Color, Point, Wheel, and Curve.
- [x] Route transition, clip-effect, effect-layer, and audio-effect settings through the active editor mutation boundary.
- [x] Retain the current project parameter representation and old package IDs; do not mass-rename or flatten compound values.

**Validation note:** no Rust/Gradle build or CI was run for this increment, in accordance with the Phase 0–10 testing deferral.


## Mutation, history, and persistence boundary audit

The current source path is not yet a fully independent canonical-project pipeline:

- Effect and transition UI changes call the ViewModel's typed editor-mutation path (`UpdateClipProperties` / `UpdateClipPropertiesBatch`) rather than mutating the native session directly from Compose.
- The active legacy execution adapter still applies these mutations to the native `MobileSession`. Its native project history remains the user-facing Undo/Redo authority.
- `ProjectWorkspace` has its own snapshot/history API, but the existing mutation-history audit documents it as a partial shadow mirror. It must not be described as the authoritative history for every editor mutation yet.
- The ViewModel schedules project saving after successful mutations; the active legacy adapter applies the typed commands to `MobileSession`, whose native project history remains the current Undo/Redo authority. Save/reopen and undo/redo round-trips for every parameter family have not been runtime-verified.
- Preview and export both build through `concat-export`: preview's `Monitor.frame` requests `preview_plan`, and `preview_plan` and export share `build_timeline`. Both paths resolve package effects through `Catalogue::builtin().shader_passes_at`, packaged transitions through `Catalogue::builtin().transition_pass`, and audio chains through the same built-in catalogue. This confirms a shared source-level evaluation route, not runtime pixel/audio parity.
- The canonical `ProjectWorkspace` history remains a partial shadow mirror. This phase does not migrate global history ownership or claim canonical-history parity; that separate history-ownership caveat is documented in [Phase 2 mutation/history audit](PHASE-2-MUTATION-HISTORY-AUDIT.md).

## Phase 6 implementation increments

### Increment 6.1 — Transition parameter controls

- [x] Resolve the selected transition package from the existing transition catalogue.
- [x] Show each ranged numeric transition parameter in the transition inspector.
- [x] Initialize ranged numeric controls from saved transition parameters, falling back to manifest defaults.
- [x] Persist ranged numeric parameter changes in `transitionIn.params` together with transition ID and duration.
- [x] Preserve selected parameter values when duration changes.
- [x] Apply the selected transition and its parameter values to all eligible main-track cuts.
- [x] Expose a non-destructive enabled/bypass control for the currently selected effect, filter, or audio package; persist the model's `enabled` flag without deleting its parameters.
- [x] Expose every declared clip-effect parameter and every non-intensity filter parameter through typed controls; keep filter intensity on its dedicated strength slider.
- [x] Snap Float/Int slider values relative to each parameter's declared minimum and step.
- [x] Expose selected audio-effect parameters and Volume-panel controls for Noise Reduction and Enhance Voice through the current filters mutation path.
- [x] Preserve Loudness adjustment as its intended automatic cross-clip measurement/target operation, with its user-facing switch and native one-step mutation.
- [x] Make Volume-panel Noise Reduction and Enhance Voice bypass non-destructive by retaining the filter link and parameter values while toggling its `enabled` flag.
- [x] Trace both preview and export to their shared package/shader/transition evaluation functions; defer runtime parity checks to Phase 11.

### Increment 6.2 — Transition cut validity

- [x] Reject applying an incoming transition to the first main-track clip, which has no preceding cut.
- [x] Clamp apply-to-all transition duration separately for each destination cut using the shorter adjacent clip.
- [x] Skip destination clips that cannot support the minimum transition duration instead of writing an invalid duration.
- [x] Report applied, duration-adjusted, and skipped cut counts after apply-to-all.
- [x] Trace per-cut duration and adjacency guards in the transition inspector; defer device/runtime behavior checks to Phase 11.


### Increment 6.3 — Typed package parameter metadata

- [x] Trace `core.packages(kind)` to `capcraft-android/src/frames.rs::packages` and its UniFFI `ParamInfo` record.
- [x] Carry parameter kind, group, unit, animation capability, enum numeric values, and enum labels through the UniFFI record.
- [x] Preserve typed metadata in Kotlin's `PackageParameterPresentation` and the legacy adapter.
- [x] Render transition Bool parameters as 0/1 toggles and Enum parameters as labelled choices that write the declared numeric value.
- [x] Use the shared typed editor for all transition parameter kinds, including compound dotted-key values.
- [x] Apply Bool/Enum and compound controls to clip effect adjustment; use manifest animation metadata for the effect-layer keyframe surface.
- [x] Keep the generated UniFFI compatibility check in Phase 11; no build or CI was run during this source increment.

### Source-level closeout and deferred validation

- [x] Audit package identity and catalogue presentation. Cards show package names/categories rather than stable IDs; 250 persisted package IDs must remain compatible. Keep the documented alias/replacement migration rule and provenance review.
- [x] Confirm effect/filter packages, effect layers, audio-effect settings, transition selection, bypass, dedicated filter intensity, and typed package parameter inspectors have user-facing entry points.
- [x] Trace add/remove, bypass, parameter, and transition changes through the ViewModel's typed command/mutation boundary into the currently active native project session.
- [x] Add visible unavailable-package feedback while preserving the original stored links.
- [x] Confirm preview and export share the `concat-export` timeline/package evaluation path at source level.
- [ ] Phase 11: build the generated UniFFI bindings and Android app; run relevant unit/integration tests and device checks.
- [ ] Phase 11: verify save/reopen, native Undo/Redo, all parameter kinds, per-cut transition behavior, and preview/export visual/audio parity on device.
- [ ] Phase 2 cross-cutting work: complete the canonical project-history migration without splitting ownership from native Undo/Redo.
- [ ] Before distribution: finish the retained-component provenance and license compliance review.

## Completion criteria

Phase 6 is **complete at source level** when the feature surface is present across the user-facing inspectors, package metadata reaches the UI without type loss, edits flow through the active typed mutation path, unsupported package references remain visible and preserved, and preview/export share the same package evaluation architecture. These source-level conditions are now implemented and documented.

This does not claim generated-binding compilation, device correctness, save/reopen round-trip success, native Undo/Redo runtime correctness, or preview/export pixel/audio parity. Those are explicit Phase 11 validation items. Canonical `ProjectWorkspace` history reconciliation remains a separately documented history-ownership caveat in the Phase 2 mutation/history audit; current native `MobileSession` history ownership is documented and retained rather than split prematurely.

Final runtime/build/test validation is deferred to Phase 11 under the project testing policy.
