# Phase 0 — Architecture Foundation and Legacy Decoupling

**Status:** In Progress  
**Started:** 2027-01-01  
**Branch:** `main`  
**Product boundary:** Android-first 2D video editor; CapCut-inspired workflow  
**Engine direction:** Hybrid Kotlin + C++, behind Lunar-owned backend-neutral ports

This document records the Phase 0 implementation boundary and migration work. It does not claim that the application builds or runs. Build, test, device verification, benchmarks, and CI remain prohibited until Phase 11, as specified in the root README.

---

## 1. Objectives

Phase 0 creates the stable dependency direction required by the replacement engine and removes the UI's dependence on deleted engine implementation details without redesigning the existing editor.

The target dependency direction is:

```text
Android UI / Compose
        |
        v
Application coordination and presentation state
        |
        v
Domain models + Engine API contracts
        |
        v
Kotlin/C++ engine implementations
        |
        v
Android media / graphics / storage adapters
```

The domain and engine API layers must not import Android framework, Compose, Activity, Bitmap, MediaCodec, or backend-specific graphics classes.

## 2. Contract foundation added

### 2.1 Domain model

Path: `.../capcraft/domain/model/ProjectSnapshot.kt`

Introduced:
- Stable value identifiers: `ProjectId`, `TrackId`, `ClipId`, and `AssetId`.
- `ProjectFormat` with explicit dimensions and rational frame rate.
- `ProjectSnapshot` as a backend-neutral project read model with revision and schema version.
- Ordered `TimelineTrackSnapshot` and `TimelineClipSnapshot` records.
- `MediaAssetSnapshot` for persisted asset references and imported metadata.
- `Transform2D` for position, scale, rotation, anchor, and opacity only.

The model intentionally excludes UI state, decoder objects, native pointers, GPU resources, transient caches, and all 3D scene concepts.

### 2.2 Timebase

Path: `.../capcraft/domain/time/TimelineTimebase.kt`

Introduced:
- `RationalFrameRate`, normalized by greatest common divisor.
- Non-negative `FramePosition` and positive `FrameDuration`.
- `TimelineTimebase` as the central frame/microsecond conversion authority.
- Integer arithmetic using `BigInteger` to avoid floating-point drift and intermediate overflow.

Current conversion policy:
- Frame-to-microsecond conversion rounds down.
- Microsecond-to-frame conversion rounds to the nearest frame; exact half-frame values round upward.
- Source-media timestamps remain a separate concern and must not be treated as timeline frame positions.

### 2.3 Editor/session API

Path: `.../capcraft/engine/api/EditorEngineContracts.kt`

Introduced:
- Opaque `ProjectLocation` and `EngineSessionId`.
- `EditorEngine` for opening and creating project sessions.
- `EditorSession` for snapshot retrieval, revision-aware command execution, save, close, and event observation.
- `EditorCommand` as the typed command extension point for future feature phases.
- Structured `CommandOutcome`, `EngineFailure`, and `EngineEvent` contracts.

UI code must consume these stable contracts through application coordination. It must not acquire native engine objects or invoke implementation internals.

### 2.4 Media API

Path: `.../capcraft/engine/api/MediaEngineContracts.kt`

Introduced platform-neutral media source, import request/result, and metadata types, plus the `MediaEngine` inspection/import port. Android URI resolution, probing, decoding, proxy work, and storage behavior belong behind platform/engine adapters.

### 2.5 Preview and export APIs

Path: `.../capcraft/engine/api/PreviewExportContracts.kt`

Introduced:
- Preview request identity and monotonically increasing request sequence.
- Draft/balanced/high preview quality policy.
- `PreviewFrameLease` with explicit close/release ownership; Bitmap and native texture types remain hidden.
- Export profile/request/job identifiers.
- Export progress/completed/failed/cancelled events.
- Export job cancellation and event observation.

Preview and export share project semantics but retain separate execution, scheduling, quality, and resource policies.

### 2.6 Runtime ownership

Path: `.../capcraft/engine/api/EngineRuntime.kt`

Introduced an application-level runtime aggregation boundary for editor, media, preview, and export services, plus a provider seam for dependency injection. No global singleton or concrete engine implementation is installed yet.

---

## 3. Legacy UI coupling audit

The old engine implementation has already been removed, but the preserved UI still contains references to its previous API surface. These references are the main remaining Phase 0 migration work.

| UI source | Previous dependency | Required destination |
|---|---|---|
| `ui/home/HomeScreen.kt` | Project listing/create/delete/trash/restore/duplicate/rename functions; legacy dispatcher and error helpers | Project-library application service and presentation models |
| `ui/editor/EditorViewModel.kt` | `MobileSession`, `TimelineView`, `ClipView`, `RowView`, playback globals, direct media helpers and thread pools | Editor-session coordinator, canonical snapshots, typed commands, media port, engine events |
| `ui/editor/Timeline.kt` | Legacy `ClipView`/`RowView`/`RowKind` and time formatting helpers | Domain timeline snapshot and centralized time formatting |
| `ui/editor/EditorScreen.kt` | Legacy motion enum, direct session frame calls, Bitmap conversion, performance diagnostics and dispatchers | Preview coordinator, `PreviewFrameLease`, Android presentation adapter, diagnostics port |
| `ui/editor/PreviewOverlay.kt` | Legacy clip boxes and session access | Preview/overlay presentation state produced by the editor coordinator |
| `ui/export/ExportScreen.kt` | Legacy export settings/listener/functions, export service, frame conversion, diagnostics and dispatchers | Export coordinator and `ExportEngine` job/event contracts |

The table describes the audit target, not a completed migration. Phase 0 remains open until the UI-facing call sites use the new ports/presentation models and direct legacy dependencies are gone or explicitly isolated in a temporary adapter.

## 4. Required dependency boundaries

### UI / Compose
- Renders presentation state and emits user intents.
- Does not own canonical project state.
- Does not create or retain native session/decoder/GPU objects.
- Does not call media, render, or export implementation functions directly.

### Application coordination
- Owns editor session lifecycle and maps UI intents to domain commands.
- Collects engine events and translates them into observable UI state.
- Handles cancellation, progress, error mapping, and save scheduling.
- Keeps Compose state out of domain and engine packages.

### Domain
- Owns stable identifiers, project/timeline values, timebase, and validation rules.
- Remains deterministic and platform-neutral.
- Does not know about Android URI, Bitmap, file descriptor, or graphics backend objects.

### Engine APIs
- Define contracts, not concrete implementations.
- Use immutable request/result data and opaque resource leases.
- Provide structured errors and explicit lifecycle methods.
- Keep native ownership and scheduling out of UI code.

### Platform/native adapters
- Resolve Android content URIs and file access.
- Integrate MediaCodec, audio, graphics backend, and native resources.
- Translate platform/native failures into stable engine failures.
- Define deterministic release and cancellation behavior.

## 5. Phase 0 remaining work

1. Introduce an application coordination boundary for project library, editor session, preview, and export.
2. Replace direct engine/core imports in `HomeScreen`, `EditorViewModel`, `EditorScreen`, `PreviewOverlay`, and `ExportScreen`. The `Timeline` renderer/gesture layer and `PreviewOverlay` hit-test/transform surface are now migrated to Lunar-owned presentation models.
3. Replace UI-facing legacy view types with immutable presentation models derived from domain snapshots. The timeline and preview overlay use Lunar-owned presentation types; the Home screen uses `ProjectSummaryPresentation` and `ProjectLibraryPort`. Temporary adapters isolate old bindings from UI.
4. Move Android-only dispatchers, media URI/file handling, Bitmap conversion, and diagnostics into platform/legacy adapters.
5. Preserve existing UI composition, timeline ordering, touch/drag behavior, panel navigation, and preview presentation.
6. Define lifecycle and ownership rules for Activity recreation, editor close, pending preview requests, export jobs, and native resource release.
7. Perform a source-level dependency review and update Phase 0 status only when the UI bridge migration is complete.

## 6. Verification policy

No build, unit test, integration test, APK run, device test, benchmark, or CI workflow is executed during Phase 0. Source-level review and documentation are permitted. All executable verification is deferred to Phase 11, after Phases 0–10 are complete and the user authorizes the testing stage.

## 7. Timeline UI presentation boundary (incremental migration)

The timeline renderer and gesture geometry use Lunar-owned immutable presentation types in `ui/editor/presentation/TimelinePresentation.kt`:

- `TimelineLaneKind`
- `TimelineClipPresentation`
- `TimelineRowPresentation`
- `TimelinePresentation`

The ViewModel exposes `timelinePresentation`, `timelineClip`, `timelineRowOf`, `selectedTimelineLane`, and `timelineBeatTimes` as UI-facing read helpers. Timeline rendering, hit-testing, snapping, trimming geometry, clip thumbnails/waveforms, and lane grouping no longer import the previous `ClipView`, `RowView`, or `RowKind` types. The Timeline source also no longer imports helpers from the deleted engine package: clock and clip-duration formatting now live beside the UI presentation models.

**Migration boundary:** the ViewModel still adapts from the old `TimelineView`/session implementation internally. This is deliberate transitional isolation, not a claim that the engine bridge is complete. The overlay hit-test/transform geometry has also been moved behind `EditorViewModel.previewOverlayBoxes()` and the UI-owned `PreviewOverlayBoxPresentation`. `PreviewOverlay.kt` no longer imports legacy `ClipBox`, `RowKind`, or engine dispatcher types. The remaining main preview frame renderer, project-library, editor command/session, and export ports still need to be wired before Phase 0 can close.


Overlay geometry is defined in `ui/editor/presentation/PreviewOverlayPresentation.kt`. The ViewModel converts engine-owned boxes to this type; the composable only manipulates the presentation model and sends edit intents through the ViewModel. This keeps transform handles, snapping guides, and overlay hit-testing independent from the engine's internal box type.


## 8. Project-library application boundary (incremental migration)

The Home screen now depends on `ProjectLibraryPort` and `ProjectSummaryPresentation`, not the old project record or global core functions. The port covers project listing, trash listing, creation, rename, duplicate, trash, restore, and permanent delete. `LegacyProjectLibraryAdapter` currently maps the old storage API into these contracts and serializes operations on the existing command dispatcher. The adapter is intentionally temporary and is the only Home library boundary that may import those legacy types/functions.

Home's duration formatting, safe error text, cover file IO, and cache file IO no longer import engine helper/dispatcher packages; they use UI-local formatting and `Dispatchers.IO` for filesystem work. The actual project operations remain routed through the application-scoped port.


## 9. Export application boundary (incremental migration)

The export controls and screen now depend on `ExportCoordinator`, `ExportRunRequest`, and `ExportCallbacks`. Canvas dimensions and suggested bitrate calculations are obtained through the coordinator. Still-frame acquisition, export start/cancel, background-service progress, and diagnostics are isolated in `LegacyExportCoordinator`. The export screen remains responsible for Compose progress/result state and publishing the completed output to the user's media library. `ExportScreen.kt` and `ExportSheet.kt` no longer import old engine/core types or read the raw legacy session/timeline.

The adapter is explicitly transitional: its old engine imports are contained in `application/legacy/LegacyExportCoordinator.kt`, not exposed to the UI. Replace this adapter when the new Export Engine and Android encoding pipeline are implemented.


## 11. Main preview frame application boundary (incremental migration)

The primary editor preview now consumes `PreviewCoordinator` and `PreviewMotion`. The preview composable retains playback cadence, request-generation invalidation, scrub debounce, stale-frame rejection, ahead-frame buffering, and Bitmap presentation. The coordinator/legacy adapter owns session frame acquisition, worker scheduling, native-to-Bitmap conversion, preview diagnostics, and cover persistence. The editor screen reads canvas size, rational playback rate, duration, revision, and undo/redo availability from `TimelinePresentation`, and no longer accesses the raw legacy session or `TimelineView` for preview work.

The remaining coupling is concentrated in `EditorViewModel` command/session methods and legacy domain types used by panels. `LegacyPreviewCoordinator` is intentionally transitional and remains the only new preview boundary that imports the old native motion, session, dispatcher, frame conversion, media-cover, and diagnostics APIs.


Cover selection now also uses the preview boundary: `CoverEditor` requests still frames through `PreviewCoordinator` and persists either a selected album bitmap or a rendered video frame through `saveCoverBitmap`. Album crop decoding remains platform UI work and is dispatched through `Dispatchers.IO`; the screen no longer calls the legacy session, frame conversion helper, media helper, or engine dispatcher directly.


## 12. Thumbnail and waveform application boundary (incremental migration)

Timeline thumbnail strips, still frames, and audio waveform data now flow through `ThumbnailCoordinator`. The `Thumbs` cache retains its bounded in-memory LRU policy and pending-request coalescing, while the application composition root installs `LegacyThumbnailCoordinator` as a temporary backend. `Thumbs.kt` no longer imports legacy `core` or `engine` helpers or dispatchers. The adapter owns source decode and worker scheduling until the new Media Engine takes over.


## 13. Editor lifecycle and playback coordination (incremental migration)

Added `application/legacy/LegacyEditorCoordinator.kt` as the first implementation of the editor workspace port.

### Responsibilities moved behind the coordinator

- Opening a project session and obtaining its initial timeline snapshot.
- Owning the active legacy `MobileSession` reference and its destruction.
- Translating semantic `Seek`, `Play`, and `Pause` intents into the temporary backend calls.
- Reading the playback clock and detecting natural/end-of-timeline stops.
- Performing undo/redo and returning an updated timeline projection plus the user-facing action label.
- Saving, closing, handling empty-draft deletion, and releasing session/playback resources.
- Mapping the transitional timeline view into immutable `TimelinePresentation` state.

### ViewModel integration

`EditorViewModel` now delegates open, seek, playback control/clock polling, undo/redo, save scheduling, close, and final release to `LegacyEditorCoordinator`. The existing Compose state surface remains intact; timeline, playhead, playback, and selection values are mirrored into coordinator state.

The ViewModel still borrows `legacySession` for feature editing methods that have not yet migrated to typed application commands. This is an explicit anti-corruption bridge and **does not** mean the remaining editor command surface is decoupled. The adapter must be replaced as the new editor/session implementation becomes available.

### Source-level review notes

- The ViewModel no longer calls `MobileSession.open`, playback clock/control functions (`play`, `pause`, `seek`, `positionUs`, `isPlaying`, `clearPlayback`), history methods, or session destruction directly.
- No UI layout, panel composition, timeline geometry, playback cadence, or preview request behavior was intentionally changed.
- This migration has not been built or executed. Build, tests, device verification, benchmarks, and CI remain deferred to Phase 11.


## 14. Typed editor mutation boundary (incremental migration)

The editor application contract now defines backend-neutral `EditorValue` and `EditorMutation` types. The first migrated mutation group covers:

- `UpdateClipProperties` with immutable nested values and optional gesture grouping.
- `SetTrackMuted` for track audio state.
- `ReattachAudio` for restoring extracted audio.
- `SetClipRotation` for clip transform rotation.
- `SetTimelineExtra` for metadata such as beat marks and linkage notes.
- `EndGesture` for closing an undo grouping at the end of a user drag.

`EditorIntent.ApplyMutation` and `EditorIntent.EndGesture` route these operations through `EditorCoordinator`. The transitional adapter alone translates typed values into the previous backend's JSON command shape. The ViewModel no longer constructs backend operation payloads for the migrated operations.

The public `command(JSONObject)` remains an explicitly temporary bridge for panels whose command vocabulary has not yet been migrated. Import/media/feature operations also still use transitional session access. Phase 0 remains In Progress.

Source review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 15. File-backed editor operations behind typed mutations

Extended `EditorMutation` with application-level operations for adding prepared source paths to the main track, overlay/audio/sticker insertion, clip media replacement, reverse, background-image assignment, canvas resizing, and caption import.

The ViewModel remains responsible for Android URI access and copying selected files into the project area. The coordinator owns importing those prepared paths into the editing session and performing the actual timeline mutations. Updated timeline presentation, selected clip IDs, busy feedback, and save scheduling continue through the existing ViewModel state surface.

Remaining direct session access is now concentrated in panel-specific legacy editing blocks. Collage and AutoCut have been moved behind explicit composite mutations: the Android edge copies the selected URIs into project-local paths, while the coordinator adapter owns importing those paths, assembling the timeline, and applying the layout/trimming/transition sequence. Font import and SRT caption readback now use explicit coordinator operations, keeping session access and command serialization inside the adapter.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 16. Composite Collage and AutoCut workflows

Added explicit `EditorMutation.CreateCollageFromPaths` and `EditorMutation.CreateAutoCutFromPaths` operations to the application command contract.

The `EditorViewModel` now performs only Android URI-to-project-file preparation, busy feedback, mutation dispatch, and feature-specific UI follow-up. It no longer borrows `MobileSession` for the collage or AutoCut sequence and no longer constructs AutoCut's legacy transition batch.

`LegacyEditorCoordinator` owns the temporary backend translation and serialized execution:
- Collage imports at most nine prepared paths, places the first image on the main track, sets the square canvas, adds remaining images as overlays, and invokes the existing layout operation.
- AutoCut imports at most twenty prepared paths, adds them to the main track, applies the existing per-kind/per-position trim policy, and applies the existing alternating transition identifiers as one batch.

The existing UI entry points, limits, success feedback, collage panel opening, photo-project behavior, transition sequence, and save scheduling are preserved. The operation boundary is explicit and can later be reimplemented against the new engine without exposing session or JSON types to the ViewModel.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 17. Font import and caption export queries

Added two typed coordinator operations:
- `addFontFromPath(sourcePath)` imports a prepared project-local font path and returns the imported family name.
- `exportCaptionsSrt()` reads the current project captions as SubRip text.

`LegacyEditorCoordinator` performs both operations on the command dispatcher. Font import refreshes and publishes the updated timeline snapshot, history flags, and presentation state; the ViewModel schedules persistence and forwards the family name to the existing UI callback. Caption export returns plain text to the ViewModel, which retains the existing filename prompt and document-writing flow.

`EditorViewModel` no longer accesses the legacy session directly for these two workflows. Android URI copying and writing the user-selected output document remain at the platform boundary.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 18. Typed panel mutation migration

Extended the application mutation contract and transitional adapter with explicit operations for adding shapes and text at the current playhead, adding effect layers, moving clips between main and overlay tracks, extracting audio, freezing a clip, and applying the existing fill-all main-track batch.

The corresponding ViewModel entry points now dispatch typed operations rather than invoking legacy session extension methods through the generic edit lambda. Existing UI entry points, durations, style payloads, selected-clip behavior, and save scheduling are retained. The legacy adapter continues to serialize backend work and translate these operations to the current session API.

The fill-all mutation intentionally preserves the existing payload semantics; its current scale expression is unchanged and remains a source-audit item rather than being silently reinterpreted during this boundary migration.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 19. Legacy helper and query isolation

The editor application contract now exposes narrow operations for overlay-box presentation, timeline-extra reads, linkage and playback mute settings, and custom look import/removal. `LegacyEditorCoordinator` performs legacy session/global-helper access and maps clip boxes into `PreviewOverlayBoxPresentation`; the ViewModel consumes only that presentation result and the coordinator API.

Preview and export adapter construction is now owned by the legacy coordinator, removing the ViewModel's need to supply its borrowed `MobileSession` directly to those adapters. The remaining `MobileSession` borrow is private and confined to the temporary generic `edit` bridge. Existing UI state, panel routes, messages, selection behavior, and media-file preparation remain unchanged.

A source inspection also corrected the missing line separator between the AutoCut and AddShape branches in the legacy mutation dispatcher. No runtime/build verification has been performed; all builds, tests, device checks, and CI remain deferred to Phase 11.


## 20. ViewModel session boundary reduction

The generic edit lambda was only used by the remaining raw panel-command bridge. That lambda and the `MobileSession` import/borrow have been removed from `EditorViewModel`. The UI's existing `command(JSONObject)` entry point remains temporarily intact, but it serializes the payload and calls `EditorCoordinator.applyTransitionalPanelCommand`; only `LegacyEditorCoordinator` now invokes `MobileSession.apply` for this path and publishes the updated presentation state.

The coordinator exposes `hasActiveSession` separately from the presentation state's logical `isOpen` flag. This preserves the old guard behavior across `close()` and final `release()`, where a session may remain allocated briefly after the workspace is no longer presented. No panel layout or callback contract was changed.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 21. Media analysis and long-running feature isolation

Added ThumbnailCoordinator.autoAdjustments(path, atMicroseconds, width) and moved the bitmap histogram calculation into application/media/PhotoAutoAdjustments.kt. The legacy thumbnail adapter owns still-frame decoding and invokes the shared algorithm. Smart Lighting and Video Quality now request adjustment values through the media derivative boundary instead of importing the old decoder/Bitmap conversion or a helper from a UI panel.

Added UI-neutral EditorProcessingCallbacks for asynchronous editor operations. EditorCoordinator exposes semantic slow-motion interpolation and flicker-removal entry points. LegacyEditorCoordinator wraps the old SpeechListener, publishes the completed timeline before signaling completion, and contains native/session calls. VideoQuality.kt no longer accesses vm.session; it reads metadata through EditorViewModel.readTimelineExtra and starts both operations through coordinator-backed ViewModel methods.

The existing panel entry points, progress labels, success/failure feedback, frame timestamp calculation, histogram thresholds, and generated parameter values are retained. This remains a transitional implementation backed by the legacy media/editor adapters.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 22. Transitional panel compatibility facade

A complete source-level scan of the editor UI found that many preserved panels still call the previous session vocabulary directly or use the generic `edit {}` receiver. The migration therefore adds `LegacyEditorOperations`, a restricted operation facade that owns no native handle and resolves the active session only inside its adapter. It forwards the remaining panel queries (metadata, collage state, fonts, preview frames, overlay boxes) and asynchronous feature entry points (captions, speech, body effects, tracking, stabilization, cutout, and related tasks), plus the remaining generic edit commands.

`EditorViewModel.session` now refers to the facade rather than `MobileSession`; the `edit {}` receiver is also `LegacyEditorOperations`. `LegacyEditorCoordinator` serializes edit blocks on the command dispatcher and publishes the resulting timeline. New and migrated code should continue to use `EditorMutation` and semantic coordinator methods; this facade is temporary compatibility scaffolding and does not close Phase 0.

The same source audit restored the `roundToInt` import required by Video Quality's existing progress and slider labels after extracting its media-analysis helper. No build, tests, APK execution, device validation, benchmark, or CI was run.


### Stable facade identity

The coordinator retains one `LegacyEditorOperations` instance for its lifetime and exposes it only while a native session is active. This keeps Compose effect keys and remembered panel state stable across recomposition; the facade itself resolves the currently active session through its private provider and is never the native session object.


## 23. Caption count query isolation

Added `EditorCoordinator.readCaptionCount()` and the corresponding legacy adapter implementation. `EditorViewModel.captionCount()` exposes the query to panels without borrowing the legacy operation facade. The UI's existing count usage and selection behavior remain unchanged.

Source-level review only; no build, tests, device validation, benchmark, or CI was run.


### Additional panel metadata query migrations

Auto Captions now reads its caption ID list through `readTimelineExtra` and the existing caption count through the dedicated coordinator query. Body Effects, Isolate Voice, and Motion Blur now read feature metadata through the ViewModel's coordinator-backed query rather than the transitional session facade.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


### Completion of simple panel metadata reads

Other Panels now reads animation metadata through `readTimelineExtra`; Stabilize reads its level metadata through the same coordinator-backed query. Speech now uses `captionCount()` for the existing caption count. These changes remove the relevant metadata-only usages of the transitional operation facade while leaving the panel editing and processing entry points unchanged.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 24. Overlay geometry presentation migration

The Basic, Mask, Custom Cutout, and Chroma surfaces now request overlay geometry through `EditorViewModel.previewOverlayBoxes()`. The ViewModel delegates to `EditorCoordinator.previewOverlayBoxes`, and the legacy adapter maps engine `ClipBox` values into immutable `PreviewOverlayBoxPresentation` models. The four UI panels no longer import `ClipBox`, borrow the legacy operations facade to call `clipBoxes`, or schedule that query on the UI side.

The presentation model preserves the geometry fields consumed by the panels (`clipId`, centre, width/height, scale, rotation, and offsets). Existing panel controls, transform calculations, touch handling, and preview composition remain unchanged. The remaining cutout/background commands are still transitional and remain behind the facade.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


### Background read query migration

Added `EditorCoordinator.readBackground(clipId)` for reading the selected clip's background or the project-level background. The legacy adapter serializes the existing session query on the command dispatcher. `BackgroundPanel` now uses this ViewModel/coordinator query instead of retaining the transitional operations facade as a Compose effect key. Writes remain on the existing edit-command path for now.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 25. Collage query and layout command migration

Added `CollagePresentation` as an application-facing read model and `EditorCoordinator.readCollage()` as the query boundary. The Dock uses this read model to expose the existing Layout entry point, while CollagePanel reads the immutable IDs/layout projection and dispatches `SetCollageLayout` rather than invoking `layCollage` inside the generic ViewModel edit lambda.

`SetCanvasSize` now has an opt-in `reapplyCollageLayout` flag. PanelHost uses this typed mutation when the user changes canvas ratio; the legacy adapter sets the new canvas and reapplies the existing collage layout within the same serialized operation. Photo-frame canvas changes keep the default `false` behavior. UI layout, aspect-ratio choices, collage IDs, layout selection, and existing geometry calculations are preserved.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


### Project font query migration

Added `ProjectFontPresentation(family, path)` and `EditorCoordinator.readProjectFonts()`. The legacy adapter converts its font records into the app-facing read model; TextPanels consumes `EditorViewModel.projectFonts()` and retains the existing Android Typeface loading and font cache behavior. The panel no longer reaches through the compatibility facade for font metadata.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 27. Picker source-frame preview boundary

Added `PreviewCoordinator.renderMediaFrame(atMicroseconds, mediaId, width, height)`. The legacy preview adapter resolves the active session, obtains the requested source frame on the thumbnail dispatcher, and converts it into a Bitmap. `Pickers.kt` now requests this frame through its existing PreviewCoordinator dependency; the composable no longer reads `vm.session`, calls `frameWith`, schedules the legacy operation, or performs native frame conversion.

The existing request key, tile dimensions, LRU cache behavior, stale image retention while a replacement frame is loading, and rendered preview image remain unchanged.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 28. Auto Reframe and Stabilize operation migration

Added semantic `EditorCoordinator.autoReframe(clipId, canvasWidth, canvasHeight, callbacks)` and `stabilize(clipId, level, callbacks)` operations. The legacy adapter owns native session access and `SpeechListener` adaptation; Auto Reframe also applies the selected canvas dimensions before invoking the legacy operation and publishes that canvas snapshot if the later result callback contains no replacement timeline. The ViewModel bridges completion into its existing presentation/save scheduling.

`AutoReframe.kt` and `StabilizePanel.kt` now consume UI-neutral `EditorProcessingCallbacks` and invoke the ViewModel/coordinator methods. The selected aspect ratio and stabilization level, progress stages, completion feedback, cancellation controls, and panel layout are retained. No direct `vm.session` access or native listener types remain in these two panels.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 29. Tracking and Camera Tracking operation migration

Added `EditorCoordinator.track`, `cameraTrack`, and `cancelTracking` operations. `LegacyEditorCoordinator` adapts the legacy `TrackListener` into `EditorProcessingCallbacks`, publishes the resulting timeline before completion, and owns the native cancellation helper. The ViewModel exposes coordinator-backed methods and preserves save scheduling through the common completion bridge.

`TrackingPanel` and `CameraTrackingPanel` no longer access `vm.session`, invoke engine dispatchers, construct `TrackListener`, or call the global cancellation helper directly. Existing target position, camera zoom, progress indicators, Stop actions, panel dismissal, and success messages remain unchanged.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 30. Common panel action entry points

Added named ViewModel methods for deleting selected clips, restacking a layer, setting a clip or project background, and toggling clip loudness matching. BatchEditPanel, LayerPanel, OtherPanels, and PanelHost now invoke those semantic methods rather than constructing vm.edit { ... } blocks themselves. The restricted LegacyEditorOperations facade remains inside the ViewModel as transitional compatibility scaffolding, and LegacyEditorCoordinator continues to serialize the underlying legacy calls and publish updated timeline state. This step narrows UI coupling without changing panel composition or claiming Phase 0 closure.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.

## 31. Typed common panel mutations

Added EditorMutation variants for DeleteClips, RestackClip, SetClipBackground, SetProjectBackground, and SetClipLoudnessMatch. EditorViewModel now dispatches these typed mutations through EditorCoordinator, including the existing post-delete selection cleanup. LegacyEditorCoordinator owns the temporary calls to MobileSession and serializes them on Threads.commands. The four panel surfaces continue to use the same named ViewModel methods, with their UI composition and behavior retained. These migrated actions no longer pass through applyTransitionalPanelEdit.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 32. Typed transform, graph, transition and animation operations

Added typed batch contracts for multi-clip property patches and grouped keyframe updates, plus a composite ApplyClipAnimation mutation. The Basic panel uses typed keyframe/property mutations for transform adjustments and reset. GraphsPanel submits ease updates as typed keyframe data. Transition selection applies a shared clip-property patch through one typed batch mutation. AnimationChoices now submits its clear-key, generated-key, optional video-effect, and timeline-extra changes as one composite mutation; LegacyEditorCoordinator preserves the original command ordering and executes the batch on the serialized command dispatcher.

The UI call sites no longer construct raw legacy operation arrays for these migrated tasks. Existing panel controls, animation calculations, selection behavior, transition behavior, and save scheduling remain on the same UI pathways. This is still a legacy-backed adapter, not the replacement engine.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.

## 33. Speed and caption bulk mutations

Added typed SetClipSpeed and SetClipSpeedCurve mutations. Their legacy adapter translation retains the existing operation names and the speed gesture ID. Caption style propagation now builds immutable per-clip property updates and dispatches them through UpdateClipPropertiesBatch, preserving each caption's own content while applying the shared style in one batch. Panel layouts and control behavior are unchanged.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.

## 34. Asynchronous media and feature operations behind coordinator

Added coordinator-backed operations for background removal, auto captions, auto lyrics, speech generation, text-to-speech, body effects, voice isolation, motion blur, and clip enhancement. The legacy adapter retains session/global helper ownership and maps legacy SpeechListener progress/results to UI-neutral EditorProcessingCallbacks. Cancellation for these features is also routed through the coordinator. Remove Background, Speech, Auto Captions, Body Effects, Isolate Voice, Motion Blur, and Enhance panels no longer access the legacy operation facade for those processing operations.

Manual caption creation and transcript range cutting were added to EditorMutation. Basic Transform, Graphs, Transitions, Animation presets, speed/speed-curve controls, caption style propagation, filter/adjust Apply to All, and common clip actions now use typed mutation entry points or typed multi-clip batches. Existing panel UI and control flow were preserved.

## 35. Updated Phase 0 source-audit status

The earlier blocker list for voiceover captions, transcript operations, Custom Cutout, Video Quality, and the generic panel bridge is superseded: those paths have since been moved to typed mutations or coordinator-backed operations. The `LegacyEditorOperations.kt` facade, ViewModel `session` / `edit` / `command` compatibility methods, and raw coordinator command bridge have been removed.

A source-level scan of all 39 editor panel files found no remaining `vm.session`, `vm.edit { }`, or `vm.command(...)` call sites. Dock, Timeline, EditorScreen's keyframe control, and PreviewOverlay now dispatch semantic mutations. Collage layout code is in the application legacy adapter package rather than the UI panel package.

**Phase 0 remains In Progress.** The remaining work is no longer generic panel write coupling; it is read-model and platform-boundary completion:

1. Replace the remaining UI-facing legacy `TimelineView`, `ClipView`, and `RowKind` dependencies with application presentation models. The ViewModel and several remaining panel/read helpers still expose legacy timeline/session-derived data; Dock and Tool Search now consume application-owned clip/lane presentation values.
2. Complete the editor/preview/export lifecycle review and ensure diagnostics collection remains application-owned; the Performance Diagnostics screen now uses an application port and presentation model, while its legacy implementation is isolated in the adapter.
3. Complete the main preview and export adapter review, including request cancellation, Activity recreation, editor close, export job ownership, and resource release.
4. Perform a complete source-level dependency review and update the Phase 0 completion checklist only after those boundaries are clean.

No build, test, APK execution, device validation, benchmark, or CI was run. All executable verification remains deferred to Phase 11.

## 36. Application-owned editor presentation models

Moved `TimelineLaneKind`, `TimelineClipPresentation`, `TimelineRowPresentation`, `TimelinePresentation`, and `PreviewOverlayBoxPresentation` from the UI package into `application/editor/presentation`. The legacy coordinator now maps legacy session values into application-owned presentation contracts without importing UI packages. The UI retains only timeline time/duration formatting helpers.

## 37. Transitional panel bridge removal and interaction migration

Deleted `LegacyEditorOperations.kt` after migrating all editor panel actions to typed mutations or semantic ViewModel/coordinator methods. Removed the ViewModel's nullable facade property and generic `edit` / raw `command` methods, together with the transitional coordinator API/implementation. No panel call site depends on those bridges.

Additional typed interaction mutations now cover split, duplicate, trim, reorder-main, move-clip, keyframe toggle, and preview-overlay transform gestures. The transform keyframe batch preserves the existing `preview-transform` gesture grouping. Video Quality uses one composite typed mutation; voiceover captions, transcribe, pause removal, smart-stroke read, cutout-stroke insertion, and related async operations are coordinator-owned.

The collage layout math and legacy session command adapter moved into `application/legacy/LegacyCollageLayout.kt`, removing the legacy coordinator's import from `ui.editor.panels`.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 38. Performance diagnostics application boundary

Added `PerformanceDiagnosticsPort` and `PerformanceDiagnosticsPresentation` under the application diagnostics package. `LegacyPerformanceDiagnosticsAdapter` is the only UI-adjacent boundary that accesses the previous core decoder fallback counter and engine diagnostics snapshot/report implementation. `LunarLuminarApplication` provides the application-scoped port; `PerformanceDiagnosticsScreen` renders immutable section values, refreshes through the port, and copies the preformatted report. Its direct imports from core and engine packages have been removed.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 39. Dock text actions on typed mutations

Added `SetLastingText` and `AutoSplitText` mutations for the Dock's two remaining text actions. The Dock now invokes named ViewModel methods; the legacy coordinator performs the underlying calls on the command dispatcher and updates presentation through the shared mutation pipeline. This closes the final known generic `vm.edit { ... }` call sites in the Dock without changing its layout or user feedback.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 40. Dock and Tool Search read-side presentation migration

`Dock` and `ToolSearch` now read the selected clip and lane through `selectedClipPresentation` and `selectedTimelineLane`, and query the playhead's main clip via `mainClipPresentationAtPlayhead()`. Their helper signatures use `TimelineClipPresentation` and `TimelineLaneKind`; the UI no longer imports `ClipView` or `RowKind`. ID-based ViewModel operations preserve existing action behavior while containing legacy lookups behind the ViewModel boundary. The timeline presentation mapper now includes the additional audio/effect flags consumed by Dock.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 41. Arrange Layers typed mutation

Added `EditorMutation.ArrangeClip` and its serialized legacy adapter mapping. ArrangeLayersPanel now invokes `EditorViewModel.arrangeClip`, preserving the previous ordering direction and selected-clip result without depending on the removed generic edit lambda.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 42. Lane-oriented panel presentation migration

Added `EditorMutation.SetLayerReach` and its legacy adapter mapping; EffectLayer no longer uses the removed generic `vm.edit(...)` bridge. ArrangeLayersPanel now consumes `TimelineClipPresentation` / `TimelineLaneKind` and `timelinePresentation`, including its layer tile read model. LayerPanel and EffectLayer consume application clip/lane presentation queries. TransitionPanel reads the selected clip and main lane through application presentation models, and its source-frame helper accepts `TimelineClipPresentation`. Panel composition and controls remain unchanged.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 43. Speech catalog and model download boundary

Added `SpeechModelCatalog`, `SpeechModelPresentation`, and `VoicePresentation` to the application editor contract. `EditorCoordinator` now owns speech-model catalog queries, available voice queries, and speech-model downloads. `LegacyEditorCoordinator` performs the existing core catalog/download calls on the appropriate dispatcher, maps legacy model/voice objects into immutable application DTOs, and translates the native listener into `EditorProcessingCallbacks`. Any timeline result emitted by a download callback is published through the coordinator before completion is reported.

Migrated Auto Captions, Enter Captions, Speech, and Transcript panels to the application catalog and download APIs. Those panels no longer import `SpeechListener`, `TimelineView`, native speech catalog/download functions, or engine dispatchers. Cancellation continues through `EditorViewModel.cancelSpeech()` and the coordinator. The model choices, filtering, voice ordering, progress labels, and follow-on generation behavior are preserved.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 44. Beat detection and stabilization cancellation boundary

Added `EditorCoordinator.detectBeats(clipId, dense)` and `cancelStabilize()`. The legacy adapter resolves the selected clip from its owned timeline, preserves the original playback/source-end calculation (including the 1.0 fallback for invalid speed), executes native beat detection on the serialized command dispatcher, and maps beat positions into seconds before returning them. The Beats panel now reads the selected clip from `TimelineClipPresentation`, uses `timelineBeatTimes`, and calls the coordinator-backed detector. It no longer imports `ClipView`, `detectBeats`, or `Threads`.

Added coordinator-backed stabilization cancellation; StabilizePanel now asks the ViewModel to cancel rather than importing and calling the legacy native cancellation function directly. The existing progress labels, controls, and user-facing panel layout remain unchanged.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 45. Project media import boundary

Added `EditorCoordinator.importMedia(Uri)` and `importLookFromUri(Uri)`. `LegacyEditorCoordinator` now receives the application context and owns the previous `Media.importUri`, display-name, safe-name, and temporary `.cube` staging operations. The ViewModel no longer imports `engine.Media` or performs engine-backed file import itself.

Migrated project media preparation for Collage, AutoCut, Add to Main, Add File (audio/overlay), Replace Clip, Set Background Image, Add Sticker From URI, font import, and look import. The operation still returns a project-owned absolute path to typed mutations or the font/look application operation. Content stream reading for captions export/import and user-selected save destination remains in the platform-facing ViewModel because it is direct URI document I/O rather than media-engine project import.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 43. Clip metadata read boundary

Added `EditorCoordinator.readClipJson(clipId)` and implemented it inside `LegacyEditorCoordinator` against its owned legacy timeline snapshot. `EditorViewModel.clipJson` now parses the returned string through the application port rather than reaching into `ClipView.json`. This keeps the legacy JSON representation behind the adapter for existing panel helpers while preserving their current behavior.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 44. Audio and animation panel read-model migration

AudioEffectsPanel now selects its clip through `selectedClipPresentation` and keys filter-chain UI state by stable clip ID rather than the legacy JSON object. AnimationPanel and AnimationChoices now consume `TimelineClipPresentation`; title/sticker loop classification uses `timelineRowOf` and `TimelineLaneKind`. This removes these panels' direct dependency on legacy `ClipView` and `RowKind` without changing controls or animation behavior.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 45. Background panel presentation migration

BackgroundPanel now uses `timelinePresentation` and `selectedClipPresentation` to choose the active main-track clip. Its refresh effect keys off the presentation revision. No layout or panel behavior was intentionally changed. Phase 0 remains open: `EditorViewModel` still imports legacy `TimelineView`, `ClipView`, and `RowKind` for mutation results, beat calculations, and compatibility methods. Those boundaries must be migrated before Phase 1.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 46. Speed and blend panel presentation migration

Speed, Blend, Volume, Opacity, and Fade panels now resolve selection through `selectedClipPresentation`. Speed-curve metadata is read via `EditorViewModel.clipJson`, which routes through `EditorCoordinator.readClipJson`; `SpeedCurveEditor` accepts `TimelineClipPresentation` instead of `ClipView`. Panel controls and editing behavior are preserved. Phase 0 is not closed because the ViewModel still holds a legacy `TimelineView` state and exposes legacy compatibility operations.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


## 47. ID-based clip command migration

The editor ViewModel no longer exposes `clip(id)`, `selectedClip`, `rowOf`, or ClipView-based edit command overloads. Clip editing actions are expressed by stable clip ID and dispatched as typed `EditorMutation` values. Beat-time calculation and aggregation use `TimelineClipPresentation`. Dock call sites now pass IDs and use `mainClipPresentationAtPlayhead`; RatioPanel reads timeline dimensions from `TimelinePresentation`. The remaining legacy `ClipView` dependency is confined to ViewModel playhead/photo metadata helpers and will be removed when the presentation model carries all required media metadata.

Source-level review only; no build, tests, APK execution, device validation, benchmark, or CI was run.


### Phase 0 follow-up — Dock presentation guard

The Dock's collage entry condition now checks `timelinePresentation` instead of the legacy timeline view. UI-facing Dock and panel consumers in this batch no longer require `EditorViewModel.timeline` for their timeline-presence or dimensions checks.


## 29. Richer timeline clip presentation and ViewModel read migration

Extended `TimelineClipPresentation` with `mediaWidth` and `mediaHeight`, populated by the legacy adapter from source metadata. The ViewModel now uses the immutable timeline presentation for main-track clip lookup, playback duration bounds, beat-cache revision keys, original-size calculations, and main-track presence checks. The old `ClipView` and `RowKind` imports were removed from `EditorViewModel`, and `mainClipAtPlayhead()` now returns `TimelineClipPresentation` through the existing presentation lookup.

**Former Phase 0 blockers — all closed at the source/architecture level on 2027-01-01:**

1. `EditorViewModel` now exposes and stores only immutable `TimelinePresentation`; mutations and completed processing operations publish the coordinator's application state.
2. The ViewModel no longer imports the legacy `Threads` dispatcher or `userMessage` error helper. Platform document IO uses `Dispatchers.IO`; engine-specific scheduling and error adaptation remain inside the legacy adapter.
3. A full source scan of all 57 Kotlin files under `ui/` found no direct `capcraft.core` or `capcraft.engine` import/reference. Clip, lane, package, font, preview-frame, and imported-media read paths use presentation values or application ports.
4. Preview frame requests are invalidated on session/revision/size/playback changes and composition disposal. Export is explicitly cancellable from the export screen and again on editor close/release. The legacy coordinator owns playback clearing, session save, native destroy, and state reset.
5. README, roadmap, application contracts, and this architecture log have been reconciled to reflect the final boundary.

## 47. Phase 0 final architecture closure — 2027-01-01

Phase 0 is **Complete** for its stated purpose: establish the stable project architecture and remove legacy engine dependencies from the UI layer before implementing replacement engine capabilities.

### Final boundary state

- `EditorViewModel` receives `EditorWorkspaceServices` through `LunarLuminarApplication`, depends on `EditorCoordinator`, and exposes `TimelinePresentation` rather than a legacy `TimelineView`.
- The application contracts own clip/lane/timeline/overlay, package/parameter, font, project-library, preview, and export presentation surfaces. Legacy records are mapped inside their adapters.
- All 57 Kotlin files under `ui/` were source-scanned. No direct import/reference to `capcraft.core` or `capcraft.engine` remains in that package.
- `LegacyEditorCoordinator` is the transitional owner of `MobileSession`, playback, old command dispatch, and session destruction. The ViewModel never borrows the native session.
- `LegacyProjectLibraryAdapter`, `LegacyPreviewCoordinator`, `LegacyExportCoordinator`, and thumbnail/diagnostics adapters remain implementation details. The application composition root chooses them; the UI depends only on ports.
- `PreviewRequestGate` invalidates stale preview work when session readiness, revision, render size, playback mode, or composition lifetime changes.
- Active export cancellation is handled by the export screen and again by editor close/release. Release saves the session, clears playback, destroys the native session, and resets coordinator state.
- The user-visible editor UI and interaction layout were not redesigned as part of this boundary migration.

### Deferred by project policy

No build, tests, APK execution, device validation, performance benchmark, or CI was run. This is a source-level architecture completion only. The replacement engine/runtime implementation remains planned for Phases 1–8, and all executable verification remains reserved for Phase 11.
