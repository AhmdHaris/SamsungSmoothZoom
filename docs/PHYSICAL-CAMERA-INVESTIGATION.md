# Physical Camera Investigation — v0.3.4

## Scope

This document describes the physical-camera observations added in v0.3.4. The target signatures below were matched against the supplied Samsung Camera 16.0.00.74 DEX/Core2 smali archives. Runtime hook registration and returned values still need to be confirmed on the SM-G780G One UI port.

## DEX-verified data path

### 1. CaptureResult → MakerBase

`com.samsung.android.camera.core2.maker.MakerBase.setRunningPhysicalId(CamCapability, CaptureResult)`:

- checks Core2 capability predicates before reading the physical-ID fields;
- reads `SemCaptureResult.E0` from the `CaptureResult` as a `String`;
- compares it with `mRunningPhysicalId`;
- updates `mRunningPhysicalId` when the value changes;
- reads `CaptureResult.SENSOR_TIMESTAMP`;
- emits `MakerCallbackType.RUNNING_PHYSICAL_ID_CALLBACK` with the timestamp, capture result and current `CamDevice`;
- reads `SemCaptureResult.F0` into `mRunningSubPhysicalId` when the sub-physical-ID capability predicate is true.

The v0.3.4 `maker.physical.id.update` observer snapshots the two stored fields before and after the original method. It logs only when either field changes, avoiding a per-frame log flood. It also attempts to read the E0/F0 values and sensor timestamp from the same `CaptureResult` for cross-checking.

### 2. Core2 callback → Samsung Camera callback

`com.sec.android.app.camera.engine.core.callback.RunningPhysicalCameraIdInfoCallback` implements Core2's `RunningPhysicalIdCallback`.

- `enable(boolean)` registers this callback with `MakerCallbackProvider` when enabled and clears it when disabled.
- `onRunningPhysicalIdChanged(Long, String, CamDevice)` receives the sensor timestamp, reported physical-ID string and `CamDevice`.
- It forwards the ID through `BaseCallback.notifyEventToUiThread(...)` to `CallbackManager.RunningPhysicalCameraIdInfoListener.onPhysicalCameraIdChanged(String)`.

v0.3.4 observes both callback enable/disable and the callback invocation. The `Long` argument is logged as a capture sensor timestamp because the inspected `MakerBase` passes `CaptureResult.SENSOR_TIMESTAMP` to the callback manager.

### 3. Samsung logical lens mapping

`CustomMultiCameraIdController` stores a `HashMap` mapping an integer lens slot to Samsung `CameraId`:

- `getCameraIdByLens(int)` looks up the slot and returns a `CameraId` enum;
- `getLensByCameraId(CameraId)` scans the map and returns the corresponding integer slot.

These are useful for correlating lens UI/controller choices with maker connection requests. They must not be relabelled as physical sensor identifiers.

## ID vocabulary

| Value | What the inspected code establishes | What it does not establish |
|---|---|---|
| `CameraId` (for example `BACK_SEAMLESS_ZOOM`) | Samsung Camera's logical camera identifier used in its maker connection/controller path | The currently active physical sensor ID |
| `mRunningPhysicalId` / callback `String` | Core2's current running physical-ID string, read from `SemCaptureResult.E0` | That the string necessarily equals a public Camera2 physical ID on every ROM/port |
| `mRunningSubPhysicalId` | Core2's running sub-physical-ID string read from `SemCaptureResult.F0` when supported | A second independently streaming sensor unless runtime metadata confirms it |

## v0.3.4 event IDs

- `maker.physical.id.update` — logs state changes in Core2's stored main/sub physical IDs.
- `maker.running.physical.callback.enable` — logs callback registration state.
- `maker.running.physical.callback` — logs the callback timestamp, reported ID and CamDevice object identity.
- `lens.camera.id.by.lens` — integer lens slot to Samsung `CameraId` lookup.
- `lens.by.camera.id` — Samsung `CameraId` to integer lens slot lookup.
- `maker.connect.camera.id` — retained v0.3.3 logical maker-connection request.
- `lens.physical.camera.id` — retained ZoomPresenter listener observer; it is not the only source for the physical-ID path.

## Runtime validation still required

1. Confirm all new hook registrations appear in the LSPosed log. A registered hook alone does not prove the callback is enabled or invoked.
2. Switch between camera zoom levels that may trigger lens transitions, without changing other camera settings during the capture period.
3. Check whether `maker.running.physical.callback.enable` reports `true`.
4. Correlate `maker.physical.id.update` with `maker.running.physical.callback`, the retained `maker.connect.camera.id`, and the lens-slot mapping events.
5. Compare the observed `reportedPhysicalCameraId` values with `CameraManager` logical/physical camera IDs and `CameraCharacteristics.getPhysicalCameraIds()` from the live ROM. This last comparison is deliberately not assumed by the module.

No physical camera is forced or selected by these observers.
