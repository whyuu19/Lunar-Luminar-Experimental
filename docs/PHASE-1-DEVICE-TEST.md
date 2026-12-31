# Phase 1 — Xiaomi Mi 12 device validation

This checklist is for the first debug APK built from the Phase 1 implementation. It validates correctness on a real device; it is not a benchmark claim.

## Before testing

- Install the Phase 1 debug APK over the previous Lunar Luminar debug build.
- Open **Settings → Performance diagnostics** and use **Copy report** once to capture a starting snapshot.
- Use a project with at least three video clips and one overlay or text layer. Keep the original media files available.

## Test scenarios

1. **Rapid scrubbing:** drag the timeline playhead back and forth across clip cuts, then release it. The preview should settle on the final playhead position, not remain on an older request.
2. **Rapid seek taps:** scrub repeatedly while the preview is decoding. The UI should remain responsive; obsolete queued audio seeks should not accumulate.
3. **Paused edits:** pause, move to a different clip, and apply a visible edit such as transform, filter, or text placement. The preview should show the latest timeline revision.
4. **Playback under load:** play across several cuts while repeatedly opening/closing panels. The preview may skip frames to keep pace with playback, but an older decoded frame must not replace a newer playhead frame.
5. **Preview resize:** enter and exit fullscreen while paused and while playing. Check for stale-size frames, stretched output, or a preview that stops updating.
6. **Lifecycle:** background the app, return, close the project, and reopen it. The preview should recover and show the correct project frame.
7. **Export sanity:** export a short sample and confirm it plays and has the expected duration and visible edits.

## Diagnostics to collect

After the scenarios, return to **Settings → Performance diagnostics** and copy the report. Record:

- Preview requests submitted, rendered frames, stale results discarded, and failed frames.
- Frame-time p50/p95/max, skipped playback frames, process PSS, thermal status, and decoder fallback events.
- Any visible symptom, the scenario that triggered it, and whether it happened once or repeatedly.

Stale-result counts can increase during aggressive scrubbing or playback when the target becomes obsolete. The acceptance signal is that those obsolete results are discarded, the preview settles on the newest state, and failures do not accumulate or freeze the editor. Compare frame-time and memory numbers only against a Phase 0 baseline collected with the same project, test sequence, device conditions, and build mode.

## Report back

Send the copied diagnostics report plus any reproduction steps. Do not clear app data before collecting the report; metrics are process-local and reset when the app process restarts.
