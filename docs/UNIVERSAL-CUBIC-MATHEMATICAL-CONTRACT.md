# Universal Cubic Mathematical Contract

Version: `0.5.2-curve-catalog`

This document defines one mathematical trajectory for every Camera 16.x / Camera 17.x (except 17.5.x) test lane. It is independent from Samsung's obfuscated classes. The Android adapter translates the trajectory into the Samsung sample objects only after the runtime structure passes its guard.

## 1. Cubic Bézier is parametric

The control points are `P0=(0,0)`, `P1=(x1,y1)`, `P2=(x2,y2)`, and `P3=(1,1)`. The curve parameter is `u ∈ [0,1]`:

\[
B_x(u)=3(1-u)^2u x_1+3(1-u)u^2x_2+u^3
\]

\[
B_y(u)=3(1-u)^2u y_1+3(1-u)u^2y_2+u^3
\]

The animation clock supplies normalized time `x = elapsed / duration`. It is **not** generally correct to evaluate `B_y(x)` directly, because the Bézier parameter `u` and the time coordinate `x` are different values. The easing function is:

\[
\boxed{E(x)=B_y(u)\quad\text{where }B_x(u)=x}
\]

Endpoints are exact by construction: `E(0)=0` and `E(1)=1`.

## 2. Analytic monotonicity validation

For a generic coordinate with control points `p1,p2`:

\[
\frac{1}{3}B'(u)=q(u)=Au^2+Bu+C
\]

where

\[
A=1+3p_1-3p_2,\quad B=2p_2-4p_1,\quad C=p_1.
\]

The minimum of this quadratic on `[0,1]` is attained at an endpoint, or at the vertex `u_v=-B/(2A)` when `A>0` and `u_v∈(0,1)`. The implementation evaluates:

\[
q(0)=p_1,\qquad q(1)=1-p_2,
\]

and the vertex when it lies inside the interval. `x(t)` and `y(t)` are both checked using this analytic minimum. Control points must be finite and within `[0,1]`; the derivative minimum may be negative only within a small floating-point tolerance (`1×10⁻¹²`).

Why two checks matter:

- monotone `B_x` gives a unique inverse time mapping, so Newton/bisection has one intended root;
- monotone `B_y` prevents easing progress from reversing direction, which would reverse zoom direction inside a transition.

A descending control polygon is not automatically invalid. For example, `p1=0.95,p2=0.05` can still produce a monotone cubic; the derivative minimum, not merely `p1≤p2`, decides validity.

## 3. Safeguarded inverse solver

The solver starts with `u₀=x` and a guaranteed bracket `[L,H]=[0,1]`.

For each Newton iteration:

\[
f(u)=B_x(u)-x
\]

\[
B'_x(u)=3(1-u)^2x_1+6(1-u)u(x_2-x_1)+3u^2(1-x_2)
\]

\[
u_{k+1}=u_k-\frac{f(u_k)}{B'_x(u_k)}.
\]

The sign of `f(u)` tightens the bracket: `f<0` sets `L=u`, otherwise `H=u`. A Newton candidate is accepted only when it is finite and strictly inside the updated bracket. If the derivative is too small or the candidate escapes the bracket, the next iterate is the midpoint `(L+H)/2`.

The source uses:

- at most 12 safeguarded Newton iterations;
- at most 48 bisection iterations;
- a final parameter-bracket width of at most `2⁻⁴⁸` (approximately `3.552713678800501×10⁻¹⁵`), unless an already smaller bracket is reached sooner;
- `Double` arithmetic for the inverse/evaluation and `Float` only at the Android-facing output boundary.

After solving `u`, the result is `B_y(u)`, clamped to `[0,1]`. This is not arbitrary-precision arithmetic. The parameter solve is driven close to the representable `Double` limit; the final `Float` still has normal single-precision rounding.

## 4. Universal zoom interpolation: logarithmic ratio space

Zoom ratios must be finite and strictly positive. Let start ratio `z₀>0`, end ratio `z₁>0`, and easing progress `E(t)∈[0,1]`.

The universal zoom trajectory is linear in log space:

\[
\ln z(t)=\ln z_0+(\ln z_1-\ln z_0)E(t)
\]

Therefore:

\[
\boxed{z(t)=\exp\!\left(\ln z_0+(\ln z_1-\ln z_0)E(t)\right)}
\]

Equivalently:

\[
z(t)=z_0^{1-E(t)}z_1^{E(t)}.
\]

This is multiplicative interpolation. At `E=0.5`, the zoom is the geometric mean `sqrt(z₀z₁)`. Thus `1x→4x` passes through `2x`, while `1x→2x` and `2x→4x` use the same relative multiplicative progression. Zoom-out works with the same expression because `ln(z₁)-ln(z₀)` is negative when `z₁<z₀`.

**Important policy change:** in this family test lane, the old Camera 16 linear-ratio injector is disabled. The shared Universal Cubic engine uses this one logarithmic law for every in-scope Camera 16/17 build. The old Camera 16 `CubicBezier.kt` and `ZoomCurveSampleGenerator` are kept intact as protected legacy source, but they are not selected by the family test router.

## 5. One trajectory, two Android execution paths

### 5.1 Sample-list path

The engine creates sample times from zero at the configured interval, adds the exact final duration even when the interval does not divide the duration, computes `E(t)`, then computes `z(t)` from the logarithmic law. It validates:

- positive finite start/end ratios and distinct endpoints;
- duration in `1..5000 ms`;
- interval in `4..100 ms`;
- at most 1,300 samples;
- exact start and end ratios;
- monotone ratios for zoom-in and zoom-out;
- a zero-delay final sentinel;
- all earlier delays positive and sum exactly to the configured duration.

### 5.2 ValueAnimator fallback

The Samsung fallback animator advances a linear integer zoom-level value. Passing `E(t)` directly to a linear animator would produce a different, linear-ratio trajectory. Instead, after calculating the desired log-space ratio, the adapter converts it into the linear fraction consumed by that animator:

\[
p(t)=\frac{z(t)-z_0}{z_1-z_0}.
\]

Because the animator's linear interpolation is:

\[
z_{anim}(t)=z_0+p(t)(z_1-z_0),
\]

substitution gives:

\[
z_{anim}(t)=z_0+\frac{z(t)-z_0}{z_1-z_0}(z_1-z_0)=z(t).
\]

The fallback therefore follows exactly the same target ratio function, subject to Float/animator quantization. Duration remains Samsung's native duration; the adapter changes only the exact `ZoomView.w` animator's interpolator after the original helper runs and only when object identity and transition gates match.

## 6. Samsung zoom-level quantization

The Camera 17 reference sample contract converts ratio to integer zoom level using the exact operation:

\[
\boxed{L=(ratio\times1000f).toInt()}
\]

The `f` suffix matters: Kotlin performs Float multiplication, then truncates toward zero. Replacing this with `roundToInt()`, `Double` multiplication, or decimal rounding would not preserve the reference conversion at integer boundaries.

To build a sample whose value maps back to an exact integer `L`, the quantizer starts at `L/1000f` and adjusts by one Float ULP with `Math.nextUp` or `Math.nextDown` until `(ratio*1000f).toInt()==L` (bounded to 32 attempts). It then verifies the round trip.

Quantization can collapse adjacent schedule samples onto the same integer zoom level. Those samples are coalesced by adding their delays, preserving elapsed duration. The final target callback is always retained as a distinct terminal sample with delay zero, even if an earlier sample has already reached the same integer level.

Postconditions:

- first and last levels equal the requested endpoints;
- every ratio round-trips to its declared integer level;
- levels are monotone in the requested direction;
- every non-final delay is positive;
- the final delay is exactly zero;
- the sum of all non-final delays equals the original schedule duration.

## 7. Numerical and behavioral invariants

| Invariant | Enforcement |
|---|---|
| Unique time inversion | Analytic monotonicity of `B_x` + bracketed solve |
| No internal easing reversal | Analytic monotonicity of `B_y` |
| Exact normalized endpoints | Explicit endpoint returns and exact first/last ratios |
| Positive zoom domain | `z₀,z₁` finite and greater than zero before logarithms |
| Same math in both adapter paths | Shared `UniversalCubicBezier` and log-space engine; fallback algebraically maps to linear animator fraction |
| Samsung integer semantics | Exact Float multiplication and `toInt()` truncation |
| No duration drift | Duplicate levels merge delays; final delay sentinel zero; total duration checked |
| Failure behavior | Math/quantization/object errors reject the test transition and leave native Samsung path intact |

## 8. Source-level validation

`tools/verify-compatibility-core.sh` compiles the policy, parser, solver, trajectory generator, and quantizer using local Kotlin/JVM stubs. It checks:

- Camera 15 locked, every Camera 16 major/minor family routed to the Universal Cubic testing lane, every Camera 17 minor except 5 routed to the same lane, and Camera 17.5 excluded;
- solver results against an independent 100-step bisection reference;
- monotone zoom-in and zoom-out;
- linear-fraction fallback parity with the log-space sample trajectory;
- exact quantization, endpoints, duplicate-delay coalescing, and total duration.

The harness is a source-level numerical/policy test. It does not execute Samsung Camera DEX, LSPosed hooks, Android's actual ValueAnimator, or physical preview rendering.

## 6. Source decomposition and invariant ownership

The Universal Cubic implementation is intentionally split into small pure components. This is a source-architecture change; the public `UniversalCubicBezier` and `UniversalCubicZoomEngine` façades remain the integration points used by the UI and camera adapters.

| Component | Sole responsibility | Invariant / output |
|---|---|---|
| `CubicBezierPolynomial` | Evaluate the cubic and its derivative in `Double` | Same normalized polynomial is used for inversion and derivative analysis |
| `CubicBezierMonotonicity` | Analytically find the derivative minimum on `[0,1]` | Both the time axis and output axis are validated before a profile is accepted |
| `CubicBezierInverseSolver` | Solve `Bx(u)=x` | Newton candidates stay inside a valid bracket; bisection is the bounded fallback |
| `UniversalCubicBezier` | Public easing façade | Stable UI/runtime contract; `transform`, `validate`, and monotonicity remain centralized |
| `LogZoomTrajectory` | Convert eased progress to positive zoom ratios | Multiplicative path in log space; the animator mapper is precomputed once per transition |
| `ZoomSampleTimeline` | Construct sample timestamps | Starts at zero, ends at exact duration, strictly increasing, bounded by the sample budget |
| `ZoomSampleScheduleValidator` | Validate the completed schedule | Direction, exact endpoints, positive inter-sample delays, duration sum, and terminal zero sentinel |
| `UniversalCubicZoomEngine` | Orchestrate the components | Input validation and stable generation API; no Samsung framework or physical-lens dependency |

The Newton method is safeguarded, not trusted blindly. The current iterate first tightens `[low, high]` using the sign of `Bx(u)-x`. A Newton candidate is accepted only when it is finite, distinct from the current value, and strictly inside the updated bracket. Otherwise the midpoint is used. After at most 12 Newton steps, the deterministic bisection tail runs for at most 48 steps or until the parameter bracket is no wider than `2^-48`. The final `Float` conversion occurs only after `By(u)` has been evaluated in `Double`.

The `LogZoomTrajectory.linearRatioFractionAt` method deliberately calculates the desired ratio and ratio delta in `Double`, then converts the normalized animator fraction to `Float`. This is necessary because the fallback animator interpolates a linear ratio value while the native sample list is generated from the logarithmic trajectory. Both routes therefore encode the same trajectory rather than applying the Bézier curve twice.

The existing legacy `CubicBezier.kt`, `ZoomCurveSampleGenerator`, Camera 16 installation path, Camera 17 adapter, and hook/router entry points remain separate. The decomposition does not change camera selection, lens selection, camera HAL controls, or observer semantics.
