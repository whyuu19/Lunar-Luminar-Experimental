# Phase 2 — Timeline Engine

**Status:** Core implementation and compatibility command bridge integrated at source level; canonical backend/history ownership remains open  
**Started:** 2027-01-01  
**Branch:** `main`  
**Depends on:** Phase 1 Project Core  
**Verification policy:** no build, test execution, APK run, benchmark, or CI before Phase 11

## 1. Objective

Make timeline editing deterministic and frame-accurate while keeping `ProjectWorkspace` as the only owner of canonical project state. The engine evaluates timeline data; it does not decode media, render frames, or depend on Android/Compose types.

## 2. Implemented source

### Exact timebase

Path: `domain/time/TimelineTimebase.kt`

- Rational frame rates are normalized (for example, 60000/2002 becomes 30000/1001).
- Timeline positions and durations remain non-negative integer frames.
- Frame-boundary to microsecond conversion uses exact integer arithmetic and rounds down.
- Microseconds to nearest frame rounds to the nearest integer, with exact half-frame values rounded upward.
- Explicit floor and ceiling time-to-frame conversions are available for interval containment.
- Frame-duration conversion is calculated from the two converted boundaries, avoiding a separate floating-point duration path.
- BigInteger intermediates detect values outside the supported Long range rather than silently overflowing.

### Queries and evaluation

Path: `domain/timeline/TimelineQueries.kt`

- Ordered track, track clip, and stable-ID clip lookups.
- Half-open frame-range representation `[start, endExclusive)`; adjacent clips do not both own a boundary frame.
- Track-scoped or project-wide intersecting-clip queries.
- Timeline-frame to source-frame and source-microsecond mapping at normal 1× playback speed.
- Active layer evaluation at a requested frame, including track order, track kind, mute state, source frame, and source timestamp.
- Hidden tracks and disabled clips are excluded. Muted tracks remain represented for downstream audio routing.
- Timeline extent is derived from the maximum end-exclusive clip boundary.
- Main-video track order 0 remains the bottom/background compositing layer; higher track order values are evaluated above it.

### Editing operations and policies

Path: `domain/timeline/TimelineEditor.kt`

- Insert, move, trim-start, trim-end, split, delete, and duplicate.
- Start trimming adjusts both timeline start and source start, preserving the clip's source-to-timeline offset. End trimming changes the end-exclusive duration.
- Split preserves continuous source mapping across the two resulting clips and requires a strict interior split frame.
- Deterministic snapping to other clip starts/ends and caller-supplied targets (such as playhead/markers), with configurable frame tolerance and stable tie-breaking.
- Overlap policies: ALLOW, REJECT (for collisions involving the edited clip), and RIPPLE_FORWARD. Ripple keeps edited anchors fixed and shifts colliding clips forward in stable order; unresolved protected-anchor conflicts are rejected.
- Locked tracks reject mutation. Missing targets, invalid positions, duplicate IDs, and arithmetic overflow return structured failures.
- Same-track edits submit one atomic `ReplaceTrackClips` command to `ProjectWorkspace`; split/ripple each create one revision and one undo/redo history entry.
- Cross-track moves submit one atomic `TransferClip` command that removes the clip from its source track and inserts it into the destination track in one project revision/history entry.
- Results include the canonical snapshot, changed clip IDs, and snapping resolution for presentation.

## 3. Canonical state and undo/redo

All successful timeline mutations are applied through `ProjectWorkspace.dispatch`. `ReplaceTrackClips` replaces one track's immutable clip list as a single revision-aware project command. Existing snapshot-backed `ProjectHistory` therefore covers every supported timeline operation without a second timeline database or operation-specific undo stack.

## 4. Deliberate boundaries and remaining integration

- This phase introduces no Android, Compose, coroutine, media decoder, renderer, or native pointer dependencies into the timeline domain.
- Source-time mapping currently uses 1× frame correspondence; speed curves, reverse playback, and variable-frame-rate source indexing belong to later feature/media phases.
- Preserved Move, Trim, Split, Duplicate, and Delete intents now enter `LegacyTimelineCommandBridge`. The editor coordinator now retains one canonical frame workspace for the lifetime of the open session. It routes those intents through `TimelineEditor`; after each legacy mutation and legacy undo/redo, the workspace is reconciled from the refreshed immutable presentation while preserving project identity and advancing its local revision monotonically.
- Move and trim values are normalized back to the selected rational frame grid. Same-track and cross-track moves both pass through `TimelineEditor`; cross-track transfer is now one atomic two-track domain command. Split, duplicate, and delete are checked against the domain timeline model before the existing backend performs the media/session mutation.
- Timeline intent preflight now runs against a disposable `ProjectWorkspace` snapshot. This prevents a preflight command from advancing the retained session mirror before the legacy backend accepts the corresponding operation; rejected native mutations therefore cannot leave the retained mirror temporarily ahead of the backend.
- The existing adapter then publishes the refreshed immutable `TimelinePresentation` to Compose. No UI layout or visible design was changed.
- **Remaining boundary:** the retained canonical workspace is still a synchronized session mirror. Refreshed legacy snapshots are installed through `ProjectWorkspace.replaceSnapshot`, which clears canonical history. The legacy session still performs physical/native mutations and remains the UI-facing undo/redo owner. This change isolates preflight side effects but does not transfer mutation or history ownership. Cross-track move semantics are canonical and atomic, but the legacy session still applies the physical mutation until backend ownership is migrated.
- Durable project storage remains Phase 9.
- Executable verification remains Phase 11.

## 5. Source-level closure criteria

| Area | Status |
|---|---|
| Rational frame/time conversion policy | Implemented |
| Track/clip queries and frame-range evaluation | Implemented |
| Source-time mapping | Implemented (1×) |
| Insert/move/trim/split/delete/duplicate | Implemented |
| Snapping and overlap policies | Implemented |
| Atomic canonical mutations | Implemented |
| Domain undo/redo support | Reuses ProjectWorkspace / ProjectHistory |
| UI undo/redo ownership | Legacy adapter pending canonical backend migration |
| UI intent routing and visible presentation refresh | Implemented through compatibility bridge |
| Persistent canonical workspace per editor session | Implemented as synchronized session mirror; history reset on legacy reconciliation |
| Atomic cross-track transfer | Implemented at domain/bridge source level; backend still legacy |
| Build/test/CI/device verification | Deferred to Phase 11 |

No build, test, Gradle task, APK, benchmark, or CI workflow was executed. The compatibility bridge and persistent session workspace are source-integrated but not a full backend replacement; canonical backend and undo/redo ownership, and executable validation remain open.


## 6. Native execution adapter — result-bearing boundary

The five core timeline mutations (split, duplicate, trim, move, and delete) now execute through `LegacyTimelineExecutionAdapter` instead of being dispatched inline by `LegacyEditorCoordinator`. The adapter returns a structured receipt containing the refreshed native `TimelineView`, operation kind, and the exact set of clip IDs created or removed by that operation. This captures backend-generated identities rather than trying to predict them from the domain preflight.

The coordinator retains the latest receipt for the next reconciliation step and continues to publish the exact native timeline. The adapter is deliberately not presented as a canonical backend: `MobileSession` still performs physical/native mutation and owns undo/redo. Canonical history is therefore not advanced or substituted here. This is an incremental execution-boundary extraction that makes native outcomes explicit and gives the later canonical migration a reliable identity handoff.

UI layout and interaction are unchanged. No build, test, Gradle task, APK, benchmark, or CI workflow was run; executable verification remains reserved for Phase 11.


### Phase 2 progress — complete native execution receipts

The result-bearing adapter now preserves the exact pre-mutation native snapshot, normalized typed mutation, post-mutation native snapshot, operation kind, and created/removed clip-ID sets. The coordinator clears any previous receipt before starting a new operation, so a failed execution cannot leave stale reconciliation data marked as current.

The identity delta is intentionally **not** presented as split/duplicate parent-child lineage. That mapping requires explicit backend lineage metadata or a separately validated reconciliation algorithm; inferring it from ID set differences would be unsafe. This increment creates the evidence needed for that work without claiming canonical mutation/history ownership. Native undo/redo remains authoritative, the UI is unchanged, and no build/test/CI was run.


### Phase 2 progress — loss-aware legacy snapshot conversion

The compatibility snapshot converter now carries forward the legacy clip metadata that was previously omitted: media ID, kind, path, display name, text, media duration, speed, volume, fades, keyframe timestamps, audible/muted state, effect ID, and media dimensions. Track-level `allVideos` and timeline duration are also retained as namespaced canonical properties.

Where a nonblank native media ID maps consistently to one nonblank source path and a supported media kind (`video`, `audio`, or `image`), the converter creates a canonical `MediaAssetSnapshot` and links clips to it. Ambiguous, incomplete, or unsupported media identities are deliberately left unlinked rather than guessed. The original media metadata remains on the clip properties for reconciliation.

This reduces conversion loss but does not yet establish full canonical authority: legacy-specific metadata remains namespaced, media identity still originates from the legacy model, and native mutation/history ownership remains unchanged. UI is unchanged. No build/test/CI was run; executable verification remains reserved for Phase 11.

### Phase 2 progress — native receipt freshness and identity-delta validation

Before a native execution receipt is retained for later reconciliation, the compatibility bridge now verifies three invariants: its before-snapshot clip-ID set matches the current canonical mirror's source presentation; its created/removed ID sets exactly match the before/after native snapshots; and its declared operation matches the typed mutation. A stale or internally inconsistent receipt is discarded, while the refreshed native timeline is still published so this guard cannot suppress the actual backend result. The check validates freshness and set bookkeeping only; it does not infer split/duplicate lineage or transfer mutation/history ownership. UI remains unchanged. No build/test/CI was run; executable verification remains reserved for Phase 11.

### Phase 2 progress — stricter native receipt reconciliation guards

Receipt acceptance now compares the complete pre-mutation row presentation against the current source presentation, in addition to checking clip-ID sets. This rejects stale receipts even when the same clip IDs remain but their timeline rows or clip metadata have changed. Operation-specific invariants are also enforced: duplicate must report exactly one created ID and no removals; trim and move must not change clip identity; delete cannot claim creations and any reported removals must belong to the requested deletion set. Split remains intentionally lineage-neutral because the native backend does not yet expose explicit parent/child identity metadata. A rejected receipt is discarded without blocking publication of the native result. UI is unchanged. No build/test/CI was run; executable verification remains reserved for Phase 11.

### Phase 2 progress — explicit clip-lineage contract

The native execution receipt now has a typed `ClipLineage` record with a declared relationship kind (`SPLIT` / `DUPLICATE`), source clip ID, and backend-reported result clip IDs. The bridge validates every supplied relationship against the before/after identity sets and the typed operation: split lineage must refer to a requested source, identify at least two resulting clips, and include a newly created result; duplicate lineage must refer to the duplicated source, identify the single created duplicate, and confirm the source remains present. Duplicate source declarations and unknown result IDs are rejected. The pinned native backend exposes `TimelineView.created_id` (mapped to Kotlin `createdId` by UniFFI) as the ID minted by a creating command. The adapter now consumes that explicit result: Duplicate maps the requested source to the single backend-created clip; a Split maps source plus minted tail only when exactly one source clip was requested. Multi-source Split deliberately remains unresolved because the backend returns only one created ID for the whole command and does not identify which input produced it. The bridge requires the explicit created ID to match the exact created-ID delta and validates operation/source/result membership. No identity relationships are guessed from ID deltas. UI remains unchanged; no build/test/CI was run, with executable verification reserved for Phase 11.


### Native multi-source Split — backend contract and import safety

The pinned backend's current `created_id` field is insufficient for a batch Split: it reports only one created ID for the whole command, not a per-source source-to-tail mapping. The adapter therefore continues to leave multi-source Split lineage unresolved. A safe implementation requires the native Split command to emit one explicit mapping per successfully split source at the point each tail ID is minted, expose that collection through UniFFI, and have Kotlin validate the full mapping against the exact before/after identity delta. The detailed contract and acceptance conditions are recorded in [PHASE-2-NATIVE-SPLIT-LINEAGE-PLAN.md](PHASE-2-NATIVE-SPLIT-LINEAGE-PLAN.md).

The upstream import workflow previously used `rsync --delete` without protecting Lunar-owned documentation. Its exclusion list now preserves README, phase documentation, upstream metadata, repository policy, and license/notice files during a future upstream refresh. This is an import-safety fix only; it does not patch native source or claim multi-source lineage support.

No build, test, APK run, benchmark, or CI was executed. Executable verification remains reserved for Phase 11.


### Latest integration status — native multi-source Split lineage

The earlier note that multi-source Split remained unresolved is superseded. The pinned Rust backend now emits one explicit source-to-tail record per successfully split clip through `Outcome.split_lineage`, preserves the mapping across `Command::Batch`, and exposes it through UniFFI `MobileSession.splitWithLineage`. The Kotlin execution adapter consumes those records, and the bridge validates that every created tail is mapped exactly once to a requested source. The legacy `createdId` remains only a selection hint for the last created clip.

The upstream import's `rsync --delete` initially removed 24 Lunar-owned Kotlin architecture files. They have been restored from the pre-import source commit. The import workflow now protects Lunar-owned `application`, `domain`, and `infrastructure` overlays, the Lunar application context files, and the native files carrying the lineage patch.

The accepted execution receipt is still only retained as transitional reconciliation evidence; canonical ProjectWorkspace mutation/history ownership has not yet replaced native session ownership. UI is unchanged. No build, tests, APK run, benchmarks, or CI have been run; executable verification remains reserved for Phase 11.


### Latest Phase 2 step — canonical receipt reconciliation

Accepted native receipts for Split, Duplicate, Trim, Move, and Delete are now reconciled into the canonical timeline workspace through one revision-checked `ReplaceTimelineState` command. Existing clip and track metadata is retained by stable IDs; newly created clips inherit metadata only from explicit native source-to-result lineage. The coordinator falls back to a fresh native snapshot if reconciliation is rejected, preventing subsequent preflight normalization from using a stale mirror.
The reconciliation command also requires an unchanged track identity set and unchanged track configuration, and rejects clip edits to locked tracks. 
This creates one canonical **shadow** history entry per accepted receipt, not authoritative editor history. Native `MobileSession` continues to own physical timeline mutations and Undo/Redo. A native history step or any non-reconciled legacy mutation resynchronizes the mirror and clears the shadow journal, because all legacy mutation paths and gesture/batch boundaries have not yet migrated.

The bridge now checks the complete before-presentation for receipt freshness. UI is unchanged. No build, test, APK, benchmark, or CI has been run; executable verification remains reserved for Phase 11.


Latest receipt-reconciliation audit: 35/35 targeted source-level checks passed. This is not a substitute for compilation or runtime verification; all executable checks remain deferred to Phase 11.


## 7. Native mutation and history ownership audit

The current adapter covers only Split, Duplicate, Trim, Move, and Delete. The remaining EditorMutation branches still execute directly through MobileSession or its payload/batch APIs, then resynchronize the canonical mirror. These include clip/track properties, keyframes and animation batches, speed, captions, range cuts, cutouts/effects, backgrounds/canvas, media placement/replacement/reverse, collage/AutoCut, text/shape/layer placement, main/overlay conversion, extract-audio, freeze, and other composite operations. The complete inspected routing inventory, native transaction semantics, risks, and migration criteria are in [PHASE-2-MUTATION-HISTORY-AUDIT.md](PHASE-2-MUTATION-HISTORY-AUDIT.md).

Native MobileSession remains the only user-facing Undo/Redo authority. Its compound gestures can group multiple commands; `apply_all_with_outcome` also performs main-lane packing and linked-clip follow-up, whose outcomes are not currently merged into the public primary receipt and whose errors are ignored at those call sites. The five-operation canonical shadow history is therefore partial and must not become authoritative. Full mutation coverage, project/asset receipts, explicit side-effect reporting, gesture parity, and failure/rollback semantics are required before migration. UI remains unchanged. No build, test, Gradle, APK, benchmark, device check, or CI was run; executable verification remains reserved for Phase 11.


## 8. Complete application mutation catalogue

The first migration work item—cataloguing the application mutation surface—is complete at source-inspection level. [PHASE-2-MUTATION-CATALOG.md](PHASE-2-MUTATION-CATALOG.md) records every typed `EditorMutation` branch and the additional project-affecting `EditorCoordinator` APIs outside the sealed dispatcher. It identifies the five operations currently routed through result-bearing receipts and distinguishes direct native calls, JSON payloads, batches, multi-call composite flows, async processing callbacks, and non-timeline project/resource changes. It also captures unresolved UI gesture-to-`EndGesture` mapping, transaction correlation for asynchronous work, resource/asset ownership, and native side-effect/rollback guarantees.

This completes the inventory step only. No transaction boundary implementation or Undo/Redo migration is authorized by this catalogue. UI remains unchanged. No build, test, Gradle, APK, benchmark, device check, or CI was run; executable verification remains reserved for Phase 11.


## 9. Application transaction envelope contract

The application layer now has a definition-only `EditorMutationTransaction` contract in `application/editor/EditorMutationTransaction.kt`. It carries transaction/intent identity, origin, history gesture boundary, native and canonical revision ranges, explicit evidence coverage (complete project, timeline projection, unavailable), clip/track/asset identity deltas, backend-declared clip lineage, side-effect outcomes, and applied/rejected/partial/cancelled/rolled-back disposition.

The contract intentionally avoids MobileSession, TimelineView, Android framework and native-handle types. It does not yet wrap any execution path. The five-operation native receipt remains transitional and narrower. Next work must introduce a single application execution boundary and adapt one safe mutation family at a time, without changing history ownership until full coverage and gesture parity exist. Source-marker audit: 8/8 targeted checks passed. This is not compilation; all executable verification remains Phase 11.


### Application mutation boundary — coordinator and asynchronous coverage

The execution boundary now spans all typed `EditorMutation` dispatches plus the project-scoped direct coordinator/resource operations and the callback-driven timeline processing list documented in `docs/PHASE-2-MUTATION-HISTORY-AUDIT.md`. Asynchronous transactions remain open until a terminal callback or correlated native cancellation result. Late completion after cancellation is treated as potentially partially applied, and callbacks are bound to their originating project session.

This is an application-level record of execution and evidence quality, not a replacement for native command receipts. Canonical Undo/Redo remains deferred until gesture groups, complete state/identity deltas, secondary native effects, and rollback semantics are available.


### Phase 2 — active editor entry-point audit (critical wiring caveat)

A source audit found that the application transaction boundary is implemented in the coordinator route, but the configured Android launch path still selects `CapCraftApplication → MainActivity → EditorScreen → EditorViewModel → MobileSession`. The manifest names `CapCraftApplication`; `MainActivity` waits for its `engine`; and `EditorScreen` constructs the legacy `EditorViewModel` directly. The `LunarLuminarApplication.createEditorWorkspace` factory and `LegacyEditorCoordinator` route are not selected by that inspected launch path.

The active UI currently passes native gesture labels such as `speed`, `volume`, `opacity`, `fadein`, `fadeout`, `basic-x`, `basic-y`, `basic-zoom`, and `basic-rotate` through `EditorViewModel.command/patch`, then calls `EditorViewModel.endGesture()` at slider/ruler completion. Those labels are not application transaction IDs, and the active UI does not demonstrate dispatch through `EditorIntent.EndGesture`.

Accordingly, the previously implemented application transaction boundary should be understood as **coordinator-route coverage only**, not yet active-screen coverage. Actual gesture mapping and canonical history migration are blocked until the configured application composition root and active editor screen/ViewModel are migrated to the coordinator/port route. The application roots have now been unified: `CapCraftApplication` keeps the `engine` startup contract and exposes the editor service factory, while `LunarLuminarApplication` is a compatibility subclass. The manifest remains unchanged. `MainActivity` and `EditorScreen` still do not call that factory, so the active ViewModel route remains to be migrated. See `docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md`. See [docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md](docs/PHASE-2-ACTIVE-ENTRYPOINT-AUDIT.md) for the verified source path and safe migration order.

No UI redesign or engine behavior was changed in this audit. No build/test/CI/APK/device verification was run; Phase 11 remains the only verification phase.
