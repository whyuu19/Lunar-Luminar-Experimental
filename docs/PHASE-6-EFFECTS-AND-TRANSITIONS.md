# Phase 6 — Effects and Transitions

**Status:** In progress  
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

**Parameter UI gap confirmed:** the Rust manifest supports `float`, `int`, `bool`, `enum`, `color`, `point`, `wheel`, and `curve`. The current Kotlin `PackageParameterPresentation` only carries key, label, min, max, step, and default. It drops parameter kind, enum values, and enum labels before the transition inspector receives metadata. Consequently the current inspector cannot correctly render a declared enum such as a transition direction selector; it can only infer a numeric range and may show a slider instead.

- [ ] Extend the Rust-to-Kotlin package metadata contract to preserve parameter kind, enum values/labels, and compound parameter metadata.
- [ ] Render enum parameters as labelled choices and bool parameters as toggles; do not present them as generic sliders.
- [ ] Add purpose-built editors for color, point, wheel, and curve parameters where the package catalogue actually declares them.
- [ ] Preserve existing numeric slider behavior and serialize every selected value through the same transition mutation path.

This is a source-level audit; no build or runtime behavior is claimed.



**Schema detail confirmed from `concat-effects/src/manifest.rs`:** each `Param` also carries `group`, `unit`, `animate`, `values: Vec<f64>`, and `labels: Vec<String>`. The enum choices are numeric values paired positionally with labels; `Bool` is explicitly stored as 0/1. `Point`, `Wheel`, and `Curve` are compound values using dotted keys, not a single scalar. The Rust source therefore provides enough information to define a future presentation DTO, but the active Kotlin producer is still the unresolved `core.packages(kind)` binding. 

**Safe implementation boundary:** a typed UI can preserve the current numeric mutation model for float/int/enum/bool because the manifest specifies numeric storage for all four. Enum controls must write the selected declared numeric value (not the list index); bool controls must write exactly 0 or 1. Compound types must remain unavailable until their dotted-key serialization and editor mutation semantics are explicitly carried through the application boundary.
### Rust/UniFFI boundary trace — current blocker

A follow-up source trace confirms that the parameter type vocabulary lives in `concat-effects::manifest::ParamType`, but that enum currently derives Serde traits only; it is not itself a UniFFI enum/record. The Android application crate's tracked Rust modules do not expose an obvious package-listing export carrying the full manifest parameter schema. The Kotlin legacy adapter calls `io.github.artcraftandroid.capcraft.core.packages(kind)`, then copies only the six scalar fields into `PackageParameterPresentation`.

This means adding Kotlin fields or controls alone would be incomplete: the origin and generated-binding contract for `core.packages` must first be traced, then an explicit UniFFI-safe presentation record must be added at the actual export boundary. Do not assume a Serde enum is already visible to Kotlin, and do not fabricate enum options or compound values. The current source trace is sufficient to establish the missing metadata path, but not yet sufficient to safely change its producer.

- [ ] Trace the actual producer/export for `core.packages(kind)` and its generated Kotlin binding.
- [ ] Add a UniFFI-safe parameter presentation record preserving kind, enum numeric values/labels, and only compound fields that the project mutation schema can serialize.
- [ ] Propagate the typed record through the legacy adapter and application presentation model.
- [ ] Add enum selectors and bool toggles through the existing typed mutation path; retain numeric sliders for float/int only.
- [ ] Keep color/point/wheel/curve controls deferred until their value representation and persistence contract are confirmed end-to-end.


## Mutation, history, and persistence boundary audit

The current source path is not yet a fully independent canonical-project pipeline:

- Effect and transition UI changes call the ViewModel's typed editor-mutation path (`UpdateClipProperties` / `UpdateClipPropertiesBatch`) rather than mutating the native session directly from Compose.
- The active legacy execution adapter still applies these mutations to the native `MobileSession`. Its native project history remains the user-facing Undo/Redo authority.
- `ProjectWorkspace` has its own snapshot/history API, but the existing mutation-history audit documents it as a partial shadow mirror. It must not be described as the authoritative history for every editor mutation yet.
- The ViewModel schedules project saving after a successful mutation, but save/reopen round-trips for every effect/transition family have not been validated.
- The shared compositor and CPU transition fallback exist in source. Matching parameter evaluation between preview and export remains unverified.

Consequently, this phase does **not** claim that canonical persistence, save/reopen, or full undo/redo parity is complete. The migration and final verification items below remain open. See [Phase 2 mutation/history audit](PHASE-2-MUTATION-HISTORY-AUDIT.md).

## Phase 6 implementation increments

### Increment 6.1 — Transition parameter controls

- [x] Resolve the selected transition package from the existing transition catalogue.
- [x] Show each ranged numeric transition parameter in the transition inspector.
- [x] Initialize ranged numeric controls from saved transition parameters, falling back to manifest defaults.
- [x] Persist ranged numeric parameter changes in `transitionIn.params` together with transition ID and duration.
- [x] Preserve selected parameter values when duration changes.
- [x] Apply the selected transition and its parameter values to all eligible main-track cuts.
- [x] Expose a non-destructive enabled/bypass control for the currently selected effect, filter, or audio package; persist the model's `enabled` flag without deleting its parameters.
- [x] Expose every ranged numeric parameter in clip-effect adjustment rather than silently truncating the package to four controls.
- [x] Snap clip-effect slider values relative to each parameter's declared minimum and step.
- [ ] Verify parameter-to-shader and CPU-fallback mapping through the shared preview/export evaluator in the final validation phase.

### Increment 6.2 — Transition cut validity

- [x] Reject applying an incoming transition to the first main-track clip, which has no preceding cut.
- [x] Clamp apply-to-all transition duration separately for each destination cut using the shorter adjacent clip.
- [x] Skip destination clips that cannot support the minimum transition duration instead of writing an invalid duration.
- [x] Report applied, duration-adjusted, and skipped cut counts after apply-to-all.
- [ ] Verify adjacency and duration behavior in the final runtime validation phase.

### Remaining integration work

- [ ] Audit package identity and category naming so user-facing catalogue labels do not expose upstream branding.
- [ ] Ensure effect package metadata, add/remove/reorder, enable/disable, and parameter/keyframe edits all use one durable project mutation path.
- [ ] Add appropriate non-slider editors for non-ranged/non-scalar transition parameter types and improve parameter-specific display precision.
- [ ] Complete source-level audit and Phase 11 runtime verification of transition adjacency and per-cut duration constraints.
- [ ] Confirm effect layers, clip effects, looks, and audio effects are all reachable from the appropriate UI entry points.
- [ ] Migrate effect/transition mutations onto the durable canonical project mutation path without splitting history ownership.
- [ ] Verify effect/transition state survives project save/reopen and native Undo/Redo; then verify canonical history parity only after the broader mutation migration is complete.
- [ ] Confirm preview and export evaluate the same project state and report unsupported/missing packages visibly.
- [ ] Record retained component provenance and license obligations before distribution.
- [ ] Update README and phase tracking as increments land.

## Completion criteria

Phase 6 is not complete until every user-facing effect/transition capability has an end-to-end path:

1. UI selection or adjustment;
2. validated application command;
3. persistence through the currently active project mutation/save path, followed by canonical-project migration;
4. visible timeline/inspector state and actionable errors;
5. shared preview evaluation;
6. matching export evaluation;
7. save/reopen and undo/redo behavior, with the current native-history ownership documented until canonical migration is complete.

Final runtime/build/test validation is deferred to Phase 11 under the project testing policy.
