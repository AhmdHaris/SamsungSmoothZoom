# Build and test · v0.5.6-material-container-delete-alert

## Build environment

- JDK 17 or newer.
- Android SDK Platform 37 Extension 1 and compatible Build Tools.
- Android Gradle Plugin 9.4.1 with Gradle 9.8.1 Wrapper.
- Compose compiler Gradle plugin 2.5.0. AGP 9 has built-in Kotlin support; do not apply `org.jetbrains.kotlin.android`.
- Network access for first AndroidX/Mochi Maven dependency resolution.
- Node.js, npm and Vite are not required.

If the ZIP does not contain `gradle/wrapper/gradle-wrapper.jar`, run `tools/gradle-bootstrap.ps1` on Windows or `tools/gradle-bootstrap.sh` on macOS/Linux. The bootstrap script fetches the pinned wrapper JAR and verifies its SHA-256.

## Android Studio

1. Open the project directory containing `settings.gradle.kts`.
2. Set Gradle JDK to 17 or newer.
3. Install Android SDK Platform 37 Extension 1.
4. Run Gradle Sync. The first sync resolves Mochi 0.8.5 and AndroidX Compose dependencies.
5. Run `:app:testDebugUnitTest`.
6. Run `:app:assembleDebug` to create the Debug APK.

The source authoring process did not build an APK. No APK or private signing material is included.

## UI verification on device

- Scroll Home, Zoom, Appearance and Data. Confirm the first card scrolls underneath the fixed app header and the Gradient Blur appears across the status-bar/header region, not over the first card's eyebrow label.
- Switch between all four tabs several times. Confirm page positions are retained and the page transition is the Mochi spring transition rather than a direct content swap.
- Switch Home → Zoom → Data, then press Android Back. Confirm it returns Data → Zoom → Home. Open a curve profile and press Back: it must close the profile first, then a second Back returns to the previous tab.
- Perform the same sequence with the system predictive-back swipe on Android 13+. The committed gesture must invoke the same in-app back stack; when there is no app history, normal Activity finish is retained.
- Confirm the curve detail uses Mochi's native back control rather than the old custom `‹ Curves` capsule.
- Verify Mochi graphics initializes to `Extra` and watch GPU load, display refresh, temperature, and battery draw. `Extra` is intentionally the highest graphics profile and costs more power. Confirm `forceGlsl=false`, `glslEnabled=true`, and `legacyFullLiquidGlass=true`; these are separate controls, not contradictory settings.
- Check Light, Dark and System theme modes. Confirm the fixed iOS-inspired palette remains independent of wallpaper changes and the Dark canvas is pure black by default.
- Check that no wallpaper/gradient/photo is drawn behind the page. Content sections should be solid grouped cards; glass is limited to floating chrome/modal surfaces.
- Open Zoom. Confirm the catalog contains Zoom In, Zoom Out and Lens Transition as three independent rows.
- Open each profile. Verify graph, preset list, duration, Test Curve and Reset Profile are separated and do not overlap the bottom tab bar.
- Drag P1 and P2. Invalid/non-monotone points must be rejected. The preview marker must follow the shared runtime solver.
- Check duration and sample interval sliders. They must be the original native Mochi slider, not the deleted custom optical glass thumb. On a changed sample interval, verify the alert copy, `Use Default` (16 ms), `Apply Change`, and Back/dismiss rollback.
- Verify curve presets and Appearance mode use native radio selection, Lens Transition uses the native Mochi switch, and action buttons keep readable foreground colors in both themes.
- Verify each Curve Profile card opens with the MaterialContainerTransform morph and returns to its own source card. Verify Android Back and predictive Back pop the open profile before previous-tab history. Verify Delete Saved Profile uses the destructive Mochi alert and removes only the stored snapshot. Verify Reset Profile uses the destructive Mochi alert while preserving theme preference and named profiles.
- Watch scroll performance, frame pacing, GPU load, thermal rise and battery draw while the header Gradient Blur and Extra graphics level are active.
- Confirm camera compatibility status and observer diagnostics on the intended Camera version. A source structural PASS is not proof of runtime method resolution.

## Source-level checks run during preparation

```bash
python tools/verify-mochi-native-ui.py
python tools/verify-family-testing-source.py
python tools/verify-protected-baseline.py
bash tools/verify-compatibility-core.sh
```

Those checks passed during source preparation. The actual Android Gradle build and physical-device UI validation remain separate and have not been claimed as completed.


### Predictive Back integration

The main application manifest explicitly sets `android:enableOnBackInvokedCallback="true"`. `MochiNavHost` owns the profile-detail route and its system predictive-Back preview/commit path. The app-level `BackHandler` for previous-tab history is enabled only when the profile route stack has no child; it handles the committed Back action. When no in-app history remains, normal Activity finish behavior is retained. Verify both paths on a supported Android version; this source package has not been device-tested.
