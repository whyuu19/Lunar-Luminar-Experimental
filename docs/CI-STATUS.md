# CI Status — Android Build

**Last updated:** 2027-01-02  
**Current state:** Run #23 is in progress on the latest source commit. Earlier compiler blockers have been corrected; the APK build step is running. No green result or APK artifact is claimed yet.

## Current run — #23

| Field | Value |
|---|---|
| Workflow | Lunar Luminar Android Build |
| Run | [#23](https://github.com/whyuu19/Lunar-Luminar-Experimental/actions/runs/53291495205) |
| Run ID | `53291495205` |
| Branch | `main` |
| Tested commit | [`c1802af1d72aab5931cf1677609cced76a72597c`](https://github.com/whyuu19/Lunar-Luminar-Experimental/commit/c1802af1d72aab5931cf1677609cced76a72597c) |
| Trigger | Manual `workflow_dispatch`, dispatched by the user |
| Workflow/job state | **in_progress** |
| APK artifact | Not listed at the latest observation; upload is pending |

### Step status at the latest GitHub API observation

Successful:
- Set up job.
- Check out source.
- Install build dependencies.
- Set up Java 17.
- Install Android SDK and NDK.
- Set up pinned Rust toolchain.
- Cache Rust and mobile dependencies.
- Install cargo-ndk.
- Build FFmpeg for Android.
- Fetch sherpa-onnx Android runtime.
- Verify mobile build environment.

In progress:
- **Build Lunar Luminar APK**.

Pending:
- **Upload debug APK**.

No failed step was present in the latest job response. This is an intermediate observation only. Do not mark the run green until GitHub reports a successful terminal conclusion and the uploaded APK artifact is visible.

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

Run #23 is the first build attempt against the latest commit containing these fixes.

## Verification gate

- Phase 6 remains **ON HOLD**.
- The focused manual Android Build CI run is explicitly authorized to verify the compiler corrections; it is not the full Phase 11 testing stage.
- Do not claim a green build until Run #23 (or a corrected successor) reaches a successful conclusion and the debug APK artifact is confirmed.
- If it fails, read the raw GitHub job log, fix the actual compiler/build error, commit the correction, and dispatch a fresh manual run against the new `main` commit.
- Full unit/integration/device/performance verification remains deferred to Phase 11 after Phases 0–10 are complete and the user authorizes testing.
- TinyFish wallet balance does not block this manual GitHub-dispatched run; its status and artifacts are read directly from GitHub.

