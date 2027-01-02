# CI Status — Android Build

**Last updated:** 2027-01-02  
**Current state:** Run #23 completed successfully. The Android arm64-v8a debug APK was built and uploaded as a GitHub Actions artifact.

## Current run — #23

| Field | Value |
|---|---|
| Workflow | Lunar Luminar Android Build |
| Run | [#23](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53291495205) |
| Run ID | `53291495205` |
| Branch | `main` |
| Tested commit | [`c1802af1d72aab5931cf1677609cced76a72597c`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/c1802af1d72aab5931cf1677609cced76a72597c) |
| Trigger | Manual `workflow_dispatch`, dispatched by the user |
| Workflow/job state | **completed / success** |
| Successful job steps | **17 / 17** |
| APK artifact | `Lunar-Luminar-debug-arm64` |
| Artifact ID | `18464315378` |
| Artifact size | 65,138,923 bytes (about 62.1 MiB) |
| SHA-256 | `6f7db5631513776b1ba75eadf35b76575992ed4d9d25eda0eda16fc61664d6c6` |
| Artifact expiration | 2027-01-16 |

### Final step status

All steps completed successfully, including:
- Set up job and source checkout.
- Install build dependencies.
- Set up Java 17.
- Install Android SDK and NDK.
- Set up pinned Rust toolchain.
- Cache Rust and mobile dependencies.
- Install cargo-ndk.
- Build FFmpeg for Android.
- Fetch sherpa-onnx Android runtime.
- Verify mobile build environment.
- **Build Lunar Luminar APK.**
- **Upload debug APK.**
- All post-job cleanup steps and job completion.

The run's terminal conclusion is `success`; the artifact is present and has not expired. This verifies the focused Android arm64-v8a debug build and upload on the tested commit. It does not establish device/runtime correctness or replace the full Phase 11 verification matrix.

## Previous completed run — #22

| Field | Value |
|---|---|
| Run | [#22](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53289670599) |
| Tested commit | `ccf925996e8737d8649cea958b13ffc97662aa8c` |
| Conclusion | **failure** |
| Failure | Kotlin platform declaration clash: duplicate JVM signature `setProxyEnabled(Z)V` in `EditorViewModel.kt` |
| APK artifact | Not produced; upload step was skipped |

The raw GitHub job log showed that the `proxyEnabled` Kotlin property generated a JVM setter named `setProxyEnabled(Boolean)`, colliding with an explicit ViewModel method of the same signature. The raw log did not contain Rust error E0407; the Rust diagnostics shown in that run were missing-documentation warnings, not the build blocker.

## Corrections committed after Run #22

These source corrections were committed to `main` before Run #23:

- [`edfa726`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/edfa726e35fe37b635f3c609dd07c331b520b5fb) — renamed the ViewModel action to `updateProxyEnabled` to avoid the generated JVM setter collision.
- [`f6d4f7e`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/f6d4f7e07587bb61550013f7b16dea991615bdf1) — updated the proxy menu to call `updateProxyEnabled`.
- [`33e563a`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/33e563a8534045f56ed187bd81f57c62d480293a) — documented exported Android session record fields and `MobileSession`.
- [`0bd437f`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/0bd437feff0d0aa09a78bdec65d39e74e1539c1c) — documented the gesture-scoped `Session::apply_within` API.
- [`ccf9259`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/ccf925996e8737d8649cea958b13ffc97662aa8c) — retained the native `RowView.trackId` identity contract discovered by Run #21.

Run #23 successfully verified the post-Run-#22 corrections on commit `c1802af`.

## Verification gate and next phase

- The focused manual Android Build CI gate is **PASSED**.
- The arm64-v8a debug APK artifact was successfully uploaded and verified in GitHub Actions.
- The previous compiler/build blocker is cleared.
- Phase 6 is no longer blocked by the compiler gate. Resume implementation only when the user explicitly instructs continuation.
- Full unit/integration/device/performance verification remains assigned to Phase 11 after Phases 0–10 are complete and the user authorizes testing.
- TinyFish wallet balance was not needed: this run was dispatched by the user and status/artifact data were read directly from GitHub.

