# Samsung Smooth Zoom · Card Container & Delete Alerts 0.5.6

Full Android Studio source project. This revision replaces the cluttered Curve editor and experimental optical slider with an iOS-inspired grouped catalog, restores the original Mochi slider, removes decorative/wallpaper backgrounds, and decomposes the Universal Cubic mathematics into independently testable components.

## Identity

- Version: `0.5.6-material-container-delete-alert` (`versionCode=29`).
- Package / namespace: `dev.haris.smoothzoom`.
- LSPosed target package: `com.sec.android.app.camera`.
- Renderer: Native Jetpack Compose + Mochi `0.8.5`.
- Previous source: Samsung Smooth Zoom v0.5.5 FULL SOURCE. The release history descends from the v0.5.3 Native Compose handoff and the v0.5.2 curve-catalog baseline; earlier rollback archives remain separate.
- APK is not included. Build locally using Android Studio or the supplied scripts.

## UI redesign

- Fixed iOS-inspired Light/Dark semantic palette. No wallpaper image, wallpaper color extraction, or Monet theme input is used.
- Solid grouped content surfaces and inset-grouped list/catalog rows. Glass is reserved for floating navigation and modal chrome, not used as a decorative page background.
- Curve page opens with three concise profiles: Zoom In, Zoom Out, and Lens Transition. Each row shows a small curve signature, selected curve, and duration.
- Profile detail keeps Test/Stop beside the Bézier graph; the marker uses the same mathematical evaluator as the curve preview.
- Light/Dark changes use Mochi 0.8.5 circular reveal from the root center with one shared transition state, keeping the header, content palette, and tab bar synchronized.
- The app header is fixed over each scrolling tab. Mochi `GradientBlur` now sits behind that header from the status-bar/header boundary; the same scroll-progress lambda drives both blur and header tint.
- Root tabs use `MochiTabScaffold`, preserving each tab's page state and using Mochi's spring-driven tab transition. Android Back returns to the previously selected tab; Back from a curve profile closes that detail first.
- Zoom In, Zoom Out and Lens Transition profile cards open their detail page with Mochi `MaterialContainerTransform`; a registered source-card key drives the forward morph and reverse return. `MochiNavHost` owns Android Back and predictive Back, while `MochiBackButton` remains the detail-page control.
- Renderer policy is fixed to `MochiGraphicsLevel.Extra`, Mochi 0.8.5's highest public graphics level. `forceGlsl=false` keeps the Android 13+ AGSL path as default; `glslEnabled=true` retains the GLES fallback, and `legacyFullLiquidGlass=true` enables legacy GLES refraction on supported older Android versions. `pureBlackDark=true` enables the pure-black iOS canvas in dark appearance.
- App Event Log shows a four-row scroll viewport while retaining full stored/exported logs.
- Saved-profile deletion now uses a native Mochi iOS destructive alert; it deletes only the stored snapshot and leaves the active configuration unchanged.
- The Zoom → Restore `Reset Profile` action uses a native Mochi destructive alert; it resets tuning defaults while preserving appearance and separately saved named profiles.
- P1/P2 are dragged directly on the graph. Invalid/non-monotone edits are rejected before persistence.
- The custom `SszLiquidGlassSlider` and its pointer-mapping math are removed. Duration and sample-interval controls use the original library-native `MochiSlider` implementation, restored from `0.5.1-mochi.1`.
- No graphics-quality control is exposed; the app fixes Mochi at `Extra`.
- All text-action buttons now use Mochi `Text` inside `MochiButton`, so foreground color follows the active iOS Light/Dark control palette rather than Foundation `BasicText` default black.
- Curve presets and appearance mode use native `MochiRadioButton` indicators with radio semantics; Lens Transition uses native `MochiSwitch` inside a grouped list row.
- Changing the sample interval opens a Mochi iOS alert. The user can apply the chosen interval or restore the documented default of 16 ms; Back/cancel discards the draft value.

## Camera compatibility policy

| Samsung Camera version family | Policy |
|---|---|
| Every `15.x` | `CAMERA15_LOCKED`; no feature hooks / observer bundle / Cubic after version identification. |
| Every `16.x` | Universal Cubic + Full Observer testing lane; Camera 16 legacy curve injector is disabled in this lane. |
| Every `17.x` except `17.5.x` | Universal Cubic + Full Observer testing lane. |
| Every `17.5.x` | Generic read-only observer only; Cubic and Samsung-obfuscated candidate hooks excluded. |
| `18.x` and newer unverified families | Generic read-only observer only. |
| Unsupported, malformed, unreadable, or wrong package | Fail closed. |

`TESTING` means an adapter is attempted behind runtime guards. It does not mean every obfuscated target resolves or that every device is compatible. Runtime logs must establish resolved/missing/signature-mismatch/failed outcomes. Samsung's native zoom and physical lens-selection policy remain in control. No HAL, AF, AE, OIS, EIS, or forced Camera ID logic is introduced by this UI/math revision.

## Cubic architecture

- `CubicBezierPolynomial`: normalized cubic and derivative in `Double`.
- `CubicBezierMonotonicity`: analytic derivative minimum for X and Y domains.
- `CubicBezierInverseSolver`: safeguarded Newton iteration plus bounded bisection.
- `UniversalCubicBezier`: stable public curve façade used by UI and runtime.
- `LogZoomTrajectory`: positive multiplicative zoom path in logarithmic ratio space; also precomputes the ValueAnimator fallback mapping.
- `ZoomSampleTimeline`: deterministic bounded timestamps.
- `ZoomSampleScheduleValidator`: endpoint, direction, interval, duration and terminal-sentinel invariants.
- `UniversalCubicZoomEngine`: orchestration façade; independent of Android Camera classes and physical lens IDs.

Detailed equations and numerical bounds are in `docs/UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md`.

## Build requirements

- JDK 17+.
- Android SDK Platform 37 Extension 1 and compatible Build Tools.
- Android Gradle Plugin `9.4.1`, Gradle Wrapper `9.8.1`.
- Kotlin/Compose compiler plugin `2.5.0`.
- Internet access for first AndroidX/Mochi dependency resolution.
- Node.js/npm is not required.

### Windows

1. Extract the ZIP.
2. If `gradle/wrapper/gradle-wrapper.jar` is absent, run `powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\gradle-bootstrap.ps1` once.
3. Open the folder containing `settings.gradle.kts` in Android Studio.
4. Set Gradle JDK to 17+, install Android SDK Platform 37 Extension 1, then Gradle Sync.
5. Run `:app:testDebugUnitTest` and `:app:assembleDebug`, or `BUILD-WINDOWS.bat`.

### macOS / Linux

Run `./tools/gradle-bootstrap.sh` once if the wrapper JAR is absent, then `./build.sh`.

Expected APK names are generated under `dist/` using the `0.5.6-material-container-delete-alert` version. Release APK signing requires local `signing.properties` and the user's own keystore. Never share signing secrets or keystore files.

## Validation completed for this source package

- Native UI structural verifier: **PASS** for MaterialContainerTransform card routing, native destructive alerts, iOS controls, sample interval confirmation, dark pure-black palette and renderer defaults.
- Camera family/testing structural verifier: **PASS**.
- Protected baseline verifier: **PASS** (11 protected source hashes, two CameraVersionRouter installer bodies and the Camera 17 runtime-contract body).
- Direct v0.5.5-to-v0.5.6 byte comparison: **46/46 Kotlin files under `hook/`, `engine/`, and `lens/` PASS unchanged**.
- Pure Kotlin compatibility/math harness: **PASS** — 40,004 independent Bézier comparisons, 30,015 sample-list / ValueAnimator parity comparisons, plus policy/parser/trajectory/fallback/schedule/quantization checks.
- Mochi APIs were checked against the exact upstream `v0.8.5` tag. These checks are source-level and do not replace a semantic Compose compile.
- Android Gradle/Compose compilation, APK assembly, GPU rendering and physical-device testing were **not run**. The Wrapper JAR is absent in this package environment, so no APK is included.

## Key docs

- `docs/V0.5.6-CARD-CONTAINER-DELETE-ALERT.md`
- `docs/PROTECTED-CAMERA-SOURCE-DIFF-v0.5.6.txt`

- `docs/CURVE-CATALOG-AND-BEZIER-MATH.md`
- `docs/UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md`
- `docs/CAMERA_16_17_UNIVERSAL_CUBIC_TESTING.md`
- `docs/BUILD-AND-TEST.md`
- `docs/RELEASE-SIGNING.md`
