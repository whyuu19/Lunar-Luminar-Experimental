# Native multi-clip split lineage — integration plan

**Status:** Native lineage, Kotlin consumption, and atomic canonical mirror reconciliation implemented at source level; native history ownership migration and Phase 11 verification remain pending  
**Related phase:** Phase 2 — Timeline Engine  
**Pinned upstream:** `bearcraft-studios/capcraft-android` at `31b4109dbee216612c5416eb400532e4d01a8a16`

## Findings

The imported native backend exposes one `TimelineView.created_id` value for a creating command. Kotlin receives it as `createdId`.

- Duplicate has one source and one created ID, so the adapter can record an explicit source-to-created relationship.
- A single-source Split can record the original clip and its newly created tail.
- Multi-source Split is not safely reconcilable: the native implementation can split several requested clips but `Outcome.created_id` retains only one minted ID for the entire batch. It does not provide a per-source mapping.

The Kotlin adapter therefore intentionally emits no lineage for multi-source Split. The bridge rejects incomplete or ambiguous lineage instead of inferring relationships from set differences or clip ordering.

## Safe implementation direction

The correct fix belongs at the native command boundary, not in Kotlin heuristics:

1. Introduce a result contract that returns one lineage record for every successfully split source, e.g. `source_clip_id -> created_tail_clip_id`.
2. Populate each mapping at the exact point where the native SplitClips command mints the tail ID. Preserve the existing command's applied/rejected semantics.
3. Expose the complete mapping through the UniFFI boundary in a backward-compatible result type or a dedicated split result API.
4. Update the Kotlin execution adapter to consume the per-source records and create one `ClipLineage(SPLIT, ...)` per successful source.
5. Keep bridge validation strict: each source must have existed before, each tail must be newly created after, no tail may be claimed twice, and the reported mapping must account for every actual created ID for that operation.
6. Preserve atomicity and the native session's current undo/redo behavior until a separate migration explicitly transfers history ownership.

## Import workflow constraint

The repository imports a pinned upstream snapshot through `.github/workflows/import-capcraft.yml`. That workflow uses `rsync --delete`; without exclusions, re-running it would erase Lunar-owned documentation and repository policy files.

The workflow now explicitly preserves `README.md`, `docs/**`, `UPSTREAM.md`, `.gitattributes`, `.gitignore`, and the repository's license/notice files while refreshing upstream source. This is a safety guard for future manual imports. It does not modify upstream Rust source or implement the lineage API.

## Deferred work and verification

- No upstream Rust or UniFFI API change has been made yet.
- No multi-source lineage is claimed by the app.
- No UI changes are required for this backend identity contract.
- No build, test, APK run, benchmark, or CI was executed. All executable verification remains reserved for Phase 11.


## Refined implementation boundary

A tempting workaround is to call the existing single-source Split repeatedly under one gesture. Do **not** use that workaround. The current `MobileSession::apply_all` path also performs main-lane packing and cross-lane linkage after each call. Repeating it can therefore change the timeline between selected clips and alter the meaning of a shared absolute playhead time. A gesture alone does not make those intermediate side effects equivalent to one batch command.

The safer native change is to preserve the existing one-command batch semantics:

1. Extend the native command `Outcome` with an optional/list field for explicit split lineage records (source clip ID and newly minted tail ID). Keep `created_id` for existing callers and UI selection compatibility.
2. In `Command::SplitClips`, append a lineage record immediately after minting each tail ID, using the current source clip ID and the exact new tail ID. Do not infer the source later from ordering or set differences.
3. Preserve the existing single `Command::SplitClips` application, one revision, one undo step, and one pack/linkage pass.
4. Add a dedicated UniFFI split-result record/API that returns the resulting `TimelineView` plus the full list of lineage records. Keep the existing `split` API available if compatibility requires it.
5. Update Kotlin to consume the dedicated result and validate: unique source IDs, unique tail IDs, each source existed before, each tail is newly present after, no unexpected created IDs, and every actual split tail is accounted for.
6. Keep no-op inputs absent from the lineage list; the native command's `applied` behavior and existing last-created-ID behavior remain unchanged.

## Current repository boundary

The pinned upstream source is now materialized in the Lunar working tree by the import workflow. The workflow completed successfully (run `53125092638`) and the three required Rust files are present. The native patch described below has since been applied to the imported source. The Kotlin consumer is not yet connected to the new result API; the current Android editor calls `MobileSession` directly, so the application-layer integration point still needs to be wired and reviewed.


## Import workflow hardening update

The pinned-source import workflow has been hardened before materialization:

- It verifies that the checked-out upstream HEAD exactly matches the pinned commit.
- It checks that the three native source files required for the lineage patch are present before syncing.
- It preserves Lunar-owned docs, repository policy, license, and workflow files during the `rsync --delete` refresh.
- It exits cleanly when the imported snapshot produces no staged changes, avoiding a failing empty commit.

The workflow update was committed as `fc763686f965d5a8d63f94a14a7207884add22c2`. A workflow run has not yet been observed, so source materialization is **pending**, not complete. The native patch remains unapplied until the Rust files are visible in the Lunar working tree and can be reviewed. No build, test, APK run, benchmark, or CI verification was started.


## Native implementation applied

The pinned Rust source now carries explicit split lineage through the full native command path:

- Added serializable `SplitLineage { source_clip_id, created_tail_clip_id }` and a defaulted `Outcome.split_lineage` field. Existing command outcome literals initialize the new field through `Outcome::default()`, preserving their behavior and old serialized documents.
- `Command::SplitClips` records the source ID and exact tail ID immediately after `IdMint::next("c")`; it does not infer relationships from order or ID deltas.
- `Command::Batch` accumulates lineage records from its child outcomes.
- Added `MobileSession::split_with_lineage`, returning a UniFFI `SplitResult` containing the resulting `TimelineView` and every explicit source-to-tail mapping. The existing `split` API and `TimelineView.created_id` remain available.
- Added `apply_all_with_outcome` so the new method retains the same single native command, pack/linkage pass, revision, and undo-step behavior while exposing the full outcome.

Source commits include `60be90b` (Outcome contract), `7634251` (SplitClips lineage), `b7a1d21` / `8ee3b02` (MobileSession result API), and `5190361` (public re-export), plus default-initializer updates across command modules.

## Kotlin integration applied

- `LegacyTimelineExecutionAdapter` now calls the generated UniFFI `splitWithLineage` API for every Split batch and converts each native `(sourceClipId, createdTailClipId)` record into an explicit typed lineage entry. It no longer fabricates single-source lineage from `TimelineView.createdId`.
- `LegacyTimelineCommandBridge` validates that each source is requested and unique, each mapping contains exactly one original plus one newly created tail, every created ID is mapped exactly once, no removed IDs appear, and the legacy `createdId` selection hint belongs to the set of returned tails. A no-op Split is accepted only with no mappings, no created IDs, and no createdId.
- `LegacyEditorCoordinator` routes Split through the adapter and retains only receipts accepted by the bridge. The native session still owns actual edits and Undo/Redo; the canonical workspace is not yet authoritative and the receipt is not yet used to commit canonical history.
- The generated Kotlin binding is produced by UniFFI during the Android build; no generated binding was hand-edited.

## Import overlay recovery

The successful upstream materialization exposed an exclusion gap: `rsync --delete` removed 24 Lunar-owned Kotlin files under the app's `application`, `domain`, and related source paths. Those files were restored from the pre-import commit `fc763686f965d5a8d63f94a14a7207884add22c2`. The import workflow now excludes Lunar-owned `application/**`, `domain/**`, `infrastructure/**`, `LunarLuminarApplication.kt`, and `NativeContext.kt`, as well as the patched native command/session files. The corrected workflow completed successfully in run `53127718524` (run #9), and 23/23 targeted source-level checks passed afterward, covering the adapter, bridge, coordinator, Rust outcome/batch propagation, UniFFI API, and import protections.

## Remaining Phase 2 work

- Consume accepted native receipts in a deliberate reconciliation step instead of only retaining the latest valid receipt.
- Migrate physical mutation and undo/redo ownership to canonical domain commands without diverging native media state or clip IDs.
- Preserve the existing editor UI; no visual changes are part of this integration.
- No build, test, APK run, benchmark, or CI verification was run. Executable verification remains reserved for Phase 11.


## Canonical receipt reconciliation — source-level implementation

The accepted native timeline receipt is now consumed by the canonical workspace instead of being stored only as an unused marker:
The command also requires an unchanged track identity set and unchanged track configuration, and rejects edits to locked tracks. Existing canonical clip/track metadata is retained by stable IDs. 
- Added `ProjectCommand.ReplaceTimelineState`, which replaces the complete ordered track snapshot and project properties as one revision-checked domain command and one history entry.
- `LegacyTimelineCommandBridge.reconcile` first revalidates receipt freshness and lineage, then requires the same project format and track identity set. It rebuilds timeline geometry from the native after-snapshot while preserving existing canonical track/clip metadata by stable IDs.
- A newly created clip can inherit canonical metadata only through an explicit native lineage source. Split tails and duplicate clips therefore retain the source clip's asset, transform, enabled state, and canonical properties without guessing from ordering or ID deltas.
- The bridge rejects unknown track/clip identities, incompatible asset references, invalid lineage, and project-format drift. The coordinator then falls back to a full native snapshot synchronization so subsequent normalization never operates on a stale mirror.
- A successful receipt is committed as one canonical shadow-history entry. Native `MobileSession` still owns physical edits and Undo/Redo. When native Undo/Redo or a non-reconciled legacy mutation occurs, the mirror is resnapshotted and its shadow journal is cleared; the canonical history is **not** yet authoritative or user-facing.
- Receipt acceptance now compares the complete before-presentation, not only its rows, to prevent stale dimensions, frame rate, duration, or history flags from being treated as fresh.

## Remaining history migration boundary

Before canonical Undo/Redo can become authoritative, all native mutations that affect timeline state—not only Split/Duplicate/Trim/Move/Delete—must be represented by canonical commands or explicitly routed through a side-effect adapter. Gesture grouping, multi-command batches, native main-lane packing/linkage, and failure/rollback semantics must have matching canonical history boundaries. Until those contracts are implemented and verified, native history remains the sole authority.

No build, test, APK run, benchmark, or CI was run. Executable verification remains reserved for Phase 11.


Latest receipt-reconciliation audit: 35/35 targeted source-level checks passed. This is not a substitute for compilation or runtime verification; all executable checks remain deferred to Phase 11.
