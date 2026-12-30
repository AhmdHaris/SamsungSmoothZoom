# Validation Report · Samsung Smooth Zoom 0.5.2-curve-catalog

## Scope

- Replaced the Curve page with an iOS-inspired profile catalog and separate profile detail screens.
- Removed the custom `SszLiquidGlassSlider` and `SszSliderMath`; restored the original `MochiSlider` from the `0.5.1-mochi.1` source baseline.
- Replaced decorative gradient/radial page backgrounds with a fixed semantic Light/Dark palette and solid grouped surfaces.
- Kept Mochi `0.8.5`, iOS look, `High` graphics policy, and floating glass navigation/modal treatment.
- Decomposed the Universal Cubic math into polynomial evaluation, monotonicity validation, inverse solver, log-ratio trajectory, timeline, and schedule validator modules.
- Updated app/module metadata to `0.5.2-curve-catalog`, versionCode `25`.

## Checks run

| Check | Result |
|---|---|
| `tools/verify-mochi-native-ui.py` | PASS |
| `tools/verify-family-testing-source.py` | PASS |
| `tools/verify-protected-baseline.py` | PASS |
| `tools/verify-compatibility-core.sh` | PASS |
| Independent Bézier reference comparison | 40,004 PASS |
| Sample-list / ValueAnimator fallback parity | 30,015 PASS |
| Camera version family routing / quantization / schedule | PASS |
| Protected Camera hook, lens, injector, router function bodies | PASS |

The math smoke harness compiles and executes the pure Kotlin compatibility/trajectory code using `kotlinc`. It is not an Android app build.

## Not run

- Full Gradle Sync or Kotlin/Compose Android compilation.
- `:app:testDebugUnitTest` or `:app:assembleDebug`.
- APK signing, installation, or runtime test on physical Samsung hardware.
- Visual inspection of the new catalog on the target screen, GPU shader profiling, scrolling/frame-pacing measurement.

## Compatibility boundary

The only camera-related mathematical source changed is the shared Universal Cubic facade/engine implementation, split into pure components while retaining its public APIs. `Camera17CubicCurveHook`, `CameraVersionRouter` install function bodies, `CameraCompatibilityPolicy`, `HookTargets`, observer files, Camera 16 legacy injector, legacy curve generator, quantizer, and lens core retain protected hashes/contracts. No camera feature is claimed as stable based on these source checks.
