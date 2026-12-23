# Source Validation — v0.3.5

## Baseline

- Source baseline: `SamsungSmoothZoom-v0.3.4-source.zip`.
- Target package: `com.sec.android.app.camera`.
- Reverse-engineering baseline: Samsung Camera 16.0.00.74 / supplied Core2 DEX archives.
- Device target: Samsung Galaxy S20 FE Snapdragon SM-G780G (`r8q`) running a One UI port.

## Changes inspected

- App metadata: `versionCode = 8`, `versionName = 0.3.5`.
- Added `Camera2MetadataObserver` for the framework CameraManager ID list and characteristics methods.
- Added `FrameContinuityTracker` sampling `SENSOR_TIMESTAMP`, `SENSOR_FRAME_DURATION`, and frame number at the existing MakerBase capture-result boundary.
- Added exact-string physical-ID correlation against Camera2 physical-ID sets.
- Preserved all v0.3.4 hook declarations and observer behavior.
- Updated README, changelog, build scripts, UI labels, and build/test documentation.

## Validation status

- Source archive extraction and file-level inspection: completed.
- Version metadata and build-script output names: inspected.
- Kotlin/Gradle compilation: **not run in this environment**. No Android SDK installation or Gradle executable/wrapper JAR was available in the build container, and the source archive intentionally omits the wrapper JAR.
- Device runtime / LSPosed registration: **not run**.

Do not treat this source package as a confirmed APK build. Run the documented PC build and then verify the two Camera2 hooks and the new log areas on the target phone.
