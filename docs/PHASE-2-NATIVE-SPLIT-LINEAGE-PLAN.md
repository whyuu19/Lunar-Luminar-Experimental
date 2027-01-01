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
