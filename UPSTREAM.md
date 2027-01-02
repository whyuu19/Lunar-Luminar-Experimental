# Upstream source and provenance

## Origin

This repository initially imported the Android source tree from:

- Project: [CapCraft Android](https://github.com/bearcraft-studios/capcraft-android)
- Imported snapshot commit: `31b4109dbee216612c5416eb400532e4d01a8a16`
- Upstream license recorded by the imported project: GNU Affero General Public License v3.0 (AGPL-3.0)

The repository therefore has CapCraft source provenance and must currently be described as a modified fork/derivative at source level. Lunar's independent-product direction does not erase that history or automatically remove obligations attached to retained or modified code.

## Approved product direction

Lunar Luminar is intended to become an independent Android 2D video editor. It will own its product identity, UI/UX, application architecture, canonical project model, interfaces, and roadmap. It may retain selected reusable open-source components only after their exact origin, license, notices, modification status, and distribution obligations have been reviewed.

CapCraft is an origin/provenance reference only. It is not Lunar's product identity, design authority, or a source that should continue to be blindly synchronized into Lunar.

## Import and synchronization policy

The legacy workflow `.github/workflows/import-capcraft.yml` still contains an upstream snapshot import routine. **Do not manually dispatch or otherwise use that workflow for routine development.** It can overwrite repository files outside its exclusion list and conflicts with the approved independent-product direction. Retiring that workflow and replacing it with explicit, reviewed component-level vendoring is migration work; until that is done, treat the workflow as unsafe for normal use.

No automatic upstream synchronization is part of the approved target workflow. Any future upstream code intake must be an explicit, reviewed change that records:
- exact source repository and commit/tag;
- exact files/modules imported or updated;
- license and notice obligations;
- local modifications and compatibility impact;
- whether the component remains isolated behind a Lunar-owned interface.

## License and notices

The original CapCraft snapshot records AGPL-3.0. Retained or modified AGPL-covered code may carry source-disclosure, notice, and other obligations depending on how it is used and distributed. A package/module boundary or a rename does not by itself remove those obligations.

Keep applicable upstream `LICENSE`, `NOTICE`, and third-party notices with redistributed copies or modified versions. Review every retained component independently; do not assume all files in the repository share one license. This file is provenance documentation, not a legal determination.

## Status

- **Origin:** CapCraft Android snapshot.
- **Current classification:** modified fork/derivative; source separation is incomplete.
- **Approved destination:** independent Lunar product retaining only reviewed open-source components.
- **Migration completion:** not yet claimed.
