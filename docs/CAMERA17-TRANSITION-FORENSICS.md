# Camera 17 Transition Forensics Observer — v0.4.1

## Scope and safety boundary

This observer extends the pinned Camera 17 profile `17.0.00.43` only. It is a read-only telemetry layer. It does not write Maker settings, Camera2 requests, camera IDs, callbacks, zoom values, crop regions, or capture results. Every interceptor calls `chain.proceed()` exactly once and returns the original result. The new observer runs only from `CameraVersionRouter.installCamera17()`.

Camera 16 remains routed to its existing `RemoteZoomConfigReader` + `CameraHookInstaller` branch. The Camera 16 router branch and its hook path are unchanged by this stage; the only router edit is the additional Camera 17 observer installation inside the Camera 17 branch. No Camera 16 hook target, engine, config reader, curve injector, or trace algorithm is changed.

## Evidence collected from the exact Camera 17.0.00.43 DEX

The following method descriptors were checked against the supplied `SamsungCamera_src` decompile:

| Purpose | Exact DEX method | Meaning used by the observer |
|---|---|---|
| Queue state without payload | `p8.e0.a(z8.j1)` | State request is submitted to `x8.z` |
| Queue state with payload | `p8.e0.b(z8.j1, Object)` | State request plus optional target payload is submitted |
| Queue completion signal | `p8.e0.f0(z8.j1)` | `x8.z.g()` is notified for the named queue state; this is not independently treated as a sensor-ready signal |
| Maker ready | `u8.m.H(MakerInterface, CamDevice)` | `MakerStateCallback` method logs `onCamDeviceReady` |
| Maker disconnected | `u8.m.M(MakerBase, CamDevice)` | `MakerStateCallback` method logs `onCamDeviceDisconnected` |
| Camera device connected | `u8.m.e0(MakerBase, CamDevice)` | `MakerStateCallback` method logs `onCamDeviceConnected`, reads `CamDevice.m()`, stores the device/maker mapping, counts connected devices, and signals `CONNECT_MAKER` completion after the target device set is connected |
| Camera device connect failed | `u8.m.i0(MakerBase, CamDevice)` | `MakerStateCallback` method logs `onCamDeviceConnectFailed` and signals the connect failure path |
| Preview capture start | `CamDevicePrevCaptureCallback.onCaptureStarted(CameraCaptureSession, CaptureRequest, long, long)` | Logs the framework-provided start-of-exposure timestamp and frame number. The Samsung override body is a no-op, but the callback arguments remain useful when the framework invokes it. |
| Preview partial result | `CamDevicePrevCaptureCallback.onCaptureProgressed(CameraCaptureSession, CaptureRequest, CaptureResult)` | Logs the first partial result per frame in the active sample window; partial metadata may not contain every result key. |
| Preview total capture result | `CamDevicePrevCaptureCallback.onCaptureCompleted(CameraCaptureSession, CaptureRequest, TotalCaptureResult)` | Camera2 reports completed capture metadata for the preview repeating callback |
| Preview capture failure | `CamDevicePrevCaptureCallback.onCaptureFailed(CameraCaptureSession, CaptureRequest, CaptureFailure)` | Records a failed capture and the reason / frame metadata |
| Preview sequence aborted | `CamDevicePrevCaptureCallback.onCaptureSequenceAborted(CameraCaptureSession, int)` | Records sequence abort |
| Preview sequence completed | `CamDevicePrevCaptureCallback.onCaptureSequenceCompleted(CameraCaptureSession, int, long)` | Records sequence completion and last frame number |

### Important distinction between identifiers

- `l9.x` is Samsung Camera's internal Maker target enum (for example `BACK_SEAMLESS_ZOOM`). It is not a Camera2 physical camera ID.
- `CamDevice.m()` is the Core2 camera-device identifier passed through the Maker callback. In the pinned DEX, `CamDeviceImpl.m()` returns its `e:String` field, and `u8.m.e0()` parses that string as an integer before using it as the key in the Maker mapping. It is logged as `camDeviceId`, not labelled as an active physical sensor.
- `CaptureResult.getCameraId()` identifies the camera that produced a capture result. Its meaning can be logical or physical depending on the source result; it is logged separately as `resultCameraId`.
- `CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID`, when advertised and returned, is the Camera2 metadata field for the active physical camera backing a logical camera. The source logs the key's presence in the current result key list, but it does not have the relevant `CameraCharacteristics` instance to independently prove whether the HAL advertised the key. A null or absent result value therefore remains inconclusive.
- `TotalCaptureResult.getPhysicalCameraTotalResults()` reports physical-camera result metadata only for physical-camera streams requested by the capture request. Its map keys are logged as `physicalResultMetadataIds`; a non-empty map proves metadata was returned for those requested physical outputs, not that it identifies the continuously active sensor for a logical output. An empty map is not evidence that no sensor handover occurred.

## Capture metadata and interpretation

The sampled preview result loggers record:

- `onCaptureStarted`: `frameNumber`, framework exposure-start timestamp, requested zoom and crop region;
- first `onCaptureProgressed` partial result per frame: `frameNumber`, available request/result zoom and crop metadata, sensor timestamp, result camera ID, and active-physical-ID value when present;
- `onCaptureCompleted` `TotalCaptureResult`: `frameNumber`, `sequenceId`, and `CaptureResult.getCameraId()` when exposed by the platform;
- `SENSOR_TIMESTAMP` and the delta between consecutive sampled sensor timestamps inside the same window;
- requested and result `CONTROL_ZOOM_RATIO` where exposed;
- requested and result `SCALER_CROP_REGION` where exposed;
- result `LENS_FOCAL_LENGTH` (mm) and `SENSOR_FRAME_DURATION` (ns) when returned;
- `LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID` when present and returned; it also records whether that key name is present in the current result's key list;
- `getPhysicalCameraTotalResults()` map IDs, labelled separately as `physicalResultMetadataIds`;
- `LENS_STATE` when returned, decoded as `STATIONARY` / `MOVING` when the standard values are present. This field describes lens parameter motion (for example focal length, focus distance, filter density, or aperture); it is not proof of which physical camera is active.

The preview callback is sampled in bounded windows. A baseline window is armed after observer installation; later windows are armed by open/switch/target-Maker/connect/preview state requests and Maker connected/ready callbacks. A new trigger replaces the currently pending sample window, so the log follows the most recent transition marker instead of accumulating overlapping windows. Each active window admits at most 12 distinct frame numbers for `onCaptureStarted`, at most the first partial result for 12 distinct frame numbers, and at most 12 completed results. The upper bound is therefore 36 preview telemetry lines per window, excluding capture failures and sequence terminal events. This is a per-window bound, not a global lifetime rate limit.

`onCaptureStarted` is overridden in the pinned Samsung callback with a no-op body (`.locals 0; return-void`), but the method can still be invoked by the Camera2 framework. The observer records its timestamp argument and frame number; Android documents this timestamp as the start of exposure and states that its frame number matches the corresponding `CaptureResult.getFrameNumber()`. This provides a frame-number correlation point for comparing the start callback with the later total result. `onCaptureProgressed` provides partial metadata before the final result; only the first partial callback per frame is recorded to limit log volume. The pinned callback class does not declare an `onCaptureBufferLost` or `onReadoutStarted` override, so neither is hooked in this iteration.

Every callback event also records `observerEnterMonotonicNs`, `proceedStartMonotonicNs`, and `proceedReturnMonotonicNs`. `observerPreProceedUs` is the observer's pre-proceed work; `proceedElapsedUs` measures the LibXposed continuation plus the downstream callback path, not pure HAL latency. The monotonic event clock helps order independent state/Maker/preview events. Do not subtract `SENSOR_TIMESTAMP` from these monotonic values until the camera's `SENSOR_INFO_TIMESTAMP_SOURCE` has been established from the exact `CameraCharacteristics`; that source is not collected by this observer.

`onCaptureCompleted` means the Camera2 request's final metadata is available. It does **not** prove that SurfaceFlinger presented the corresponding buffer to the display, nor does it by itself establish perceived visual smoothness. `SENSOR_TIMESTAMP` is not a UI presentation timestamp. The sensor timestamp delta is useful for checking capture cadence within the sampled result stream, not for measuring screen presentation latency. `getCameraId()` and `getPhysicalCameraTotalResults()` are invoked reflectively so the observer can degrade safely on older platform builds; Android documents these APIs from API 31.

`onCaptureFailed` records the framework failure reason. Android documents `REASON_ERROR` as a framework error for that frame and `REASON_FLUSHED` as a capture aborted by the application; the failed frame's metadata will not arrive as a normal `CaptureResult` with the same frame number. Its optional `failurePhysicalCameraId` is associated with a configured physical-camera output on that failed request; it is not the logical camera's continuously active physical ID.

## Why the earlier log did not reveal connection lifecycle

The first Camera 17 observer log showed six methods registered and zoom callbacks operating, but had no `CAMERA17_MAKER`, `CAMERA17_STATE`, or `CAMERA17_PREVIEW` events because those observers were not yet installed. The absence of a `p8.e0.i(l9.x)` invocation in that log did not prove that Maker connections were absent. This stage observes the MakerStateCallback endpoints and request-queue wrappers directly rather than assuming the `connectMaker` orchestration method must be invoked during every lens transition.

## Log tags

| Tag | Event examples |
|---|---|
| `CAMERA17_STATE` | `request_enqueued`, `queue_completion_signal`, `frame_window_armed` |
| `CAMERA17_MAKER` | `onCamDeviceConnected`, `onCamDeviceReady`, `onCamDeviceDisconnected`, `onCamDeviceConnectFailed` |
| `CAMERA17_PREVIEW` | `capture_started`, `partial_capture_result`, `total_capture_result`, `capture_failed`, `sequence_aborted`, `sequence_completed` |

## Controlled device test

1. Install only after compiling and auditing the source. Keep the known-good Camera 16 baseline and original APK unchanged.
2. Start a fresh Camera 17 process so hook registration precedes the first preview pipeline.
3. Keep camera mode, photo/video mode, resolution, frame rate, and stabilization settings fixed for one run.
4. Wait for preview, then run a repeatable zoom path such as `0.5x -> 1x -> 3x -> 1x -> 0.5x`. Avoid mixing a front/back facing switch into the same first run.
5. Capture all module log tags, not only `CAMERA17_ZOOM`; retain `CAMERA17_STATE`, `CAMERA17_MAKER`, and `CAMERA17_PREVIEW`.
6. For a separate run, change only the camera mode or front/back facing switch. Do not combine all conditions in one log.
7. Compare the order: state request (`SWITCH_TARGET_MAKER` / `PREPARE_SWITCH_CAMERA`) -> Maker disconnect/connect callbacks -> `CONNECT_MAKER` queue completion signal -> `onCamDeviceReady` -> preview `TotalCaptureResult` samples -> active-physical-ID metadata changes (if returned). Use `observerEnterMonotonicNs` to order callbacks, and keep `SENSOR_TIMESTAMP` in its own clock domain until timestamp-source metadata is established.

## What this stage can and cannot establish

Can establish (when corresponding events are present):
- Samsung state-queue order and payload targets;
- Maker callback lifecycle event order;
- Core2 camera-device identifiers delivered to MakerStateCallback;
- Camera2 preview capture result cadence and selected metadata;
- active physical camera transitions only when the HAL reports the standard active-physical-ID result key.

Cannot establish by itself:
- exact sensor-to-screen presentation latency;
- display composition / SurfaceFlinger presentation timing;
- physical lens switching if the active-physical-ID key is not advertised or returned;
- the optical handover point solely from zoomRatio or cropRegion;
- that a successful Maker callback guarantees a visually stable preview.

## Android API references

- [CameraCaptureSession.CaptureCallback](https://developer.android.com/reference/android/hardware/camera2/CameraCaptureSession.CaptureCallback): documents `onCaptureStarted` timestamp/frame-number semantics, partial results, completed results, failures, and sequence callbacks.
- [CaptureResult](https://developer.android.com/reference/android/hardware/camera2/CaptureResult): documents `LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID`, `getCameraId()`, `getKeys()`, and dependence on available capture-result keys.
- [TotalCaptureResult](https://developer.android.com/reference/android/hardware/camera2/TotalCaptureResult): documents physical-camera result metadata and when that map is populated.
- [CaptureResult.Key](https://developer.android.com/reference/android/hardware/camera2/CaptureResult.Key): documents `getName()` for identifying returned metadata keys.
- [CaptureFailure](https://developer.android.com/reference/android/hardware/camera2/CaptureFailure): documents failure reason, frame number, sequence ID, and `wasImageCaptured()` semantics.

All obfuscated Samsung names in this document are pinned to Camera `17.0.00.43` only. A later Camera build requires a fresh DEX signature audit before these targets are reused.
