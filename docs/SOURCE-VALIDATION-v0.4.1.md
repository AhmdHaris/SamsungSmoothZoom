# v0.4.1 source validation report

## Result summary

| Check | Result | Boundary |
|---|---:|---|
| Source verifier | 58 / 58 PASS | Static checks over source and packaging rules |
| Selected JVM smoke tests | 19 / 19 PASS | Actual `AppConfig.kt` and `CameraProcessStatus.kt` compiled with minimal Android/JSON/JUnit stubs |
| Shell script syntax | PASS | `build.sh` and Gradle bootstrap shell script |
| Python verifier syntax | PASS | `verify-v0.4.1-source.py` |
| Android manifest XML | PASS | Parsed as XML by the source verifier |
| v0.4.0 core preservation | 8 / 8 unchanged | SHA-256 equality for the core curve, eligibility, context, hook target and trace files |
| Full Gradle Android build | NOT RUN | Android SDK Platform 37.1 and Android build dependency cache are unavailable in the authoring environment |
| APK output | NOT PRODUCED | No full Gradle build was run; no release keystore was supplied |
| Target-device runtime test | PENDING | Heartbeat, theme rendering and v0.4.0 camera regression require an actual Android device |

## Static source checks

`tools/verify-v0.4.1-source.py` reports **58/58 passed**. The checks cover:

- Version `0.4.1`, versionCode `16`, package ID and Camera-only LSPosed scope.
- Retention of all 79 original hook target declarations.
- The existing native curve replacement boundary and opt-in default.
- Byte-identical preservation of eight core files from v0.4.0:
  - `CustomZoomCurveInjector.kt`
  - `ZoomCurveSampleGenerator.kt`
  - `CustomZoomEligibility.kt`
  - `CustomZoomEngineContext.kt`
  - `CubicBezier.kt`
  - `HookTargets.kt`
  - `ZoomCurveTrace.kt`
  - `CameraZoomPayloadTrace.kt`
- Camera-process heartbeat wiring, sender identity validation, API gating, monotonic stale-state expiry and health-state gating.
- Propagation of Camera2 metadata and Choreographer observer registration failures into the live status model.
- Light/dark curve styling, confirmed tuning reset and profile/appearance preservation.
- Exact Telegram/GitHub project URLs.
- Release signing, secret exclusion and unsigned Release packaging guards.
- Retention of the four raw v0.3.11 observer logs.

## Portable JVM smoke tests

The following real project source files were compiled and exercised:

- `AppConfig.kt`
- `CameraProcessStatus.kt`
- `AppConfigTest.kt`
- `CameraProcessStatusSnapshotTest.kt`

The status model tests also verify that a fresh heartbeat with a missing config bridge or failed observer setup is not marked healthy.

A small local harness supplied minimal stand-ins for Android `Context`/`SharedPreferences`, `Build`, `org.json.JSONObject` and JUnit assertions. **19/19 selected tests passed.** This validates the pure configuration/status logic exercised by those tests, but it is not an Android Gradle/JUnit run and does not test BroadcastReceiver behavior on a device.

## Why APKs are not included

The authoring environment has JDK 21 and Kotlin compiler tooling, but it does not have Android SDK Platform 37.1, a cached Gradle distribution, or the Android/Compose dependency cache. The Gradle distribution bootstrap also could not resolve its download host in this environment. Therefore a complete `assembleDebug` / `assembleRelease` task could not be run here.

A signed user Release APK additionally requires the owner's private release keystore and `signing.properties`. Neither is included in this source archive. This is intentional: signing secrets must not be shipped in source ZIPs or committed to a public repository.

Use `BUILD-WINDOWS.bat` or `./build.sh` on a configured development PC. Both scripts run the unit-test task and create the Debug APK. A signed Release APK is created only after `signing.properties` points to a valid private keystore. The scripts delete previous same-version output files first and never copy an unsigned Release artifact under the user-facing Release filename.

## Runtime checks still required

1. Verify Android 14+ camera heartbeat is accepted only from `com.sec.android.app.camera` with the matching UID.
2. Verify status becomes green only after fresh heartbeat and complete hook installation, and returns to disconnected after the heartbeat becomes stale.
3. Verify status monitoring reports unsupported below Android 14 while existing camera hooks still load.
4. Verify both Light themes and both Dark themes, including graph, handles and moving preview marker.
5. Verify Reset confirmation/cancel/restore behavior and saved profile preservation.
6. Repeat the v0.4.0 camera regression plan on `SM-G780G/r8q`, One UI port and Samsung Camera `16.0.00.74`.

No claim of successful Android APK compilation, successful broadcast reception, or target-device runtime validation is made by this report.
