> **HISTORICAL SOURCE WARNING — DO NOT USE AS A CAMERA 17 HOOK CONTRACT**
> This document records reverse engineering from the older Camera 16.0.00.74-era artifact and its SM-G780G/One UI 8 context. It is retained only as historical research. The user-supplied Samsung Camera 17.0.00.43 DEX does **not** contain the `PreviewAnimationLayerView.startSeamlessLensChangingAnimation()` method or `mSeamlessAnimator` field described below. Those details must not be used to target Camera 17. For the current Camera 17.0.00.43 findings, use [`CAMERA17-0.00.43-DEX-AUDIT.md`](CAMERA17-0.00.43-DEX-AUDIT.md) and [`LENS-SWITCH-ANIMATION-EXPERIMENT-0.1.1.md`](LENS-SWITCH-ANIMATION-EXPERIMENT-0.1.1.md).

# Physical Lens-Switch Implementation Plan (baseline retained in v0.3.4)

## Observed native route

The supplied `ZoomPresenter` smali shows this sequence:

1. `onSwitchLensRequested(int)` checks lens-change availability and stops transient zooming.
2. It updates/normalizes zoom state for the requested destination.
3. It calls `startSeamlessZoomAnimation(CameraId, int)`.
4. It asks the Engine to `switchCamera(CameraId)`.
5. Depending on `SUPPORT_SEAMLESS_LENS_CHANGE_VI`, `startSeamlessZoomAnimation()` selects a local `PreviewAnimationType` and calls `PreviewAnimationLayerManager.requestPreviewAnimation(type, previewRect)`.

Direction-specific types visible in the inspected DEX include `NORMAL_TO_WIDE`, `WIDE_TO_NORMAL`, `NORMAL_TO_TELE`, and `TELE_TO_NORMAL`. The fallback path is `PREVIEW_CHANGE`.

## Concrete implementation verified in the supplied DEX

The interface implementation is now identified:

```text
com.sec.android.app.camera.layer.previewanimation.PreviewAnimationLayerView
```

`LayerManagerView` creates this class as its `PREVIEW_ANIMATION_LAYER` and returns it through `getPreviewAnimationLayerManager()`. It implements `PreviewAnimationLayerManager` and owns the snapshot `ImageView`, `mCurrentAnimationType`, `mSeamlessAnimator`, and related animation state.

The selected enum is now observable at the concrete call boundary:

1. `ZoomPresenter.startSeamlessZoomAnimation(CameraId,int)` chooses a local enum and calls `requestPreviewAnimation(type, previewRect)`.
2. `PreviewAnimationLayerView.requestPreviewAnimation(type, listener, rect)` stores that enum in `mCurrentAnimationType` and forwards it to `PreviewAnimationLayerPresenter.onPreviewAnimationRequested(type)`.
3. `PreviewAnimationLayerPresenter` asks Engine to take a preview snapshot when the type is available.
4. `PreviewAnimationLayerView.startPreviewAnimation(bitmap, rect)` branches by the stored enum. The seamless lens types route to `startSeamlessLensChangingAnimation()`.
5. `PreviewAnimationLayerView.hidePreviewAnimation(rect)` routes seamless types to `hideSeamlessLensChangingAnimation()`.

v0.3.2 adds observer hooks at the view and presenter boundaries to log the selected enum, snapshot request/arrival, snapshot dimensions (where readable), and actual animator duration/interpolator state after construction. The selected enum is therefore no longer inferred only from destination CameraId.

## Native seamless overlay behavior verified in DEX

`startSeamlessLensChangingAnimation()` creates a `ValueAnimator.ofFloat(startScale, endScale)`, assigns it to `mSeamlessAnimator`, applies a duration, assigns `AccelerateDecelerateInterpolator`, attaches an update listener, and starts it. The listener changes the snapshot `ImageView` scaleX and scaleY. This is a **snapshot-overlay scale animation**, not the zoom-ratio interpolation sent to Camera2 or an interpolation performed by the physical camera sensor.

The type-to-duration mapping in the inspected implementation is:

| Animation type | Scale-factor source | Duration source | Interpolator |
|---|---|---|---|
| `WIDE_TO_NORMAL` | `TRANSITION_SCALE_FACTOR_WIDE_TO_NORMAL` | `TRANSITION_WIDE_TO_NORMAL_ANIMATION_DURATION` | `AccelerateDecelerateInterpolator` |
| `NORMAL_TO_WIDE` | `TRANSITION_SCALE_FACTOR_WIDE_TO_NORMAL` | `TRANSITION_NORMAL_TO_WIDE_ANIMATION_DURATION` | `AccelerateDecelerateInterpolator` |
| `NORMAL_TO_TELE` | `TRANSITION_SCALE_FACTOR_NORMAL_TO_TELE` | `TRANSITION_NORMAL_TO_WIDE_ANIMATION_DURATION` | `AccelerateDecelerateInterpolator` |
| `TELE_TO_NORMAL` | `TRANSITION_SCALE_FACTOR_NORMAL_TO_TELE` | `TRANSITION_NORMAL_TO_WIDE_ANIMATION_DURATION` | `AccelerateDecelerateInterpolator` |

The two duration constants are obtained from Samsung's feature-value helper using `x1.i.TRANSITION_NORMAL_TO_WIDE_ANIMATION_DURATION` and `x1.i.TRANSITION_WIDE_TO_NORMAL_ANIMATION_DURATION`. Their actual runtime millisecond values on the SM-G780G One UI 8 port are not yet established. Scale factors are also read from `x1.h` feature values; their runtime values are not assumed.

`hideSeamlessLensChangingAnimation()` cancels the current seamless animator and creates a second alpha animator from 1.0 to 0.0. Its duration comes from resource integer `0x7f0b00f0`; the DEX shown does not explicitly assign an interpolator to this fade animator. The actual resource value is still to be captured at runtime.

## What v0.3.2 observes and does not modify

- Presenter lens-switch entry/exit and camera identity callbacks.
- The exact `PreviewAnimationType` passed to the concrete view.
- Snapshot request and presenter snapshot callback.
- View start/hide/cancel paths.
- `mCurrentAnimationType`, `mSnapShotTaken`, `mNextPreviewRect`, and the existing seamless/blur animator state when readable.
- `ValueAnimator` duration, start delay, running/started state, play time, and interpolator class.

The observer hooks do not replace the animator, write its duration, set its interpolator, change `mCurrentAnimationType`, alter the snapshot bitmap, call `Engine.switchCamera()`, or modify Camera2 requests. The lens-switch duration and Bézier controls remain profile data only in this version.

## Remaining reverse-engineering work

1. Capture actual runtime duration/scale values on the target SM-G780G ROM port and compare them by animation enum.
2. Correlate snapshot request, snapshot completion, animator start, `onStartPreviewCompleted()`, `hidePreviewAnimation()`, and `onSeamlessAnimationEnd()` with one switch ID.
3. Compare the `PREVIEW_CHANGE` fallback path separately from the four seamless lens types. It uses a different blur/preview-change animation branch.
4. Check cancellation and overlapping lens-switch requests before designing any timing override.
5. Only after runtime observations are stable, prototype a guarded custom Bézier override for the snapshot overlay. Keep zoom-ratio interpolation as a separate subsystem.

## Proposed later stages

- Stage A: runtime observer for the concrete preview-animation implementation.
- Stage B: compare native animation timing with physical-camera callback and preview-start timing.
- Stage C: add an opt-in timing override only if a single, stable, version-verified animator is found and its cancellation/lifecycle semantics are known.
- Stage D: test all lens directions in Photo, Video preview, and recording separately.

A custom Bézier curve can shape the overlay's progress only after the concrete native animator is identified. It cannot make physical sensor switching instantaneous or guarantee exposure/white-balance continuity.

## Auto Lens Switching configuration route discovered for v0.3.4

The supplied Camera 16.0.00.74 DEX adds a configuration route separate from the ZoomPresenter lens-switch callbacks:

1. `PrepareMakerRequest` reads `CameraSettings.Key.AUTO_LENS_SWITCHING` and passes `(value == 1)` to `MakerConnectionInfo.enableAutoFallBack(boolean)`.
2. `PrepareVideoMakerRequest` performs the same read and call for Video maker preparation.
3. `MakerConnectionInfo.enableAutoFallBack(boolean)` clears bit `0x2` from `DeviceConfiguration.Parameters.j` when true, or sets bit `0x2` when false, then stores the resulting Long under `SemCaptureRequest.k0` (`samsung.android.control.specialImageQualityPolicy`) in `DeviceConfiguration.Parameters.a`.
4. `ConnectMakerRequest.connectCamDevice(CameraId)` obtains maker connection info and passes the prepared `DeviceConfiguration` to `MakerInterface.connectCamDevice(...)`.

v0.3.4 adds observers to steps 2/3 and 4. This provides evidence that the Camera Assistant preference reached Samsung's maker-connection policy. It does not establish the HAL's interpretation of bit `0x2`, actual physical sensor selection, or visual seamlessness.
