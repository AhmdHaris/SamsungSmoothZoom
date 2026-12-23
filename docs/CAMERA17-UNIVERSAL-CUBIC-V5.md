# Camera 17 Universal Cubic Bézier Adapter — V5

## Scope and compatibility boundary

V5 corrects the Camera 17 injection boundary identified by the V4 `camera17test4.log` run. The mathematical engine is device-independent: it consumes only positive start/end zoom ratios, Bézier control points, duration, and sample interval. It does not read `Build.MODEL`, a Camera ID, physical-camera IDs, focal length, sensor dimensions, or HAL identity.

The adapter is **not** a universal hook for every Android camera application. It is pinned to the verified Samsung Camera package implementation `com.sec.android.app.camera`, version `17.0.00.43`, and the DEX contracts listed below. Other Samsung Camera 17 builds and other vendors' camera applications require separate compatibility verification/adapters.

Camera 16 is out of scope. Its original installer, 79 hook targets, injector, traces, configuration path, and status path are not changed by V5.

## Why V4 did not inject

The V4 device log showed the three curve hooks installed, but 13 observed transitions were skipped with `reason=curve_key_mismatch`; no sample list was replaced and no fallback interpolator was applied.

The decompiled Camera 17 `ZoomView.H2(int,int)` explains the lookup contract:

1. Build the exact transition key `"<from>_<to>"`.
2. Enumerate `w9.c.a`'s `LinkedHashMap.keySet()` and find the first profile key covering the directional transition.
3. Invoke the selected-key consumer. That calls `w9.c.a(ArrayList,String,int,int)`, which reads the selected profile and expands it into a temporary list.
4. Call `LinkedHashMap.getOrDefault(exactFromToKey, rangeDerivedList)`.
5. If the selected list is non-empty and the Maker capability check passes, create and post `v9.m`; otherwise execute the `ValueAnimator` fallback.

Therefore, replacing only the return/output list of `w9.c.a` is insufficient: when an exact `from_to` entry exists, `getOrDefault` chooses that exact mapped value instead of the range-derived temporary list. V5 injects the custom schedule at the exact-key lookup boundary.

## Exact-key injection strategy

`Camera17CubicCurveHook` now has four verified hook targets:

- `ZoomView.H2(int,int)` — establishes a transition-scoped context, validates the main thread/category/configuration, generates the schedule, and handles the exact-key value when it already exists.
- `w9.c.a(ArrayList,String,int,int)` — observes the original range expansion. When the exact key was absent, this callback runs after H2's `findFirst()` profile selection has completed and after the range list has been built; V5 then temporarily inserts the exact key before H2 resumes and calls `getOrDefault`.
- `da.a.g(float,float,float,float,ValueAnimator)` — runs the original helper first, then replaces the interpolator only for the exact `ZoomView.w` animator associated with the active H2 context.
- `v9.m.run()` — read-only observer for the exact sample-list identity, transition generation, active state, integer zoom-level conversion, and runner progression.

### Existing exact key

If `map.containsKey(exactKey)` is true, V5 replaces only its mapped value before H2 proceeds. The map is verified from DEX as a default `new LinkedHashMap()` (insertion order). Re-putting an existing key changes its value but does not change its encounter order, so the key-set range search remains the same. Android's `LinkedHashMap` reference documents this behavior.

### Missing exact key

If the exact key is absent, V5 does **not** add it before H2 enumerates `keySet()`. It marks the override as deferred. The nested `w9.c.a` post-hook runs after H2 has already completed `findFirst()` and after the selected native range list has been materialized. V5 inserts the exact key at that point, so the subsequent H2 `getOrDefault` selects the custom list.

### Restore and asynchronous ownership

The exact-key override is restored in the H2 hook's `finally` block immediately after the original H2 call returns. Existing entries are compare-and-restored only when the current value is still the exact replacement object. Newly inserted entries are removed. This avoids overwriting an unexpected concurrent value.

The decompiled `v9.m` constructor stores the supplied `ArrayList` reference directly in its field `c`; it does not need the map entry after construction. H2 posts the runner only after it selected the list. Therefore the map override can be restored before asynchronous sample execution while the runner keeps the selected list reference.

## Camera 17 range-key predicate

Camera 17's range-key components are directional, not sorted `min/max` values. The original `w9.a` predicates implement:

- Zoom-in (`from < to`): `key.first <= from && key.second >= to`.
- Zoom-out (`from > to`): `key.first >= from && key.second <= to`.

Examples from the APK's default range data include `500_5000`, `500_10000`, `500_30000`, `500_100000`, and their reverse-direction counterparts such as `5000_500`, `10000_500`, and `30000_500`.

The new pure parser `Camera17RangeKey` preserves component order and rejects malformed/non-positive/equal endpoints. Its unit tests cover both directions and boundary cases.

## Mathematical model

### 1. Cubic Bézier in time space

The four control points are:

- `P0 = (0,0)`
- `P1 = (x1,y1)`
- `P2 = (x2,y2)`
- `P3 = (1,1)`

The parametric cubic is:

\[
B(t)=(1-t)^3P_0+3(1-t)^2tP_1+3(1-t)t^2P_2+t^3P_3,
\quad 0\le t\le1.
\]

The caller supplies elapsed-time progress `x`. Correct CSS-style easing requires solving `B_x(t)=x`, then returning `B_y(t)`. Setting `t=x` and evaluating only `B_y(x)` is mathematically incorrect except for special curves.

V5 uses a bracketed solver: up to 8 Newton iterations, maintaining a `[low, high]` bracket, followed by up to 32 bisection iterations if Newton does not meet the x-error tolerance. The solver operates in `Double` precision and returns a `Float` sample.

### 2. Monotonicity validation

For one coordinate with endpoints 0 and 1 and controls `p1`, `p2`, the derivative divided by 3 is:

\[
q(t)=At^2+Bt+C,
\]

where:

\[
A=3p_1-3p_2+1,\quad B=2p_2-4p_1,\quad C=p_1.
\]

V5 computes the minimum of this quadratic on `[0,1]`: endpoints are checked, and the vertex `-B/(2A)` is checked only when `A>0` and lies inside the interval. The x coordinate must be non-decreasing so elapsed time has a valid inverse; the y coordinate must be non-decreasing so zoom progress cannot reverse. All control coordinates must be finite and within `[0,1]`.

### 3. Logarithmic zoom interpolation

Let `E(x)` be the solved Bézier easing output. Zoom is interpolated in log-ratio space:

\[
\ln z(x)=\ln z_0+E(x)(\ln z_1-\ln z_0)
\]

or equivalently:

\[
z(x)=\exp\left(\ln z_0+E(x)(\ln z_1-\ln z_0)\right).
\]

This makes progress multiplicative: for a linear easing, the midpoint from 1x to 4x is 2x, not 2.5x. The same mathematical engine handles zoom-in and zoom-out; direction is determined only by the endpoints and the profile selection.

### 4. Camera 17 integer level quantization

The `v9.m` DEX runner reads `l8.w.a` (ratio), multiplies by `1000f`, then converts with `float-to-int`. The adapter mirrors that exact conversion:

\[
L=(z\cdot1000_f).toInt().
\]

A direct `level / 1000f` can occasionally round to the preceding integer after multiplication. `Camera17ZoomLevelSchedule.representLevel` therefore uses bounded ULP correction (`nextUp`/`nextDown`) until `(ratio * 1000f).toInt()` equals the intended level. Tests exercise representative levels across the observed range.

After quantization, consecutive duplicate integer levels are coalesced. Their delays are summed, preserving the total transition duration while avoiding repeated identical `ZOOM_VALUE` dispatches. A distinct final target sample with delay `0` is always kept because `v9.m` uses the zero-delay terminal sample to stop scheduling and post the completion runnable.

### 5. ValueAnimator fallback mapping

The fallback is `ValueAnimator.ofInt(fromLevel,toLevel)`. Its interpolator supplies a scalar fraction for integer interpolation, while the desired trajectory is exponential in zoom ratio. For a desired ratio `z_d`, V5 maps it back to the animator's linear fraction:

\[
 f=\frac{z_d-z_0}{z_1-z_0}.
\]

This ensures that evaluating the animator's linear integer endpoints with fraction `f` follows the same logarithmic Bézier path, subject to the integer evaluator's own quantization.

The hook changes only `ValueAnimator.setInterpolator(TimeInterpolator)`. H2 sets the Samsung duration **after** calling `da.a.g`, and starts the animator after that. V5 does not set duration, start delay, listeners, values, or targets.

## Runtime evidence levels

V5 deliberately distinguishes:

- `hook_registered`: method hook registration succeeded.
- `schedule_generated`: Bézier samples were computed and quantized.
- `sample_map_override=installed`: H2's exact-key lookup was supplied the custom list.
- `sample_map_override=restored`: the map was restored after H2 returned.
- `runner_sample_dispatched`: `v9.m.run()` observed the exact registered list and called through to Samsung's original runner body with a valid view identity/generation/index.
- `runner_sequence_completed`: the terminal zero-delay sample passed through the runner.
- `fallback_interpolator=applied`: the exact H2 animator received the custom interpolator.
- `fallback_animator_start_observed`: H2 returned and the same `ZoomView.w` animator reported `isStarted=true`.

A hook registration or schedule generation alone is **not** proof that the camera consumed the custom curve. The runner or animator evidence is the stronger confirmation.

## Safety and isolation

- Camera 17 adapter only; Camera 16 settings and hooks are separate.
- `camera17.enabled` defaults to `false`; no automatic activation on install.
- The adapter uses only the Camera 17 zoom UI's existing sample-list / animator paths.
- No forced physical lens selection.
- No direct mutation of Camera2 `CaptureRequest` or `CaptureResult`.
- No sensor ID, focal length, model name, or hardware-specific constants in the mathematical engine.
- Main-thread guard protects Samsung's UI-owned `LinkedHashMap` mutation. Non-main-thread calls fail open.
- Each hook calls `chain.proceed()` exactly once. The runner observation is read-only.
- Runtime contract mismatch, invalid key, invalid schedule, or map-restore conflict is logged; the original Samsung route is left in control wherever possible.

## Verification boundary

Verified in V5 source and local checks:

- Decompiled Camera 17.0.00.43 DEX contract for H2, range-profile selection, `getOrDefault`, `w9.c.a`, `v9.m`, and `da.a.g`.
- Kotlin compile-smoke of the new engine, quantizer, map override, range parser, and Camera 17 hook using test stubs.
- 26 focused JVM unit-smoke scenarios.
- 14 static DEX-contract assertions.
- Seven protected Camera 16 files are SHA-256 identical to the FIX1 source archive.
- Relative to V4, only Camera 17-specific Kotlin implementation/tests, the Camera 17 UI explanatory strings, and the Camera 17 router fallback target count changed. Liquid Glass components, CSS, WebGL assets, and other UI files remain unchanged.

Not verified:

- Full Android Gradle build/APK (the source tree does not include `gradle-wrapper.jar`, and a system Gradle executable is unavailable in the build environment).
- Full Vite production build (frontend dependencies are not installed in the build environment).
- Physical-device runtime on the user's S20 FE or any second Samsung device.
- Compatibility with Camera 17 builds other than `17.0.00.43`.
- Visual smoothness, HAL latency, and whether all transitions reach the requested output under live camera load.

V5 is therefore a source-level implementation with focused mathematical/contract validation, not a device-runtime release claim.
