# Lunar — Approved Branding Direction

**Status:** Launcher icon direction approved by the user on 2027-01-02. Full implementation is scheduled for Phase 10.

## Approved launcher identity

The user-supplied launcher artwork is the visual source of truth for the Phase 10 rebrand. Its defining elements are:

- A near-black/deep-violet rounded-square field.
- A central white-to-violet stylized video/play mark.
- A violet orbital crescent wrapping around the mark.
- A small four-point sparkle above the mark.
- A restrained black, white, lavender, and vivid-violet palette.

The artwork is intended to be the Lunar app launcher identity. Preserve the symbol's silhouette, proportions, contrast, and visual character. Do not replace it with a generic video symbol or independently redesign it without explicit user approval.

## Phase 10 implementation requirements

1. Use the supplied artwork as the source when generating Android launcher assets.
2. Produce Android adaptive icon foreground and background layers, including correct safe-zone padding and density/resolution variants for supported Android versions.
3. Keep the launcher mark legible at small icon sizes; do not crop the crescent, sparkle, or play mark.
4. Apply the approved palette and visual language consistently to app identity surfaces, including splash/starting screen and branded UI elements where appropriate.
5. Reconcile app display name, metadata, documentation, repository references, and other product-facing identity strings.
6. Assess package name/application ID changes separately for install/update compatibility before applying them. Do not silently break upgrades from existing installs.
7. Remove stale branding only after all references have been inventoried and replacements are ready.

## Asset handling

The uploaded image in the 2027-01-02 project conversation is the approved artwork reference. The original binary asset should be placed in the repository's branding asset directory when the image asset is committed. Generated adaptive-icon variants should be derived from that original rather than redrawn from memory.

Suggested repository location for the source artwork: `docs/branding/lunar-launcher-source.png`.

## Verification boundary

Asset generation and branding implementation belong to Phase 10. Do not run builds, tests, device checks, benchmarks, or CI during Phases 0–10. Confirm launcher rendering, adaptive-icon crop/safe-zone behavior, splash appearance, and upgrade/install compatibility during Phase 11 only.
