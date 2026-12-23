# V5 Validation Report

## Result summary

| Validation | Result | Scope |
|---|---:|---|
| Camera17 hook Kotlin compile-smoke | PASS | New engine, quantizer, range parser, map override, hook; Android/libxposed stubs |
| Focused mathematical/helper tests | 26/26 PASS | Bézier, log-space engine, integer schedule, range key, map restore |
| Camera17 DEX contract assertions | 14/14 PASS | Decompiled Camera17 `17.0.00.43` smali |
| Camera16 protected file hashes | 7/7 PASS | Compared directly to FIX1 archive |
| V4→V5 patch reconstruction | PASS | Patch applies to pristine V4 and reproduces all 157 V5 files byte-for-byte |
| Android Gradle/APK build | NOT RUN | Wrapper JAR absent; system Gradle unavailable |
| Vite production build | NOT RUN | Dependencies not installed |
| Physical device runtime | NOT RUN | No Camera17 runtime verification in this work session |

## 26 focused test scenarios

- `Camera17ZoomLevelScheduleTest`: 5
- `UniversalCubicZoomEngineTest`: 8
- `TemporaryLinkedHashMapOverrideTest`: 3
- `Camera17RangeKeyTest`: 5
- `CubicBezierTest`: 5

The tests were executed through a small JVM runner using a local JUnit-compatible assertion shim. They are not a substitute for the Android Gradle unit-test task.

## DEX contract assertions

1. H2 eligibility uses its zoom category.
2. H2 selects the first covering range profile before calling the profile consumer.
3. Exact-key `getOrDefault` follows range expansion.
4. H2 creates and posts `v9.m` using the selected `ArrayList` after lookup.
5. H2 configures the ValueAnimator fallback before starting it.
6. `w9.c.a` reads the selected range profile.
7. `w9.c.a` expands profile data into the sample list.
8. `w9.a` parses numeric directional bounds.
9. `w9.a` implements directional bound predicates.
10. `w9.b` forwards selected key and transition levels to `w9.c.a`.
11. `v9.m` consumes the exact `ArrayList` reference stored by H2.
12. `v9.m` converts ratio by multiplying by 1000 and float-to-int truncation.
13. `v9.m` sends the integer to the `ZOOM_VALUE` dispatch path.
14. `v9.m` schedules subsequent samples using sample delays.

Run the static check with:

```bash
python3 tools/verify_camera17_v5_dex_contract.py /path/to/SamsungCamera_src
```

The script expects the original Apktool-decompiled directory structure, including `smali_classes2` and `smali_classes4`.

## Camera16 preservation

The following seven files were hashed against `SamsungSmoothZoom-v0.4.1-Camera17-Capability-Integrated-FIX1-Source.zip` and match byte-for-byte:

- `CameraHookInstaller.kt`
- `HookTargets.kt`
- `CustomZoomCurveInjector.kt`
- `ZoomCurveTrace.kt`
- `CameraZoomPayloadTrace.kt`
- `RemoteZoomConfigReader.kt`
- `CameraProcessHeartbeat.kt`

The Camera16 branch remains separate in `CameraVersionRouter`. The Camera17-only `Camera17CubicCurveHook`, quantizer, range parser, and temporary map override do not replace or mutate Camera16 hooks.

## UI preservation

Compared with the V4 source tree, `web-ui/src/App.tsx` contains only Camera17 status/explanation text updates. No Liquid Glass component, shader/WebGL2 source, CSS, or other visual implementation file changed.

## Build environment limitation

`gradle/wrapper/gradle-wrapper.properties` is present, but `gradle/wrapper/gradle-wrapper.jar` is absent. No system `gradle` executable is installed. As a result, the Android app and packaged APK were not built. The compile-smoke validates Kotlin syntax/type relationships against local Android/libxposed stubs only. It reports one unchecked-cast warning for the `v9.m` runner list field; the runtime contract separately verifies that field is an `ArrayList`. Other compile warnings are unused parameters in the local stubs.
