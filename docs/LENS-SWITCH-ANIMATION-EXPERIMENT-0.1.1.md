# Lens Switch Animation Experiment 0.1.1

## What was corrected

The 0.1.0 snapshot-overlay target was incorrect for Samsung Camera 17.0.00.43. The supplied decompiled source does not contain `PreviewAnimationLayerView.startSeamlessLensChangingAnimation()` or a `mSeamlessAnimator` field. The previous runtime log confirmed `NoSuchMethodException`, so that hook could never emit `native_animator_observed`.

The source audit confirms the lens-selection dispatch and the separate zoom-transition implementation. Their runtime correlation is a validation requirement:

```text
d8.a.a()
  branch index 6: onLensSelect (field c declared as java.lang.Enum; runtime value is l9.j0)
    -> vc.j.V(value, ZOOM_VALUE)
      -> registered vc.q0.a(value) callback
        -> [candidate: v9.i.h(int), must be confirmed on-device]
          -> ZoomView.H2(oldValue, newValue)
            -> ValueAnimator fallback OR v9.m sample runner
```

`vc.j.V(ILl9/f0;)V` is source-confirmed to invoke the registered `vc.q0.a(int)` callback directly when one is registered for `ZOOM_VALUE`. The supplied DEX separately shows `v9.i.h(I)V` calls `ZoomView.H2(II)V`. It does not fully identify the callback registration in this audit, so the callback-to-H2 connection is not treated as proven until runtime logs show the same lens command marker inside `transition_summary`.

`ZoomView.H2(II)V` logs `startZoomTransition`, reads zoom category from `ZoomView.f`, and routes to either a `ValueAnimator` using the Samsung interpolator helper `da.a.g(...)` or a `v9.m` Handler sample sequence. `v9.m.run()` dispatches quantized values through `vc.j.V(..., ZOOM_VALUE)`. H2 is the verified zoom-value transition path, not a dedicated snapshot-overlay animator.

## 0.1.1 implementation

- Removes the invalid `Camera17LensOverlayCurveHook`.
- Adds `Camera17LensSelectionObserver`, which hooks `d8.a.a()` read-only, validates the erased field declaration (`java.lang.Enum`) and runtime enum class (`l9.j0`), then scopes a thread-local marker only for branch 6 (`onLensSelect`).
- `Camera17CubicCurveHook` reads the marker while entering the already verified `ZoomView.H2(II)V` hook.
- When `camera17.lensTransitionCurveEnabled=false` (default), behavior stays on existing Camera 17 zoom-in/zoom-out profiles.
- When explicitly enabled, and only when a H2 transition is correlated to the exact `onLensSelect` branch, the separate top-level Lens Switch profile is selected.
- The sample-list path uses `lensSwitchDurationMs`; the ValueAnimator fallback keeps Samsung's native duration and only receives the configured curve, in keeping with the existing fallback hook contract.
- Camera 16, Camera17 hook target classes, and the baseline v0.5.0 project are not edited by this standalone experiment archive.

## Important limitations

- This changes the easing of the `ZoomView.H2` zoom-value transition. It does not force a physical camera, guarantee a seamless sensor handoff, or compensate optical FOV jumps.
- `H2` is also used by non-lens zoom changes. The branch-6 marker prevents the Lens Switch profile being applied to unrelated transitions only when the downstream `ZOOM_VALUE` callback reaches H2 on the same thread and call stack. DEX confirms `V()` invokes the registered callback directly, but does not by itself prove that the registered callback reaches H2 synchronously in every runtime state. Runtime logs must confirm `lensSelectCommand` and a small nonnegative `lensSelectAgeMs` in the matching `transition_summary`; otherwise leave the option OFF and revise correlation.
- If Samsung changes this obfuscated contract in another camera build, the observer must be re-audited. Version routing is limited to the verified Camera 17.0.00.43 profile.
- No APK is included. The project still needs a build and device validation by the user.

## Expected logs

```text
[CAMERA17_LENS_SELECT] target_registered ... branch=6 ... mode=READ_ONLY
[CAMERA17_LENS_SELECT] lens_select_begin ... commandId=BACK_...
[CAMERA17_CUBIC] schedule_generated ... profileKind=lens_switch lensSelectCommand=... lensSelectAgeMs=...
[CAMERA17_CUBIC] transition_summary ... lensSelectCommand=... profileKind=lens_switch
```

For a selection that does not create a zoom-value change, a begin/end pair may appear without a matching `transition_summary`. That is not an observer failure.

## What the DEX proves about notification timing

For `ZOOM_VALUE`, `vc.j` has a preprocessing callback (`vc.u0`, discriminator 19). In normal setting mode it forwards through `vc.e0.l()` to the setting value holder. The value holder notifies via `ba.n.f()`, which creates `com.samsung.android.camera.core2.callback.forwarder.x` and calls `Camera.runOnUiThread()`. That runnable fans out `Ll9.b0.v(ZOOM_VALUE, old, new)` to registered listeners. Thus this is not a direct `d8.a -> ZoomView.H2` call. The exact listener that produces the H2 transition, and whether the UI-thread dispatch runs inline or is queued on the user's execution path, still need runtime confirmation. The experiment's ThreadLocal marker intentionally refuses to correlate across an asynchronous thread hop.

## Explicit scope boundary: Lens Core is not runtime-wired yet

The files `LensSwitchTracker`, `LensHandoffPlanner`, `LensFrameAnalyzer`, and the Camera2 topology/result adapters are present as the earlier standalone Lens Core module. In this 0.1.1 experiment they are **not registered into the Camera17 runtime path** and do not drive the profile selector. The runtime change in this version is limited to correlating the Camera17 lens-selection command with a `ZoomView.H2` transition and choosing a separate easing profile when explicitly enabled. There is no physical-sensor controller, no live lens-state tracker, and no FOV compensation yet.
