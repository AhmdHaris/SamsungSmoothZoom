# v0.3.11 — Maker zoom/crop payload and still-capture trace

## Scope and DEX provenance

The inspected target is Samsung Camera 16.0.00.74 and its bundled Core2 DEX. Relevant smali files:

- `smali_classes3/com/samsung/android/camera/core2/maker/MakerBase.smali`
- `smali_classes3/com/samsung/android/camera/core2/local/vendorkey/SemCaptureRequest.smali`
- `smali_classes3/com/samsung/android/camera/core2/device/CamDeviceImpl.smali`
- `smali_classes3/com/samsung/android/camera/core2/CamDeviceRequestOptions.smali`
- `smali_classes3/com/samsung/android/camera/core2/local/vendorkey/SemCaptureResult.smali`
- `smali_classes4/com/sec/android/app/camera/engine/ZoomController.smali`

This mapping is version-bound. The app's installed camera/APK and ported Core2 implementation must be checked before reusing signatures elsewhere.

## 1. ZoomController's public-setting values

The inspected `ZoomController` ordinary zoom update:

1. Receives the integer zoom level (`1000 = 1.0x`).
2. Calculates a crop rectangle from the active sensor array and zoom level.
3. Calculates a float ratio (`zoomLevel / 1000f`).
4. Writes Maker public keys `q` and `o0` when the values differ.

DEX alias mapping verified from the `MakerPublicKey` initialization:

| Samsung key field | Camera2/vendor key name | Use in this trace |
|---|---|---|
| `MakerPublicKey.q` | `android.scaler.cropRegion` | Integer crop rectangle |
| `MakerPublicKey.o0` | `samsung.android.scaler.zoomRatio` | Float zoom ratio |
| `MakerPublicKey.j0` | `samsung.android.control.zoomJumpTargetRatio` | Separate target-ratio path |

`setTargetZoomRatio(float)` is separate from the ordinary per-step crop/ratio update. Observing the target-ratio key is not proof that the current HAL interpolates the zoom or that the key becomes the actual crop of a frame.

## 2. MakerBase distributes the setting

Exact target:

`MakerBase.setPublicSetting(CaptureRequest.Key,Object)`

The inspected implementation:

- checks `mIgnoredPublicSettingList`;
- requires the Maker's connected device state;
- applies the key/value into `mPreviewRequestBuilderMap`;
- applies the key/value into `mPictureRequestBuilderMap`;
- when the Maker type equals `2`, also applies it into `mRecordRequestBuilderMap`.

v0.3.11 logs the input key/value and the map sizes before the original call. After the original call, it iterates entries for the current logical camera ID and reads the generic builder value back with `CaptureRequest.Builder.get(key)`. The output includes the pair's physical-ID set when readable.

The post-call readback is intentionally separate from the before-call input. Reading the builder before Samsung's call would show the previous value and could be mistaken for failure.

## 3. Core2 builder application

The inspected methods are:

- `SemCaptureRequest.e(Map,String,CaptureRequest.Key,Object)`
- `SemCaptureRequest.d(CaptureRequest.Builder,Set,CaptureRequest.Key,Object)`

`e()` iterates the builder map, matches the pair's logical camera ID against the supplied camera ID, and passes the builder plus its physical-ID set to `d()`.

`d()` calls:

- `CaptureRequest.Builder.set(key,value)`;
- `CaptureRequest.Builder.setPhysicalCameraKey(key,value,physicalId)` for each physical ID in the supplied set.

The method catches exceptions internally in the inspected DEX. A generic `Builder.get(key)` match alone would not prove that each `setPhysicalCameraKey()` call succeeded. v0.3.11 therefore reads back each physical override with the public `CaptureRequest.Builder.getPhysicalCameraKey(key, physicalCameraId)` method (available from API 28). The output keeps the logical builder readback and per-physical readbacks separate, and marks each requested/readback comparison.

A matching `getPhysicalCameraKey()` result is evidence that the override is stored in that Builder. It does not prove that the request was submitted, that HAL accepted it, or that an output frame reflects it. Android also conditions honoring per-physical settings on the corresponding physical output configuration and matching request target; the session/output path must be observed separately. See the Android API reference for [`getPhysicalCameraKey()` and `setPhysicalCameraKey()`](https://developer.android.com/reference/android/hardware/camera2/CaptureRequest.Builder).

## 4. Numeric crop-region output

`CameraZoomPayloadTrace` prints `android.graphics.Rect` as:

`Rect(left,top-right,bottom,widthxheight)`

Example shape only:

`Rect(100,200-1100,1200,1000x1000)`

The real coordinates must come from the runtime log. Do not infer an active-array crop from `zoomRatio` alone.

The trace filters noisy unrelated keys and currently recognizes:

- `android.scaler.cropRegion`
- `android.control.zoomRatio`
- `samsung.android.scaler.zoomRatio`
- `samsung.android.control.zoomJumpTargetRatio`
- `samsung.android.scaler.cropRegion`
- `samsung.android.scaler.digitalZoomRatio`

Some Samsung vendor metadata keys may only appear in results or request snapshots, not in `setPublicSetting()`. Absence from the Maker setter trace does not mean they are absent from the final result.

## 5. Still-capture request path

Exact `CamDeviceImpl` methods found in the supplied DEX:

| Method | Parameters | Meaning used by the observer |
|---|---|---|
| `P(CamDeviceRequestOptions)` | one picture options object | Single-picture submission path |
| `O(List)` | list of picture options | Multi-picture submission path |
| `N(ProcessRequestImpl.Sequence,List)` | request sequence plus options list | Sequence-associated multi-picture path |

`CamDeviceRequestOptions` has fields observed in the DEX:

- `a`: map of `CaptureRequest.Key` to value;
- `b`: boolean flag;
- `c`: EnumSet request types;
- `d`, `e`: boolean flags.

The v0.3.11 helper reads these fields and prints only zoom/crop entries from the option map. It does not modify the options object.

The physical capture selection hooks `MakerBase.setCapturePhysicalId(...)` and `setCaptureSubPhysicalId(...)` remain in the target matrix. A still-photo test is required to confirm they are invoked in the user's runtime and to correlate the values with Preview's running physical ID.

## 6. Log-correlation sequence

For each zoom step, look for:

1. `controller.zoom.level.maker.update` — integer zoom value inside Samsung's MakerSettings updater.
2. `MAKER_ZOOM_PAYLOAD` before — public key/value requested and current Maker map context.
3. `MAKER_ZOOM_PAYLOAD` after — generic builder values read back from Preview/Picture/(Record) maps.
4. `CAMERA_REQUEST_PAYLOAD` — `SemCaptureRequest.e/d` key/value, logical camera ID, physical-ID set, and readback.
5. `REPEATING_PIPELINE` — active Preview or Record repeating-state path and Camera2 submission.
6. `PHYSICAL_CAMERA` — physical ID derived from the resulting CaptureResult callback and metadata.
7. `STILL_CAPTURE_PAYLOAD` — only when a picture/multi-picture request is actually submitted.

Do not combine events by nearest timestamp alone. Use process PID, object identity, camera ID, thread, zoom key/value, and capture frame number where available.

## 7. Questions v0.3.11 must answer on-device

- Does the crop rectangle change numerically at each custom/native sample?
- Does `samsung.android.scaler.zoomRatio` match the requested value at the builder readback boundary?
- Does the same setting reach Preview and Picture builders?
- Does Record receive the value only for the Maker types where DEX says it should?
- Which physical-ID set is attached to each logical builder?
- Does the final still-capture options map contain a zoom/crop entry?
- Does still capture use the current preview physical ID, a DynamicShotInfo override, or another capture-specific selection?
- Do actual Record repeating submissions occur during active video recording?

These checks provide the payload and request-boundary evidence needed before v0.4.0 changes any zoom sample.
