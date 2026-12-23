# Camera 17 Transition Forensics V3

**Project:** Samsung Smooth Zoom v0.4.1 / source-only iteration
**Pinned camera package:** `com.sec.android.app.camera`
**Pinned camera version:** `17.0.00.43` (`versionCode=1700043000`)
**Mode:** read-only observer; no Camera17 zoom engine
**V3 observer count:** 6 zoom observers + 16 transition/metadata observers = **22 total targets**

This document describes the exact V3 implementation. It does not claim that the generated project has been built as an APK or exercised on a physical device.

## 1. Scope and safety contract

V3 is an instrumentation iteration, not a zoom-engine implementation.

- Every observer calls the original method through `chain.proceed()` exactly once.
- The original argument list is not edited, and the original return value is returned unchanged.
- No `CaptureRequest.Builder`, `CaptureRequest`, `CaptureResult`, Maker public setting, crop region, zoom ratio, Camera2 session, or HAL state is written by V3.
- The only persistent V3 data is in-memory bounded metadata used for correlation and the existing trace logger.
- The Camera 17 branch remains pinned to exact version `17.0.00.43`; unknown camera versions fail closed.
- V3 does not add or enable a custom Camera 17 zoom engine.

The Camera 16 core remains protected. The following files were compared against the supplied FIX1 source archive and are byte-identical:

| File | SHA-256 |
|---|---|
| `app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt` | `a8a6856d9bbdcdec8b2349da0cb808d9ea2d1f5e532023c22a575ba22af76550` |
| `app/src/main/java/dev/haris/smoothzoom/hook/HookTargets.kt` | `1263859c9b7a8a370b1e46db05f2cfe4a8e3f86235460d44678c3f2d0af62d3c` |
| `app/src/main/java/dev/haris/smoothzoom/engine/CustomZoomCurveInjector.kt` | `620a1b9106b09344871e3511f4dce7dfeea9dbb1912d43a979fe361352834804` |
| `app/src/main/java/dev/haris/smoothzoom/hook/ZoomCurveTrace.kt` | `ed4afa0d2b6c08f06ad2ce5cb9414e405937a623518cae94c6b3cc187780ca9e` |
| `app/src/main/java/dev/haris/smoothzoom/hook/CameraZoomPayloadTrace.kt` | `aac004125909d9cfe9f461bcaa5023c518962fca8408cc9a91587100e659416c` |
| `app/src/main/java/dev/haris/smoothzoom/hook/RemoteZoomConfigReader.kt` | `1c8f33afa5de15eecbcb9616ae35ac89ff8e7ccc9a43c3a3913c1c4e2eb4a5f5` |
| `app/src/main/java/dev/haris/smoothzoom/hook/CameraProcessHeartbeat.kt` | `55d2dccb6f4d56aa0787eadc3c18d3cc7bdd0e3fa8c62e037c2f1d30db4487ec` |

The `CameraVersionRouter.installCamera16()` function body was also compared against FIX1 and is text-identical. The router file as a whole necessarily differs because its Camera 17 branch contains the observer routing.

## 2. Exact-Dex research: why the characteristics hooks exist

The exact supplied Camera 17 DEX contains:

- `com.samsung.android.camera.core2.CamCapability$1.a()` returning `CameraCharacteristics` for the logical camera. Its body obtains the camera ID from its enclosing `CamCapability` object and calls `CameraManager.getCameraCharacteristics(String)` when the cached value is absent.
- `com.samsung.android.camera.core2.CamCapability$1.b(String)` returning physical-camera characteristics. Its body checks the logical-camera capability / physical ID membership and calls `CameraManager.getCameraCharacteristics(String)` for the requested physical ID when needed.

V3 observes both Core2 supplier methods and the underlying framework method:

1. `CamCapability$1.a()` identifies the logical-characteristics supplier path, including cache hits.
2. `CamCapability$1.b(String)` records the physical ID requested through the Core2 supplier, including cache hits and null returns.
3. `CameraManager.getCameraCharacteristics(String)` observes the actual framework call and the returned `CameraCharacteristics` object.

This three-layer view avoids treating a framework API call as the only evidence that Core2 requested a physical camera. The supplier hook also makes cache-hit paths visible. These names and signatures are specific to the pinned DEX and must not be copied to a different Camera 17 build without re-checking its DEX.

## 3. Hook inventory

### 3.1 Six existing zoom observers

| Target ID | Exact method |
|---|---|
| `camera17.zoom.setting.callback` | `p8.n1.v(l9.f0, int, int)` |
| `camera17.zoom.jump.target` | `p8.n1.e(float)` |
| `camera17.zoom.apply.callback` | `p8.l1.a(u8.p)` |
| `camera17.engine.queue.public.setting` | `p8.e0.c(CaptureRequest.Key, Object)` |
| `camera17.maker.public.setting` | `u8.p.c(CaptureRequest.Key, Object)` |
| `camera17.maker.connect.begin` | `p8.e0.i(l9.x)` |

`p8.n1.e(float)` supplies `MakerPublicKey.r0`, which the supplied DEX maps to `samsung.android.control.zoomJumpTargetRatio`. It is not the regular `samsung.android.scaler.zoomRatio` setting. The latter is observed separately in the Maker-setting path and in `CaptureRequest` / `TotalCaptureResult` metadata.

The correlation marker is armed **before** the original `p8.n1.e(float)` body proceeds. The original body can enqueue nested Maker work, so arming after `chain.proceed()` could record the setter before the marker and miss its temporal relationship. The marker reuses `startedNs`, captured at interceptor entry before argument description or any observer bookkeeping. Observer-side arming is wrapped so a tracing failure cannot prevent the original method from running.

### 3.2 Sixteen transition / metadata observers

| Target ID | Exact method |
|---|---|
| `camera17.core2.logical.characteristics` | `CamCapability$1.a()` |
| `camera17.core2.physical.characteristics` | `CamCapability$1.b(String)` |
| `camera17.camera.characteristics` | `CameraManager.getCameraCharacteristics(String)` |
| `camera17.state.enqueue` | `p8.e0.a(z8.j1)` |
| `camera17.state.enqueue.payload` | `p8.e0.b(z8.j1, Object)` |
| `camera17.state.queue.completion` | `p8.e0.f0(z8.j1)` |
| `camera17.maker.ready` | `u8.m.H(MakerInterface, CamDevice)` |
| `camera17.maker.disconnected` | `u8.m.M(MakerBase, CamDevice)` |
| `camera17.maker.connected` | `u8.m.e0(MakerBase, CamDevice)` |
| `camera17.maker.connect.failed` | `u8.m.i0(MakerBase, CamDevice)` |
| `camera17.preview.capture.started` | `CamDevicePrevCaptureCallback.onCaptureStarted(...)` |
| `camera17.preview.capture.progressed` | `CamDevicePrevCaptureCallback.onCaptureProgressed(...)` |
| `camera17.preview.capture.completed` | `CamDevicePrevCaptureCallback.onCaptureCompleted(...)` |
| `camera17.preview.capture.failed` | `CamDevicePrevCaptureCallback.onCaptureFailed(...)` |
| `camera17.preview.sequence.aborted` | `CamDevicePrevCaptureCallback.onCaptureSequenceAborted(...)` |
| `camera17.preview.sequence.completed` | `CamDevicePrevCaptureCallback.onCaptureSequenceCompleted(...)` |

The combined Camera 17 total is 22 targets. This is the expected registration count for a synthetic signature smoke test, not a claim about a real device until the V3 APK is built and run.

## 4. CameraCharacteristics inventory and interpretation

For each logical / physical characteristics result observed through Core2 or CameraManager, V3 caches a bounded snapshot by `cameraId`:

- `getPhysicalCameraIds()` — physical member IDs exposed for a logical camera; an empty set does not identify which physical member is active.
- `getAvailableCaptureResultKeys()` — capture-result keys advertised as available for that camera device. This is a capability declaration, not a guarantee that a value is present in every individual result.
- `REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA` — whether the device advertises logical multi-camera capability.
- `LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE` — reported logical-camera sensor synchronization category, if exposed.
- `SENSOR_INFO_TIMESTAMP_SOURCE` — `UNKNOWN` or `REALTIME` when available.
- Lens facing, advertised focal lengths, active-array size, pixel-array size, sensor orientation, and `INFO_VERSION` when those keys exist on the target platform.

The cache is bounded to 32 camera IDs. `captureStarts` is separately bounded to 64 frame numbers; a matching `TotalCaptureResult` consumes its start record. This prevents unbounded state growth if callbacks are missing.

### Active physical camera ID: four distinct states

V3 distinguishes:

1. `activePhysicalIdKeySupported`: whether the key name `LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID` appeared in the camera's advertised available result-key list.
2. `activePhysicalIdPresentInResult`: whether the key appeared in the particular `CaptureResult.getKeys()` list inspected for this frame.
3. `activePhysicalId`: the actual value returned for this frame, if non-null.
4. `physicalResultMetadataIds`: keys of `TotalCaptureResult.getPhysicalCameraTotalResults()`, when available.

These are not interchangeable. The physical-result map may be empty when the request did not ask for physical-camera output streams. A logical camera's physical-ID list does not select an active sensor. If the active-ID result key is not advertised, V3 cannot prove the active physical sensor through that key. The source reports these states separately rather than inventing a sensor transition.

## 5. Per-zoom transition correlator

`Camera17ZoomTransitionCorrelator` is a pure Kotlin in-memory component. It does not call Camera2 and does not modify camera state.

### Bounded evidence windows

| Resource | Bound | Purpose |
|---|---:|---|
| Pre-transition ring | 6 completed frames | Capture metadata immediately before a marker |
| Concurrent pending transitions | 4 | Support rapid/overlapping target events without unbounded state |
| Post-transition capture results | 12 per transition | Observe a bounded response window |
| Stability threshold | 3 consecutive frame numbers | Detect a repeated output-metadata plateau |
| Capture-start map | 64 entries | Pair `onCaptureStarted` timestamps with completed results, keyed by callback-session identity + frame number |
| CameraCharacteristics cache | 32 IDs | Avoid re-reading and re-decoding static camera facts |

The oldest pending transition is explicitly logged as evicted when the four-transition limit is exceeded. The 12-frame window closes with a reason such as `post_frame_limit`, `maker_disconnected`, or a terminal state-queue completion.

### Marker and frame inclusion rule

The jump-target marker uses the zoom hook's observer-entry `System.nanoTime()` before the original `p8.n1.e(float)` body. For a completed result, V3 first checks the observer-entry time recorded for its matching `onCaptureStarted` callback. If that start-callback observation predates the marker, the result is retained in the ring buffer but excluded from the post-transition window, even when `onCaptureCompleted` arrives later. If no matching start callback was observed, V3 falls back to the result-callback observer-entry time. This is callback-observation ordering evidence only; it cannot prove the physical exposure began after the zoom marker when callback dispatch itself was delayed. Sensor timestamps are kept in their separately reported clock domain and are not compared directly with `System.nanoTime()`.

Every completed result is still used to maintain the six-frame ring buffer. When no transition or generic preview sample window is active, V3 avoids the more expensive per-result key-list and physical-result-map inspection. During an active window those details are collected for each sampled result. If multiple zoom markers overlap before a new result arrives, the same observed result may be included in more than one pending window; this is an explicit temporal overlap, not proof that one frame independently settled multiple requests.

### Output metadata plateau is not visual stabilization

The output signature used for plateau detection contains only result-side fields:

- `resultCameraId`
- `resultZoom`
- `resultCrop`
- `activePhysicalId`
- `resultFocalLengthMm`

Request-side `requestZoom` and `requestCrop` are logged separately. A new request echo by itself cannot produce `metadata_plateau_observed`.

A plateau requires:

1. a non-empty pre-transition output signature;
2. at least one post-marker result signature different from that baseline;
3. the same output signature for three successive observed frame numbers, with no frame-number gap.

`metadataStableSinceUs` identifies the first frame in that repeated signature run. `metadataStableConfirmedAtUs` identifies the third confirming frame. `metadata_plateau_observed` means only that the sampled result metadata repeated. It does **not** prove that the image has become visually stable, that the preview compositor displayed those frames, that autofocus/exposure settled, or that a physical lens switch completed.

Statuses include:

- `metadata_plateau_observed`
- `metadata_changed_without_plateau`
- `insufficient_pre_transition_metadata`
- `no_post_transition_metadata`
- `no_observed_metadata_change`

### Maker zoom ratio association is temporal, not causal proof

A `samsung.android.scaler.zoomRatio` value observed in `u8.p.c(...)` is associated only with the newest currently pending transition. Assigning one setter event to all overlapping transitions would create a false relationship. Logs include `temporallyMatchedTransitionId`, the number of pending transitions, and `association=latest_pending_by_observation_order`.

This is an observation-order heuristic. Compare the target marker, the staged Maker ratio, the actual request zoom, and the result zoom. Do not assume the values are identical or that temporal adjacency proves a direct call relationship.

## 6. Clock domains and timing fields

V3 intentionally keeps clock domains separate:

- `observerEnterMonotonicNs`, `proceedStartMonotonicNs`, `proceedReturnMonotonicNs`, and the zoom marker use `System.nanoTime()` in the app process. Marker-to-result callback intervals are calculated within this monotonic domain.
- `onCaptureStarted` supplies a camera capture timestamp and frame number. V3 records that timestamp and pairs by frame number with `TotalCaptureResult.SENSOR_TIMESTAMP`.
- `startToResultSensorDeltaNs` subtracts the start callback timestamp from the matching result sensor timestamp. It is not a system-clock duration.
- `SENSOR_INFO_TIMESTAMP_SOURCE` tells whether sensor timestamps use the real-time clock domain. V3 does not compare sensor timestamps to `System.nanoTime()` to infer end-to-end latency.

`startToResultCallbackUs` measures the difference between observer-entry times for the two callbacks. It is not exposure duration, sensor processing latency, display latency, or frame presentation time.

## 7. Expected log tags and fields

- `[CAMERA17_CHARACTERISTICS]`: `source=core2_logical_supplier`, `source=core2_physical_supplier`, or `source=camera_manager`; physical IDs; available result keys; active-ID key support; timestamp source; sync type.
- `[CAMERA17_PREVIEW] phase=zoom_transition_armed`: target, transition ID, six-frame prebuffer summary.
- `[CAMERA17_PREVIEW] phase=zoom_transition_maker_ratio_staged`: staged Maker zoom ratio and temporal association.
- `[CAMERA17_PREVIEW] phase=zoom_transition_post_frame`: each post result's request/result metadata, camera IDs, timing, changed flag, frame-contiguity flag, and plateau counters.
- `[CAMERA17_PREVIEW] phase=zoom_transition_closed`: closure reason and final metadata status.
- `[CAMERA17_PREVIEW] phase=zoom_transition_evicted`: oldest-transition eviction when pending capacity is exceeded.

## 8. Controlled device test plan (after a successful APK build)

Do not use this source as a production update until a full build and a device validation pass have completed. The V3 source has not yet been built or tested on the physical phone.

1. Confirm the Samsung Camera package is exactly `17.0.00.43`. The observer signatures are pinned to this build.
2. Verify the module router selects `CAMERA_17` and reports `zoom=6/6 transition=16/16 installed=22 skipped=0` (if no target fails).
3. Clear and capture logcat with the app closed, then launch the camera normally and let preview run for several seconds.
4. Use separate, deliberate zoom steps such as `0.5x → 1x → 3x → 1x → 0.5x`. Avoid changing front/rear camera at the same time as the first zoom experiment.
5. Repeat one test in a second session with the same zoom steps. Compare target events, staged Maker ratio, request/result zoom, crop, physical-ID state, frame numbers, and plateau confirmation.
6. Only after zoom-only results are understood, run a separate front/rear or mode-transition test.

PowerShell log filter:

```powershell
adb logcat -c
adb logcat -v threadtime | Select-String 'CAMERA_ROUTER|HOOK_CAMERA17_OBSERVER|CAMERA17_ZOOM|CAMERA17_STATE|CAMERA17_MAKER|CAMERA17_CHARACTERISTICS|CAMERA17_PREVIEW'
```

Stop testing and revert the module if the camera process crashes, preview stops, or hook registration is incomplete. Preserve the raw log and camera version before changing anything. Do not wipe app data or modify Camera 16 to debug Camera 17.

## 9. Validation boundary

V3 validation performed in the source workspace:

- Camera 17 exact-Dex/source verifier: **76 checks passed** against the supplied `SamsungCamera_src` decompile.
- Existing v0.4.1 source verifier: **81/81 checks passed**.
- Kotlin compile-smoke for the Camera 17 zoom observer, transition observer, and correlator passed against local Android / Samsung Core2 / LibXposed signature stubs.
- Synthetic reflection registration resolved **6/6 zoom + 16/16 transition targets = 22/22** against signature-matching stubs.
- Correlator and observer contract test scenarios: **11/11 passed** in a local test harness, including the in-flight `onCaptureStarted` / late `onCaptureCompleted` case.
- Camera 16 core hashes and `installCamera16()` branch were compared against FIX1 and matched.

Not performed:

- Full Gradle `test` / `assembleDebug` / APK build.
- Production React/Vite build.
- Installation or runtime test of V3 on the physical Samsung device.
- Confirmation that the actual HAL advertises active-physical-ID metadata or returns physical-result maps.
- Any measurement of observer overhead or user-visible zoom smoothness on hardware.

A source verifier, Kotlin stub compilation, and synthetic reflection test do not replace an Android build or a real Camera 17 runtime test.

## 10. Official Android API references

- [CameraCharacteristics.getPhysicalCameraIds](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#getPhysicalCameraIds())
- [CameraCharacteristics.getAvailableCaptureResultKeys](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#getAvailableCaptureResultKeys())
- [CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#SENSOR_INFO_TIMESTAMP_SOURCE)
- [CameraCharacteristics.LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE)
- [CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID](https://developer.android.com/reference/android/hardware/camera2/CaptureResult#LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)
- [TotalCaptureResult.getPhysicalCameraTotalResults](https://developer.android.com/reference/android/hardware/camera2/TotalCaptureResult#getPhysicalCameraTotalResults())
- [CameraCaptureSession.CaptureCallback.onCaptureStarted](https://developer.android.com/reference/android/hardware/camera2/CameraCaptureSession.CaptureCallback#onCaptureStarted(android.hardware.camera2.CameraCaptureSession,android.hardware.camera2.CaptureRequest,long,long))
