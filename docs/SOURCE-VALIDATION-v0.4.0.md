# Source validation: v0.4.0-demo1

## Static implementation checks

- Version: `0.4.0-demo1`, versionCode `15`.
- Scope remains `com.sec.android.app.camera` only.
- Existing 79 `HookTargets` declarations are retained.
- Existing observer suite is retained; `ZoomCurveTrace` now distinguishes native curve from effective curve.
- Active replacement is confined to the existing `view.curve.data.list` interceptor.
- Original `ZoomCurveData.getZoomCurveDataList(int,int)` always executes first.
- Custom list construction uses `C2.w(float,int)` and public fields `a:F`, `b:I` from the inspected Camera 16.0.00.74 DEX.
- Eligibility is gated by a synchronous transition context, known category, smooth support, loaded remote config, and explicit `customEngineEnabled=true`.
- Config default is OFF; native list is returned on every skip/failure path.
- Independent zoom-in/out duration, curve and control points are persisted in schema 4; sample interval is persisted separately.
- v0.3.11 raw logs are preserved under `research/logs/v0.3.11/`.

## Local tests performed

Pure Kotlin/JVM test harness with minimal stubs for Android `org.json` and the exact test-only `C2.w` class:

- AppConfig schema/migration: 4 tests passed.
- Custom injector: 11 tests passed.
- Transition context: 3 tests passed.
- Eligibility gates: 7 tests passed.
- ZoomCurveTrace: 9 tests passed.
- CubicBezier: 5 tests passed.
- ZoomCurveSampleGenerator: 7 tests passed.

**Total: 46/46 PASS.** These tests compile and exercise pure Kotlin logic, config schema behavior through a focused JSONObject test stub, reflection against a test fixture with the same class/constructor/field shape, transition context handling, and observer trace accounting. They do not constitute a full Android Gradle build or a device runtime test.

## Build limitations in the authoring environment

- JDK 21 is available.
- Android SDK Platform 37.1 is not installed in the authoring environment.
- Gradle wrapper JAR is not present in the source archive; the build scripts bootstrap it and verify the official checksum on the user's build machine.
- Network access to download Gradle/Android dependencies is unavailable in the authoring environment.

Therefore **full `:app:testDebugUnitTest` and `:app:assembleDebug` have not been run here**, and no APK is claimed as built. The user must build on a machine with JDK 17+, Android SDK Platform 37.1, and network access for dependency resolution.

## Not yet verified

- Kotlin/Compose compilation against the complete Android SDK and libxposed API 102 artifacts.
- LSPosed runtime hook registration on the user's ROM port.
- `CUSTOM_ZOOM APPLIED` event on-device.
- Real preview/recording visual smoothness, physical-camera behavior, and still-capture behavior with the custom engine enabled.

These are the purpose of the v0.4.0-demo1 field test. Do not treat source-level tests as device validation.
