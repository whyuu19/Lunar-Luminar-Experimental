# Phase 2 — Native mutation and history ownership audit

**Status:** Source audit completed for the principal Kotlin mutation dispatcher, the result-bearing adapter, and the native session transaction helpers. This is an inventory and migration design, not a declaration that every path has been exhaustively traced through every UI caller. Canonical Undo/Redo migration remains blocked.

**Scope:** `LegacyEditorCoordinator.applyMutation`, `LegacyTimelineExecutionAdapter`, `LegacyTimelineCommandBridge`, `MobileSession` transaction helpers and representative native command modules in the pinned source tree.

## Executive conclusion

Do **not** transfer Undo/Redo ownership to `ProjectWorkspace` yet.

The five operations routed through `LegacyTimelineExecutionAdapter` are Split, Duplicate, Trim, Move, and Delete. They produce a before/after receipt and can be reconciled into the canonical mirror when the bridge accepts it. They do not represent the whole mutation surface.

The main dispatcher still executes many other timeline-affecting operations directly on `MobileSession`: property patches and batches, keyframes and animation batches, speed/speed curves, audio reattachment, transforms, timeline extras, caption entry/import, range cuts, cutout strokes, video-quality patches, restacking, backgrounds, loudness matching, media placement/replacement/reverse, canvas and collage operations, text/shape/layer placement, main/overlay conversion, audio extraction, freeze, and main-track fill operations. Some composite flows call multiple session methods and publish only the final `TimelineView`.

Consequently, the canonical workspace is a **partial shadow mirror**. A non-adapter mutation triggers `synchronize`, which replaces the snapshot and clears canonical shadow history. Native `MobileSession` remains the physical mutation and user-facing history authority.

## Verified source facts

### Kotlin routing boundary

The coordinator's result-bearing adapter branch handles exactly:
- `SplitClips`
- `DuplicateClip`
- `TrimClip`
- `MoveClip`
- `DeleteClips`

All other `EditorMutation` branches in the inspected dispatcher bypass that adapter and call `MobileSession` or `applyLegacyPayload` directly. The coordinator then calls canonical `synchronize(updated.toPresentation())` whenever no accepted adapter receipt was retained. This is why shadow history is cleared after those paths.

The adapter receipt includes operation, typed mutation, before and after `TimelineView`, created/removed clip-ID sets, backend-created ID, and explicit lineage. The bridge's `ReplaceTimelineState` reconciliation is deliberately constrained to the existing track identity/configuration set; it is not a general project/asset/track mutation importer.

### Native transaction and gesture semantics

The native session source documents and implements these important boundaries:

1. `MobileSession.run(commands)` locks the session and delegates to `apply_all_with_outcome`, then increments the session revision and returns a new view.
2. `apply_all_with_outcome` converts multiple commands into one `Command::Batch`, applies the command within a gesture name, then may apply main-lane packing and linked-clip follow-up moves under that same gesture. The returned outcome is the primary command outcome; packing/linkage outcomes are not merged into a complete public receipt.
3. The main-lane packing and linkage follow-up are performed after the primary command succeeds. Their errors are currently ignored at those call sites. This must be treated as a transaction/consistency concern for future ownership migration, not assumed to be a fully reported atomic receipt.
4. `place_many` may separately apply lane insertion, placement commands, and follow-up commands under one gesture, then ends the gesture. It is one user history group, but the intermediate native calls are not exposed as one canonical command receipt.
5. Duplicate on main and overlay/effect rows is a multi-command gesture: create the clip, copy its look, then end the gesture.
6. `cut_ranges` performs multiple split/remove operations under one gesture. A range cut is therefore a compound history unit, not equivalent to a sequence of unrelated user-visible undo entries.
7. `add_sticker` similarly combines lane creation, clip creation, trim, and transform under one gesture.

The engine's session comment states that each operation is one undo step and that adding a lane plus placing a clip is folded into one gesture. The implementation has explicit `end_gesture` boundaries for compound flows. A future canonical history model must preserve these user-visible grouping boundaries, not merely count calls to `MobileSession`.

## Mutation inventory from the inspected coordinator

| Mutation family | Current route | Canonical receipt/reconciliation |
|---|---|---|
| Split / duplicate / trim / move / delete | `LegacyTimelineExecutionAdapter` | Yes, conditional on bridge acceptance |
| Single clip property patch | `applyLegacyPayload` → native apply | No; full resnapshot |
| Track mute | `applyLegacyPayload` → native apply | No; full resnapshot |
| Multi-clip property batch | `MobileSession.applyBatch` | No; full resnapshot |
| Main-track reorder | Native `reorderMain` | No; full resnapshot |
| Arrange / restack / layer reach | Direct native methods | No; full resnapshot |
| Keyframe toggle / set / animation batch | Direct native methods or apply/applyBatch | No; full resnapshot |
| Speed / speed curve | Native apply payload | No; full resnapshot |
| Audio reattach / loudness match | Direct native methods or payload | No; full resnapshot |
| Rotation / transform / timeline extras | Native apply payload | No; full resnapshot |
| Caption entry / import / auto split | Direct native methods | No; full resnapshot |
| Cut timeline range | Native compound range-cut method | No; full resnapshot |
| Cutout stroke / video quality | Native payload or batch | No; full resnapshot |
| Clip/project background / canvas size | Direct native methods | No; full resnapshot |
| Add media to main / overlay / audio / sticker | Import then native placement | No; full resnapshot |
| Replace media / reverse | Direct native methods | No; full resnapshot |
| Collage / AutoCut creation | Multi-call composite native flow | No; full resnapshot |
| Add shape / text / effect layer | Native placement helpers | No; full resnapshot |
| Move clip to overlay / main | Direct native conversion methods | No; full resnapshot |
| Extract audio / freeze frame | Direct native methods | No; full resnapshot |
| Set main clips fill | Native property batch | No; full resnapshot |
| Async processing callbacks that publish a new timeline | Processing method then `publishLegacyTimeline` | No; snapshot replacement |

This table describes the coordinator routing observed in source; it does not claim every listed operation has been traced to every internal Rust command arm.

## Concrete blockers and risks

### 1. Incomplete adapter coverage

A large part of the dispatcher bypasses the result-bearing adapter. Migrating history now would leave those operations with no canonical command entry or reliable inverse.

### 2. Incomplete transaction receipt

The current receipt covers clip identity and timeline snapshots for five operations. It does not express:
- created/deleted/modified track identities;
- imported or changed media assets;
- project format/canvas changes;
- all clip property/effect/keyframe mutations as typed field deltas;
- main-lane packing and linked-clip side effects as separately attributed changes;
- whether a compound operation completed all substeps or partially failed.

### 3. Native compound history grouping

A single user action may consist of several native calls grouped by a gesture. Conversely, a direct `applyBatch` may be one command batch. Canonical history must model the user operation boundary and its full resulting state, not mirror low-level method call count.

### 4. Side effects and ignored follow-up failures

Native `apply_all_with_outcome` runs main-lane packing and linked-clip follow-up after the primary command, under the same gesture. The follow-up results are not currently combined into the primary outcome and their errors are ignored. A canonical receipt must either capture the final authoritative state plus complete transaction status or the native API must make rollback/failure semantics explicit.

### 5. Asset and project metadata ownership

Imports, media replacement, canvas changes, backgrounds, collage metadata, and timeline extras can mutate state outside the current timeline-only replacement command. `ReplaceTimelineState` intentionally rejects structural track changes and does not reconcile the full project/media bin. It must not be widened casually to hide these missing contracts.

### 6. Undo/Redo dual-stack divergence

The canonical workspace can hold shadow entries for accepted five-operation receipts, but native Undo/Redo is still invoked by the coordinator. Native history changes trigger full mirror synchronization and clear the canonical journal. The two histories are not aligned and must never be presented as interchangeable.

## Recommended migration sequence

1. **Keep native history authoritative.** Do not change UI Undo/Redo routing or expose canonical history as the user-facing source.
2. **Build a complete mutation catalogue.** For every `EditorMutation`, map the UI entry point, coordinator branch, Kotlin binding, MobileSession method, Rust command(s), implicit side effects, gesture start/end, and error behavior. Include non-dispatch processing callbacks and import/bin mutations where they affect the project.
3. **Define a transaction envelope.** It should contain before/after project-level snapshots (not just timeline rows), typed requested intent, actual applied/rejected outcome, created/removed/modified clip and track identities, asset changes, side effects, gesture/transaction ID, and rollback status. Native-generated identities must be explicit.
4. **Route every mutation through one application boundary.** The boundary may delegate to native during transition, but direct coordinator-to-session mutation calls should be removed only after equivalent adapters and receipts exist. Keep read/playback/export methods separate from mutations.
5. **Preserve gesture grouping.** One user gesture or composite action must map to one canonical history entry. Explicitly cover range cuts, duplicate-with-style-copy, lane-create-and-place, sticker placement, collage creation, AutoCut, and multi-property batches.
6. **Make native side effects observable.** Main-lane packing and linkage changes must be included in the transaction result. Replace ignored follow-up failures with an explicit failure/rollback or a clearly represented partial-commit outcome.
7. **Reconcile the full project.** Add revision-checked commands for track lifecycle/order/configuration, media-bin/assets, project format/background/timeline extras, and all canonical clip properties. Keep strict validation and stable identity rules.
8. **Introduce a single history coordinator only after parity.** During a controlled transition, every mutation and undo/redo must update both representations from one transaction result. Do not allow independent stacks to accept separate user actions.
9. **Phase 11 verification gate.** Only after all development phases are complete: compile, run unit/integration tests, test native/canonical round-trips and undo/redo across every mutation family, verify failure rollback, then run CI/device/APK checks. Until then, source-only review is allowed and no executable verification is performed.

## Acceptance criteria before canonical Undo/Redo migration

- Every mutating `EditorMutation` and every non-dispatch project mutation has a documented route and owner.
- No timeline/project mutation bypasses the transaction boundary.
- Receipts capture full project state effects, including tracks, assets, metadata, packing and linkage.
- Every created identity and every lineage relationship is explicit; no inference from list order or ID deltas.
- One user action/gesture maps to exactly one canonical history entry.
- Native and canonical revisions advance coherently, including no-op and failure cases.
- Native follow-up side effects cannot fail silently after a primary mutation commits.
- Undo and redo restore identical full project state, not merely the visible clip rows.
- Rejected transactions leave both native and canonical state unchanged, or return an explicit recoverable partial-commit result.
- All executable checks remain deferred until Phase 11.

## Verification boundary

This audit used repository source inspection only. No build, Gradle task, test, APK, benchmark, device check, or CI run was performed. It does not certify compilation or runtime behavior.



## Complete mutation catalogue — source audit step completed

The full typed mutation and out-of-dispatch project mutation inventory is now recorded in [docs/PHASE-2-MUTATION-CATALOG.md](PHASE-2-MUTATION-CATALOG.md). The catalogue identifies receipt coverage, direct native routes, payload/batch paths, composite flows, asynchronous processing callbacks, resource mutations, gesture boundaries, and unresolved questions. This completes the inventory step only; transaction-envelope implementation and history migration remain pending. No UI or executable code changed. No build/test/CI/device/APK verification was run; all executable verification remains deferred to Phase 11.


## Transaction envelope design increment

Added the application-owned `EditorMutationTransaction` contract. It distinguishes full-project snapshots from timeline-only and unavailable evidence; tracks clip/track/asset identity deltas separately from explicit lineage; carries native/canonical revision ranges; models gesture grouping; records side-effect outcomes; and distinguishes applied, rejected, partial, cancelled, and rolled-back outcomes. The contract is independent of MobileSession and TimelineView.

This is intentionally definition-only: no mutation path emits or consumes it yet. The current five-operation receipt remains a narrower transitional type. Do not migrate Undo/Redo or claim full project transaction coverage until producers can populate the complete envelope and all mutation routes use one boundary. Source-marker audit: 8/8 targeted checks passed; no compilation or runtime verification was performed.


## Application mutation execution boundary — first vertical slice

**Implemented:** `EditorMutationExecutionBoundary` now wraps all requests entering `EditorIntent.ApplyMutation` in `LegacyEditorCoordinator`. The existing `when (EditorMutation)` remains in the legacy adapter and is not yet replaced with a canonical executor.

Each successful dispatch records transaction ID, typed intent, USER origin, before/after native and canonical revisions, and a timeline-projection evidence description. It does not create a synthetic `ProjectSnapshot`. The five timeline receipt-backed operations contribute partial created/removed clip identity deltas and explicit split/duplicate lineage. All other typed mutations explicitly report identity evidence as unavailable.

The available gesture token is retained when present, but every transaction's group boundary is `UNMAPPED` until the UI gesture lifecycle, repeated mutation calls, and `EndGesture` are correlated. This avoids converting an arbitrary call boundary into an Undo entry.

Failures and cancellation are recorded with unavailable post-state evidence and an unknown possible-side-effect marker. The original exception/cancellation is rethrown. No rollback is claimed.

**Not covered yet:** direct project-affecting `EditorCoordinator` methods outside `EditorMutation` (mute/linkage, resource import/removal, font/look operations) and asynchronous processing callbacks that publish replacement timelines. Those routes still need to join this boundary with origin, cancellation, partial-completion, and callback-correlation semantics.

This is source-level integration only. Native `MobileSession` continues to own undo/redo. No UI, build, test, CI, APK, or device behavior was changed or verified; Phase 11 remains the sole verification phase.


## Direct coordinator and asynchronous operation integration

The application transaction boundary now covers project-scoped direct coordinator operations outside the sealed dispatcher: `setLinkage`, `setMuted`, `importMedia`, `importLookFromUri`, `importLook`, `removeLook`, `addFontFromPath`, and `removeTranscriptPauses`. Project/resource evidence is marked unavailable where the legacy API does not expose an authoritative complete-project or resource snapshot. Look/catalog calls made without an open project session retain their previous behavior; no fake project ID is generated.

Callback-driven operations now create an `InProgress` transaction and close it at the actual callback boundary: `smoothSlowMotion`, `removeFlicker`, `autoReframe`, `stabilize`, `removeBackground`, `autoCaptions`, `autoLyrics`, `speakText`, `textToSpeech`, `enterCaptionsSpoken`, `readSmartStrokes`, `bodyEffect`, `isolateVoice`, `motionBlur`, `enhance`, `track`, and `cameraTrack`. The progress callback is forwarded without changing its payload. Terminal success records `Applied`; callback/start failure records conservative `PartiallyApplied`; native cancellation records `Cancelled`.

Cancellation APIs are correlated with their pending operation IDs. If a completion arrives after cancellation, the timeline is still published for the same live project session and the transaction is upgraded to `PartiallyApplied`, since native cancellation cannot prove that work already in flight was rolled back. A late callback from a released/replaced project session is ignored. At coordinator release, pending requests are recorded as uncertain/partial before the session is destroyed.

Read-only transcription, beat detection, and metadata/catalog queries remain outside edit mutation history. Speech-model downloads are now recorded as SYSTEM-origin resource transactions when a project session is active; out-of-session downloads remain unscoped. Save/close persistence lifecycle remains a separate application/resource concern, not a canonical project edit command.

This integration adds lifecycle observability, not full native transaction evidence. The current callback surface returns at most a timeline projection, not a complete project snapshot. Assets, resources, all changed clip properties, side effects, rollback, and gesture grouping still require backend support and explicit correlation. The `MobileSession` history owner is unchanged.


### Phase 2 — active editor entry-point audit (critical wiring caveat)

A source audit found that the application transaction boundary is implemented in the coordinator route, but the configured Android launch path still selects `CapCraftApplication → MainActivity → EditorScreen → EditorViewModel → MobileSession`. The manifest names `CapCraftApplication`; `MainActivity` waits for its `engine`; and `EditorScreen` constructs the legacy `EditorViewModel` directly. The `LunarLuminarApplication.createEditorWorkspace` factory and `LegacyEditorCoordinator` route are not selected by that inspected launch path.

The active UI currently passes native gesture labels such as `speed`, `volume`, `opacity`, `fadein`, `fadeout`, `basic-x`, `basic-y`, `basic-zoom`, and `basic-rotate` through `EditorViewModel.command/patch`, then calls `EditorViewModel.endGesture()` at slider/ruler completion. Those labels are not application transaction IDs, and the active UI does not demonstrate dispatch through `EditorIntent.EndGesture`.

Accordingly, the previously implemented application transaction boundary should be understood as **coordinator-route coverage only**, not yet active-screen coverage. Actual gesture mapping and canonical history migration are blocked until the configured application composition root and active editor screen/ViewModel are migrated to the coordinator/port route. The application roots have now been unified: `CapCraftApplication` keeps the `engine` startup contract and exposes the editor service factory, while `LunarLuminarApplication` is a compatibility subclass. The manifest remains unchanged. `MainActivity` and `EditorScreen` still do not call that factory, so the active ViewModel route remains to be migrated. See `docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md`. See [docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md](docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md) for the verified source path and safe migration order.

No UI redesign or engine behavior was changed in this audit. No build/test/CI/APK/device verification was run; Phase 11 remains the only verification phase.

## Update — gesture lifecycle and history authority (2027-01-02)

Phase 2 remains **IN PROGRESS**.

The UI-to-application gesture path now carries explicit IDs from pointer/slider start through matching updates and end/cancel for the audited transform, speed, volume, opacity, fade, text, effect, quality, mask, color-adjustment, retouch, chroma, shape, preview, and cutout controls. Gesture begin/apply/end dispatch is serialized by the application coordinator; history-group boundaries distinguish `BEGIN`, `CONTINUE`, `END`, and `CANCEL`. Slider and pointer cancellation paths clear transient previews and avoid reporting a normal end.

The native undo/redo implementation remains authoritative. The canonical transaction journal is still a partially aligned shadow and must **not** be described as the user-facing Undo/Redo authority. Snapshot reconciliation can invalidate that shadow, and the end/cancel metadata does not yet constitute a complete durable canonical history record.

**Still open:** complete the control-to-mutation gesture coverage audit, persist/reconcile group closure as durable transaction history, map every supported mutation to canonical reversible commands and receipts, and only then evaluate replacing native history.

Builds, tests, APK generation, and CI remain deferred until Phase 11.

## Follow-up — scoped gesture IDs (2027-01-02)

The audited slider and pointer call sites now close the same gesture ID they opened. This includes text/effect/filter/quality controls, transforms, masks, color adjustment, retouch, chroma, shape, speed, volume, opacity/fades, preview transforms, and canvas cutout/graph interactions. Cancellation paths clear transient previews and send `CANCEL`; no-op graph taps do not close unrelated groups. Overlapping groups are tracked independently, and closing an older group no longer moves the global latest-transaction pointer backward.

This remains transaction metadata, not a complete durable canonical history journal. Native Undo/Redo is still authoritative. Full reversible-command/receipt coverage and durable history grouping remain open. Phase 2 stays **IN PROGRESS**; builds/tests/CI remain deferred until Phase 11.


## Revalidation — canonical snapshot-backed Undo/Redo (2027-01-02)

The earlier statements that native `MobileSession` history remains the Undo/Redo authority are historical and are superseded by the current implementation:

- Every accepted synchronous typed mutation and direct project/resource mutation captures full native project state before and after execution, then records it as a canonical `ReplaceProjectSnapshot` command.
- `MobileSession.project_snapshot()` atomically captures the `TimelineView` and serialized complete native document under one lock. The serialized record includes project-name metadata; it is retained in the canonical snapshot as an opaque native payload so undo/redo does not reconstruct a partial project from UI presentation fields.
- Canonical Undo/Redo reads the stored native payload, restores it into the single active native session, clears native history, updates the immutable presentation, and emits a transaction receipt through the same execution boundary.
- Unique gesture IDs, serialized UI dispatch, and history-group coalescing preserve slider/pointer edits as grouped canonical history entries when their updates are contiguous.
- Async processing creates an in-progress transaction, serializes terminal publication with normal editor mutation dispatch, captures full project state on completion/failure/cancellation/release, and retains cancellation/late-callback uncertainty rather than claiming rollback. Undo/Redo is guarded while processing or terminal reconciliation is pending.
- Full project snapshots are authoritative for restoration; identity deltas remain marked partial where the typed presentation model cannot name all unplaced assets or empty native tracks. This is an evidence limitation, not a loss of native restore state.

This is source-level implementation evidence only. The final active-entrypoint/gesture/feature-port audit remains open. No build, test, Gradle, APK, benchmark, device check, or CI run has been performed; executable verification remains deferred to Phase 11.


## Revalidation — gesture queue ordering and atomic non-gesture operations (2027-01-02)

The UI-to-coordinator gesture path now queues BEGIN, mutation updates, and END/CANCEL in callback invocation order. ViewModel dispatch launches start with CoroutineStart.UNDISPATCHED before entering the shared FIFO mutex, preventing a later coroutine launch from acquiring the mutex ahead of an earlier pointer callback that has not yet been scheduled. The coordinator still serializes native execution and terminal gesture closure.

Direct project/resource operations and callback-driven async operations have no pointer gesture. Their transaction history boundary is now ATOMIC, rather than UNMAPPED. Pointer/slider mutations retain their unique generated gesture IDs and coalesce into one canonical history frame while revision-contiguous.

Canonical ProjectWorkspace history remains the user-facing Undo/Redo owner. Full native project JSON is retained in each canonical snapshot for lossless restore; the native session's own history is cleared after reconciliation. The transaction journal is observability only and now retains at most 64 recent records to avoid unbounded accumulation of full snapshot evidence.

The canonical snapshot protects project-document state, but it does not by itself prove cleanup or rollback of every generated/imported file outside that document. Exact file identity, orphan cleanup policy, and rollback semantics for external media/font/look/derived-file side effects remain open and must be addressed before Phase 2 closure.

No build, Gradle, test, APK, benchmark, device check, or CI was run. Executable verification remains deferred to Phase 11.


## Follow-up — timeline failure adapter and resource receipts (2027-01-02)

Timeline execution now owns its own failure observation. LegacyTimelineMutationCoordinator captures the before/after native timeline on failure or cancellation and emits known partial track/clip effects through MutationFailureEvidence. LegacyEditorCoordinator only delegates execution, stores an accepted receipt, and continues with the single full-project canonical transaction boundary.

Project-level resource operations now attach their returned identity details to the transaction side-effect record: importMedia records the resulting project-local file path; look imports record the native resource ID; font imports record the resolved family and source path. These details make the external-resource effects observable even where no timeline clip identity is created.

Effect package, font, still-frame analysis, and effect-preview reads were also moved behind application/ViewModel ports. UI code now consumes application presentation types rather than core package types for these surfaces. This reduces the remaining gap between the canonical project transaction and non-timeline resource operations, but it does not yet implement garbage collection or rollback of external files. Imported/generated files must remain available for redo and project reuse; their eventual retention/cleanup policy remains an explicit Phase 2 review item.

No executable checks were run; the Phase 11-only verification gate remains unchanged.


## Final Phase 2 history/transaction closeout (2027-01-02)

The final implementation audit confirms the following source-level contract:

1. All 50 typed EditorMutation variants route through the typed dispatcher and specialized executors.
2. Every successful project mutation is reconciled against a complete native project snapshot and recorded in canonical ProjectWorkspace history. Failure/cancellation paths preserve observed partial state, identity deltas, and explicit UNKNOWN effects where native evidence cannot prove a result.
3. Canonical ProjectWorkspace history is the user-facing Undo/Redo authority. Native history is cleared after canonical reconciliation and is not used as a second history authority.
4. Gesture IDs originate at actual UI gesture boundaries, correlate through updates and terminal events, and enter the FIFO mutation queue in callback invocation order. Non-gesture direct and async operations use atomic history boundaries.
5. Imported/generated file identities and source paths are retained in mutation receipts. External project files are intentionally retained through Undo/Redo and cleaned only with project deletion/trash lifecycle; no unsafe eager deletion is performed.
6. Editor UI source no longer imports core/native session types or engine dispatchers. Presentation records and application ports provide package, font, media-analysis, preview, and mutation services.

Phase 2 implementation is **COMPLETE at source level**. This is not a claim of successful compilation or runtime validation: builds, tests, Gradle, APK packaging, device checks, and CI remain deferred to Phase 11 by project instruction.


### Closeout hardening addendum

External-resource failure receipts now retain source URI/path metadata; compound import receipts preserve the path together with observed asset IDs. Media import, generated drawing/sticker/sound assets, and cover persistence use temporary-file writes with final same-directory rename. Look imports use isolated temporary files, and failed voiceover recordings are deleted. These measures ensure failed file creation does not silently leave a partially written asset that appears complete.

The retention policy remains unchanged: project files are not removed by Undo/Redo, and project deletion/trash lifecycle is responsible for eventual cleanup.


### No-op failure preservation

The final failure-path audit removed history-reset fallbacks when a failed operation produces no native project change. In that case the existing canonical snapshot is retained; it is no longer passed through synchronize(), which previously could clear the user's prior Undo/Redo entries. If a real partial native change is observed, it is still committed as a separate canonical snapshot with failure evidence.
