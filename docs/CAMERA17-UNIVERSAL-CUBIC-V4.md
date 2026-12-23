# Camera 17 Universal Cubic Bézier V4

## Scope

V4 introduces a device-independent zoom mathematics engine and a Samsung Camera 17.0.00.43 adapter. The engine contains no model, camera ID, physical camera ID, focal-length, or device-specific constants. The adapter is tied to the inspected Camera 17 application build contract and runtime structure. It supports both the Maker `SMOOTH_ZOOM` sample path and the app's ValueAnimator fallback path, with separate gates.

## Verified Camera 17 DEX contract (supplied `SamsungCamera_src.zip`)

- `com.sec.android.app.camera.layer.keyscreen.zoom.ZoomView.H2(int,int)` starts the zoom transition.
- `ZoomView` field `f` is the zoom category; `x2()` gates the smooth sample path.
- `ZoomView.H2` obtains `w9.c` from field `k`, reads its `LinkedHashMap`, selects a range key, and uses `w9.c.a(ArrayList,String,int,int)` to build the selected sample list.
- The sample type is `l8.w`, not the Camera 16 `C2.w` type. `l8.w` has public final `a:F` (zoom ratio), `b:I` (delay), and public constructor `(FI)V`.
- `ZoomView.H2` builds its curve lookup key from the integer zoom-level pair `from_to`; this is not a Camera ID or physical sensor ID. The `w9.c.a` adapter verifies that both integer arguments and the key exactly match the active H2 context before changing a list.
- `ZoomView.H2` consumes `l8.w.a` as `ratio * 1000f -> int` and `l8.w.b` as the next Handler delay. The runner stops scheduling when the final sample delay is zero.
- The sample path is used only when Maker capability `u8.e.z()` reports `AvailableFeature.SMOOTH_ZOOM`. If the native sample path is unavailable (or the selected native sample list is empty), H2 uses `ValueAnimator.ofInt(from,to)` and calls `da.a.g(FFFF,ValueAnimator)`, whose implementation creates a `PathInterpolator` and assigns it to that animator.
- V4 therefore has two Camera17 execution adapters: (1) prepare a replacement `l8.w` sample list; H2 consumes it when `u8.e.z()` returns true; (2) replace only the H2 fallback animator's interpolator after Samsung's original helper executes when the sample path is not selected. The selected path is inferred from whether the fallback animator hook runs; V4 deliberately does not hook or deoptimize `u8.e.z()`.
- The fallback adapter maps log-space zoom progress back to the linear fraction expected by `ValueAnimator.ofInt`.
- Category `FOV` is excluded from both adapters.

## Configuration isolation

Camera17 has a dedicated `camera17` object in AppConfig schema 5:

- `camera17.enabled` is independently opt-in and defaults to false.
- `camera17.zoomIn` and `camera17.zoomOut` each own duration, preset and Bézier points.
- `camera17.sampleIntervalMs` belongs only to the Camera17 sample-list path.
- Camera16's existing `customEngineEnabled`, zoom-in/out profiles and sample interval are not reused or modified by the Camera17 adapter.
- Schema 1-4 imports migrate with Camera17 disabled, preserving existing Camera16 settings.

The Liquid Glass UI exposes Camera17 zoom-in/out controls only for the exact verified Camera17 profile. The lens-switch configuration tab is hidden in Camera17 mode because this adapter does not control physical sensor selection.

## Universal mathematics

`UniversalCubicZoomEngine` maps time progress through CSS-style cubic Bézier by solving x(t) and evaluating y(t). It interpolates zoom ratios in logarithmic space:

`z(t) = exp(ln(z0) + (ln(z1)-ln(z0))*E(t))`

This makes progress multiplicative rather than linear in ratio space. The engine validates finite positive endpoints, duration, interval, monotonic y behavior, monotonic generated ratios, exact endpoints, and delay sum. It does not discover or control hardware; it only creates a ratio schedule.

## Camera17 adapter and runtime gates

- Hooks `ZoomView.H2(int,int)` to establish a synchronous ThreadLocal transition context.
- Hooks `w9.c.a(ArrayList,String,int,int)` and calls Samsung's original method exactly once first.
- Hooks `da.a.g(float,float,float,float,ValueAnimator)` only when it is nested inside H2; the original helper runs first, then the H2 animator receives a device-independent logarithmic Bézier `TimeInterpolator`.
- Verifies the `u8.e.z():boolean` capability method exists, but does not hook or deoptimize it. Path selection is inferred from the mutually exclusive downstream behavior, avoiding an extra hook on a small method that ART may inline.
- Prepares the contents of the caller-owned output list only when the call is nested inside H2, category is known and not FOV, key/range exactly match the enclosing transition, the native list is structurally valid, remote config is available, and Camera17's independent custom engine is enabled. H2 consumes this prepared list only when its native `u8.e.z()` gate selects the sample path; otherwise the exact fallback animator hook applies the same curve.
- Builds objects using the Camera 17 class loader and the verified `l8.w(float,int)` constructor/fields. The first and last float ratios are ULP-adjusted when needed so Samsung's `ratio * 1000f -> int` conversion lands on the exact requested start and target levels.
- On the ValueAnimator fallback, Samsung's native resource duration is retained; V4 replaces its easing trajectory, not its resource-selected duration. The fallback adapter verifies that the animator is the exact instance stored in `ZoomView.w`, preventing unrelated `ValueAnimator` animations (for example the separate `M2()` UI animation) from receiving the zoom curve.
- Any verification, reflection, config, or math failure leaves the original Samsung list/interpolator untouched (fail-open).
- The adapter does not directly mutate `CaptureRequest` objects, Maker settings, Camera2 metadata, HAL state, or physical camera selection. It changes only the H2 zoom sample schedule or fallback easing; Samsung's original downstream zoom pipeline still handles the resulting values.

## Universal compatibility boundary

Device-independent means no SM-G780G/model/Camera-ID/focal-length assumptions. This adapter is verified for Samsung Camera 17.0.00.43 only. Another Samsung model can use it when it runs a compatible Camera 17 build and exposes the verified H2 sample-list or ValueAnimator fallback structure. A different Camera 17 APK version requires DEX re-verification. Devices without Samsung Camera 17 or without either verified H2 zoom execution path are not covered by this adapter.

## V3 correlator correction

V3 assigned each observed frame to every pending transition. V4 serializes attribution: a newer zoom marker closes the prior window as `superseded_unmeasured`; only the newest marker can receive subsequent frames. Duplicate frame identities are dropped. This intentionally prefers missing attribution over fabricated per-transition measurements.

## Safety boundaries

- Camera 16 installation branch and original installer are unchanged from V3.
- Camera 17 zoom/Maker/transition observers remain read-only. The three cubic adapter hooks are isolated to the H2 zoom transition and its exact sample-list/fallback path.
- Camera 17 custom injection is opt-in (`camera17.enabled=false` by default), independent of Camera16's switch.
- The native curve method executes first; replacement happens only after successful runtime checks.
- No full APK build or device runtime validation is claimed by this source package.

## References

- Samsung Camera 17.0.00.43: the user-provided `SamsungCamera_src.zip` DEX/smali extraction. The exact internal adapter signatures are verified against that artifact, not assumed from another Camera build.
- libxposed API 102: `XposedInterface`, `XposedInterface.Hooker`, and `XposedInterface.Chain` documentation. The hooks use the interceptor chain, call `proceed()` once, preserve the original result, and do not mutate the immutable chain-argument list.
- Android platform API: `ValueAnimator.setInterpolator(TimeInterpolator)` and `TimeInterpolator.getInterpolation(float)`. The fallback uses the documented time-fraction mapping contract.
