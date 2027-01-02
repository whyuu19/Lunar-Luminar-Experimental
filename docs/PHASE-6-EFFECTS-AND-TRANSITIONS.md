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
- [ ] Add clear UI feedback and readback for per-destination duration clamping when applying to all.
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
