# CI Status — Android Build

**Last updated:** 2027-01-02  
**Current state:** Latest Android build is red; Kotlin source correction has been committed after the failed run. Another verification run is pending.

## Latest completed run

| Field | Value |
|---|---|
| Workflow | Lunar Luminar Android Build |
| Run | [#22](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53289670599) |
| Branch | `main` |
| Tested commit | `ccf925996e8737d8649cea958b13ffc97662aa8c` |
| Trigger | Manual `workflow_dispatch` |
| Conclusion | **failure** |
| APK artifact | Not produced; upload step was skipped |

## Job and step result

The job **Build Android debug APK (arm64-v8a)** completed with failure.

Successful preparation steps:
- Check out source.
- Install build dependencies and Java 17.
- Install Android SDK and NDK.
- Set up the pinned Rust toolchain.
- Cache Rust/mobile dependencies and install `cargo-ndk`.
- Build FFmpeg for Android.
- Fetch the sherpa-onnx Android runtime.
- Verify the mobile build environment.

Failure:
- **Build Lunar Luminar APK** — Gradle failed at `:app:compileDebugKotlin`.
- Kotlin reported a platform declaration clash for JVM signature `setProxyEnabled(Z)V` in `EditorViewModel.kt`.
- The `proxyEnabled` Kotlin property generates a JVM setter named `setProxyEnabled(Boolean)`, while the ViewModel also declared a function with that exact signature.
- **Upload debug APK** was skipped; no APK artifact exists for this run.

The Rust part of the same job compiled but emitted missing-documentation warnings:
- `src/crates/concat-host/src/session.rs:292`: public `Session::apply_within` method.
- `src/crates/capcraft-android/src/session.rs:110–116`: fields of `EffectKeyframeUpdate`.
- `src/crates/capcraft-android/src/session.rs:163–167`: fields of `MediaProxyStatus`.
- `src/crates/capcraft-android/src/session.rs:187`: public `MobileSession` type.

**Diagnostic clarification:** the raw GitHub job log does not contain Rust error E0407. The reported Rust items above were warnings, not the cause of run #22's failure. The actual blocking failure was Kotlin's duplicate JVM setter signature.

## Source corrections committed after run #22

The following changes are now on `main`, but have not yet been verified by a subsequent Android build:

- [`edfa726`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/edfa726e35fe37b635f3c609dd07c331b520b5fb) — renamed the ViewModel action to `updateProxyEnabled`, avoiding the generated property-setter collision.
- [`f6d4f7e`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/f6d4f7e07587bb61550013f7b16dea991615bdf1) — updated the proxy menu to call `updateProxyEnabled`.
- [`33e563a`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/33e563a8534045f56ed187bd81f57c62d480293a) — documented the exported Android session record fields and `MobileSession`.
- [`0bd437f`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/0bd437feff0d0aa09a78bdec65d39e74e1539c1c) — documented the gesture-scoped `Session::apply_within` API.

Earlier compile-source corrections and the RowView `trackId` correction remain in the current source history. The latest fixes are readback-verified from `main`.

## Verification gate

- Phase 6 remains **ON HOLD**.
- Do not mark the Android build gate complete until a fresh run against the latest `main` commit succeeds and uploads the debug APK.
- The next manual workflow dispatch is currently blocked because the TinyFish automation wallet has a negative balance. A new run must not be reported as started until a successful dispatch is confirmed.
- Once dispatch is available, rerun the named **Lunar Luminar Android Build** workflow, inspect the full job logs, fix any remaining compile failures, and repeat until the workflow and artifact-upload step are green.

This document records verified source and run state; it does not claim that the post-run corrections have passed CI.
