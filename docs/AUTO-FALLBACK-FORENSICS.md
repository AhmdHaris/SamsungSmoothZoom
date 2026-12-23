# Auto Lens Fallback Forensics — v0.3.9

## Scope

This document describes only the Samsung Camera 16.0.00.74 / supplied Core2 DEX path inspected for this project. The LSPosed module observes the path; it does not alter the policy or camera requests.

## Verified Java-side path

1. `PrepareMakerRequest` reads `CameraSettings.Key.AUTO_LENS_SWITCHING`, compares the integer setting to `1`, and passes the resulting boolean to `MakerConnectionInfo.enableAutoFallBack(boolean)`.
2. `PrepareVideoMakerRequest` contains the corresponding Video path.
3. `MakerConnectionInfo.enableAutoFallBack(boolean)` updates `DeviceConfiguration.Parameters.j`:
   - `true`: clears bit `0x2` (`and -3`);
   - `false`: sets bit `0x2` (`or 2`).
   It then stores the updated Long under `SemCaptureRequest.k0` in `DeviceConfiguration.Parameters.a`.
4. `ConnectMakerRequest.connectCamDevice(CameraId)` obtains `InternalConnectionInfo` from `MakerProvider`, creates `DeviceConfiguration`, assigns `InternalConnectionInfo.getParameters()` to `DeviceConfiguration.p`, then calls `MakerInterface.connectCamDevice(...)`.
5. `MakerBase.setRunningPhysicalId(CamCapability, CaptureResult)` reads `SemCaptureResult.E0` when the capability predicate allows it. If the value differs from `mRunningPhysicalId`, it stores the new string and dispatches the running-physical-ID callback. This method reports the ID supplied in the capture result; it does not calculate or select that ID.
6. `MakerBase.setCapturePhysicalId(DynamicShotInfo, CamCapability)` derives the still-capture physical ID from `DynamicShotInfo.e` when non-null, otherwise from `mRunningPhysicalId`, otherwise from the logical multi-camera main physical ID, and finally from the camera ID. It stores the parsed integer in `mCapturePhysicalId`.
7. `MakerBase.setCaptureSubPhysicalId(DynamicShotInfo)` similarly prefers `DynamicShotInfo.f`, otherwise the stored running sub-physical ID, then converts it to the capture sub-physical ID.

## What v0.3.9 observes

- `AUTO_LENS`: requested setting boolean, resulting policy bits/map value, and the Samsung request-preparation caller when it is present on the call stack.
- `MAKER_CONNECT`: the returned `DeviceConfiguration.Parameters` object identity, `j` policy value, bit `0x2`, and `SemCaptureRequest.k0` map value at the getter hand-off.
- `PHYSICAL_CAMERA`: current physical-ID transitions plus a transition-only snapshot of selected standard `CaptureResult` fields and the associated `CaptureRequest` fields.
- `PHYSICAL_CAMERA`: capture-time `DynamicShotInfo.e/f`, running ID, capability identifiers, and resulting `mCapturePhysicalId` / `mCaptureSubPhysicalId`.

## Interpretation boundary

The inspected Java path establishes how the app configures and hands off the fallback policy, and how Core2 reports or reuses physical IDs. It does not expose the internal sensor-selection algorithm that produces `SemCaptureResult.E0`. A transition from physical ID `52` to `0` with no new app zoom request is consistent with automatic fallback, but this instrumentation cannot name the exact HAL condition or algorithm responsible.

CaptureResult metadata is contextual evidence only. A coincident AF, AE, exposure, crop, or zoom value is not proof that the field caused the transition. Missing keys are reported as unavailable/null; no values are synthesized.

## Controlled test

Run Photo mode separately from Video mode. For each Auto Lens condition:

1. Start a fresh Samsung Camera process and confirm the expected `AUTO_LENS` policy event.
2. Confirm `MAKER_CONNECT` reports the same policy bit/map value at the parameter hand-off.
3. Set zoom to 3.0x and hold without touching the zoom UI for five seconds.
4. Capture one still photo while holding 3.0x, then wait a few seconds.
5. Export the complete LSPosed log and label the Auto ON/OFF condition.

Repeat each condition at least twice with the same scene and lighting. Do not mix Photo and Video results in one comparison. Do not modify the module's observer-only hooks or camera settings other than the Auto Lens condition being tested.
