# Native multi-clip split lineage — integration plan

**Status:** Investigation complete; backend API change not yet applied  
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

The current Lunar branch contains the Android/Kotlin application layer and import workflow, but does not contain the imported Rust workspace files at the pinned source paths. The upstream source was inspected at the pinned commit, but no Rust patch has been applied or claimed. The import workflow is the mechanism that materializes the upstream source tree; its protected exclusions now keep Lunar-owned docs and policy files intact. The actual native patch should be applied only after the imported source is present and the exact pinned files are available for a source-level patch review.


## Import workflow hardening update

The pinned-source import workflow has been hardened before materialization:

- It verifies that the checked-out upstream HEAD exactly matches the pinned commit.
- It checks that the three native source files required for the lineage patch are present before syncing.
- It preserves Lunar-owned docs, repository policy, license, and workflow files during the `rsync --delete` refresh.
- It exits cleanly when the imported snapshot produces no staged changes, avoiding a failing empty commit.

The workflow update was committed as `fc763686f965d5a8d63f94a14a7207884add22c2`. A workflow run has not yet been observed, so source materialization is **pending**, not complete. The native patch remains unapplied until the Rust files are visible in the Lunar working tree and can be reviewed. No build, test, APK run, benchmark, or CI verification was started.
