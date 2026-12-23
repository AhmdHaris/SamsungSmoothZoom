# Auto Lens Switching policy trace — baseline retained in v0.3.4

This trace was introduced in v0.3.3. v0.3.4 retains it unchanged as context for the physical-camera investigation.

## Scope

This addition is observer-only and is pinned to the supplied Samsung Camera 16.0.00.74 DEX. It does not change `CameraSettings`, `DeviceConfiguration.Parameters`, `CaptureRequest`, `CameraId`, preview animation, repeating requests, or HAL state.

## DEX-verified path

In both `PrepareMakerRequest` and `PrepareVideoMakerRequest`, the camera reads `CameraSettings.Key.AUTO_LENS_SWITCHING`, converts the integer value `1` to `true`, and calls:

```text
com.sec.android.app.camera.engine.core.request.MakerConnectionInfo.enableAutoFallBack(boolean)
```

The inspected `MakerConnectionInfo.enableAutoFallBack(boolean)` implementation updates the `0x2` bit of `DeviceConfiguration.Parameters.j` and updates the map entry associated with:

```text
samsung.android.control.specialImageQualityPolicy
```

`true` clears bit `0x2`; `false` sets bit `0x2`. Other policy bits are preserved by the DEX implementation.

`ConnectMakerRequest.connectCamDevice(CameraId)` is also an exact method in the supplied DEX. v0.3.4 records the `CameraId` passed to this method. This is a Samsung camera identifier at the maker connection boundary, not proof of the physical sensor ID.

## Runtime events

- `AUTO_LENS [lens.auto.policy.configure]`: requested boolean, resulting `specialImageQualityPolicy` Long, bit `0x2` state, vendor key name and the map value when readable.
- `MAKER_CONNECT [maker.connect.camera.id]`: CameraId passed to the maker connection request.

The policy hook is expected during Maker preparation/reconnection, not on every zoom sample. Switching the Camera Assistant setting may require a maker reconnection or camera process restart before the new value is observed; this is a test condition, not a guarantee about every port.

## Interpretation limits

A `true` requested value and a cleared `0x2` bit prove that this Java-side policy was configured. They do not, by themselves, prove that Core2/HAL selected a different physical sensor or that the transition was visually seamless. Correlate these events with CameraId, physical-camera callbacks/metadata, and preview behavior.

If `mParameters`, field `j`, the vendor key, or map entry cannot be read on a port, the hook still proceeds with the original method and logs the unavailable field. Reflection failures are isolated from the camera call.


## v0.3.5 ON/OFF trace lesson carried into v0.3.6

The supplied paired trace contains both `enableAutoFallBack(true)` and `enableAutoFallBack(false)` sessions. The OFF session still contains observed Core2 physical-ID changes, and both sessions request `BACK_SEAMLESS_ZOOM`. This establishes only that setting the Java-side fallback flag to `false` does not eliminate every physical-ID change observed by the current hook. It does **not** establish that automatic fallback still occurred: a physical-ID change may have been caused by the manually requested zoom path, and the two sessions are not a strictly matched experiment. v0.3.6 therefore records app policy, Samsung `CameraId`, Core2 physical ID, and per-stream timing as separate signals.
