# Source Validation — v0.3.6

## Baseline

- Extended the supplied `SamsungSmoothZoom-v0.3.5-source.zip` project rather than creating a new module.
- Retained LSPosed package scope: `com.sec.android.app.camera`.
- Retained Samsung Camera 16.0.00.74 / Core2 version-bound hook declarations.

## Changes

- App metadata: `versionCode = 9`, `versionName = 0.3.6`.
- Added `FrameTimingClassifier` and unit tests for sensor-time, frame-number, and callback-arrival anomaly classes.
- Reworked `FrameContinuityTracker` to separate capture timestamps from callback clocks and suppress same-stream sensor timestamp comparison at a physical-ID boundary.
- Added Camera2 `SENSOR_INFO_TIMESTAMP_SOURCE` capture from characteristics already requested by Samsung Camera.
- Added module-local physical transition IDs independent of the app's currently unobserved lens-switch callback token.
- Added read-only hooks for `PreviewSurfaceManager` SurfaceHolder lifecycle, current preview Surface selection, and TextureView listener callbacks.
- TextureView update logs are sampled; the normal SurfaceView backend reports lifecycle only.

## Verification status

- Source-level API/signature cross-check: based on the supplied Samsung Camera 16.0.00.74 smali for `PreviewSurfaceManager`, `$2`, and `$3`.
- `FrameTimingClassifier` smoke checks: 9/9 passed with Kotlin/JVM 1.9.0.
- Changed observer Kotlin sources: compiled successfully against local Android/LSPosed API stubs. This validates Kotlin syntax and internal references only; it is not an Android SDK or real libxposed compile.
- Gradle unit-test task and APK build: not run because no Android SDK installation or Gradle distribution/cache is available, and the Gradle distribution host was unreachable from this environment.
- Device runtime: not tested; LSPosed registration and camera stability must be validated on the SM-G780G port.

No build success or runtime success is claimed by this source archive.
