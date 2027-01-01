# Phase 1 — Project Core

**Status:** Complete (source-level)  
**Started:** 2027-01-01  
**Branch:** `main`  
**Depends on:** Phase 0 architecture foundation  
**Verification policy:** no build, test execution, APK run, benchmark, or CI before Phase 11

## 1. Objective

Create a canonical, backend-neutral project representation that can be created, validated, serialized, reopened, and changed through explicit revision-aware commands. This phase establishes project truth; timeline editing algorithms, media decoding, UI wiring, and durable recovery remain in their later phases.

## 2. Canonical domain model

Path: `src/crates/capcraft-android/android/app/src/main/java/io/github/artcraftandroid/capcraft/domain/model/`

Implemented:
- `ProjectId`, `TrackId`, `ClipId`, and `AssetId` typed identifiers, with UUID-based creation helpers. IDs are persisted identity, never list indices.
- `ProjectFormat` with dimensions and exact `RationalFrameRate`.
- `ProjectSnapshot` with revision, schema version, timestamps, tracks, assets, and project properties.
- `TimelineTrackSnapshot` with kind, stable order, mute/visibility/lock flags, clips, and extensible properties.
- `TimelineClipSnapshot` with asset reference, frame-based timeline/source ranges, enabled state, 2D transform, and extensible properties.
- `MediaAssetSnapshot` with opaque location, media kind, display name, optional duration/dimensions, and properties.
- `ProjectValue` for JSON-compatible string, number, boolean, null, array, and object values.
- `Transform2D` for position, scale, rotation, anchor, and opacity. No 3D/perspective scene state is introduced.
- `ProjectWorkspace` as the single-owner aggregate for one open project snapshot, command dispatch, and undo/redo state.

The domain model does not import Android, Compose, native engine types, or storage implementations.

## 3. Integrity validation

`ProjectValidator` returns structured issues with stable codes, severity, and a JSON-style path. It checks:
- duplicate track, clip, and asset IDs;
- duplicate track ordering values;
- missing main-video-track warning;
- dangling clip-to-asset references;
- incompatible asset/track media kinds;
- timeline/source frame overflow and source ranges exceeding known media duration;
- unreferenced-asset warnings and timestamp ordering.

Validation does not mutate, discard, or silently repair project content. Document decoding can return an `InvalidProject` with the parsed snapshot and complete validation report.

## 4. Document format and migrations

Path: `ProjectDocumentCodec.kt`

Schema version 1 is stored as deterministic JSON:
- object keys are sorted on write;
- array order is preserved;
- numeric values use exact decimal parsing/writing;
- duplicate JSON object keys and unknown structural fields are rejected;
- user/feature extension data belongs in typed property maps;
- schema versions newer than the current reader are reported as unsupported.

`ProjectSchemaMigration` is a sequential one-version migration contract. A migration must explicitly advance from version N to N+1 and return the declared resulting version. No historical canonical Project Core document existed before this initial schema, so no speculative legacy migration is registered yet.

## 5. Commands and history

Path: `ProjectCommands.kt`

Typed immutable commands currently cover:
- rename project and replace project properties;
- add/remove tracks;
- put/remove assets;
- put/remove clips on a selected track;
- update a clip's 2D transform.

Each command can carry a stable command ID, expected project revision, and occurrence timestamp. The processor rejects stale revisions, invalid source projects, command failures, and mutations that would violate referential integrity. Successful application creates a new snapshot with an increased revision and a history entry containing before/after snapshots.

`ProjectHistory` supports undo/redo by restoring previous/next canonical content while allocating a new revision for each restoration. A new command clears the redo branch. Timeline-specific commands such as split, trim, move, snapping, and overlap policies remain Phase 2 work. `ProjectWorkspace` is the single owner for the current snapshot and history; its caller must serialize access through the session/application coordinator.

## 6. Creation and repository boundary

- `ProjectFactory.createBlank` creates a valid empty project with one main-video track.
- `ProjectRepository` defines create/open/save application use cases.
- `ProjectDocumentStore` is a storage port. It returns an opaque version token and requires atomic compare-and-swap writes. A null expected token means create-if-absent; a non-null token means update only the exact generation previously read.
- The durable Android/file implementation is intentionally not added here. Atomic file replacement, journaling, autosave, recovery, and crash consistency belong to Phase 9.

This keeps the domain independent from Android files and lets Phase 9 provide storage without changing Project Core semantics.

## 7. Current implementation status

| Area | Status |
|---|---|
| Canonical project/track/clip/asset models | Implemented |
| Stable typed identifiers | Implemented |
| Extensible property values and 2D transform | Implemented |
| Referential-integrity validation | Implemented |
| Deterministic schema-v1 JSON codec | Implemented |
| Sequential schema migration hook | Implemented; no historical migration registered |
| Revision-aware domain commands | Initial core set implemented |
| Snapshot-backed undo/redo | Implemented |
| Blank project factory | Implemented |
| Repository create/open/save contract | Implemented |
| Durable Android document store | Deferred to Phase 9 |
| Timeline algorithms and UI integration | Phase 2 |
| Build/test/CI/device verification | Deferred to Phase 11 |

## 8. Phase 1 closure

Phase 1 is **Complete at source level**. Its stated completion criteria are met:
- a blank canonical project can be created with stable identity and a valid main-video track;
- the snapshot has deterministic JSON serialization and can be decoded/reopened from a document;
- structural and referential issues are surfaced as validation results without deleting source records;
- the domain has no Android, Compose, native engine, or coroutine runtime dependencies;
- typed commands produce revisioned immutable snapshots and history entries; undo/redo restores content while revisions keep increasing;
- the application repository and engine session command handoff contracts are defined.

The source/API review reconciled `ProjectWorkspace`, `ProjectEditorCommand`, `EditorSession.snapshot()`, `ProjectRepository`, and the atomic document-store port. No Phase 1 blocker remains.

### Explicitly deferred to later phases

- Timeline-specific editing algorithms and UI integration (split, trim, move, snapping, overlap policy): Phase 2.
- Durable Android file storage, atomic filesystem replacement, autosave, journaling, crash recovery, and backup strategy: Phase 9.
- Concrete engine session implementation and feature-specific command execution: Phases 2–8.
- Compilation, unit/integration tests, APK/device checks, benchmarks, and CI: Phase 11.

## 9. Verification record

Source-level review only. No Kotlin compilation, Gradle build, unit test, integration test, APK execution, device test, benchmark, or CI workflow was run. This is a source-level architecture/implementation completion, not a runtime quality certification. All executable verification remains reserved for Phase 11.
