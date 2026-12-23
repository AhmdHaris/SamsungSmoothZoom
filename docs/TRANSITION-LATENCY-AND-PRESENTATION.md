# Transition Latency & UI Frame Cadence — v0.3.7

## Objective

Distinguish these stages without modifying Samsung Camera behavior:

1. App-side zoom request.
2. Samsung lens-change / preview-animation milestones.
3. Core2 physical-camera ID update associated with a CaptureResult.
4. UI-thread frame callback cadence during the transition.
5. Preview backend evidence and its measurement limits.

This is a diagnostic milestone, not an animation optimizer. No delay, interpolation value, request rate, camera policy, or Surface state is changed.

## Event timeline

### Start point

`ZoomPresenter.onStartZoomTransitionRequested(int)` is used as the first app-side zoom request marker when observed. A nearby `onSwitchLensRequested(int)` is attached to the same session. If the presenter request hook is not reached but the lens-switch request is observed, that lens-switch request can itself anchor the measured request-to-physical-callback window. If neither was observed, the analyzer creates a clearly labelled `OBSERVED_WITHOUT_ZOOM_REQUEST` session when a later milestone arrives.

`ZoomPresenter.onZoomValueChangeRequested(int)` values are aggregated into sample count, first/last values, and first-to-last sample span. Individual curve samples are not emitted as latency lines.

### Physical transition

A physical transition is recorded only when the before/after main ID snapshot around `MakerBase.setRunningPhysicalId(CamCapability, CaptureResult)` differs.

The exact ID mutation time is not visible to the hook. The analyzer therefore reports a bounded window:

- lower bound: hook entry (`System.nanoTime()`),
- upper bound: hook exit (`System.nanoTime()`).

`requestToPhysicalCallbackWindowMs=[lower,upper]` is not a sensor-to-display latency. The CaptureResult frame number and raw sensor timestamp are attached for correlation but are not mixed into the System.nanoTime duration.

### Preview animation milestones

The analyzer records method completion times for:

- `LENS_CHANGE_REQUEST`
- `SEAMLESS_ZOOM_START`
- `PREVIEW_ANIMATION_REQUEST`
- `PREVIEW_SNAPSHOT_READY`
- `PREVIEW_ANIMATION_START`
- `PREVIEW_ANIMATION_HIDE`
- `PREVIEW_ANIMATION_CANCEL`
- `PREVIEW_START_COMPLETED`

`PREVIEW_ANIMATION_HIDE` or cancel closes the current session and emits a summary. Missing callbacks remain `not-observed`; they are not synthesized.

## Android 16 Choreographer observer

Android 16 AOSP's `Choreographer` implementation declares `doFrame(long frameTimeNanos, int frame, DisplayEventReceiver.VsyncEventData vsyncEventData)`. The project resolves this private method reflectively and installs the observer only when `Build.VERSION.SDK_INT == 36`.

Only `thread.name == "main"` is measured, and only while a transition session is active. The method's `frameTimeNanos` is compared with the module's `System.nanoTime()` timestamps because the Android 16 AOSP implementation documents that clock base for Choreographer frame times. The integer `frame` argument is logged as `choreographerFrameNumber`; it is not the Camera2 `CaptureResult.frameNumber`.

This hook runs on every Choreographer frame in the scoped Camera process, but performs only a tracking-state check when no transition is active. While a transition is active, it records a compact sample and emits a log only for a candidate gap or timestamp regression. Instrumentation overhead can still affect measurements and should be considered. The cadence classifier learns the median of recent positive frame intervals. A candidate is raised when a positive interval is more than 1.75 times the learned median. Non-positive intervals are reported as timestamp regressions. These are diagnostic candidates, not definite dropped frames or proof of display presentation.

If the exact framework method cannot be resolved, the hook fails closed and camera hooks continue normally. Runtime logs must show:

```text
[HOOK] registered framework.choreographer.doFrame
```

## Preview presentation limits

The inspected Samsung Camera 16.0.00.74 preview path uses SurfaceView/SurfaceHolder. `surfaceCreated`, `surfaceChanged`, and `surfaceDestroyed` expose Surface lifecycle and geometry, not each camera buffer's actual presentation timestamp. Therefore v0.3.7 labels SurfaceView presentation as unavailable.

If the alternate TextureView backend is active, `onSurfaceTextureUpdated` can provide an update callback and raw `SurfaceTexture.timestamp`. This is still not a SurfaceFlinger present timestamp, and the raw texture timestamp is not compared with `System.nanoTime` because its clock domain is not assumed.

The Android Perfetto FrameTimeline documentation describes expected/actual app and display timelines, but notes that SurfaceViews are not supported by its SurfaceFrame tracking. For this SurfaceView camera path, a definitive on-screen preview-presentation analysis requires a lower-level device trace that can identify the preview Surface/layer and its buffer/fence/present events; v0.3.7 does not claim to provide that data.

## Test procedure

1. Keep the LSPosed scope limited to `com.sec.android.app.camera`.
2. Reboot or force-stop/reopen the camera after changing module version so the new hooks are installed in a fresh process.
3. Test Photo only: wait for preview to stabilize, then perform a repeatable `0.5x -> 1x -> 3x -> 1x` sequence.
4. Repeat in Video preview with the same sequence.
5. Run one set with Auto Lens Switching ON and one with it OFF. Keep mode, zoom path, and duration as consistent as possible.
6. Record whether the preview visibly freezes, turns black, or remains continuous. This user-visible observation is separate from the hook timings.
7. Export complete LSPosed logs, not only filtered lines.

## Expected log areas

```text
[TRANSITION_LATENCY] event=begin
[TRANSITION_LATENCY] event=milestone
[TRANSITION_LATENCY] event=physical_transition
[TRANSITION_LATENCY] event=texture_update
[TRANSITION_LATENCY] event=summary
[DISPLAY_FRAME] event=ui_vsync_interval_gap_candidate
[DISPLAY_FRAME] event=ui_vsync_timestamp_regression
[HOOK] registered framework.choreographer.doFrame
```

## Report separately

- Whether `framework.choreographer.doFrame` registered on the target API 36 runtime.
- Whether the main-thread frame cadence was observed during each transition.
- App zoom request to physical callback entry/exit window.
- Preview animation request/start/hide times.
- Zoom sample count and sample span.
- Physical camera IDs and CaptureResult frame numbers.
- Preview backend evidence: SurfaceView or TextureView.
- Any TextureView update callback timing.
- User's visual observation during each physical switch.

Do not label `requestToPhysicalCallbackWindowMs`, Choreographer cadence, or TextureView update callbacks as camera preview presentation latency.

## Source references

- AOSP Android 16 `Choreographer.java`: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/view/Choreographer.java
- Perfetto FrameTimeline documentation: https://perfetto.dev/docs/data-sources/frametimeline
