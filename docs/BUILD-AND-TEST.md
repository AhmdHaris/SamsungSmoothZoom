# Build and Test — Samsung Smooth Zoom v0.5.0

## Desktop requirements

- Windows, Linux, or macOS.
- JDK 17 or newer; JDK 17 is the project baseline.
- Android SDK Platform 37 Extension 1.
- Node.js 20.19+ or 22.12+; a current supported Node release is recommended.
- Internet access on the first build for Gradle/Maven/npm and the official Liquid Glass registry source.

## Android Studio

1. Extract the complete project folder.
2. Open PowerShell in the extracted project root (the folder containing `settings.gradle.kts`).
3. Run `.\gradlew.bat --version` once. The script downloads the small Wrapper JAR from an immutable Gradle source commit, verifies its SHA-256, and downloads the pinned Gradle 9.8.1 distribution with its own checksum. No manual JAR copying is needed.
4. Open that same project root in Android Studio.
5. Set Gradle JDK to JDK 17 or newer in Settings → Build, Execution, Deployment → Build Tools → Gradle.
6. Install Android SDK Platform 37 Extension 1 if Android Studio reports it missing.
7. Run Gradle Sync, then Build → Make Project or run `:app:assembleDebug`.

The Gradle `preBuild` task automatically installs the npm dependencies declared in package.json, fetches the official Liquid Glass registry block through `shadcn@4.24.1` when any required component source is absent, runs the React/TypeScript production build, and writes the WebView assets into `app/src/main/assets/liquidglass/`. APK packaging depends on that task and checks for `index.html`, bundled JavaScript and bundled CSS; it cannot silently produce an APK with the old setup-instruction placeholder. The registry is fetched on first build, so an internet connection is required. npm package versions are taken from the declared package.json semver ranges; this source ZIP does not include a generated npm lockfile.

The first build needs Node.js and npm available on Android Studio's PATH. If Node was installed while Android Studio was already open, restart Android Studio so its Gradle process inherits the updated PATH.

**Preserving the V5.1 Liquid Glass baseline:** this source archive does not include the external `web-ui/src/components/liquid-glass/` folder. Before building, copy the complete folder from the known-good V5.1 working tree into the same location in this source. The Gradle task skips registry installation only when all required files are present. If the folder is absent or incomplete, the build fetches the live registry URL; that endpoint is not pinned to an immutable source commit in this project. The source also has no npm lockfile, so transitive npm versions are not fully locked. Do not distribute a final APK until the intended component snapshot and production UI bundle have been validated. See `V0.5.0-RELEASE-RESEARCH.md`.

## Windows command-line build

Run `BUILD-WINDOWS.bat` from the extracted project root. It checks Java, bootstraps/verifies the pinned Gradle Wrapper JAR if absent, runs unit tests, assembles Debug, and copies the APK to `dist/`. npm commands are launched with `npm.cmd`, so PowerShell's `npm.ps1` ExecutionPolicy is not involved.

## Linux/macOS command-line build

```bash
chmod +x gradlew build.sh tools/gradle-bootstrap.sh
./build.sh
```

## Output

```text
app/build/outputs/apk/debug/app-debug.apk
```

The helper Windows build script also copies this APK to `dist/`.

## UI architecture

- The only launcher Activity is `ui.MainActivity`, a native Android host around a local-origin WebView.
- React 19 renders the Liquid Glass UI as the app's main interface. It is not a separate preview screen.
- The app uses AndroidX WebKit `WebViewAssetLoader` to serve packaged assets from the app's APK.
- A restricted `SmoothZoomNative` JavaScript bridge delegates configuration, profiles, logs, camera status and root camera restart to Kotlin.
- Miuix, Jetpack Compose UI, and Android Material 3 are not application UI dependencies.
- The official Liquid Glass component files are installed as registry sources and left unmodified; app-specific layout and labels live outside those component files.

## Target and scope

- LSPosed target package: `com.sec.android.app.camera` only.
- Camera 16 branch: exact inspected build `16.0.00.74`, retained as a separate legacy path.
- Camera 17 branch: exact inspected build `17.0.00.43`; unverified builds fail closed.
- App version: `0.5.0` / version code `17` / application ID `dev.haris.smoothzoom`.
- Camera 16 and Camera 17 custom engines have independent settings. Both default OFF.
- Camera 17's mathematical helper is `UniversalCubicBezier`; Camera 16's original `CubicBezier` helper is restored byte-for-byte from the FIX1 baseline.

Run `python tools/verify-v0.5.0-release.py` from the project root for static source checks. A source validation pass is not the same as a completed Android Gradle build or a device runtime test. Report those results separately.
