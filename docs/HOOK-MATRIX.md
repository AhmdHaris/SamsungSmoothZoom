# v0.3.4 Hook Matrix

All hooks are installed inside the LSPosed target process `com.sec.android.app.camera`. Signatures are version-bound to the supplied Samsung Camera 16.0.00.74 / Core2 smali sources. All hooks run at lowest priority in protective exception mode and proceed to the original method without mutating arguments or results.

## v0.3.4 new targets

| Event ID | Owner | Method signature | Purpose |
|---|---|---|---|
| `maker.physical.id.update` | `com.samsung.android.camera.core2.maker.MakerBase` | `setRunningPhysicalId(CamCapability, CaptureResult)` | Observe E0/F0-derived running physical-ID changes |
| `maker.running.physical.callback.enable` | `RunningPhysicalCameraIdInfoCallback` | `enable(boolean)` | Observe physical-ID callback registration |
| `maker.running.physical.callback` | `RunningPhysicalCameraIdInfoCallback` | `onRunningPhysicalIdChanged(Long, String, CamDevice)` | Observe reported ID and SENSOR_TIMESTAMP-derived callback timestamp |
| `lens.camera.id.by.lens` | `CustomMultiCameraIdController` | `getCameraIdByLens(int)` | Observe lens-slot → CameraId mapping |
| `lens.by.camera.id` | `CustomMultiCameraIdController` | `getLensByCameraId(CameraId)` | Observe CameraId → lens-slot mapping |
| `device.repeating.state.dispatch` | `CamDeviceImpl` | `c()` | Observe current repeating-state dispatch (`f0`) |
| `device.preview.camera2.submit` | `CamDeviceImpl` | `s0(CamDeviceRepeatingRequestCnt, PreviewStateCallback, boolean)` | Observe Preview setRepeatingBurst boundary |
| `device.record.camera2.submit` | `CamDeviceImpl` | `t0(CamDeviceRepeatingRequestCnt, RecordStateCallback, boolean)` | Observe Record setRepeatingBurst boundary |

## Retained key targets

| Event ID | Owner | Method |
|---|---|---|
| `lens.auto.policy.configure` | `MakerConnectionInfo` | `enableAutoFallBack(boolean)` |
| `maker.connect.camera.id` | `ConnectMakerRequest` | `connectCamDevice(CameraId)` |
| `lens.physical.camera.id` | `ZoomPresenter` | `onPhysicalCameraIdChanged(String)` |
| `lens.switch.request` | `ZoomPresenter` | `onSwitchLensRequested(int)` |
| `device.preview.apply.settings` | `CamDeviceRepeatingStatePreview` | `applySettings()` |
| `device.record.apply.settings` | `CamDeviceRepeatingStateRecord` | `applySettings()` |
| `maker.base.apply.settings` | `MakerBase` | `applySettings()` |
| `engine.apply.request.execute` | `ApplySettingsRequest` | `execute()` |

The complete retained target list remains in `HookTargets.kt`. See `PHYSICAL-CAMERA-INVESTIGATION.md` for the exact Core2 physical-ID path and `PREVIEW-REQUEST-TRACE.md` for the repeating-request path.

## Interpretation rules

- `CameraId` is a Samsung logical camera identifier. Do not call it a physical camera ID.
- `RunningPhysicalCameraIdInfoCallback` reports the Core2 running physical-ID string from capture-result metadata. A mapping to Android's public physical camera IDs still needs live device verification.
- `Preview` and `Record` identify Core2 repeating-state paths. `Record` does not necessarily mean a video file is being recorded.
- `setRepeatingBurst()` returning a sequence ID means the Camera2 API call returned; it does not prove HAL acceptance or frame display.

## v0.3.5 additions

| Event / log area | Class | Method / source | Purpose |
|---|---|---|---|
| `camera2.camera.id.list` / `CAMERA2_TOPOLOGY` | `android.hardware.camera2.CameraManager` | `getCameraIdList()` | Observe logical Camera2 IDs returned to Samsung Camera |
| `camera2.camera.characteristics` / `CAMERA2_TOPOLOGY` | `android.hardware.camera2.CameraManager` | `getCameraCharacteristics(String)` | Read lens facing, focal lengths, logical-multi-camera capability, and physical ID set |
| `FRAME_CONTINUITY` | `com.samsung.android.camera.core2.maker.MakerBase` | `setRunningPhysicalId(CamCapability, CaptureResult)` | Sample sensor timestamp, frame duration, frame number, and physical-ID continuity at a bounded rate |

Camera2 topology is cached only from characteristics already requested by Samsung Camera. `FRAME_CONTINUITY` is rate-limited and is not a display-vsync or preview-surface frame-drop measurement.


## v0.3.6 additions

| Event / log area | Class | Method / source | Purpose |
|---|---|---|---|
| `CAMERA2_TOPOLOGY` | `CameraManager` | `getCameraCharacteristics(String)` | Also record `SENSOR_INFO_TIMESTAMP_SOURCE` for the camera ID already queried by Samsung Camera |
| `FRAME_CONTINUITY` | `MakerBase` | `setRunningPhysicalId(CamCapability, CaptureResult)` | Separate sensor timestamp, frame number, callback entry/exit clocks, thread identity, and callback execution time |
| `PHYSICAL_TRANSITION` | Module-local tracker | Core2 main physical-ID state change | Assign a transition ID independent of the app lens-switch callback token |
| `preview.surface.created/changed/destroyed` / `PREVIEW_SURFACE` | `PreviewSurfaceManager$2` | `SurfaceHolder.Callback` methods | Observe primary SurfaceView lifecycle and dimensions |
| `preview.surface.current` / `PREVIEW_SURFACE` | `PreviewSurfaceManager` | `getCurrentPreviewSurface(CameraId)` | Observe requested logical camera ID and returned Surface identity/validity |
| `preview.texture.*` / `PREVIEW_SURFACE` | `PreviewSurfaceManager$3` | `TextureView.SurfaceTextureListener` callbacks | Observe alternate TextureView lifecycle and sampled texture updates |

SurfaceHolder callbacks are lifecycle events, not per-frame presentation events. TextureView updates are sampled and apply only when that alternate backend is active. No SurfaceFlinger presentation measurement is claimed.


## v0.3.7 additions

| Observer | Target | Purpose | Limitation |
|---|---|---|---|
| Framework UI frame cadence | Android 16 `Choreographer#doFrame(long,int,DisplayEventReceiver.VsyncEventData)` | Main-thread UI frame intervals during an active transition; the `int frame` argument is logged as `choreographerFrameNumber` | Not Camera2 CaptureResult frame number or camera SurfaceView buffer presentation |
| Transition latency correlation | Existing ZoomPresenter, PreviewAnimation, MakerBase, TextureView targets | Correlates request/milestone/physical callback/texture update times | Physical callback is entry/exit window, not exact mutation instant |


## v0.3.8 additions

| Observer | Target | Purpose | Limitation |
|---|---|---|---|
| Runtime Choreographer discovery | Runtime `android.view.Choreographer#doFrame(long,int)` or `doFrame(long,int,VsyncEventData)` | Hook the exact overload present and identify main thread through Looper identity | Measures UI callback cadence, not camera-buffer presentation |
| SurfaceView JankData observer | Samsung `PreviewSurfaceManager$2` callback receiver → `this$0.mSurfaceView` → reflective `SurfaceView.registerOnJankDataListener(...)` | Capture asynchronous SurfaceControl JankData and desired/present timing when API methods are exposed | Optional at runtime; listener and presentation timestamp accessors are absent on some API 37 maintenance releases |
| Deferred transition summary | Module-local transition analyzer | Keeps the request session alive briefly after preview-animation hide/cancel for delayed JankData correlation | Bounded idle window; late callbacks are not retroactively assigned to expired sessions |


## v0.3.9 additions

| Event ID | Owner | Method signature | Purpose |
|---|---|---|---|
| `maker.connection.parameters.snapshot` | `MakerConnectionInfo` | `getParameters()` | Snapshot the `DeviceConfiguration.Parameters` object returned to `ConnectMakerRequest` immediately before it is assigned to `DeviceConfiguration.p` |
| `maker.capture.physical.id` | `MakerBase` | `setCapturePhysicalId(DynamicShotInfo, CamCapability)` | Compare `DynamicShotInfo.e`, current running physical ID, logical-main/camera identifiers, and resulting `mCapturePhysicalId` |
| `maker.capture.sub.physical.id` | `MakerBase` | `setCaptureSubPhysicalId(DynamicShotInfo)` | Compare `DynamicShotInfo.f`, current running sub-physical ID, and resulting `mCaptureSubPhysicalId` |

On a changed `MakerBase.setRunningPhysicalId()` result, v0.3.9 also snapshots selected standard fields from the `CaptureResult` and its associated `CaptureRequest`. This is transition-triggered, not per-frame logging. The metadata can provide context but does not prove which field caused the HAL to choose a sensor.

## v0.3.10 additions

| Event ID / log area | Owner / source | Method or measurement | Purpose | Limitation |
|---|---|---|---|---|
| `view.transition.start`, `view.smooth.available`, `view.curve.*` / `ZOOM_CURVE` | `ZoomView`, `ZoomCurveData`, `C2.w` | Native curve lookup, smooth-path selection, delayed sample scheduling, callback lambda, Presenter delivery, handler lifecycle | Correlate native transition IDs, ratio/delay samples, and sample-to-Presenter flow | Does not replace or alter the native list; Presenter receipt is not proof of display presentation |
| `controller.zoom.level*` / `engine.*` | `ZoomController`, `CommonEngine`, `MakerSettingApplier` | Existing methods in `HookTargets.kt` | Correlate Presenter integer zoom with engine/Maker updates | Calls to Maker do not prove final builder/HAL/frame state |
| `CHOREOGRAPHER`, `PREVIEW_SURFACE`, `FRAME_CONTINUITY` | Framework and Core2 observers | Existing runtime observers | UI cadence, surface lifecycle, sampled capture-result continuity | Not equivalent to camera surface presentation/drop measurement |

## v0.3.11 additions

| Event ID | Owner | Method signature | Purpose | Read-only boundary / limitation |
|---|---|---|---|---|
| `maker.public.setting` | `MakerBase` | `setPublicSetting(CaptureRequest.Key,Object)` | Log zoom/crop public-setting input and post-call readback from Preview/Picture/(Record) builder maps | Only keys identified as zoom/crop relevant are traced; map readback does not prove later submission |
| `core2.capture.request.map.apply` | `SemCaptureRequest` | `e(Map,String,CaptureRequest.Key,Object)` | Observe logical-camera map selection and per-builder values after generic request application | Runs after original method; does not prove per-physical-key fan-out succeeded |
| `core2.capture.request.builder.set` | `SemCaptureRequest` | `d(CaptureRequest.Builder,Set,CaptureRequest.Key,Object)` | Read back generic builder value and each per-physical override using `getPhysicalCameraKey(key,id)` | Builder storage does not prove request submission, matching physical output configuration, HAL acceptance, or frame presentation |
| `device.picture.capture.submit` | `CamDeviceImpl` | `P(CamDeviceRequestOptions)` | Inspect still-capture option map before single-picture submission | Observer sees input options, not final sensor exposure/result |
| `device.multi.picture.submit` | `CamDeviceImpl` | `O(List)` | Inspect multi-picture option list | Same capture-path limitation |
| `device.multi.picture.sequence.submit` | `CamDeviceImpl` | `N(ProcessRequestImpl.Sequence,List)` | Inspect sequence-associated multi-picture options | Same capture-path limitation |

The v0.3.11 `MAKER_ZOOM_PAYLOAD`, `CAMERA_REQUEST_PAYLOAD`, and `STILL_CAPTURE_PAYLOAD` records are emitted after/before method boundaries as labeled. `phase=after` is required when interpreting builder readbacks. Crop rectangles are formatted numerically when reflection can access their coordinates. `getPhysicalCameraKey()` readback is separately logged for each physical ID; this confirms Builder-stored per-physical overrides, not HAL use.

The v0.3.11 app-side `CONFIG_BRIDGE` is not a Samsung camera hook. `SmoothZoomApplication` publishes the UI configuration through libxposed Service remote preferences; `RemoteZoomConfigReader` receives and parses it in the hooked process. The reader stores an immutable snapshot but does not provide it to any camera mutation path. The remote configuration bridge is transport-only in this version.


## v0.4.0-demo1 active return boundary

| Event ID | Owner | Method signature | Behavior | Safety boundary |
|---|---|---|---|---|
| `view.curve.data.list` | `ZoomCurveData` | `getZoomCurveDataList(int,int)` | Calls Samsung original first; optionally returns a new `ArrayList<C2.w>` built from the configured Bézier schedule. | Explicit opt-in only; requires synchronous `ZoomView.startZoomTransition` context, known non-FOV category, smooth support, loaded config, exact `C2.w` constructor/fields, and schedule/readback validation. Every failure returns the native list. |

All other v0.3.11 observers remain installed. The active demo does not directly modify Camera2 Builder values, Maker settings, Auto Lens policy, physical camera IDs, AF/AE, or preview lens overlay animation.
