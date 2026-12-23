# Camera2 Timestamp Domains & Preview Surface Trace — v0.3.6

## Purpose

v0.3.6 extends the v0.3.5 observer set to answer a specific ambiguity found in the ON/OFF traces: sensor timestamp deltas, callback arrival intervals, frame-number order, and preview-surface events are different measurements and must not be treated as interchangeable.

The target baseline remains Samsung Camera 16.0.00.74 / Core2 on the SM-G780G (`r8q`) One UI port. All camera hooks remain read-only.

## Camera2 topology and timestamp source

The existing observer hooks only the `CameraManager` methods Samsung Camera itself calls:

- `getCameraIdList()`;
- `getCameraCharacteristics(String)`.

For each returned `CameraCharacteristics`, it records the existing lens-facing, focal-length, capability, and logical physical-ID data, plus `SENSOR_INFO_TIMESTAMP_SOURCE`.

The timestamp source is reported as:

- `REALTIME(1)`: sensor timestamps use the elapsed-realtime timebase, so a sensor-to-callback offset can be calculated against `SystemClock.elapsedRealtimeNanos()`;
- `UNKNOWN(0)`: the framework does not promise a comparable timebase; no sensor-to-callback offset is calculated;
- `unavailable`: Samsung Camera has not requested characteristics for that camera ID, or the key could not be read.

The module does not make extra CameraManager queries, open cameras, create sessions, or alter metadata.

## Capture-result timing model

The v0.3.5 sampling point remains Core2:

`MakerBase.setRunningPhysicalId(CamCapability, CaptureResult)`

v0.3.6 records separate clocks and counters:

| Field | Meaning | What it does not prove |
|---|---|---|
| `sensorTimestampNs` | `CaptureResult.SENSOR_TIMESTAMP` | Frame was displayed |
| `sensorFrameDurationMs` | Metadata-reported sensor frame duration | Actual display refresh interval |
| `frameNumber` | CaptureResult frame number | A displayed frame sequence |
| `callbackEntryElapsedRealtimeNs` | Interceptor entry measured with `SystemClock.elapsedRealtimeNanos()` | Sensor capture time |
| `callbackEntryMonoNs` | Interceptor entry measured with `System.nanoTime()` | Same timebase as every sensor |
| `callbackExit*` | Interceptor time immediately after the original method returns | End of downstream camera processing |
| `callbackProcessingUs` | Time spent inside the original `setRunningPhysicalId` method | Total camera-pipeline latency |

Callback entry deltas are computed independently on elapsed-realtime and monotonic clocks. The callback thread ID/name is recorded to help identify execution-thread changes or callback reordering.

### Physical-ID boundaries

Sensor timestamp deltas are compared only if:

1. the previous and current physical IDs are both non-null and equal; and
2. the captured timestamp-source metadata is unchanged.

At a physical-ID or timestamp-source boundary, the log reports `sensorDeltaMs=not-compared:...`. This prevents a cross-sensor clock offset from being mislabeled as a same-sensor timestamp regression/gap.

A module-local `physicalTransitionId` is assigned whenever the observed Core2 main physical ID changes. It is separate from `appLensSwitchId`, because the ON/OFF traces did not show the app's `onSwitchLensRequested` path. A value of `appLensSwitchId=0` therefore does not suppress the physical transition record.

### Anomaly categories

- `sensorTimestampRegression`: non-positive sensor timestamp delta within the same physical ID/time-source interval;
- `sensorTimestampGapCandidate`: sensor delta greater than 1.75 times the reported frame duration;
- `frameNumberDuplicate`: frame-number delta equals zero;
- `frameNumberRegression`: frame number moves backward;
- `frameNumberGapCandidate`: frame-number delta exceeds one;
- `callbackArrivalRegression`: callback entry time moves backward in arrival order;
- `callbackArrivalGapCandidate`: callback arrival interval exceeds 1.75 times frame duration (or 100 ms when duration is unavailable).

These are diagnostic candidates. A callback can be reordered or delayed independently of sensor acquisition. A candidate is not, by itself, proof of a dropped preview frame or visible freeze.

## Preview-surface source validation

The supplied Camera 16.0.00.74 smali was inspected for:

- `com.sec.android.app.camera.preview.PreviewSurfaceManager`;
- `PreviewSurfaceManager$2`, which implements `SurfaceHolder.Callback`;
- `PreviewSurfaceManager$3`, which implements `TextureView.SurfaceTextureListener`.

The inspected `createSurface` path selects a `SurfaceView` in the normal non-DeX branch and registers `$2` with its `SurfaceHolder`. The alternate branch stores a `TextureView` and registers `$3`.

`getCurrentPreviewSurface(CameraId)` was also inspected. Its return path depends on desktop mode and whether the requested logical CameraId is the main camera ID; non-main camera IDs can receive a dummy `SurfaceTexture`-backed Surface. Therefore the module logs returned Surface identity/validity and the requested CameraId, but does not equate every returned Surface with the user-visible primary preview.

### What v0.3.6 can observe

- `surfaceCreated`, `surfaceChanged`, and `surfaceDestroyed` from the SurfaceHolder callback: primary SurfaceView lifecycle and dimensions;
- `getCurrentPreviewSurface(CameraId)`: the Surface object returned by Samsung Camera for that logical CameraId, including object identity and validity;
- `onSurfaceTextureAvailable`, `onSurfaceTextureSizeChanged`, `onSurfaceTextureDestroyed`, and sampled `onSurfaceTextureUpdated`: events from the alternate TextureView listener backend.

### What v0.3.6 cannot claim

- SurfaceHolder callbacks do not fire once per preview frame.
- The alternate TextureView update callback is not the normal SurfaceView path on the inspected non-DeX branch.
- TextureView update timestamps do not prove SurfaceFlinger presented a frame to the display.
- No SurfaceFlinger frame timeline, actual display presentation timestamp, or per-frame SurfaceView latch measurement is implemented in this version.

Thus, `PREVIEW_SURFACE` provides surface lifecycle/selection evidence, and the TextureView path provides sampled texture-update evidence only when active. Actual visual continuity still requires a controlled visual test or a separately verified display-presentation instrumentation path.

## How to read new log areas

```text
[CAMERA2_TOPOLOGY] ... sensorTimestampSource=REALTIME(1)
[FRAME_CONTINUITY] ... sensorDeltaMs=not-compared:physical-boundary ... callbackArrivalDeltaMs=... frameNumberGapCandidate=...
[PHYSICAL_TRANSITION] physicalTransitionId=... previousPhysicalId=... newPhysicalId=...
[PREVIEW_SURFACE] preview.surface.created ... surfaceValid=true ...
[PREVIEW_SURFACE] preview.surface.current ... requestedCameraId=... resultSurfaceId=... sameJavaSurfaceObjectAsLastHolder=...
[PREVIEW_SURFACE] preview.texture.updated ... surfaceTimestampDeltaMs=...
```

Correlate the events by the outer log's `wallMs` / `monoNs`, and compare `physicalTransitionId`, `appLensSwitchId`, callback thread, camera mode, and Auto Lens Switching state separately.

## Controlled ON/OFF test

1. Use the same camera mode and zoom sequence for each run.
2. Run Auto Lens Switching ON, then export a complete log.
3. Run Auto Lens Switching OFF, repeat the exact same sequence, then export a complete log.
4. Do not combine Photo and Video into one comparison window.
5. Record whether the preview visibly freezes, blacks out, or remains continuous at each physical-ID change. Visual notes are a separate evidence source from the instrumentation.
6. Include the `CAMERA2_TOPOLOGY` records so timestamp source and camera ID mapping can be checked for each process.

## Safety boundary

All hooks execute the original method and preserve arguments and return values. No CaptureResult metadata, CaptureRequest, MakerSettings, camera IDs, Surface state, animation state, or HAL configuration is modified. No camera is opened by this module.
