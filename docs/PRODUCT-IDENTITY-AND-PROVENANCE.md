# Product Identity and Source Provenance

**Decision date:** 2027-01-02  
**Status:** Approved direction; migration not yet complete.

## 1. Product decision

Lunar Luminar is to become an independent Android-first 2D video editor. It owns:

- product name, visual identity, launcher identity, and eventual Android application ID;
- UI/UX, navigation, editor workflow, and user-facing feature decisions;
- canonical project model, domain contracts, application coordination, and public interfaces;
- architecture, implementation roadmap, release process, and documentation.

Lunar may retain selected open-source libraries or engine components when they are useful, compatible, properly attributed, and legally compatible with the intended distribution. Retaining an open-source component does not make the overall product a continuation of that component's original application.

## 2. Honest current classification

The repository began from a pinned CapCraft Android source snapshot. A source-tree comparison found substantial byte-identical content at matching paths. Therefore the current repository must be described as a **modified CapCraft fork/derivative**, not as a fully independent implementation.

The decision in this document defines the target state. It does not claim that source separation, package rebranding, dependency cleanup, or license review has already been completed.

## 3. What remains Lunar-owned

The following are product responsibilities and must remain under Lunar's control:

- Android application shell and user experience;
- project/domain model and serialization contracts;
- application coordinators, commands, state, and UI-to-engine integration;
- feature selection and prioritization;
- preview/export behavior and product-level error/status reporting;
- project storage, recovery, and user data lifecycle;
- app identity, branding, documentation, and release metadata.

Existing code should be retained only after its provenance and architectural ownership are understood. Where upstream application code remains tightly coupled to CapCraft identity or internal APIs, isolate, refactor, or replace it deliberately rather than performing a blind global rename.

## 4. Open-source component retention policy

A component may be retained only after recording:

1. component name and exact source repository;
2. exact version, commit, or release tag;
3. license and any additional patent/trademark terms;
4. required copyright, attribution, and third-party notices;
5. modifications made by Lunar;
6. source-disclosure or redistribution obligations that apply;
7. integration boundary and replacement strategy.

Prefer components that can be isolated behind Lunar-owned interfaces. Do not copy proprietary source, assets, branding, private implementation details, or material whose license is incompatible with the planned distribution.

The repository records CapCraft's imported source as AGPL-3.0. Renaming, moving, wrapping, or separating code does not automatically remove license obligations. This project documentation is not legal advice; distribution decisions require a component-by-component compliance review.

## 5. Migration sequence

1. **Provenance inventory:** classify files/modules as Lunar-authored, CapCraft-derived, Concat-derived, or third-party; record exact license evidence.
2. **Architecture boundary audit:** identify remaining app-level and engine-level dependencies on CapCraft-specific packages, APIs, names, and assumptions.
3. **Component selection:** decide which reusable components to retain, isolate, replace, or remove based on functionality, maintenance, Android support, and licensing.
4. **Import automation retirement:** prevent the legacy bulk CapCraft import workflow from overwriting Lunar-owned work. Future imports must be explicit and component-scoped.
5. **Identity migration:** update launcher label/icon, namespace, application ID, manifest references, native library names, build metadata, and documentation as one planned migration. Check installed-app update/data implications before changing application ID.
6. **Integration:** ensure retained components are consumed through stable Lunar-owned interfaces and all user-controllable capabilities have UI controls, settings, status, and feedback.
7. **Compliance closeout:** verify licenses, notices, source-offer/source-publication obligations where applicable, and redistribution contents before release.

Do not perform a blind repository-wide rename or remove license files as a shortcut.

## 6. Documentation authority

- `README.md` is the concise product/architecture/phase overview.
- This document is the authority for the independence decision and migration policy.
- `UPSTREAM.md` records source origin, import policy, and provenance.
- `NOTICE`, `LICENSE`, and `THIRD_PARTY_NOTICES.md` preserve legal and attribution records; update them only from verified component-level evidence.
- The README and roadmap must not describe the target independent state as already completed.

## 7. Current migration status

- Product direction: **approved — independent Lunar product**.
- CapCraft source provenance: **documented**.
- Current source classification: **modified fork/derivative**.
- Selected-component license inventory: **pending**.
- CapCraft application-code separation: **pending**.
- Legacy bulk import workflow retirement: **pending**.
- Complete Lunar branding/application ID migration: **pending**.
- Independent-product migration completion: **not yet claimed**.
