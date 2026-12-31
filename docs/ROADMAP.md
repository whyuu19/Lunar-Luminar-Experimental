# Lunar Luminar — Engine Reliability & Performance Roadmap

This roadmap translates the AbsentMotion architecture review into staged work for Lunar Luminar. It is a plan, not a claim that the listed improvements are already implemented.

**Target validation device:** Xiaomi Mi 12.  
**Current status:** research complete; implementation pending.  
**Architecture rule:** preserve the Rust media foundation and avoid enabling an optional GPU path before Android device/queue/surface ownership is complete.

## Non-negotiable delivery rule: engine feature ↔ UI

A user-facing capability must be implemented end to end. If an engine feature requires user action or configuration, the app must expose a discoverable control for it and show its state.

For each such feature, verify:

- UI entry point/action exists and is reachable in the relevant workflow.
- Required choices/settings are available and have sensible defaults.
- Progress, success, failure, cancellation, and current state are visible where applicable.
- The UI action reaches the intended engine operation.
- The resulting engine state is reflected back in the UI.
- Reopen, stale-data, missing-file, and cancellation cases are handled.
- Tests or a written manual verification checklist cover the complete path.

Example: adding or improving proxy support requires the corresponding UI flow to generate/rebuild/use a proxy and communicate its state. Backend code alone does not complete the feature. Do not add decorative controls for internal details that need no user choice.

## Phase 0 — Baseline and observability

**Status:** Instrumentation implemented; Xiaomi Mi 12 baseline capture pending. Phase 1 implementation has been added, but the Phase 0 baseline remains uncollected.

- Added **Settings → Performance diagnostics** with preview frame-time p50/p95/max, preview failures, skipped playback frames, sampled process PSS/current peak, Android thermal status, decoder fallback events, and last export duration/result.
- Preview metrics are sampled at the Android frame-to-Bitmap boundary; export metrics cover the native export until its completion callback. Runtime memory and thermal samples are rate-limited to at most one sample every two seconds.
- Added a process-local Rust counter for explicit MediaCodec/hardware decoder fallback events and exposed it through UniFFI.
- Diagnostics keep no media filenames, project titles, file paths, or media content. Metrics reset when the app process restarts.
- Stale preview requests are explicitly marked **not measured yet**; Phase 1 will add generation-token/request accounting rather than reporting a misleading zero.
- The repeatable Xiaomi Mi 12 benchmark procedure and a blank results sheet live in [PERFORMANCE-BASELINE.md](PERFORMANCE-BASELINE.md). Real device values must be collected from the installed build; source inspection cannot substitute for a phone run.

**Exit criteria:** fill the Xiaomi Mi 12 baseline results from the diagnostics screen using the repeatable test scenarios, then record the app/build version and test conditions. Do not claim a speed or stability improvement from this phase alone.

## Phase 1 — Preview scheduling and lifecycle correctness (P0)

**Status:** Core implementation committed; CI/unit-test and Xiaomi Mi 12 validation pending.

- Conflate paused/scrub preview updates before dispatch, then use latest-action cancellation so only the newest pending playhead request is submitted.
- Add request-generation tickets. Project/session, timeline revision, preview dimensions, and playback-mode changes invalidate outstanding results; stale native completions are discarded before Bitmap conversion/publication.
- During playback, discard a decoded frame if the audio playhead has already passed its target frame; retain one-frame look-ahead when it is still useful.
- Keep `Threads.preview` as the single serial Kotlin preview lane. The native `Monitor` remains CPU/RGBA-backed and thread-safe; no Android GPU device/queue is created in this phase.
- Cancel superseded queued audio seeks so rapid scrubbing cannot leave a backlog of obsolete seek jobs.
- Add preview-request/stale-result counters to Settings → Performance diagnostics and the copyable report.
- Add unit tests for generation ownership, effect invalidation, and exactly-once stale accounting. Add the Xiaomi Mi 12 manual checklist in [PHASE-1-DEVICE-TEST.md](PHASE-1-DEVICE-TEST.md).

**Exit criteria:** CI unit tests and debug APK build pass; on-device rapid scrubbing, paused edits, playback, fullscreen resizing, background/foreground, and reopen tests show no stale frame replacing a newer state; preview work remains serial and pending input is latest-only.

**Validation note:** Phase 0 device measurements are still pending. Phase 1's code work proceeds independently, but no before/after performance claim is made until the Mi 12 baseline and Phase 1 test checklist are recorded.

## Phase 2 — Android GPU preview integration (P0 prototype)

**Status:** Research gap identified; not wired through the current Android monitor initialization.

- Prototype the existing wgpu compositor through an Android-owned surface/device integration.
- Enable the optional GPU monitor only when device, queue, render-thread, and surface lifetimes are explicit.
- Handle resize, background/foreground, surface loss, and device loss.
- Add backend validation, bounded recovery, diagnostics, and automatic fallback to the current path.
- Benchmark the prototype against the RGBA/Bitmap route before making it default.

**Exit criteria:** measurable benefit on target devices, repeatable lifecycle tests, and no regression in fallback behavior.

## Phase 3 — Adaptive preview quality and thermal-aware export (P1)

**Status:** Planned.

- Adapt preview resolution/quality using measured render duration and current interaction mode.
- Use hysteresis to avoid quality oscillation.
- Keep playback, scrubbing, and paused inspection policies separate.
- Use Android thermal signals to pace export conservatively; do not transplant another app's thresholds or delay values blindly.
- Preserve export progress and cancellation responsiveness while throttling.

**Exit criteria:** better sustained responsiveness under load without unacceptable quality or export regressions.

## Phase 4 — Cache and export hardening (P1/P2)

**Status:** Planned.

- Audit current cache budgets and eviction behavior under large projects and memory pressure.
- Add dependency-aware invalidation only where dependencies are represented reliably in the project model.
- Consider a persistent GPU pipeline cache after the GPU backend/device identity is stable.
- Verify exported tracks, duration, and representative decoded frames.
- Test cancellation, low-storage, malformed media, and decoder fallback paths.

**Exit criteria:** bounded memory behavior and export verification that catches invalid output.

## Phase 5 — Feature completeness and UI integration

**Status:** Ongoing acceptance requirement for every new feature; feature-specific work is not yet scheduled.

- Review engine capabilities that currently lack a discoverable UI entry point.
- For each user-facing capability, implement the relevant tool/panel/button, settings, status, and error states.
- Include accessibility labels and sensible disabled/loading states.
- Verify UI → state/model → engine → result → UI feedback.
- Do not mark a capability complete while it is reachable only through hidden engine code or debug-only calls.

**Exit criteria:** every shipped user-facing engine capability has a complete and testable user workflow.

## Implementation constraints

1. Preserve Lunar's existing Rust reader pool, prefetch scheduling, proxy/scrub-copy support, decoder fallback, and export architecture unless measurements show a specific defect.
2. Do not replace wgpu with another renderer wholesale just because AbsentMotion uses Skia. Borrow design patterns, not an unnecessary second rendering stack.
3. Do not turn on the optional GPU feature without passing the required device/queue and surface integration.
4. Do not copy magic constants such as cache sizes, decoder counts, retry limits, or thermal delays without measuring them on supported devices.
5. Do not claim improved stability or speed without before/after measurements.
6. Preserve project licensing and third-party notices. The architecture review describes patterns and does not import AbsentMotion source code.

## Related documentation

- [AbsentMotion architecture review](ABSENTMOTION-ARCHITECTURE-REVIEW.md)
- [Project README](../README.md)
