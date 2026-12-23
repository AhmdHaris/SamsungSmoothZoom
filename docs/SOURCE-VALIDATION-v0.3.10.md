# Source Validation — v0.3.10

## Changes checked

- App metadata updated to `versionName = 0.3.10`, `versionCode = 13`; the module entry log now includes `moduleVersion=0.3.10` for mixed-log separation.
- App-side `HookTargets` contains 73 declarations (the framework-level Camera2 metadata and Choreographer observers install separately).
- Added `ZoomCurveTrace` as a pure Kotlin/JVM observer with no Android or libxposed dependency.
- Added exact-signature observer declarations for the native curve start, smooth branch, smooth callback execution, transition end/cancel, simple/direct fallbacks, HandlerThread lifecycle, and view clear.
- Added correlation from `ZoomView.startZoomTransition(int,int)` to the nested `ZoomCurveData.getZoomCurveDataList(int,int)` call using a per-thread synchronous request context.
- Added a weak-keyed per-`ZoomView` state map. The stored transition state does not retain its weak map key, avoiding a value-to-key strong-reference leak.
- Added callback correlation using Samsung's active `mActivatedSmoothZoomTransitionId`; a delayed callback carrying a superseded transition ID is reported as unmatched rather than being counted against the newest transition.
- Added explicit pre-call `transition_begin` and `smooth_start_enter` markers; their corresponding `view.*.start` hook records remain post-call observations.
- Moved schedule observation to the before-call side of `handleSmoothZoomTransitionData()`, then records whether the original call returned or threw. This prevents a zero-delay HandlerThread callback from racing ahead of the schedule-entry record.
- Added active-Samsung-ID checks to scheduled-sample and callback correlation so a stale callback from an old transition is not attributed to a new observer state before the new ID is captured.
- Wrapped the new curve trace helpers in fail-open error handling so a trace/reflection failure does not skip the original camera method.
- Corrected the v0.3.9 `startNs` diagnostic: the `long` passed to `handleSmoothZoomTransitionData()` is the widened Samsung transition ID, not a timestamp.
- Added correlation between the expected `int(sample.a * 1000f)` and `ZoomPresenter.onZoomValueChangeRequested(int)`.
- No original hook arguments or return values are modified. `ZoomCurveData.getZoomCurveDataList()` still returns Samsung's original list.

## DEX signature cross-check

The added method names and parameter descriptors were checked against the supplied Samsung Camera 16.0.00.74 `ZoomView.smali` and `ZoomCurveData.smali`:

- `startZoomTransition(int,int)`
- `startSmoothZoomTransitionAnimation(ArrayList)`
- `lambda$handleSmoothZoomTransitionData$18(long,ArrayList,int)`
- `handleZoomTransitionAnimationStart()`
- `handleZoomTransitionAnimationEnd()`
- `cancelZoomTransitionAnimation()`
- `startSimpleZoomTransitionAnimation(int,int)`
- `setZoomValue(int)`
- `makeZoomCurveHandler()`
- `stopZoomCurveHandler()`
- `clear()`

The existing `getZoomCurveDataList(int,int)` and `handleSmoothZoomTransitionData(long,ArrayList,C2.w,int)` descriptors were also checked. The `C2.w` fields `a:F`, `b:I` and constructor `(FI)V` were checked in `C2/w.smali`.

## Local tests performed in this source-preparation environment

- `ZoomCurveTrace.kt` compiled with local `kotlinc`: **PASS**.
- `ZoomCurveTraceTest.kt` was compiled and its five test methods were executed through a small local JVM runner with minimal JUnit API stubs: **5/5 PASS**.
- The tests cover native curve lookup correlation, calculated scheduled-delay total, zoom-in/zoom-out direction, active transition ID matching, stale callback/scheduler rejection, expected presenter zoom matching, scheduling return/throw accounting, callback accounting, normal terminal state, cancellation, and unmatched presenter requests.
- Static project metadata, manifest XML, 73 unique HookTarget IDs, and 12 new ZoomView DEX method descriptors were checked before packaging. ZIP integrity is checked separately after archive generation.

## Not performed

- No full Android Gradle unit-test task was run.
- No APK was assembled or installed.
- `CameraHookInstaller.kt` was not compiled against the actual Android SDK and libxposed API artifact in this environment.
- No runtime LSPosed hook registration or device test was performed for v0.3.10.
- No active curve mutation or custom Bézier injection was attempted.

The container does not have an Android SDK/`ANDROID_HOME`, a bootstrapped Gradle Wrapper JAR, or the resolved Android/libxposed build dependencies. The owner must run the provided PC build script and inspect the first Gradle error block if the build fails.

A successful pure JVM trace test is not a substitute for a full Android build. A source ZIP is not an APK. Do not install until the PC Gradle build succeeds and the target device test confirms hook registration.
