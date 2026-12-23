# Camera 17 Zoom Observer Isolation

## Scope

This patch adds a read-only observer for the supplied Samsung Camera `17.0.00.43` APK.
It does not alter the Camera 16 zoom engine, curve injector, hook targets, or hook installer.
The original source archive is retained unchanged; changes are made in a working copy.

## Version routing

`CameraVersionRouter` reads the installed package's `PackageInfo.versionName` only after both
`Application.attachBaseContext()` and the package classloader are available.

| Installed Camera version | Selected branch | Hook set |
|---|---|---|
| `16.0.00.74` | `installCamera16()` | Existing `CameraHookInstaller` with its original 79 `HookTargets`, plus existing remote config reader |
| `17.0.00.43` | `installCamera17()` | New six-target read-only `Camera17ZoomObserver` only |
| Any other / unreadable version | Fail closed | No camera hooks |

The Camera 17 branch never calls `CameraHookInstaller` or `RemoteZoomConfigReader`. The Camera 16
branch is the only branch that can call either one. Version matching is exact, not prefix-based.

## Camera 17 source-derived paths

The following mappings were checked against the uploaded Camera 17.0.00.43 Smali:

1. `p8.n1.v(l9.f0, int, int)` filters `l9.f0.ZOOM_VALUE`, checks previewing/support state,
   derives the active target, and creates `p8.l1` with variant `0`.
2. `p8.l1.a(u8.p)` is the generated apply callback. For variant `0`, it computes the crop region,
   derives `zoomInteger / 1000.0f`, and stages both crop region and
   `samsung.android.scaler.zoomRatio` through `u8.p.c()`.
3. `u8.p.c(CaptureRequest.Key, Object)` calls `MakerInterface.setPublicSetting()` after adding
   the key to its pending-key list. This is the direct Maker setting path for the normal zoom callback.
4. `p8.n1.e(float)` requests `SWITCH_TARGET_MAKER` when its target differs and emits
   `MakerPublicKey.r0`, mapped in this APK to `samsung.android.control.zoomJumpTargetRatio`.
5. `p8.e0.c(CaptureRequest.Key, Object)` sends a public setting through `p8.l0.a()` and the
   `APPLY_SETTINGS` request queue. It is observed separately from the direct `u8.p.c()` path.
6. `p8.e0.i(l9.x)` begins the `connectMaker` sequence. Its return is not treated as proof that
   Maker connection or preview restart has completed.

## Observer guarantees

- Each hook calls `chain.proceed()` exactly once.
- No argument or return value is modified.
- The hook priority is `PRIORITY_LOWEST` and exception mode is `PROTECTIVE`.
- Logs are filtered to zoom-relevant enum/key values where possible.
- `zoomRatio`, `zoomJumpTargetRatio`, and `SCALER_CROP_REGION` remain separate signals.
- `connectMaker` invocation return is labelled as such, not as connection completion.

## Explicit limitations

- This source pass does not prove the runtime physical sensor selection, HAL completion time,
  first stable preview frame, or lens-switch visual continuity.
- `p8.n1`, `p8.l1`, `p8.e0`, and `u8.p` are obfuscated names bound to this exact APK build.
  A different Camera 17 version must be re-decompiled before reusing them.
- The Android Gradle build and on-device Camera 17 runtime test are not completed in this
  environment. Do not install the resulting source as a production update until those validations
  are completed on a non-critical test setup.

## Shared Liquid Glass UI capability contract

The application uses one Liquid Glass UI for both supported exact builds. The UI does not
select a backend from the broad `16.x` / `17.x` family label. Android exposes an exact
`cameraRuntimeProfile` derived from `CameraVersionProfile`:

- `16.0.00.74` -> `CAMERA16_ENGINE`: the existing zoom editor is available.
- `17.0.00.43` -> `CAMERA17_OBSERVER`: the zoom editor is replaced by a read-only observer
  capability panel; no custom-curve controls are exposed.
- Any other, missing, or unreadable build -> `UNSUPPORTED`: tuning is locked and the router
  remains fail-closed.

The saved Camera 16 curve configuration is not reset or rewritten when the UI detects Camera 17.
It remains available for later use with the exact Camera 16 profile. The Camera 17 UI shows those
values as saved configuration only, never as active Camera 17 tuning.

The camera-process heartbeat now includes `runtimeMode`. Health is backend-specific:

- `CAMERA16_ENGINE` requires the configuration bridge and complete hook registration.
- `CAMERA17_OBSERVER` does not require the configuration bridge; it requires all six observer
  hooks to be registered without skips or setup failures.
- Unknown runtime modes are never reported as healthy.

The app compares the runtime heartbeat mode with the installed APK's exact expected profile. A
mismatch is shown as a mismatch and is not promoted to a healthy state.

When the heartbeat is stale or absent, the UI labels hook counters as the last observed
summary and does not display the previous configuration-bridge result as live readiness. This
prevents a terminated camera process from leaving apparently current hook/bridge status on screen.

## Validation status

Source-level checks and UI type/build checks are required before producing an installable APK.
The current source changes do not themselves establish device runtime compatibility. A successful
Android build is not equivalent to Camera 16 or Camera 17 on-device verification.
