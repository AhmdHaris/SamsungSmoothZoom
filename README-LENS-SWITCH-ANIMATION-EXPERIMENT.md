# Samsung Smooth Zoom — Lens Switch Animation Experiment 0.1.1

This is a separate development copy based on Samsung Smooth Zoom v0.5.0. It is **not** v0.6.0 and is not a release candidate.

## What changed in 0.1.1

The 0.1.0 Camera 17 snapshot-overlay hook was incorrect. The Camera 17.0.00.43 DEX uploaded for this audit does not expose `PreviewAnimationLayerView.startSeamlessLensChangingAnimation()` or `mSeamlessAnimator`. The previous runtime log's `NoSuchMethodException` was expected from that false target. The old hook has been removed from Camera 17 routing.

The source-confirmed dispatch path and candidate downstream transition are:

```text
d8.a.a() [switch branch 6 = onLensSelect; field c stores a runtime l9.j0 enum]
  -> vc.j.V(value, ZOOM_VALUE)
  -> registered vc.q0.a(value) callback
  -> [runtime correlation to v9.i.h(int) must be confirmed]
  -> ZoomView.H2(oldValue, newValue)
       -> ValueAnimator fallback OR v9.m sample runner
```

`Camera17LensSelectionObserver` marks the exact `onLensSelect` command read-only. `Camera17CubicCurveHook` reads that marker when entering its existing `ZoomView.H2(II)V` hook. The DEX confirms `vc.j.V()` invokes the registered `vc.q0` callback directly, but the supplied static DEX alone does not prove that the callback reaches `v9.i.h()` synchronously in every runtime state. The Lens Switch profile therefore remains OFF until runtime logs show the marker on the corresponding H2 transition. When the new toggle is enabled, only a correlated H2 transition selects the separate Lens Switch profile. Other zoom changes continue using the normal Zoom In / Zoom Out profile.

## Safety and activation

- New option: **Lens selection curve** (`camera17.lensTransitionCurveEnabled`), default OFF.
- It requires the existing Camera 17 adaptive curve master switch to be ON.
- Lens switch sample-list path uses the Lens Switch duration and Bézier profile.
- If Samsung routes the transition through its ValueAnimator fallback, only the interpolator is changed; Samsung's native duration is kept.
- The observer and marker do not alter selected command, camera ID, sensor choice, CaptureRequest, HAL, or Camera2 metadata.
- Camera 16 installer and Camera 16 hook paths are not changed.
- Camera17 Cubic Engine changes are confined to this experimental project copy. The v0.5.0 baseline archive is not modified.

This is still an easing experiment, not a complete optical/FOV handoff solution. It cannot force a physical sensor switch or compensate a field-of-view jump. The supplied DEX confirms the code path, but runtime logs must confirm that an onLensSelect command correlates to the expected H2 transition on the user's device.

## Build and test on Windows

From this project root:

```powershell
.\gradlew.bat :app:testDebugUnitTest --rerun-tasks
.\gradlew.bat :app:compileDebugKotlin --rerun-tasks
.\gradlew.bat :app:assembleDebug
```

Expected debug APK after a successful build:

```text
app\build\outputs\apk\debug\app-debug.apk
```

Experiment metadata is `versionCode=19`, `versionName=0.5.0-lens-exp.2`. Do not install until the source diff, test results, and build output are reviewed.

## First runtime validation

1. Keep **Lens selection curve** OFF for the first run.
2. Confirm `CAMERA17_LENS_SELECT target_registered ... branch=6 ... storageType=java.lang.Enum valueType=l9.j0`.
3. Perform one explicit lens-button selection (not a pinch/slider zoom).
4. Confirm `lens_select_begin` and `lens_select_end` include the selected `commandId`.
5. Check whether the corresponding `CAMERA17_CUBIC transition_summary` contains the same `lensSelectCommand` and a small nonnegative `lensSelectAgeMs`.
6. If the command markers appear but H2 has `lensSelectCommand=none`, the callback path is not synchronous on that runtime path. Do not turn the curve ON; use logs to redesign correlation.
7. Only after correlation is proven, enable the Camera 17 adaptive curve master and the Lens selection curve option for a controlled test.

Expected active-profile log when enabled:

```text
profileKind=lens_switch lensSelectCommand=<selected-command>
```

The Lens Switch curve only changes the easing/schedule of the correlated zoom-value transition. A separate FOV compensation model is still required to remove optical framing jumps across physical sensors.

## What the DEX proves about notification timing

For `ZOOM_VALUE`, `vc.j` has a preprocessing callback (`vc.u0`, discriminator 19). In normal setting mode it forwards through `vc.e0.l()` to the setting value holder. The value holder notifies via `ba.n.f()`, which creates `com.samsung.android.camera.core2.callback.forwarder.x` and calls `Camera.runOnUiThread()`. That runnable fans out `Ll9.b0.v(ZOOM_VALUE, old, new)` to registered listeners. Thus this is not a direct `d8.a -> ZoomView.H2` call. The exact listener that produces the H2 transition, and whether the UI-thread dispatch runs inline or is queued on the user's execution path, still need runtime confirmation. The experiment's ThreadLocal marker intentionally refuses to correlate across an asynchronous thread hop.

## Explicit scope boundary: Lens Core is not runtime-wired yet

The files `LensSwitchTracker`, `LensHandoffPlanner`, `LensFrameAnalyzer`, and the Camera2 topology/result adapters are present as the earlier standalone Lens Core module. In this 0.1.1 experiment they are **not registered into the Camera17 runtime path** and do not drive the profile selector. The runtime change in this version is limited to correlating the Camera17 lens-selection command with a `ZoomView.H2` transition and choosing a separate easing profile when explicitly enabled. There is no physical-sensor controller, no live lens-state tracker, and no FOV compensation yet.
