# Source Validation — v0.3.7

## Baseline and target

- Extended the supplied v0.3.6 source project; package remains `dev.haris.smoothzoom`.
- LSPosed scope remains `com.sec.android.app.camera` only.
- Device context remains Samsung Galaxy S20 FE Snapdragon SM-G780G (`r8q`) and Samsung Camera 16.0.00.74 / supplied Core2 DEX.
- App metadata: `versionName = 0.3.7`, `versionCode = 10`.
- The 60 app-side camera hook declarations are retained. Two Camera2 metadata hooks and one conditional Android 16 framework Choreographer hook are installed separately.

## v0.3.7 changes

- Added `TransitionLatencyAnalyzer` to correlate app zoom request markers, zoom-value samples, lens/preview animation milestones, physical-ID callback windows, TextureView update callbacks, and main-thread Choreographer frame cadence.
- Either `PRESENTER_ZOOM_REQUEST` or `LENS_SWITCH_REQUEST` can anchor a measurable request-to-physical-callback window. Orphan observations remain explicitly labelled and do not claim a request latency.
- Renamed the aggregate count to `requestMarkerCount`; it counts observed request callbacks, not independent user gestures.
- Added `ChoreographerObserver`, resolving the Android 16 `Choreographer#doFrame(long,int,DisplayEventReceiver.VsyncEventData)` method reflectively and only attempting installation on API 36. It samples only the camera process main thread while a transition session is active.
- The Choreographer integer frame argument is logged separately as `choreographerFrameNumber`, not conflated with `CaptureResult.frameNumber`.
- Added `VsyncIntervalClassifier`, learning the recent median positive UI-frame interval instead of assuming 60 Hz. An interval above 1.75 times the median is a gap candidate, not a confirmed dropped or presented frame.
- Added TextureView update callback correlation while preserving the raw `SurfaceTexture.timestamp` as a separate timestamp domain.
- SurfaceView remains limited to SurfaceHolder lifecycle/geometry events. No per-buffer camera preview presentation timestamp is claimed.
- No camera request, zoom curve, animation property, CameraId, physical sensor state, vendor policy, HAL state, sysfs, kernel, or EFS value is changed.

## Verification performed in this environment

- 60 unique `HookTargets` entries confirmed by source count.
- Changed observer Kotlin sources compiled with Kotlin/JVM 1.9.0 against local minimal Android and libxposed API stubs. This checks Kotlin syntax and internal references only; it is not a compile against the real Android SDK or libxposed artifact.
- Twelve local JVM smoke-test methods were executed: 12/12 passed. The runner used a minimal local JUnit-compatible assertion stub and called the test methods directly; this is not the Gradle/JUnit task.
- Covered 60 Hz cadence, 120 Hz cadence, cadence adaptation, timestamp regression handling, physical callback entry/exit windows, explicit orphan transitions, animation-hide summary, UI cadence separation from Camera2 frame number, lens-switch-only request anchoring, coalescing presenter/lens-switch markers, zero request-marker count for orphan sessions, and idle-session timeout closure.
- Supplied Samsung Camera 16.0.00.74 DEX source was previously inspected for the camera-side preview SurfaceView/TextureView callback signatures retained by v0.3.6.
- Android 16 AOSP Choreographer source was checked for the `doFrame(long,int,VsyncEventData)` method and Choreographer frame-time clock semantics.

## Not performed / not claimed

- Full Gradle build and real JUnit execution were not run: this environment has no Android SDK, no `ANDROID_HOME`/`ANDROID_SDK_ROOT`, no Gradle executable, and the project Gradle Wrapper JAR is intentionally absent (the included build scripts bootstrap it using a pinned official checksum).
- No debug APK was produced.
- No LSPosed installation or runtime validation on the SM-G780G was performed.
- Choreographer callback cadence is UI-thread scheduling evidence, not camera preview buffer presentation. SurfaceHolder lifecycle callbacks do not provide per-buffer presentation timestamps. A TextureView update callback also is not a SurfaceFlinger present timestamp.
- The new instrumentation is observational and can itself add a small per-frame hook overhead while Choreographer is active; compare visual results with and without the module before attributing small timing changes to the camera.

## Runtime acceptance checklist

1. Build on a PC with JDK 17+, Android SDK Platform API 37.1, and network access for the pinned Gradle wrapper/dependencies.
2. Confirm module metadata reports v0.3.7 / version code 10.
3. Keep LSPosed scope limited to `com.sec.android.app.camera`.
4. On API 36, confirm the log contains `registered framework.choreographer.doFrame`; a missing hook should be treated as unavailable, not as a camera failure.
5. Repeat identical Photo and Video manual zoom sequences with Auto Lens Switching ON and OFF.
6. Report app-request-to-physical-callback windows, preview animation milestones, UI frame gap candidates, physical IDs, and direct visual observations separately.
7. Do not call any UI cadence or callback statistic a measured on-screen preview presentation latency.

## Source references

- Android 16 AOSP `Choreographer.java`: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/view/Choreographer.java
- Perfetto FrameTimeline: https://perfetto.dev/docs/data-sources/frametimeline
