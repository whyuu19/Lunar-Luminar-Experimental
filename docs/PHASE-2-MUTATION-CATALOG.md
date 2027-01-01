# Phase 2 — complete application mutation catalogue

**Catalogue status:** Source-inspected for the complete `EditorMutation` sealed hierarchy, every branch in `LegacyEditorCoordinator.applyMutation`, and the additional project-affecting methods exposed by `EditorCoordinator`. This is a route inventory, not a claim that every internal native/Rust command arm has been audited. Native/canonical ownership migration remains blocked.

**Primary sources**
- `application/editor/EditorCoordinator.kt` — typed mutation hierarchy and application-facing operations.
- `application/legacy/LegacyEditorCoordinator.kt` — dispatch routing, direct MobileSession calls, async processing callbacks, publish/resnapshot behavior.
- `application/legacy/LegacyTimelineExecutionAdapter.kt` and `LegacyTimelineCommandBridge.kt` — current five-operation receipt path.
- `capcraft-android/src/session.rs` — native session transaction, gesture, history, placement and media-bin behavior.

## 1. Routing rules observed

- **Adapter + receipt:** SplitClips, DuplicateClip, TrimClip, MoveClip, DeleteClips.
- **Direct native mutation:** all other `EditorMutation` branches.
- **Payload mutation:** a typed operation is serialized to a native JSON command and sent through `MobileSession.apply`.
- **Batch mutation:** multiple JSON commands are sent through `applyBatch` or a single `apply` payload containing a batch.
- **Composite native flow:** one coordinator branch calls multiple MobileSession methods and publishes only the final TimelineView. Unless the native methods explicitly share a gesture, this must not be assumed to be one undo step.
- **Async processing:** native processing callbacks can publish a new TimelineView through `publishLegacyTimeline`; this currently resets the canonical mirror rather than producing a typed canonical receipt.
- **Non-timeline project mutation:** media-bin, font, background, canvas, collage, timeline extras and project-level state may change even if clip rows alone appear unchanged.

## 2. Complete EditorMutation inventory

| Typed mutation | Current coordinator route | Receipt | Important effects / migration notes |
|---|---|---:|---|
| `UpdateClipProperties` | JSON `updateClip` via `apply` | No | Arbitrary clip properties; optional gesture ID. |
| `SetTrackMuted` | JSON `setTrackFlag` via `apply` | No | Track configuration, not just clip rows. |
| `DeleteClips` | Timeline execution adapter | Yes | Native-created/removed IDs and receipt reconciliation. |
| `RestackClip` | `MobileSession.restack` | No | Layer ordering/stack semantics. |
| `SetClipBackground` | `MobileSession.setClipBackground` | No | Clip-level background metadata. |
| `SetProjectBackground` | `MobileSession.setBackground` | No | Project-level background. |
| `SetClipLoudnessMatch` | `MobileSession.matchLoudness` | No | Clip audio processing/property state. |
| `EnterCaptions` | `MobileSession.enterCaptions` | No | Caption track/clip creation; likely compound placement. |
| `CutTimelineRange` | `MobileSession.cutRange` | No | Compound range cut; multiple native split/remove effects under a user action. |
| `AddCutoutStroke` | JSON `addCutoutStroke` via `apply` | No | Clip mask/stroke data may live outside timeline presentation. |
| `ApplyVideoQualitySettings` | One native `apply` containing updateClip + setTimelineExtra | No | Two related project mutations grouped in one native command batch. |
| `UpdateClipPropertiesBatch` | `MobileSession.applyBatch` of updateClip commands | No | Multi-clip atomic intent; needs one canonical history entry. |
| `SetClipKeyframes` | `MobileSession.apply` with command list + optional gesture ID | No | Keyframe property data and gesture grouping. |
| `SplitClips` | Timeline execution adapter | Yes | Exact per-source split lineage from native API. |
| `DuplicateClip` | Timeline execution adapter | Yes | Explicit source-to-created-clip lineage. |
| `TrimClip` | Timeline execution adapter | Yes | Identity-preserving timing mutation. |
| `ReorderMainClip` | `MobileSession.reorderMain` | No | Main-lane ordering and potential automatic repacking. |
| `MoveClip` | Timeline execution adapter | Yes | Canonical bridge supports existing track set only. |
| `ArrangeClip` | `MobileSession.arrange` | No | Relative z/layer ordering. |
| `SetLayerReach` | `MobileSession.setReach` | No | Effect/layer scope metadata. |
| `ToggleClipKeyframe` | `MobileSession.toggleKeyframe` | No | Keyframe set mutation. |
| `SetLastingText` | `MobileSession.lastingText` | No | Text duration/lasting semantics. |
| `AutoSplitText` | `MobileSession.autoSplitText` | No | Compound text/caption split and possible clip creation/removal. |
| `SetClipSpeed` | JSON `setClipSpeed` via `apply` | No | Optional gesture ID; may trigger main-lane packing. |
| `SetClipSpeedCurve` | JSON `setClipSpeedCurve` via `apply` | No | Speed curve data and timing effects. |
| `ApplyClipAnimation` | Native `applyBatch` of clear keys, set keys, updateClip, setTimelineExtra | No | Multi-domain compound edit; must be one canonical history entry. |
| `ReattachAudio` | JSON `reattachAudio` via `apply` | No | Audio linkage/media relationship. |
| `SetClipRotation` | JSON `setClipTransform` via `apply` | No | Transform property. |
| `SetTimelineExtra` | JSON `setTimelineExtra` via `apply` | No | Project-level extensible metadata. |
| `AddMediaToMain` | Import each path, then `addToMain` | No | Media-bin changes plus clip/track placement; may alter canvas on empty project. |
| `AddOverlayFromPath` | Import, then `addOverlay` | No | Media-bin plus possible new overlay track and clip. |
| `AddAudioFromPath` | Import sound, then `addAudio` | No | Media-bin plus audio lane/clip. |
| `AddStickerFromPath` | Import, then `addSticker` | No | Media-bin plus possible lane insertion, placement, trim/transform. |
| `ReplaceClipMedia` | `MobileSession.replaceMedia` | No | Asset identity/source changes on existing clip. |
| `ReverseClip` | `MobileSession.reverse` | No | Derived media/file plus clip source/timing changes. |
| `SetBackgroundImage` | Import-free path reference, then set clip or project background | No | Project or clip background plus external path dependency. |
| `SetCanvasSize` | `setCanvas`, optionally then `layCollage` | No | Project format/canvas and potentially multiple clip transforms. |
| `SetCollageLayout` | Read collage, then `layCollage` | No | Multiple clip transforms/layout metadata. |
| `ImportCaptions` | `MobileSession.importCaptions` | No | Caption clips/tracks and possibly text assets. |
| `CreateCollageFromPaths` | Import up to 9, add main, set canvas, add overlays, lay collage | No | Multi-step compound operation; currently final view only and no transaction receipt. |
| `AddShape` | `MobileSession.addShape` | No | New shape/text-like clip and potentially new lane. |
| `AddText` | `MobileSession.addText` | No | New text clip and potentially new lane. |
| `AddLayer` | `MobileSession.addLayer` | No | New effect/layer clip and potentially new lane. |
| `MoveClipToOverlay` | `MobileSession.toOverlay` | No | Track migration; may create/remove/reorder tracks. |
| `MoveClipToMain` | `MobileSession.toMain` | No | Track migration plus main-lane packing. |
| `ExtractAudio` | `MobileSession.extractAudio` | No | New audio asset/clip and source linkage. |
| `FreezeClip` | `MobileSession.freeze` | No | Derived still asset and new/replaced clip(s). |
| `SetMainClipsFill` | Batch of `setClipTransform` commands | No | Current branch sends scale 1.0 for both boolean values; behavior needs separate product/source review, not silently “fixed” during architecture migration. |
| `CreateAutoCutFromPaths` | Import up to 20, add main, trim clips, batch transitions | No | Multi-stage compound edit; one visible action currently spans several native calls and possibly several native history boundaries. |

## 3. Additional project-affecting EditorCoordinator methods

These are outside the sealed `EditorMutation` dispatcher and must be included in the same future transaction inventory.

| Application method | Observed native behavior | Classification |
|---|---|---|
| `setMuted` | Calls legacy core `setMuted` | Project/timeline state; direct path outside typed mutations. |
| `setLinkage` | Calls legacy core `setLinkage` | Project linkage setting; may affect linked clip behavior. |
| `importMedia` | Copies/imports URI through platform Media helper | Project media-bin mutation outside MobileSession receipt. |
| `importLook` / `importLookFromUri` | Imports look/LUT through legacy core | Project look/resource mutation. |
| `removeLook` | Removes project look through legacy core | Project resource mutation. |
| `addFontFromPath` | Calls `MobileSession.addFont`, then reads view | Project font resource mutation; does not currently synchronize canonical bridge. |
| `removeTranscriptPauses` | Calls native removePauses and publishes returned view | Compound timeline mutation plus transcript result. |
| `smoothSlowMotion` | Async native processing; callback publishes returned TimelineView | Derived media/timeline mutation. |
| `removeFlicker` | Async native processing; callback publishes returned TimelineView | Processing/effect mutation. |
| `autoReframe` | May set canvas, then async native reframe | Project format plus clip transform mutation. |
| `stabilize` | Async native processing; callback publishes returned TimelineView | Derived media/effect mutation. |
| `removeBackground` | Async native processing; callback publishes returned TimelineView | Mask/background processing mutation. |
| `autoCaptions` | Async caption generation; callback publishes returned TimelineView | Batch caption/track/clip creation or replacement. |
| `autoLyrics` | Async lyric generation; callback publishes returned TimelineView | Batch text/caption creation or replacement. |
| `speakText` | Async speech generation; callback publishes returned TimelineView | Generated audio asset plus clip placement. |
| `textToSpeech` | Async speech replacement/generation; callback publishes returned TimelineView | Derived audio/source mutation. |
| `enterCaptionsSpoken` | Async speech/caption operation; callback publishes returned TimelineView | Compound generated speech and caption mutation. |
| `bodyEffect` | Async native effect; publishes callback result and immediate active view | Effect/layer mutation; callback timing needs transaction correlation. |
| `isolateVoice` | Async native processing; callback publishes returned TimelineView | Derived audio mutation. |
| `motionBlur` | Async native processing; callback publishes returned TimelineView | Effect/property mutation. |
| `enhance` | Async native processing; callback publishes returned TimelineView | Derived media/effect mutation. |
| `track` | Async tracking callback publishes TimelineView | Keyframe/transform tracking mutation. |
| `cameraTrack` | Async camera tracking callback publishes TimelineView | Transform/keyframe mutation. |
| `readSmartStrokes` | Native callback currently publishes returned TimelineView | Despite the name, its callback may return changed timeline state; verify semantics before classifying read-only. |

Cancellation methods are lifecycle controls rather than project edits, but their cancellation/rollback guarantees must be recorded alongside the corresponding asynchronous transaction: cancel speech, tracking, isolate voice, motion blur, enhance, stabilize, background removal, smooth slow motion, and deflicker. Model/font/package listing, transcript read, beat detection, preview reads, captions SRT export, playback, selection, and save are not classified as timeline mutations from the inspected call sites; save still persists project state and belongs to persistence ownership, not command history.

## 4. Native transaction and history facts to preserve

- `MobileSession.run` wraps a command vector into one command or `Command::Batch`, then applies it through `apply_all_with_outcome`.
- `apply_all_with_outcome` starts/uses a gesture, applies the requested command, then may apply main-lane packing and linked-clip follow-up inside that gesture.
- The primary command outcome is returned; packing/linkage follow-up outcomes are not merged into the public receipt. Their errors are ignored at the inspected call sites.
- `place_many` may insert a track, place one or more clips, and apply follow-up commands under one gesture before ending it.
- Native API `apply` accepts an optional gesture ID; calls with the same ID fold into one history step until `end_gesture`.
- The coordinator exposes `EditorIntent.EndGesture`, but gesture lifetime must be mapped from every UI gesture producer, not inferred solely from mutation payloads.
- `undo` and `redo` operate on the native `Session`; they are the current user-facing history owner.

## 5. Migration implications

The next architecture increment should not try to implement one canonical command per row in this catalogue immediately. First introduce an application-owned mutation registry/transaction boundary that can describe:
- user intent and typed operation;
- before/after full project snapshots or a sufficiently complete transaction delta;
- all created/removed/modified clip, track, asset and resource IDs;
- exact gesture/compound-operation identity;
- native side effects (packing, linkage, derived media, track creation);
- applied, rejected, partial, cancelled, and rolled-back outcomes;
- native and canonical revision before/after.

During transition, native execution may remain behind the boundary. The boundary must not claim canonical history authority until every project mutation path uses it and native side effects are fully represented.

## 6. Explicit unresolved items

- Full UI producer-to-`EndGesture` mapping for every drag/slider/multi-select interaction.
- Full Rust command mapping for every `MobileSession` method listed above.
- Native transaction/rollback behavior for every multi-call composite flow.
- Whether asynchronous callbacks can publish more than one intermediate/final timeline and how they correlate to one user intent.
- Whether imported media, fonts, looks, generated files and derived media are undoable or are persistent project resources independent of timeline history.
- Whether all paths consistently invoke main-lane packing and linkage follow-up.
- The `SetMainClipsFill` branch currently emits identical scale values for both boolean states; preserve as an explicit product/behavior issue until separately scoped.
- Whether `readSmartStrokes` is truly read-only in every backend path.

## 7. Verification boundary

This catalogue was produced by source inspection only. No build, Gradle task, test, APK, benchmark, device check, or CI was run. No UI or executable code was changed. All executable verification remains deferred to Phase 11.


## 8. Transaction envelope contract

The application-owned transaction vocabulary is now defined in `application/editor/EditorMutationTransaction.kt`. It captures a stable transaction/intent descriptor, mutation origin, explicit gesture/history boundary, independent native and canonical revision ranges, evidence coverage, clip/track/asset identity deltas, explicit clip lineage, side-effect status, and applied/rejected/partial/cancelled/rolled-back outcomes. The contract has three explicit evidence levels: complete project snapshots, timeline-projection-only evidence, and unavailable evidence. It deliberately has no MobileSession, TimelineView, Android framework, or native-handle dependency.

This is a **contract-only increment**. No dispatcher, executor, coordinator, or history path produces/consumes this envelope yet. Existing five-operation receipts remain unchanged and do not magically gain project-level coverage. No canonical Undo/Redo migration is authorized. A source-marker audit passed 8/8 targeted checks for the envelope fields and boundaries; this is not compilation or runtime verification. All executable verification remains deferred to Phase 11.


## Execution-boundary status

The sealed `EditorMutation` dispatcher is now wrapped by the application-owned `EditorMutationExecutionBoundary`. This centralizes transaction identity, intent, origin, revision metadata, evidence quality, and failure/cancellation recording while leaving the current legacy switch in place.

This does **not** mean all catalogue entries have complete receipts. Split, Duplicate, Trim, Move, and Delete still have the only accepted native timeline receipts, and those feed partial identity deltas. Other typed mutations provide only timeline-projection evidence with identity evidence unavailable. Direct coordinator methods outside the sealed dispatcher and asynchronous callbacks are not yet routed through the boundary. See `docs/PHASE-2-MUTATION-HISTORY-AUDIT.md` for the integration limits and next migration work.


## Direct coordinator and callback mutation routes — updated status

The project-scoped direct coordinator operations now pass through the application transaction boundary: linkage/mute settings, media URI import, look import/removal, font import, and transcript-pause removal. Calls that are global catalog operations made without an active project session remain unscoped rather than using a fabricated project identity.

The asynchronous route inventory is now instrumented at the callback lifecycle for smooth slow motion, flicker removal, auto reframe, stabilization, background removal, automatic captions/lyrics, speech generation, spoken captions, smart-stroke processing, body effects, voice isolation, motion blur, enhancement, tracking, and camera tracking. Corresponding native cancellation APIs close matching transactions. Transcription, beat detection, and catalog reads remain non-mutating operations.

The transaction record distinguishes `InProgress`, `Applied`, `PartiallyApplied`, and `Cancelled`. Late callback handling and session identity checks are implemented. These records still do not constitute complete project snapshots, full resource/asset deltas, native side-effect receipts, rollback proof, or mapped gesture groups.


Speech-model downloads also use a SYSTEM-origin asynchronous transaction when an editor project session is active. They remain resource operations rather than canonical project-edit commands; calls without an active project session do not receive a fabricated project identity.

### Phase 2 — active editor entry-point audit (critical wiring caveat)

A source audit found that the application transaction boundary is implemented in the coordinator route, but the configured Android launch path still selects `CapCraftApplication → MainActivity → EditorScreen → EditorViewModel → MobileSession`. The manifest names `CapCraftApplication`; `MainActivity` waits for its `engine`; and `EditorScreen` constructs the legacy `EditorViewModel` directly. The `LunarLuminarApplication.createEditorWorkspace` factory and `LegacyEditorCoordinator` route are not selected by that inspected launch path.

The active UI currently passes native gesture labels such as `speed`, `volume`, `opacity`, `fadein`, `fadeout`, `basic-x`, `basic-y`, `basic-zoom`, and `basic-rotate` through `EditorViewModel.command/patch`, then calls `EditorViewModel.endGesture()` at slider/ruler completion. Those labels are not application transaction IDs, and the active UI does not demonstrate dispatch through `EditorIntent.EndGesture`.

Accordingly, the previously implemented application transaction boundary should be understood as **coordinator-route coverage only**, not yet active-screen coverage. Actual gesture mapping and canonical history migration are blocked until the configured application composition root and active editor screen/ViewModel are migrated to the coordinator/port route. The application roots have now been unified: `CapCraftApplication` keeps the `engine` startup contract and exposes the editor service factory, while `LunarLuminarApplication` is a compatibility subclass. The manifest remains unchanged. `MainActivity` and `EditorScreen` still do not call that factory, so the active ViewModel route remains to be migrated. See `docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md`. See [docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md](docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md) for the verified source path and safe migration order.

No UI redesign or engine behavior was changed in this audit. No build/test/CI/APK/device verification was run; Phase 11 remains the only verification phase.

## Update — mutation evidence hardening (2027-01-02)

Phase 2 remains **IN PROGRESS**. The following implementation work is now present on `main`:

- Mutation execution is distributed across the composition, clip-structure, animation, batch-property, clip-state, and settings executors. The coordinator still owns dispatch and native-session orchestration.
- The transaction boundary accepts known partial side effects from failures and cancellation. Compound executors now preserve imported asset identities when exposed, observed clip/track identity deltas, and explicit `UNKNOWN` evidence where the native API does not expose exact resource IDs or rollback state.
- Composition paths now retain evidence for main/overlay/audio/sticker imports, collage and AutoCut sub-steps, audio extraction, freeze operations, and derived-media paths. The native duplicate path propagates failures when copied clip properties, in-points, media probing, or trimming cannot complete.
- Structure mutations such as arrange, reach, timeline-range cut, lasting-text, text splitting, and caption insertion snapshot the native timeline around failure. Animation/keyframe, batch-property, clip-state, and settings operations report their exact target clip/resource keys as unknown rather than silently implying rollback.
- Native follow-up errors from main-lane packing and linked-clip movement are propagated instead of being ignored.

**Still open:** these receipts are not a complete native resource/asset delta. Several derived-media and project-resource effects remain `UNKNOWN`; there is no complete rollback proof for every compound operation. Continue auditing the remaining native session helpers and every mutation family before declaring the transaction-evidence criterion complete.

Builds, tests, APK generation, and CI remain deferred until Phase 11.

## Follow-up — dispatch fallback and native error propagation (2027-01-02)

- The pure typed-mutation side-effect classifier now lives in `LegacyMutationEvidenceClassifier.kt`, outside the native-session coordinator.
- The coordinator wraps every legacy typed dispatch and preserves an executor-provided `MutationFailureEvidence`; legacy branches without specialized evidence fall back to the mutation's target/resource classification rather than losing all context.
- Exact clip and track identity deltas are captured from native before/after timeline snapshots where those snapshots are available. These remain partial identity evidence, not complete resource or rollback receipts.
- Native main-lane packing and linked-clip follow-up failures propagate to the caller. Duplicate clip look/property/media-copy steps also propagate serialization, media probe, missing target, and trim failures.
- Composition, clip-structure, animation, batch-property, clip-state, settings, and timeline mutation boundaries now preserve known or uncertain side effects for the audited failure paths.

**Remaining:** complete proof for every native resource/asset side effect, canonical reversible mapping for every mutation, durable history group closure, and full active-entrypoint extraction. Phase 2 remains **IN PROGRESS**. Builds/tests/CI remain deferred until Phase 11.


## Current source-level closeout (2027-01-02)

The earlier catalog notes describe the staged migration as it stood at their timestamps. The current active implementation has a typed route for all 50 EditorMutation variants. Success transactions capture complete native project snapshots and canonical identity deltas; compound failures carry observed sub-step evidence plus explicit uncertainty where the native operation cannot expose a final identity.

Asset/resource receipts cover source paths and returned identities for media imports, overlays, audio, stickers, collage, AutoCut, media replacement, background images, looks, and fonts. Reverse, freeze-frame, and audio extraction compare timeline media identities where the native projection exposes them. Project files are retained across Undo/Redo to preserve redo and project reuse, then removed with project deletion/trash lifecycle.

The final editor UI source audit found no remaining direct core/native session types or engine dispatcher dependencies in the UI tree. Native timeline execution/failure observation is isolated in LegacyTimelineMutationCoordinator; LegacyEditorCoordinator remains the single session owner and canonical transaction orchestrator.

**Phase 2 implementation is COMPLETE at source level.** Executable verification is intentionally deferred to Phase 11; no build, test, APK, device, or CI result is implied by this closeout.
