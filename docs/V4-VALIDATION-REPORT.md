# V4 Validation Report

## Camera 17.0.00.43 DEX contract verification

The supplied `SamsungCamera_src.zip` was extracted and checked against the exact Camera 17 code paths used by the adapter. All 15 contract checks passed:

1. `ZoomView.H2(int,int):void` exists.
2. `ZoomView.x2():boolean` exists.
3. `ZoomView.f` is the zoom-category enum.
4. `ZoomView.k` is `w9.c`.
5. `w9.b` delegates range selection to `w9.c.a(ArrayList,String,int,int)`.
6. The zoom runner consumes `l8.w.a` and `l8.w.b`.
7. `l8.w` has public float `a`, public int `b`, and public `(float,int)` constructor.
8. `w9.c.a(ArrayList,String,int,int):void` exists and the H2 lookup key is the exact integer `from_to` zoom-level pair, not a camera or sensor ID.
9. `da.a.g(float,float,float,float,ValueAnimator):void` exists.
10. `da.a.g` creates `PathInterpolator` and assigns it to the supplied animator.
11. `u8.e.z()` checks `AvailableFeature.SMOOTH_ZOOM`.
12. H2 invokes `u8.e.z()` after building the candidate sample list to decide whether the native smooth-zoom path is available.
13. H2 stores its zoom animator in `ZoomView.w` before invoking `da.a.g`.
14. `ZoomView.w` is a `ValueAnimator` field.
15. The separate `M2()` UI animation uses `ZoomView.F`, allowing the fallback hook to reject unrelated animators by object identity.

## Universal mathematics and adapter checks

- `UniversalCubicZoomEngine`: all 5 unit tests passed, covering endpoints, duration-sum, monotonic zoom-in/out, logarithmic midpoint, fallback ValueAnimator fraction, and invalid Bézier rejection.
- Example: 1x to 4x with linear Bézier progress produces 2x at temporal midpoint; the fallback ValueAnimator fraction is 1/3 so its linear integer evaluator also lands at 2x.
- `Camera17ZoomTransitionCorrelator`: all 11 unit tests passed, including marker supersession, frame single-consumption, pre/post callback ordering, metadata plateau handling, and frame-gap resets.
- Camera17 hook source: Kotlin compile smoke passed against local minimal Xposed/Android API stubs. The adapter registers three targets; with six zoom observers and sixteen transition/metadata observers, the Camera17 branch expects 25 hooks total. This is a syntax/type smoke check, not a full Android/LSPosed build.
- `AppConfig` schema 5: all 11 unit tests passed. Camera17's independent switch/profiles serialize separately; schema-4 imports keep Camera17 disabled even when the Camera16 engine flag is true.
- Web UI TypeScript parse check reported no syntax diagnostics. Full type-check/build could not run because `node_modules` and React/Vite type packages are absent in this environment.

## Configuration isolation

AppConfig schema 5 adds a dedicated `camera17` object with its own disabled-by-default switch, zoom-in profile, zoom-out profile and sample interval. Camera16's `customEngineEnabled`, zoom profiles and sample interval remain separate. The Liquid Glass editor reads/writes this separate object for Camera17; the existing visual components, WebGL2 rendering, bottom tabs and progressive blur files are unchanged. Only `web-ui/src/App.tsx` was changed for runtime-aware controls and labels.

## Camera 16 and baseline preservation audit

Seven protected files were SHA-256 identical across V3, V4, and the FIX1 baseline:

- `CameraHookInstaller.kt`
- `HookTargets.kt`
- `CustomZoomCurveInjector.kt`
- `ZoomCurveTrace.kt`
- `CameraZoomPayloadTrace.kt`
- `RemoteZoomConfigReader.kt`
- `CameraProcessHeartbeat.kt`

The executable statements, hook calls, arguments, and failure behavior in `installCamera16()` are unchanged from V3; only its explanatory comment was clarified because the remote config transport is now shared. The existing Camera16 engine remains selected only by the Camera16 version profile. Camera17 receives its own adapter, settings object, and runtime mode.

## Not performed

- No complete Gradle build: this source tree does not contain `gradle-wrapper.jar`, and no system Gradle executable is available in the build environment.
- No full Vite build: React/Vite dependencies are not installed in this environment.
- No APK packaging/signing.
- No live device test on the S20 FE or another Samsung model.
- No proof yet that other devices expose the same internal Camera 17.0.00.43 implementation, or that every model enters either the sample-list path or the H2 ValueAnimator fallback.

Therefore V4 is a source-level implementation with static DEX verification and focused smoke tests. It is not yet a device-validated release.
