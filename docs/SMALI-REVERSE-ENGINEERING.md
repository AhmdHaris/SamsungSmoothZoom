# Samsung Camera smali investigation notes

## Sources inspected

Four user-supplied smali archives were extracted and searched. Relevant target files were found in the supplied `classes3_smali` and `classes4_smali` source trees. This report documents what those DEX sources establish; it does not assume every other camera APK build or ROM port is identical.

## 1. Existing UI smooth-zoom path

`ZoomView.startZoomTransition(int start, int target)`:

1. Calls `ZoomCurveData.getZoomCurveDataList(start,target)`.
2. Calls its private `isSmoothZoomAvailable(ArrayList)`.
3. When true, invokes `startSmoothZoomTransitionAnimation(ArrayList)`; otherwise uses `startSimpleZoomTransitionAnimation(start,target)`.

`isSmoothZoomAvailable()` rejects the FOV zoom category, an empty list, or a false result from `ZoomConditionChecker.isSmoothZoomSupported()`.

`ZoomConditionChecker.isSmoothZoomSupported()` delegates to `Engine.getCapability().isSmoothZoomSupported()`. The concrete implementation found in the supplied DEX is `com.sec.android.app.camera.engine.core.CapabilityImpl`.

`CapabilityImpl.isSmoothZoomSupported()` reads `CamCapability.FeatureCapability.d0`; if unset, it resolves the value through a helper using integer feature key `0x21`, caches the Boolean, and returns it. The exact human-readable feature name for `0x21` is not proven by this source set.

## 2. Samsung's sample curve representation

The sample item is `C2.w`:

```text
public final float a
public final int b
constructor(float, int)
```

In `ZoomView.lambda$handleSmoothZoomTransitionData$18(long, ArrayList, int)`, Samsung:

- reads `w.a`, multiplies it by 1000, casts to int, then calls `ZoomPresenter.onZoomValueChangeRequested(int)`;
- reads `w.b` and passes it to `Handler.postDelayed()` when scheduling the next sample.

Therefore `a` is zoom ratio and `b` is the delay in milliseconds before the next sample is emitted. `b` is not a whole-transition duration. `startSmoothZoomTransitionAnimation()` does not send item 0 through the Presenter callback. It uses item 0 as the scheduling anchor and schedules item 1 using item 0's delay. After item 1 is emitted, its own `b` schedules item 2. This is why a returned list with N+1 elements normally yields N Presenter zoom callbacks. In the generated sub-list path, Samsung inserts the exact requested start ratio with a 16ms delay if the first selected stock curve point is not already equal to that start.

`ZoomCurveData.readZoomCurveDataFromString(...)` builds direction-specific lists from packed entries. It creates one `C2.w` list using the third packed field as the delay and another reverse-direction list using the second packed field, then reverses the reverse list. `getZoomCurveDataList(start,end)` selects forward or reverse sub-list generation and prefers a cached exact-pair list when present.

The supplied stock table contains examples for 0.5x↔5x, 0.5x↔10x, 0.5x↔30x, and 0.5x↔100x. When constructing a sub-list, Samsung filters values between the requested endpoints and inserts an explicit requested-start item with a default 16ms delay when the first selected stock item differs from that start. The curve-list observer logs the actual returned list, so exact timing for a given tested transition can be captured rather than inferred from static examples.

## 3. Normal zoom-level route into MakerSettings

`ZoomController.setZoomLevel(int)` first checks `isSetZoomLevelAvailable()`. If available, it reads camera facing, constructs `com.sec.android.app.camera.engine.T`, and passes it to `CommonEngine.applySettings(MakerPublicSettingsUpdater)`.

The synthetic updater `T` captures:

- `a`: `ZoomController` instance;
- `b`: camera-facing integer;
- `c`: integer zoom level.

Its `update(MakerSettings)` calls the private synthetic method `ZoomController.lambda$setZoomLevel$3(int cameraFacing, int zoomLevel, MakerSettings)`.

That lambda:

1. Gets the supported zoom type for the supplied camera-facing value and rejects `NOT_SUPPORTED`.
2. Gets active-array size and computes the scaler crop region using the integer zoom level and camera facing.
3. Converts zoom level to ratio using `zoomLevel / 1000.0f`.
4. Selects camcorder resolution when `ShootingModeFeature.isRecordingMode()` is true, otherwise still-camera resolution.
5. Checks min/max digital zoom from Capability for the active zoom type and selected resolution.
6. May reject a ratio outside the current range.
7. Compares existing `MakerPublicKey.q` crop region and `MakerPublicKey.o0` ratio; if both already match, returns false.
8. Otherwise updates transient zoom action and wide-lens distortion correction, writes crop region and ratio keys, and may adjust an FPS range key based on feature flags and zoom threshold.

The updater is thus a meaningful observation point: it distinguishes a requested zoom from a valid, changed MakerSettings mutation.

## 4. Request queue and Core2 apply route

`CommonEngine.applySettings(...)` forwards to `MakerSettingApplier.applySettings(...)`.

`MakerSettingApplier.applySettings(CaptureRequest.Key,Object)` wraps the key/value update in a MakerSettings updater. Both key/value and updater overloads submit `RequestId.APPLY_SETTINGS` through `CommonEngine.addRequest(...)`.

`ApplySettingsRequest.execute()`:

- returns when its availability guard is false;
- obtains MakerSettings and calls `mUpdater.update(settings)`;
- returns without applying to Maker if the updater returns false;
- otherwise gets the current Maker and calls `MakerInterface.applySettings()`;
- sends device ID and resulting sequence ID to `RequestEventListener.onApplySettingsRequested(...)`;
- catches camera/runtime state exceptions and can request engine shutdown/discard.

The current Maker implementation found in the smali is `MakerBase.applySettings()`. It synchronizes, verifies `CamDeviceSessionState.CONNECTED`, invokes `mCamDevice.c()`, and returns the sequence ID.

`CamDeviceImpl.c()` holds its repeating-state lock and invokes `f0.applySettings()` on the current `CamDeviceRepeatingState` implementation.

## 5. Preview vs recording repeating-state behavior

Preview:

- `CamDeviceRepeatingStatePreview.applySettings()` delegates to `CamDeviceImpl.m0()`.
- `m0()` restarts preview repeating, checks PreviewStateCallback and repeating request count, and has its own high-speed/ordinary preview behavior.

Record:

- `CamDeviceRepeatingStateRecord.applySettings()` reads current `CamDeviceImpl.SessionMode`.
- High-speed mode rebuilds the repeating request count and calls `CamDeviceImpl.t0(count, recordStateCallback, true)`.
- Ordinary record mode also rebuilds the repeating request count and calls `t0(...)` with the ordinary-record branch flag.

This difference is why v0.3.0's preview-only hook matrix was incomplete for Video. v0.3.1 adds the record state.

## 6. Photo → Video zoom state

The inspected `VideoZoomController.getInitialBackZoomValue(float minDigitalZoomRatio)` contains several branches:

1. If seamless lens-change VI is supported and the back lens type condition matches, returns `CameraSettings.WIDE_ZOOM_VALUE`.
2. If `mBackZoomValueWhileRecording` is not `Integer.MIN_VALUE`, returns the saved value.
3. If Super Video Stabilization is enabled with a specific zoom type, returns the minimum digital zoom ratio scaled by 1000.
4. If Video Auto Framing is enabled with the specified lens type, returns the minimum digital zoom ratio scaled by 1000.
5. If Quick Take recording status is 1, returns 1000.
6. Otherwise returns `CameraSettings.Key.ZOOM_VALUE`.

`updateZoomValueWhileRecording()` stores the current ZOOM_VALUE into a front/back field according to camera facing. `resetZoomValueWhileRecording()` may refresh zoom properties for supported seamless-lens configurations and then clears those stored values to `Integer.MIN_VALUE`. `handleZoomValueChanged(previous,new)` updates the saved back zoom when a recording is in progress.

This explains why the Photo 30x → Video 1x log alone cannot prove a hard-coded Video reset. The initial-value method's actual result and branch conditions need to be logged on the device. v0.3.1 adds these observer hooks.

## 7. Instrumentation limits

- A successful method hook proves the Java/Kotlin method was called, not that HAL accepted the request.
- A returned sequence ID proves the software API returned a sequence ID, not that a sensor frame used the new values.
- `elapsedUs` is method wall time around `chain.proceed()`; it is not frame interval or frame rate.
- Hook-side summary work is kept narrow, and all Logcat/LSPosed delivery is off the intercepted thread with a bounded queue.
- No changes are made to the original arguments, results, MakerSettings, CaptureRequest, HAL, sysfs, kernel, or vendor partitions.


## 8. Physical lens switch and preview animation

> **Build-scope warning:** This section records an older supplied Camera DEX investigation (Camera 16-era source). It is not evidence for Samsung Camera 17.0.00.43. The Camera 17.0.00.43 archive separately supplied for Lens Switch Experiment 0.1.1 does not contain `PreviewAnimationLayerView.startSeamlessLensChangingAnimation()` or `mSeamlessAnimator`; do not reuse this section as a Camera 17 hook contract.


The supplied `ZoomPresenter` DEX contains these exact methods:

- `onSwitchLensRequested(int): boolean` (private)
- `onLensChange(CameraId,int): void` (private)
- `startSeamlessZoomAnimation(CameraId,int): void`
- `onSeamlessAnimationEnd(): void`
- `onStartPreviewCompleted(): void`
- `onPhysicalCameraIdChanged(String): void`
- `onGeneralLensTypeChanged(int): void`
- `updateSeamlessZoomValue(int,int): void` (private)

`onSwitchLensRequested()` checks whether lens changes are available, stops transient zooming, updates the current zoom setting, then routes the destination through `startSeamlessZoomAnimation()` and `Engine.switchCamera()`.

`startSeamlessZoomAnimation()` evaluates `SUPPORT_SEAMLESS_LENS_CHANGE_VI`. If false, it chooses `PreviewAnimationType.PREVIEW_CHANGE`. If true, it maps the source/destination CameraIds and zoom-distance conditions to native preview transition types such as `NORMAL_TO_WIDE`, `WIDE_TO_NORMAL`, `NORMAL_TO_TELE`, and `TELE_TO_NORMAL`. It calls `PreviewAnimationLayerManager.requestPreviewAnimation(type, previewRect)`.

The concrete implementation is `com.sec.android.app.camera.layer.previewanimation.PreviewAnimationLayerView`, created by `LayerManagerView` as the `PREVIEW_ANIMATION_LAYER`. Its `requestPreviewAnimation(PreviewAnimationType, PreviewSnapshotEventListener, Rect)` stores the exact enum in `mCurrentAnimationType` and delegates to `PreviewAnimationLayerPresenter.onPreviewAnimationRequested(type)`.

The Presenter requests a preview snapshot from Engine. When the snapshot returns, `PreviewAnimationLayerPresenter.onPreviewSnapShotTaken(Bitmap, PreviewAnimationType)` eventually calls `PreviewAnimationLayerView.startPreviewAnimation(Bitmap, Rect)`. The view's enum switch sends seamless lens types to `startSeamlessLensChangingAnimation()`.

The native seamless animator is a `ValueAnimator.ofFloat(startScale, endScale)` stored in `mSeamlessAnimator`. It sets `TRANSITION_NORMAL_TO_WIDE_ANIMATION_DURATION` or `TRANSITION_WIDE_TO_NORMAL_ANIMATION_DURATION`, then sets `AccelerateDecelerateInterpolator`, then scales the snapshot ImageView in X and Y. The duration values are loaded through `x1.i` feature-value entries; scale factors are loaded through `x1.h` entries. Their actual runtime numeric values on the SM-G780G One UI 8 port are not asserted until captured by v0.3.2. The fade-out path cancels the seamless scale animator and starts an alpha ValueAnimator from 1.0 to 0.0 using resource integer `0x7f0b00f0`; the fade's actual duration is also read at runtime.

v0.3.2 now hooks the concrete view request/start/hide/cancel methods and the Presenter snapshot-request/snapshot-return methods. It logs the selected enum, snapshot lifecycle, current type, and existing ValueAnimator duration/interpolator state. It remains observer-only and does not override native animation, CameraId switching, the snapshot, or camera requests.

The runtime value of `SUPPORT_SEAMLESS_LENS_CHANGE_VI` on the specific SM-G780G One UI 8 port is still unknown until collected from the v0.3.2 device log. The flag's presence in code is not proof that the feature is enabled on the user's device.
