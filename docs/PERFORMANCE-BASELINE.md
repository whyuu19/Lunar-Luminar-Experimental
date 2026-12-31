# Lunar Luminar — Performance Baseline

**Purpose:** capture a reproducible pre-optimization baseline before changing preview scheduling or enabling another renderer.

## Device and build record

| Field | Value |
|---|---|
| Device | Xiaomi Mi 12 |
| SoC / RAM variant | Fill from device information |
| Android / ROM | Fill from About phone |
| Lunar Luminar version | Fill from Settings → About |
| Git commit / build run | Fill from GitHub Actions |
| Date | Fill on the test device |
| Power mode / battery state | Record; keep consistent between comparisons |
| Ambient / starting thermal condition | Record; start each run after the phone cools |

## Repeatable test scenarios

Use the same local media files, project, export settings, and app build for every before/after comparison. Do not use private or personal media in a report shared publicly.

1. **Simple preview:** one 1080p H.264 clip on the main track. Play for 60 seconds, pause, then scrub across the clip for 30 seconds.
2. **Layered preview:** one main clip plus two overlays, a text layer, and one effect. Play for 60 seconds and scrub repeatedly.
3. **Long timeline:** at least ten cuts across multiple source files. Play through several cuts, then repeatedly seek across the timeline.
4. **Export:** export a 60-second timeline at 1080p/30 fps using the same codec and bitrate for every run. Record completion or failure and duration.
5. **Sustained session:** keep the editor active for 10 minutes, repeating preview, scrub and playback. Note any thermal-state change, stalls, or app restart.

Run each scenario three times. Allow the device to return to a comparable thermal state before the next run. Record the median result rather than selecting the best run.

## Metrics and interpretation

Open **Settings → Performance diagnostics**. The screen refreshes while open and can copy a plain-text report.

| Metric | What it means |
|---|---|
| Preview p50 / p95 / max | Time from requesting a preview frame through producing its Android Bitmap; lower is generally better |
| Preview failures | Preview frame requests that failed or could not produce a Bitmap |
| Skipped playback frames | Timeline frames skipped to keep playback in time with the playhead |
| Current / peak sampled PSS | Process proportional-set-size memory; peak is the highest sampled value, not a guaranteed absolute peak |
| Thermal status | Android's current thermal severity when sampled |
| Decoder fallback events | Explicit hardware decoder failures or unavailable decoder-seat events that caused software fallback; not a count of every frame decoded in software |
| Last export duration | Time between starting the native export and its completion/failure callback |
| Stale request count | Not available in Phase 0; Phase 1 will add explicit generation/request accounting |

PSS and thermal state are sampled at a maximum rate of once every two seconds while preview/export is active, and while the diagnostics screen is open. Preview samples retain the most recent 600 completed requests. All counters are process-local and reset when the app process restarts.

## Results worksheet

Copy a diagnostics report after each scenario and paste it here. Keep the three runs separate.

### Run 1
- Scenario:
- Build / commit:
- Diagnostics report:
- Notes (stalls, visual glitches, thermal changes):

### Run 2
- Scenario:
- Build / commit:
- Diagnostics report:
- Notes:

### Run 3
- Scenario:
- Build / commit:
- Diagnostics report:
- Notes:

## Current limitations

- No Xiaomi Mi 12 runtime measurements are claimed by this source change.
- Stale preview requests are not counted until Phase 1.
- Process PSS is sampled, so a short-lived memory spike between samples may be missed.
- Decoder fallback events count explicit fallback decisions, not intentionally software-decoded formats or every decoded frame.
- Do not compare runs made with different media, export settings, Android thermal states, or app builds.
