# Phase 5 — 2D Compositing Engine

**Status: Complete at source level — 2027-01-02**

This phase closes the shared 2D composition pipeline already present in the active source. The implementation was audited and its public contract/documentation was corrected; a second renderer was deliberately not introduced.

## 1. Rendering boundary

The composition path is divided into backend-neutral/adapter responsibilities:

| Contract | Owner | Responsibility |
|---|---|---|
| Pixel surface | concat-core::frame::Frame | Owned RGBA frame data, independent of Android and WGPU |
| Render command description | concat-render::plan::FramePlan | Output dimensions/time/canvas, ordered PlannedLayer values, and PlannedTreatment values |
| Backend contract | concat-render::compositor::Compositor | Render a plan, optionally combine transition frames, signal HDR output, and report backend loss |
| Production backend | concat-render::gpu::WgpuCompositor | GPU rendering, texture pooling, shader execution, blend pipelines, and a platform software-adapter path |

A FramePlan is the complete declarative input to composition. The plan does not contain Android views, Compose state, device handles, or WGPU textures. Media IO and decoding are performed by the caller/executor; backend-specific resources remain inside the compositor adapter and host's optional shared-device boundary.

The CPU compositor in reference.rs is compiled only for tests and is a parity oracle, not a second production backend.

## 2. Deterministic layer order and visibility

- Timeline::tracks() returns tracks bottom-most first. Its explicit order vector is the source of that order; plan_frame() preserves it rather than sorting layers by clip ID, file path, or UI position.
- The lowest track is the composition base. Higher tracks are drawn over it. This maintains the editor's convention that the Main Video row is presented first while remaining the bottom/background layer in the rendered image.
- plan_frame() includes only active video clips on enabled tracks. Audio and disabled tracks are excluded.
- The project flattening stage forwards track visibility as ExportClip.hidden; the preview/export timeline builder excludes hidden clips before creating the engine timeline.
- Treatment/adjustment layers are evaluated in track order and affect only the stack below their own track. Layers above them are drawn afterward.

A frame plan therefore has one stable back-to-front layer sequence for a given canonical project snapshot and timestamp.

## 3. Geometry, clipping, and masks

Geometry::of resolves a source crop rectangle, aspect-preserving fit, overscan, placement centre, scale/stretch, and rotation. The transform is derived from the evaluated clip transform at the requested timeline time. Offsets are frame-relative, not screen-widget-relative.

The draw path applies stabilization warp, crop, flips and fit, then per-frame effects, matte/shape coverage and transition shading, followed by placement and blending. Effects that must see a prepared crop/flip/fit receive a fitted intermediate image first. The transformed bounds are clipped to the output frame; inverse-mapped sampling covers rotated/scaled rectangles without leaving holes.

Coverage inputs include:
- Source alpha and layer opacity.
- Cropped source bounds and output-frame clipping.
- An image matte (including cutout output) sampled as alpha coverage.
- Analytic shape masks (including circle, rectangle, heart, star and band shapes), with inversion, position, rotation, size, feather and roundness.
- Wipe/fade shading where the resolved frame plan supplies it.

The Android editor already exposes the corresponding user controls: Basic/Transform, Blend/Opacity, Mask, and Layer/Arrange. The mask editor updates the canonical project representation; the compositor does not read control state from the UI.

## 4. Alpha and blend operations

The engine model defines fourteen blend operations: Normal, Multiply, Screen, Add, Lighten, Darken, Overlay, Hard Light, Soft Light, Color Burn, Color Dodge, Linear Burn, Difference, and Exclusion.

Normal, Multiply, Screen, and Add use fixed-function blend pipelines. The other ten modes require the current ground; the compositor snapshots the rendered stack before the layer and evaluates the mode against that ground. All layers are composited in the GPU working space, with alpha carried through premultiplied colour during blending.

An opaque canvas resolves to an opaque output. If the canvas alpha is below full opacity, output alpha is preserved for an alpha-capable destination; the alpha resolve converts the working premultiplied surface back into straight RGBA. The Compositor::render API comment now states this behavior accurately.

## 5. Preview and export integration

The active Android path is:

MobileSession.frame() → Monitor.frame() → PreviewPlan → preview_sources_of() → populated FramePlan → PreviewSources::pixels() / Compositor.

The export path is:

render_on() → render_picture() → plan_frame() + decoded frames/evaluated passes → composite_treated() → Compositor → encoder.

Both paths use the export timeline builder, canonical time quantisation, the same frame-plan builder, and the same compositor contract. They may choose different source quality, output dimensions, or execution scheduling, but layer order, transforms, masks, alpha, and blend semantics are shared. The optional host GPU-texture route is an adapter optimization; it does not define a second composition model.

## 6. Phase completion mapping

| Phase 5 requirement | Source implementation |
|---|---|
| Backend-neutral render surface and commands | Frame, FramePlan, PlannedLayer, PlannedTreatment, Compositor |
| Layer ordering and visibility | Timeline::tracks, plan_frame, project flattening and hidden filtering |
| 2D transforms and bounds | Geometry, Transform, Crop, Warp, bounded inverse mapping |
| Alpha and supported blend operations | premultiplied WGPU pipelines, Blend::ALL, grounded blend passes, alpha resolve |
| Clipping and masking | output bounds, crop, matte frame, cutout matte, ShapeMask coverage |
| Decoded media/evaluated properties | preview sources and export frame executor populate each PlannedLayer |
| Shared preview/export semantics | PreviewSources::composite, render_picture, composite_treated, Compositor |

Relevant user-facing entry points are BasicPanel.kt, PanelHost.kt, MaskPanel.kt, LayerPanel.kt, and ArrangeLayers.kt. The shared composition path itself consumes engine data and never queries these widgets.

## 7. Verification boundary

Source inspection confirms the order/geometry cases in plan.rs, the reference compositor and transition helpers, and integration coverage in concat-export for preview/export fades, wipes, transitions, masks, crop/flip, adjustment layers, and layered compositions. These tests were not run.

No Gradle/Rust build, test execution, APK generation, benchmark, device playback check, or CI run was performed for this closeout. This is an implementation/source audit only. All executable verification remains reserved for Phase 11, after Phases 0–10 are complete.

## 8. Scope guard

This phase is a 2D frame compositor only. It does not add a 3D scene graph, camera, mesh, lighting, or spatial animation system. Effects catalog expansion and product transition breadth remain in Phase 6; preview responsiveness hardening remains in Phase 7; export configuration/encoding hardening remains in Phase 8.
