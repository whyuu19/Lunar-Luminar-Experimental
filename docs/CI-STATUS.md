# CI Status — Android Build

**Last updated:** 2027-01-02  
**Current state:** Build failed; source correction required before Phase 6 can proceed.

## Latest run

| Field | Value |
|---|---|
| Workflow | Lunar Luminar Android Build |
| Run | [#17](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53280583309) |
| Branch | `main` |
| Tested commit | `c1121a4883e7d652222e67a8010f9554582fcc84` |
| Trigger | Manual `workflow_dispatch` |
| Conclusion | **failure** |
| APK artifact | Not produced; upload step was skipped |

## Job and step result

The job **Build Android debug APK (arm64-v8a)** completed with failure.

Successful preparation steps:
- Checkout source.
- Install build dependencies and Java 17.
- Install Android SDK and NDK.
- Set up the pinned Rust toolchain.
- Cache Rust/mobile dependencies and install `cargo-ndk`.
- Build FFmpeg for Android.
- Fetch the sherpa-onnx Android runtime.
- Verify the mobile build environment.

Failure:
- **Build Lunar Luminar APK** — failed in Gradle task `:app:cargoBuildDebug`.
- The Rust compiler reported **E0308 (mismatched types)** at `src/crates/capcraft-android/src/session.rs:280:9`.
- The enclosing function's declared return type is `Result<Outcome, MobileError>`, but the returned expression has type `Result<EditorView, MobileError>`.
- Cargo exited with code 101; Gradle reported the build failed.
- **Upload debug APK** was skipped because the APK build step failed.

This is a Rust type-contract failure, not evidence that the six Kotlin import/type corrections failed. Those Kotlin changes are present in the tested commit, but the complete Android build is not green yet.

## Compile-fix commit under verification

Commit [`c1121a4`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/c1121a4883e7d652222e67a8010f9554582fcc84) applies the six requested Kotlin source corrections:
- Remove the two invalid collage imports.
- Use `PreviewOverlayBoxPresentation` in `BasicPanel`.
- Add the missing `EditorValue` and `ProjectFontPresentation` imports.
- Add `MutationOrigin` and `RowKind` imports in the legacy mutation files.

The run exposed the next blocking compile error in the Rust session API. No APK artifact was uploaded.

## Gate and next action

- Phase 6 remains **ON HOLD**.
- Do not mark the compile-fix/build gate complete while CI is red.
- Resolve the `session.rs` return-type mismatch at the source/API boundary, review the resulting diff, and rerun the named Android Build workflow.
- Resume later phases only after the required build/verification gate is green.

This document records the observed run result. It does not claim that a source fix for the Rust error has been made.
