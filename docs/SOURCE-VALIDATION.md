# Source Validation Report — v0.3.4

## Baseline

- Copied from the locally available `SamsungSmoothZoom-v0.3.3` project.
- The supplied v0.3.3 source archive checksum validated before editing.
- Existing zoom curve, Auto Lens policy, PreviewAnimation and local UI code retained except for displayed version labels.
- App version incremented to `versionCode = 7`, `versionName = 0.3.4`.
- PC build paths retained for Windows and Linux/macOS. Android/Termux build documentation was removed.

## v0.3.4 DEX matches

The new target descriptors were matched against the supplied `classes3_smali.zip`:

| Hook ID | DEX owner and method | Verified behavior |
|---|---|---|
| `maker.physical.id.update` | `MakerBase.setRunningPhysicalId(CamCapability, CaptureResult)` | Reads E0 into `mRunningPhysicalId`, sends a callback on main-ID change, and conditionally reads F0 into `mRunningSubPhysicalId` |
| `maker.running.physical.callback.enable` | `RunningPhysicalCameraIdInfoCallback.enable(boolean)` | Registers or clears the Core2 callback |
| `maker.running.physical.callback` | `RunningPhysicalCameraIdInfoCallback.onRunningPhysicalIdChanged(Long, String, CamDevice)` | Forwards the physical-ID string to UI-thread listeners |
| `lens.camera.id.by.lens` | `CustomMultiCameraIdController.getCameraIdByLens(int)` | Looks up integer lens slot → CameraId |
| `lens.by.camera.id` | `CustomMultiCameraIdController.getLensByCameraId(CameraId)` | Looks up CameraId → integer lens slot |
| `device.repeating.state.dispatch` | `CamDeviceImpl.c()` | Dispatches `applySettings()` to the active repeating state in `f0` |
| `device.preview.camera2.submit` | `CamDeviceImpl.s0(CamDeviceRepeatingRequestCnt, PreviewStateCallback, boolean)` | Calls `CameraCaptureSession.setRepeatingBurst()` for Preview |
| `device.record.camera2.submit` | `CamDeviceImpl.t0(CamDeviceRepeatingRequestCnt, RecordStateCallback, boolean)` | Calls `CameraCaptureSession.setRepeatingBurst()` for Record |

## Runtime log recount

The two v0.3.3 logs were recounted with literal event-string matching:

- ON: 353 `engine.apply.request.execute`, 341 `maker.base.apply.settings`, 341 Preview `applySettings`, 2 Record `applySettings`.
- OFF: 570 `engine.apply.request.execute`, 539 `maker.base.apply.settings`, 5 Preview `applySettings`, 535 Record `applySettings`.

The previous interpretation that the Preview hook count alone represented missing calls was incomplete. Both state-specific counters must be considered.

## Checks performed for this package

- Confirmed the v0.3.3 ZIP checksum before using the baseline.
- Matched the eight new exact target signatures and inspected the relevant smali bodies.
- Compiled `HookTargets.kt` and `CameraHookInstaller.kt` with the installed Kotlin/JVM compiler against minimal Android/libxposed stubs. The isolated source compile passed; it is a syntax/type-shape check, not a build against the actual Android SDK or libxposed 102 artifact.
- Passed `sh -n` checks for the Linux/macOS desktop build and Gradle bootstrap scripts.
- Added changed-value gating to `maker.physical.id.update` so it does not emit a line for every capture result.
- Added only reflective reads; no argument, result, field, request or camera setting is written by these new observers.
- Updated PC-only build documentation and removed `BUILD-ON-ANDROID.md`.

## Not yet claimed

- No full Gradle build is claimed: this container has no installed Gradle command, no Gradle Wrapper JAR in the source tree, and no configured Android SDK. The provided desktop scripts bootstrap/verify the official Wrapper JAR and then run the actual build on the user's PC.
- No install or runtime registration on the actual SM-G780G is claimed by this source preparation.
- No physical-ID string has yet been matched against the live ROM's CameraManager physical-camera IDs.
- No conclusion is drawn that Auto Lens Switching causes the Preview/Record state distribution seen in the two v0.3.3 test logs.
