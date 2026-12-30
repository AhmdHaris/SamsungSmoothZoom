# Samsung Smooth Zoom · Architecture & Compatibility Implementation

Build identity: `0.5.0-compat.1` / `versionCode 20`  
Source baseline: `SamsungSmoothZoom-LensSwitch-Animation-Experiment-0.1.1-FULL-SOURCE.zip`  
User-confirmed local build from this baseline: 24 December 2026, 20:14 WIB  
Application ID / namespace: `dev.haris.smoothzoom`  
LSPosed scope: `com.sec.android.app.camera`

## 1. Compatibility policy

| Camera build | Decision | Permitted runtime work |
|---|---|---|
| Every `15.x` | `CAMERA15_LOCKED` | No camera-feature hook, no Samsung-internal observer, no generic camera telemetry observer, no cubic injection, and no remote config. |
| Exact `16.0.00.74` | `CUBIC_SUPPORTED` | Existing Camera 16 legacy installer and existing remote configuration path. |
| Exact `17.0.00.43` | `CUBIC_SUPPORTED` | Existing Camera 17 cubic adapter, six zoom observers, sixteen transition observers, and the pre-existing 0.1.1 read-only lens-selection observer. |
| Other `16.x`, `17.x`, `18+` | `OBSERVER_ONLY` | Two generic public Camera2 metadata observers and one runtime-discovered Choreographer observer only. |
| Older than 15, malformed, unreadable, or wrong package | `UNSUPPORTED` | No camera-feature hook or observer. |

`CameraCompatibilityPolicy` first requires the exact package `com.sec.android.app.camera`. It then gives every parsed `15.x` version an affirmative lock decision. Only exact `CameraVersionProfile` entries select the Samsung-specific adapters. A major-version family match is never enough to install an obfuscated Samsung hook.

### Camera 15 bootstrap boundary

There is one necessary version-discovery mechanism before the router can make a version decision. `SmoothZoomEntry.onPackageLoaded()` installs the pre-existing generic `ContextWrapper.attachBaseContext` bootstrap interceptor through `CameraProcessHeartbeat.installContextCapture()`. It must obtain the target `Application` context so `PackageManager` can read the installed Camera version. The interceptor:

1. calls `chain.proceed()` first;
2. captures the base `Context` only when the receiver is the Camera `Application`;
3. forwards that context to `CameraVersionRouter`;
4. does not inspect/modify zoom values, camera frames, Camera2 requests, sensors, lenses, or Samsung internal classes.

After a `15.x` build is identified, the router installs no camera-feature hooks, no generic or Samsung observers, no remote configuration, no custom engine, and no heartbeat. This bootstrap is not a Camera 15 feature hook; it is the version-identification prerequisite. The UI and logs describe this distinction rather than falsely claiming that no interceptor exists at all.

## 2. Exact adapter isolation and baseline protection

The following source files are byte-identical to the confirmed 0.1.1 full-source input archive:

- `HookTargets.kt`
- `CameraHookInstaller.kt`
- `CustomZoomEligibility.kt`
- `CustomZoomEngineContext.kt`
- `CustomZoomCurveInjector.kt`
- `ZoomCurveSampleGenerator.kt`
- `CubicBezier.kt`
- `Camera17CubicCurveHook.kt`
- `UniversalCubicZoomEngine.kt`
- `Camera17ZoomLevelSchedule.kt`
- `TemporaryLinkedHashMapOverride.kt`
- `LensSwitchTracker.kt`
- `LensHandoffPlanner.kt`
- `LensFrameAnalyzer.kt`

The `installCamera16()` and `installCamera17()` function bodies in `CameraVersionRouter.kt` are also byte-identical to the input source. Changes are around dispatch policy and an additional observer-only branch; they do not rewrite either adapter body.

No physical camera ID is selected or forced. No Camera2 request/crop, HAL policy, AF/AE, OIS, or EIS behavior is modified by the compatibility layer.

## 3. Runtime routing

### Exact Camera 16

`16.0.00.74` uses the pre-existing `CameraHookInstaller` with 79 original hook targets and its legacy cubic engine. Its zoom-ratio trajectory remains linear:

\[
z_{16}(t)=z_0+(z_1-z_0)E(t)
\]

The original `CubicBezier.kt` and `ZoomCurveSampleGenerator.kt` remain the Camera 16 mathematical dependency. No call site is redirected to the Camera 17 solver.

### Exact Camera 17

`17.0.00.43` uses its own `Camera17CubicCurveHook`, six zoom observers, sixteen transition/metadata observers, and the 0.1.1 lens-selection observer. Camera 17 uses log-ratio interpolation:

\[
z_{17}(t)=\exp\left(\ln z_0+(\ln z_1-\ln z_0)E(t)\right)
\]

For `1x → 4x` at `E=0.5`, Camera 16 yields `2.5x`; Camera 17 yields `2x`, the geometric mean. These are deliberately different trajectory laws, not an inconsistency to normalize away.

Camera 17 exact-key injection retains the temporary `LinkedHashMap` override and compare-and-restore behavior. The fallback path only changes the verified `ZoomView.w` interpolator and does not replace Samsung's native duration. The existing production adapter remains exact-build-only.

### Unverified Camera 16+

This route calls only:

- `Camera2MetadataObserver.install()` for two already-used public `CameraManager` methods;
- `ChoreographerObserver.install()` for the runtime-discovered platform `doFrame` method.

It does not call `RemoteZoomConfigReader.install()`, `Camera17LensSelectionObserver`, `CameraHookInstaller`, `Camera17CubicCurveHook`, or any Samsung obfuscated target. It sends an `OBSERVER_ONLY` heartbeat with `configBridgeReady=false`. The mode may be connected, but `CameraProcessStatusSnapshot.isHealthy()` never promotes it to a healthy cubic engine.

The generic observers use low priority and `PROTECTIVE` exception mode and call `chain.proceed()` while preserving original arguments and results. Choreographer telemetry measures UI callback cadence only, not camera-buffer presentation.

## 4. Package identity evidence

`CameraPackageFingerprintReader` asynchronously collects:

- package name;
- `versionName` and `longVersionCode`;
- APK signer certificate SHA-256 digest(s);
- deterministic SHA-256 over sorted `classes*.dex` entries from base and split APK archives.

This is diagnostic evidence only. This source tree does not include independently authenticated expected signer/DEX digest pins for Camera 16.0.00.74 or Camera 17.0.00.43. Therefore the build does **not** claim cryptographic fingerprint pinning. A future adapter must not be enabled based solely on a family prefix; a trusted digest must first be derived from a known-good APK and committed alongside DEX structure and method/field contract tests.

The current exact-build adapter registry still keys on exact `versionName` strings, while each hook target uses its existing runtime structural checks. An absent or failed target is skipped/fails open under the existing adapter implementation.

## 5. LSPosed verbose forensic reader

The Data page contains two independent log sources:

- `APP EVENT LOG`: the existing app-owned event store; Clear applies only here.
- `LSPOSED VERBOSE · CAMERA FILTERED`: a new read-only manual reader for the latest `/data/adb/lspd/log/verbose_*.log` snapshot.

The verbose snapshot is system-wide, not module-only. The filter includes a record only when supported by one of:

1. exact installed Camera package UID;
2. a live ActivityManager PID-to-process mapping for `com.sec.android.app.camera` (including package subprocesses); or
3. the exact LSPosed client envelope `(com.sec.android.app.camera)[...]` or an explicit `client package=...` / `packageName=...` field.

A generic `CameraService`/`CameraProvider` tag, or arbitrary prose that merely contains the package name, is not sufficient. The parser tracks process starts/stops to avoid matching a reused PID after the Camera process dies.

The root command is fixed and read-only. It reads a bounded tail (default 1 MiB, hard cap 4 MiB), has a 12-second timeout, and never clears, deletes, truncates, or rewrites LSPosed data. Parsing/output is bounded by record count, rendered characters, line length, and continuation count. The UI shows the latest 160 rendered lines; export writes the filtered reader result. No LSPosed clear/delete action exists.

The parser has also been exercised against the actual user-provided LSPosed verbose snapshot `verbose_2026-12-24T134759.602593.log`, not only a synthetic logcat fixture.

## 6. Numerical method and invariants

### Bézier inversion

For control points `P0=(0,0)`, `P1=(x1,y1)`, `P2=(x2,y2)`, `P3=(1,1)`, the parametric cubic is:

\[
B_x(u)=3(1-u)^2ux_1+3(1-u)u^2x_2+u^3
\]

\[
B_y(u)=3(1-u)^2uy_1+3(1-u)u^2y_2+u^3
\]

The user supplies elapsed-time progress `x`; the implementation must solve `B_x(u)=x`, then compute `E(x)=B_y(u)`. Evaluating `B_y(x)` directly would be wrong for a nonlinear time curve.

The existing `UniversalCubicBezier` uses up to 8 safeguarded Newton steps, followed by 32 bisection steps. Each Newton candidate must remain inside the maintained `[low, high]` root bracket; otherwise the next estimate is the bracket midpoint. `X_EPSILON=1e-9` and `DERIVATIVE_EPSILON=1e-10` are solver constants in source.

### Analytic monotonicity

For a coordinate with control values `p1`, `p2`:

\[
\frac{B'(u)}{3}=Au^2+Bu+C
\]

\[
A=3p_1-3p_2+1,\quad B=2p_2-4p_1,\quad C=p_1
\]

The minimum on `[0,1]` is evaluated at the endpoints and, when `A>0`, at the interior vertex `u*=-B/(2A)` if it lies in the interval. `x(u)` must be monotone for a unique time inverse. `y(u)` must be monotone so the easing progress itself cannot reverse zoom direction.

### Camera 17 integer quantization

The inspected runner consumes integer levels using `(ratio * 1000f).toInt()`, which is Float multiplication followed by truncation toward zero. `Camera17ZoomLevelSchedule.representLevel()` adjusts the Float with `Math.nextUp`/`Math.nextDown` until the exact conversion returns the requested integer level. Repeated adjacent integer levels are coalesced by adding their delays. The final endpoint is preserved as a separate zero-delay sentinel.

Required schedule invariants:

- exact first and last levels;
- monotone integer levels in the requested direction;
- every sample ratio maps back to its declared integer level using Samsung's conversion;
- every non-final delay is positive;
- final delay is exactly zero;
- sum of all non-final delays equals the requested duration.

### Independent test reference

The new pure-Kotlin harness compares the production inverse solver against a separately implemented 100-iteration bracketed bisection reference across four profiles and 10,001 time values each (40,004 comparisons). The release does not change the production solver.

## 7. Transition forensics and the primary regression

The required device scenario remains:

`Maximum zoom → automatic physical-camera transition → zoom out → 0.5x`

Correlate separately:

- runner generation and sample/event IDs;
- Camera17 native runner consumption;
- Maker apply/setting callbacks;
- Camera2 active physical ID when the characteristic is supported and present;
- frame number continuity;
- sensor timestamp only within a compatible `SENSOR_INFO_TIMESTAMP_SOURCE` clock domain;
- preview surface/texture callbacks;
- Choreographer callback cadence.

Do not treat `CameraId`, Core2 running physical ID, and sub-physical ID as interchangeable. Absence of `LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID` does not prove that no lens switch occurred. Choreographer gaps do not prove dropped preview buffers.

A new correlator unit test synthesizes max zoom, a lens-handoff-associated marker, and a subsequent 0.5x marker. It verifies that earlier pending transition windows are superseded and only the newest marker receives the post-frame. It is specifically a state-correlation regression, not proof of a real physical lens transition or a device-level stutter fix.

The baseline 0.1.1 `Camera17LensSelectionObserver` observes `d8.a.a()` branch 6 and uses a ThreadLocal marker around the current call. Its cross-thread callback-to-`ZoomView.H2` correlation is not proven. The experimental setting remains OFF by default. Lens Core classes remain in the project but are not wired into runtime.

## 8. Validation boundary

Source and pure-core checks are reported separately from device behavior:

- baseline protected-file hash comparisons;
- exact `installCamera16()` / `installCamera17()` body comparisons;
- compatibility policy cases;
- LSPosed parser synthetic cases and actual uploaded log format;
- solver independent-reference parity;
- Camera 16 vs Camera 17 trajectory midpoint and endpoint invariants;
- Camera17 quantization/truncation/duration/sentinel invariants;
- correlator supersession unit regression.

No full Android Gradle build, Vite production bundle, APK signature verification, real root reader permission test, or physical Camera device regression is claimed from the container unless a corresponding successful result is recorded. A source unit test is not runtime hook proof; a registered hook is not proof a Cubic sample was consumed.

## 9. Reproducibility limitation

The confirmed 0.1.1 source archive lacks `web-ui/src/components/liquid-glass/` and a generated `package-lock.json`. The existing Android Gradle task installs pinned npm packages and retrieves absent official Liquid Glass component source with `shadcn@4.24.1` from the configured registry. This preserves the established UI/build logic, but that external registry source is not an immutable snapshot in this archive. For byte-identical visual rebuilding, retain the exact component folder from the user's known-good local project and its hashes. Do not replace it with a guessed component version.
