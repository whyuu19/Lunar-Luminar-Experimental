# Phase 4 — Animation Engine

**Status: Complete at source level (2027-01-02)**

Phase 4 closes the active editor path for typed 2D animation: persistent key tracks, deterministic sampling, cubic-Bezier easing, clip-property editing, and effect-parameter editing. This is a source-level implementation closeout, not a runtime or visual-parity certification.

## 1. Canonical keyframe model and persistence

The existing project model owns the animation data:
- `KeyProperty` is the typed vocabulary for scale, offset X/Y, rotation, opacity, volume, and the seven numeric mask properties (X/Y, width/height, rotation, roundness, feather).
- Clip keys store a normalized 0..1 position within the clip, an absolute property value, and the easing applied when approaching that key from the preceding key.
- `AppliedFilter` stores separate parameter-key runs for video-effect knobs, also normalized to the clip.
- The project JSON model serializes clip keys and effect-key runs. Existing wire decoders tolerate older named easing values and discard malformed key entries rather than failing an entire project open.

No parallel animation document or UI-owned keyframe store was introduced. Undo, Redo, save, and reopen continue to use the canonical project snapshot/history and existing project serialization.

## 2. Deterministic interpolation and easing

`KeyEase` is a four-number cubic-Bezier timing function `[x1, y1, x2, y2]`. The engine normalizes control-point X coordinates, rejects non-finite values, and supports the Linear, In, Out, and In-Out presets. Y coordinates may overshoot to support elastic-like custom timing curves without adding a separate 3D or skeletal animation model.

Clip and effect parameter evaluation continues through the canonical track evaluators:
- `Clip::value_at(property, at)` samples a typed clip property against its static base value.
- `AppliedFilter::value_at(parameter, at, fallback)` samples one effect parameter against the effect's stored parameter/default.
- The renderer and export chain use the same model evaluators to construct per-frame transforms, opacity, masks, shader parameters, and audio volume.

Native session sampling APIs now expose these exact evaluations to the active application coordinator in timeline microseconds. The editor does not derive a competing value for the displayed playhead sample. The on-screen curve path is a lightweight visual guide; the displayed sampled value remains native.

## 3. Native keyframe transactions and application boundary

The active application path now includes:
`EditorScreen → EditorViewModel → EditorCoordinator → LegacyEditorCoordinator → LegacyAnimationMutationExecutor → MobileSession`

Typed coordinator mutations cover:
- Setting/updating one or more clip property keys.
- Removing one clip key or clearing an entire clip property track.
- Setting/updating an effect parameter key, removing an individual key, or clearing the parameter's full key run.

Effect updates carry the stable effect package ID and parameter name. The native session resolves the current chain entry under the project lock before building `SetEffectKey`, `ClearEffectKey`, or `ClearEffectKeys` commands, so reordering the chain cannot silently target a different effect. A multi-key effect update is applied as one command transaction.

Clip keyframe batches use the canonical `Command::Batch` payload, not a raw JSON array. This keeps multi-key edits atomic and preserves the native gesture identity. The coordinator records the resulting complete project snapshot through its canonical mutation/history boundary; slider and Bezier-handle drags carry one gesture ID so each drag is one user-facing Undo step.

## 4. Editor controls

The existing Animations panel keeps its In, Out, Combo, and Loop shelves. A new Curves mode provides:
- Property tabs for 2D scale, X/Y offset, rotation, opacity, volume, and mask values when the clip has a mask or saved mask keys.
- A timeline-fraction/value graph, add-at-position interactions, and a value slider for the playhead key.
- Add/update, remove-current-key, and clear-property-track actions.
- Linear, In, Out, and In-Out easing presets.
- Four custom cubic-Bezier controls (X1, Y1, X2, Y2), with X constrained to 0..1 and Y allowed to overshoot from -1..2.

The Effect Adjust panel is also keyframe-aware:
- Each knob displays the native sampled value at the playhead and indicates whether a key exists there.
- Users can add/remove the playhead key, clear the parameter track, and tap the mini curve to add or update a key at another clip fraction.
- The selected key exposes the easing presets and custom Bezier handles.
- Reset clears that parameter's animation track before restoring its package default.

Volume, opacity, and blend-opacity sliders now read the native sampled value. When the property already has a key track, dragging edits the key at the current clip fraction (preserving the nearby key's ease where applicable); otherwise the existing static-property workflow remains unchanged.

## 5. 2D scope and verification boundary

The animation model remains 2D: no 3D scene graph, camera, skeletal rig, or 3D transform was added. Animation is stored as scalar clip/effect property tracks and sampled over clip-relative time.

**Not verified in this phase:** Rust/Kotlin compilation, Gradle build, unit/integration tests, generated UniFFI binding compatibility, APK execution, frame-by-frame visual parity, and real-device Undo/Redo behavior. No build, tests, APK, benchmark, device check, or CI was run. All executable verification remains deferred to Phase 11.
