# Samsung Smooth Zoom v0.5.0 — Camera 17 Cubic First Release

This release makes the Camera 17 Cubic Bézier adapter available through the existing Liquid Glass interface. It is a first feature release with an explicit Early Access label; it is **not** a claim of cross-device or all-Camera-17 stability.

## Supported camera build

The Samsung adapter is enabled only for the exact camera package build `com.sec.android.app.camera` version `17.0.00.43`, whose DEX call chain was inspected for this project. Other Camera 17 versions and unknown versions fail closed and receive no camera hooks. The Bézier mathematics is hardware-independent; the Samsung hook adapter is not version-independent.

Camera 16 `16.0.00.74` remains on its separate legacy path. The Camera 16 Bézier helper has been restored byte-for-byte to the FIX1 baseline and is not used by the universal Camera 17 engine.

## Enable Camera 17 Cubic

1. Install the app APK and enable **Samsung Smooth Zoom** in LSPosed.
2. Keep LSPosed scope limited to `com.sec.android.app.camera`.
3. Open Samsung Camera, then open Samsung Smooth Zoom and confirm the detected camera build is `17.0.00.43` and the live Camera 17 runtime is healthy.
4. Open **Zoom** and turn on **Universal cubic zoom adapter**. Camera 17 remains OFF by default so installing the module does not silently change the camera curve.
5. Start with the shipped profile. The defaults are **650 ms zoom-in**, **500 ms zoom-out**, and **16 ms sample interval** for Camera 17. Both profiles default to Ease In-Out `(0.42, 0.00, 0.58, 1.00)`.

The switch is independent of the Camera 16 engine switch. Turning Camera 17 Cubic OFF returns control to Samsung's native Camera 17 curve on subsequent transitions. No physical lens ID is forced; Samsung retains its own lens-switch policy.

## Build

Requirements: JDK 17+, Android SDK Platform 37 Extension 1, Node.js 20.19+ or 22.12+, npm, and network access on the first build.

- Windows: run `BUILD-WINDOWS.bat` from the extracted project root.
- Android Studio: open the folder containing `settings.gradle.kts`, set Gradle JDK to 17+, install SDK Platform 37 Extension 1, sync, then run `:app:testDebugUnitTest :app:assembleDebug`.
- Linux/macOS: run `chmod +x gradlew build.sh tools/gradle-bootstrap.sh` and then `./build.sh`.

The build scripts verify the official Gradle Wrapper JAR checksum and Gradle distribution checksum. The Android build also installs npm dependencies, obtains missing official Liquid Glass registry sources when necessary, runs the React/TypeScript production build, and refuses to package an incomplete UI bundle. The source archive intentionally does not include generated `node_modules`, `web-ui/package-lock.json`, the external registry component snapshot, `web-ui/dist`, or packaged WebView assets. First build therefore requires network access. **Reproducibility note:** the Liquid Glass registry URL is live rather than pinned to a source commit, and npm dependencies use semver ranges without a lockfile. For the closest match to the V5.1 visual baseline, copy the complete `web-ui/src/components/liquid-glass/` folder from the user's known-good V5.1 working tree into this source before building; the Gradle task skips registry installation when all required files exist. Do not replace pinned package or registry versions with floating tags.

Debug APK output: `dist/SamsungSmoothZoom-v0.5.0-debug.apk`.

A signed Release APK is copied to `dist/SamsungSmoothZoom-v0.5.0-release.apk` only when a valid local `signing.properties` and keystore are present. See `docs/RELEASE-SIGNING.md`. Never put signing secrets in the source archive or send them in chat.

## What is verified and what is not

The supplied V5.1 device log shows the Camera 17 native sample-list path consuming the custom exact-key list: 166 runner sample dispatches, 166 Maker apply callbacks, 165 setting callbacks, two completed sequences, and stale-generation samples suppressed after superseding transitions. The log did not exercise the ValueAnimator fallback. It does not provide frame-by-frame visual smoothness proof or cross-device compatibility proof.

This v0.5.0 source release does not change the Camera 17 runner, sample quantizer, exact-key injection, callback, fallback, Camera 2 requests, physical lens selection, or app-authored Liquid Glass/WebGL2 rendering code. The external component snapshot remains a separately documented build input. It isolates the higher-precision universal Bézier solver from Camera 16's legacy helper and adds release metadata/documentation. See `docs/V0.5.0-FIRST-RELEASE.md` and `docs/V0.5.0-VALIDATION-REPORT.md`.

Run `python tools/verify-v0.5.0-release.py` for source checks. A successful static check is not a substitute for a complete Android build or device test. The authoring environment for this source package did not have Android SDK Platform 37 Extension 1 or the npm dependencies, so this package is delivered as source; build it locally before distributing an APK.
