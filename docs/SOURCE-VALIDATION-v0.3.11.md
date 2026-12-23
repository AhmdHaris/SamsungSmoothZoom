# Source validation — v0.3.11

## Scope

This validation is for the v0.3.11 source package prepared from the user's v0.3.10 source ZIP and the supplied Samsung Camera 16.0.00.74 smali archive. It is not a full Android Gradle build and not a device runtime certification.

## Verified inputs

- Base project: `SamsungSmoothZoom-v0.3.10-source.zip` from the Library.
- Camera source: user-supplied `SamsungCamera_src.zip`, unpacked smali for Camera 16.0.00.74.
- Runtime log reference: user-provided `v0310.log`.
- Target hardware context: Samsung Galaxy S20 FE Snapdragon SM-G780G / `r8q` / SM8250.

## DEX signatures checked

New v0.3.11 targets were checked against the supplied DEX:

| Target ID | Class/method | DEX signature |
|---|---|---|
| `maker.public.setting` | `MakerBase.setPublicSetting` | `(CaptureRequest.Key,Object)V` |
| `core2.capture.request.map.apply` | `SemCaptureRequest.e` | `(Map,String,CaptureRequest.Key,Object)V` |
| `core2.capture.request.builder.set` | `SemCaptureRequest.d` | `(CaptureRequest.Builder,Set,CaptureRequest.Key,Object)V` |
| `device.picture.capture.submit` | `CamDeviceImpl.P` | `(CamDeviceRequestOptions)I` |
| `device.multi.picture.submit` | `CamDeviceImpl.O` | `(List)I` |
| `device.multi.picture.sequence.submit` | `CamDeviceImpl.N` | `(ProcessRequestImpl.Sequence,List)I` |

The cancellation path was separately reviewed:

- `ZoomView.handleSmoothZoomTransitionData(long,ArrayList,C2.w,int)` posts a `ZoomView.h` Runnable with the captured transition ID.
- `ZoomView.h.run()` calls `ZoomView.r(ZoomView,long,ArrayList,int)`.
- `ZoomView.r()` delegates to `lambda$handleSmoothZoomTransitionData$18(long,ArrayList,int)`.
- The private lambda compares the captured ID against `mActivatedSmoothZoomTransitionId` before checking animation-running and Presenter smooth-availability state.
- `cancelZoomTransitionAnimation()` zeroes the active ID before ending/notifying the transition.
- `clear()` removes handler callbacks/messages and stops/joins the HandlerThread.

## Checks executed in the source-preparation environment

- `ZoomCurveTrace.kt`, `CameraZoomPayloadTrace.kt`, and `RemoteZoomConfigReader.kt` compiled with Kotlin/JVM 1.9.0 and JRE 21 against lightweight local Android/libxposed/JSON stubs.
- Eight `ZoomCurveTraceTest` methods cover normal correlation, direction, cancellation, supersession, late callbacks, late schedule returns, bounded history, and ThreadLocal cleanup.
- Four `CameraZoomPayloadTraceTest` methods cover generic builder readback, per-physical-camera `getPhysicalCameraKey()` readback and mismatch detection, Maker map readback, and still-capture option inspection.
- Four `RemoteZoomConfigReaderTest` methods cover config/metadata parsing from one `SharedPreferences.all` map result, missing config, malformed metadata types, and unsupported schema.
- A combined manual pure-JVM harness executed **16/16 test methods successfully** (8 transition-trace, 4 payload-trace, and 4 remote-config parser tests). The harness supplied lightweight local Android, libxposed, JSON, and JUnit stubs; it validates helper logic and Kotlin type use under those stubs, not the real framework implementation or the actual Gradle dependency graph.
- `SmoothZoomApplication.kt` separately passed Kotlin syntax/type-use compilation against local Android and libxposed Service API stubs after the revision-reconciliation lock was added.
- The tests cover normal sample→Presenter correlation, zoom direction, cancellation, superseded transitions, late callbacks, late scheduling, schedule-return-after-terminal accounting, bounded history eviction, schedule throw accounting, generic builder readback, per-physical builder readback, Maker map readback, remote-config parsing, and capture option map inspection.
- New payload observers explicitly read builder values after `chain.proceed()`; pre-call and post-call diagnostics are separate.
- A scheduler return that crosses a transition's terminal event is now counted as `afterTerminalAtReturn=true`, even if it entered while the transition was still active.
- `RemoteZoomConfigReader` marks itself installed only after successful listener registration, allowing retry after a transient registration exception.
- Static target declaration count: **79** (not counting the `Target` data-class declaration).
- `app/build.gradle.kts` metadata checked: `versionName=0.3.11`, `versionCode=14`.
- Source project scripts and documentation point to `dist/SamsungSmoothZoom-v0.3.11-debug.apk`.

The local harness is a focused pure-JVM test. It is not the Gradle JUnit task and does not validate Android framework reflection behavior.

## Checks not performed

- No full `./gradlew test` or `:app:assembleDebug` task was completed.
- No complete Android SDK Platform 37.1 / Build Tools environment is installed in this source-preparation container.
- The project's Gradle wrapper JAR is absent in this environment; the supplied bootstrap script is intended to provision Gradle on the user's PC.
- Full compilation of Compose, Android, libxposed API 102, and libxposed Service 102.0.0 dependencies is not certified here.
- `XposedServiceHelper` remote preferences were not exercised against the user's installed framework.
- No APK was assembled, installed, or executed on SM-G780G by this environment.
- No runtime LSPosed registration result exists for v0.3.11 yet.

## Device validation still required

1. Build the source on PC and retain the complete Gradle output.
2. Install and enable the module only for `com.sec.android.app.camera`.
3. Verify actual hook registration count and `moduleVersion=0.3.11` in the camera process.
4. Open the app once and verify config publication; restart Samsung Camera and verify `CONFIG_BRIDGE state=loaded` if the framework supports remote preferences.
5. Run interrupted Photo zoom tests in both directions.
6. Take still photos at a held zoom to trigger capture request and physical-ID capture hooks.
7. Test Video Mode preview separately from active video recording.
8. For payload conclusions, correlate Maker input, post-call builder readback, Core2 builder application, repeating submission, CaptureResult, and capture frame metadata.

A source ZIP, pure helper test, hook registration, or builder readback is not proof that a displayed frame used the requested crop or physical sensor. Each boundary requires its own evidence.
