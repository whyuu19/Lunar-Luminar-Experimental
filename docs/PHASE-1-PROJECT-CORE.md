# Phase 1 — Project Core

**Status:** In Progress  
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

## 8. Remaining Phase 1 work

1. Finish source/API review across the Project Core files and verify every result path is explicit and non-destructive.
2. Reconcile command coverage and immutable snapshot semantics with the editor/application integration boundary.
3. Define the handoff contract from `EditorEngine` session snapshots to `ProjectSnapshot` without exposing storage or runtime objects to the domain.
4. Keep persistent storage implementation in Phase 9; Phase 1 only defines the atomic repository contract.
5. Finish the source-level contract review between `ProjectWorkspace`, `ProjectEditorCommand`, `EditorSession.snapshot()`, and `ProjectRepository` before considering Phase 1 closed.

## 9. Verification record

Source review only. No Kotlin compilation, Gradle build, unit test, integration test, APK execution, device test, benchmark, or CI workflow was run. This follows the project rule that all executable verification is reserved for Phase 11.
