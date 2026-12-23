# Samsung Zoom Curve Pipeline — v0.3.10 Forensics

## Scope and provenance

This analysis is bound to the user-supplied `SamsungCamera_src.zip`, Samsung Camera `16.0.00.74` smali output, notably:

- `smali_classes4/com/sec/android/app/camera/layer/keyscreen/zoom/ZoomView.smali`
- `smali_classes4/com/sec/android/app/camera/layer/keyscreen/zoom/data/ZoomCurveData.smali`
- `smali_classes4/com/sec/android/app/camera/layer/keyscreen/zoom/ZoomPresenter.smali`
- `smali_classes3/C2/w.smali`
- `smali_classes3/com/sec/android/app/camera/engine/ZoomController.smali`

This document describes the inspected DEX implementation. It does not assume every Samsung Camera build or One UI port has identical method signatures.

## 1. Native branch selection

`ZoomView.startZoomTransition(int, int)` receives a from-zoom value and a to-zoom value. The inspected method:

1. Checks `isZoomTransitionAnimationAvailable()`.
2. If available, reads `mZoomCurveData` and calls `ZoomCurveData.getZoomCurveDataList(from, to)`.
3. Passes that returned `ArrayList` to `isSmoothZoomAvailable(ArrayList)`.
4. If smooth zoom is available, calls `startSmoothZoomTransitionAnimation(ArrayList)`.
5. Otherwise calls `startSimpleZoomTransitionAnimation(from, to)`.
6. If a zoom transition animation is unavailable, it calls `setZoomValue(to)` directly.

The smooth-availability gate in this DEX rejects:

- `ZoomCategory.FOV`;
- an empty curve list;
- a false `ZoomConditionChecker.isSmoothZoomSupported()` result.

Therefore, observing a curve lookup alone does not prove that Samsung selected the smooth sample path. v0.3.10 records the decision and the actual selected path separately.

## 2. ZoomCurveData produces the native sample list

`ZoomCurveData` stores its curve data in a `LinkedHashMap<String, ArrayList<C2.w>>`.

- `prepareZoomCurveData()` loads Samsung's built-in string-encoded curves.
- `readZoomCurveDataFromString()` parses each serialized point and places forward and reverse curves into the map.
- `getZoomCurveDataList(from, to)` creates the key `"<from>_<to>"`, derives a subcurve or reverse subcurve when needed, and returns a cached exact-key curve when one exists; otherwise it returns the generated subcurve.

The result is an `ArrayList` of `C2.w` instances. In `C2/w.smali`, the class has:

- `public final float a` — zoom ratio;
- `public final int b` — delay in milliseconds;
- constructor `<init>(float, int)`.

These field meanings are not guessed from their names. They are established by the consumers in `ZoomView`:

- `handleSmoothZoomTransitionData()` reads `C2.w.b` and passes it to `Handler.postDelayed()`;
- `lambda$handleSmoothZoomTransitionData$18()` reads `C2.w.a`, multiplies it by `1000f`, converts it to `int`, and calls the presenter.

The native curve list is thus both a zoom-value sequence and its per-step schedule.

## 3. Smooth transition lifecycle

### Start

`startSmoothZoomTransitionAnimation(ArrayList)`:

1. Removes the previous native animation-end runnable from `mMainHandler`.
2. Calls `handleZoomTransitionAnimationStart()`.
3. Increments `mActivatedSmoothZoomTransitionId`.
4. Reads list element zero.
5. Calls `handleSmoothZoomTransitionData(activeId, list, firstSample, 1)`.

The transition ID is used to invalidate delayed callbacks from an older transition.

### Schedule

`handleSmoothZoomTransitionData(long, ArrayList, C2.w, int)`:

- creates the next `ZoomView.h` Runnable;
- posts it to `mZoomCurveHandler` with `sample.b` as the delay;
- receives the current sample and the index of the next sample.

`makeZoomCurveHandler()` creates a `HandlerThread` named `ZoomCurveHandlerThread`, starts it, and creates `mZoomCurveHandler` from its Looper. The callbacks therefore run on this curve HandlerThread, not necessarily the camera main/UI thread.

### Execute

`lambda$handleSmoothZoomTransitionData$18(long, ArrayList, int)` executes the selected list point only after these gates:

1. Its `long` transition ID must equal `mActivatedSmoothZoomTransitionId` after widening the active integer ID to `long`.
2. `mIsTransitionAnimationRunning` must be true.
3. `mPresenter.isSmoothZoomTransitionAvailable()` must be true.

When those gates pass, Samsung:

1. reads list element `index`;
2. calculates `int(sample.a * 1000f)`;
3. calls `ZoomContract.Presenter.onZoomValueChangeRequested(int)`;
4. posts a UI update runnable to `mMainHandler`;
5. schedules the next element only when the current sample's `b` is nonzero and a next element exists;
6. otherwise posts `mSmoothZoomTransitionAnimationEndRunnable` to the main handler.

The inspected `ZoomPresenter.onZoomValueChangeRequested(int)` implementation calls `CameraSettings.set(CameraSettings.Key.ZOOM_VALUE, value)`. The existing `ZoomController` listener path consumes that key and applies the value through Samsung's Maker-setting path. This confirms the native curve samples are not merely drawing a UI animation: they issue app-side zoom setting updates.

### End, cancel, and clear

- `handleZoomTransitionAnimationEnd()` calls the presenter's end callback, resets `mIsTransitionAnimationRunning=false`, and restores UI interaction state.
- `cancelZoomTransitionAnimation()` resets `mActivatedSmoothZoomTransitionId=0`, cancels its ValueAnimator when applicable, calls the end handler, and notifies the presenter of cancellation.
- `clear()` removes all messages and callbacks from `mZoomCurveHandler`, then calls `stopZoomCurveHandler()`.
- `stopZoomCurveHandler()` calls `quitSafely()` and joins the HandlerThread before clearing its field.

These behaviors matter for v0.4.0: a custom schedule must not allow old callbacks to apply after a new transition, cancellation, or view teardown.

## 4. Correction: `long` is a transition ID, not a timestamp

The first parameter of `handleSmoothZoomTransitionData(long, ArrayList, C2.w, int)` is passed from `mActivatedSmoothZoomTransitionId` after `int-to-long`. The callback compares that value to the active transition ID before reading a sample.

An earlier v0.3.9 helper called this argument `startNs` and printed `startNs=...`. That label is incorrect. It is a sequence token, not `System.nanoTime()`, `elapsedRealtimeNanos()`, or a wall-clock timestamp.

v0.3.10:

- renames the diagnostic to `samsungTransitionId` / `samsungTransitionIdArg`;
- records the currently active `mActivatedSmoothZoomTransitionId`;
- compares the ID carried by the scheduled callback with the active ID;
- correlates it with an observer-generated transition ID;
- v0.3.10 did not retain historical transition states; a callback whose ID no longer matched the current state was logged as unmatched rather than incorrectly counted against the new transition. v0.3.11 improves this by retaining a bounded per-View history and attributing the late callback to its original Samsung transition ID.

Use the `wallMs` and `monoNs` prefix generated by `TraceLog` for actual event-time comparisons. Never use the old v0.3.9 `startNs` value as a time measurement.

## 5. v0.3.10 hook coverage

| Hook ID | Exact DEX method | Evidence collected |
|---|---|---|
| `view.transition.start` | `ZoomView.startZoomTransition(int,int)` | from/to, observer transition ID, synchronous exit |
| `view.curve.data.list` | `ZoomCurveData.getZoomCurveDataList(int,int)` | lookup args, returned sample list, ratio/delay sequence |
| `view.smooth.available` | `ZoomView.isSmoothZoomAvailable(ArrayList)` | smooth branch acceptance and category |
| `view.curve.animation.start` | `ZoomView.startSmoothZoomTransitionAnimation(ArrayList)` | active ID and sample list |
| `view.curve.schedule.sample` | `ZoomView.handleSmoothZoomTransitionData(long,ArrayList,C2.w,int)` | pre-call schedule entry, next index, delay source, Samsung ID, thread, original method return/throw |
| `view.curve.callback.execute` | `ZoomView.lambda$handleSmoothZoomTransitionData$18(long,ArrayList,int)` | ID gate, running state, sample index, expected zoom |
| `presenter.zoom.value` | `ZoomPresenter.onZoomValueChangeRequested(int)` | actual presenter request vs expected sample value |
| `view.curve.animation.start.state` | `ZoomView.handleZoomTransitionAnimationStart()` | transition-running lifecycle |
| `view.curve.animation.end` | `ZoomView.handleZoomTransitionAnimationEnd()` | terminal state |
| `view.curve.animation.cancel` | `ZoomView.cancelZoomTransitionAnimation()` | cancellation and ID reset |
| `view.curve.simple.animation.start` | `ZoomView.startSimpleZoomTransitionAnimation(int,int)` | native simple fallback |
| `view.curve.zoom.direct.set` | `ZoomView.setZoomValue(int)` | direct value fallback |
| `view.curve.handler.create` | `ZoomView.makeZoomCurveHandler()` | HandlerThread and Handler creation |
| `view.curve.handler.stop` | `ZoomView.stopZoomCurveHandler()` | quit/join lifecycle |
| `view.curve.view.clear` | `ZoomView.clear()` | callbacks cleared and view teardown |

The existing target declarations for `controller.zoom.level`, `controller.zoom.level.maker.update`, `engine.common.apply.*`, and `engine.maker.apply.*` remain available to trace downstream setting application.

## 6. Log interpretation

For a successful native smooth transition, the usual call nesting is:

1. `transition_begin` — emitted before `ZoomView.startZoomTransition()` enters Samsung code.
2. `view.curve.data.list` — nested lookup returns; expect `lookupMatches=true` and a readable list.
3. `view.smooth.available` — smooth-branch decision, with `smoothAvailable=true` for the native sample path.
4. `smooth_start_enter` — emitted before `startSmoothZoomTransitionAnimation()` runs; the following `view.curve.animation.start` event records post-call state and the assigned Samsung ID.
5. `sample_schedule_enter` — emitted before the original `handleSmoothZoomTransitionData()` calls `Handler.postDelayed()`.
6. Matching `view.curve.callback.execute` entries and `presenter.zoom.value` requests where `sampleMatches=true`.
7. The post-call `view.curve.schedule.sample` record indicates whether the scheduling method returned or threw. With a zero-ms delay, a callback can run before this post-call record.
8. Downstream `controller.zoom.level` / Maker update events.
9. `view.curve.animation.end` — normal terminal callback.

The post-call `view.transition.start` log is not the beginning timestamp; `transition_begin` is. Likewise, `smooth_start_enter` is the pre-call marker for the native smooth-start method. Use `wallMs`/`monoNs` plus the observer/Samsung transition IDs to reconstruct actual order, rather than assuming post-call hook log lines always appear before nested callbacks.

Do not assume every list point will be applied merely because the list was returned. Count:

- list size and readable sample count;
- scheduled callbacks;
- callbacks that actually entered;
- callback returns;
- presenter requests;
- sample/request matches;
- normal end versus cancel/clear.

For a normal full run, the schedule count should typically correspond to the number of next-point transitions (the first sample seeds the schedule). A stale callback may be invoked but must fail the transition-ID gate and must not be attributed as an applied point.

`sumDelayToNextMs` is the computed sum of the delays Samsung schedules for the points before the terminal element. It is not measured end-to-end duration. Compare it with `TraceLog` event timestamps and do not infer display presentation from callback cadence.

## 7. v0.4.0 integration candidate and remaining proof obligations

The inspected call chain shows that `ZoomView` consumes the `ArrayList<C2.w>` returned by `ZoomCurveData.getZoomCurveDataList()` directly. This makes that method's returned list a strong candidate boundary for providing a custom sample sequence.

However, v0.3.10 does not mutate or replace the return value. Before an active implementation is considered for v0.4.0, verify:

1. libxposed API 102's exact interceptor result-replacement semantics in the shipped build;
2. that a replacement `ArrayList` and `C2.w` instances created with the target `ClassLoader` are accepted by the camera code;
3. whether the list must be mutable, ArrayList specifically, or preserve any special ordering/endpoint conditions;
4. whether start/end points must be exact and how out-of-range requests are handled;
5. whether the default list contains a terminal zero-delay point and whether custom schedules must preserve that convention;
6. cancellation and supersession: the native transition ID must invalidate stale callbacks;
7. all supported modes, zoom categories, min/max ranges, and dynamic limits;
8. transition source distinctions: preset transition, pinch/gesture, slider drag, lens-switch, and mode-specific paths;
9. callback thread and request-queue load when the custom schedule uses shorter delays;
10. visual presentation and Camera2/CaptureResult evidence in addition to app callback logs.

The existing `CubicBezier` and `ZoomCurveSampleGenerator` remain local math/UI components. v0.3.11 adds a read-only cross-process configuration bridge, but its snapshot is not consumed by camera hooks. Their output is not camera-active. Separate zoom-in and zoom-out durations/easing controls belong to v0.4.0 only after the above obligations are cleared.

## 8. Safety boundary

All v0.3.10/v0.3.11 camera hooks call through to the original method and return its original result. This release does not:

- replace the `ZoomCurveData` result;
- instantiate or mutate `C2.w` samples;
- alter arguments or return values;
- change `CameraSettings`, `MakerSettings`, `CaptureRequest`, crop rectangles, zoom ratio, AF/AE, FPS, or lens state;
- alter the Handler delays, active transition ID, transition flags, HandlerThread, or Samsung animation;
- modify HAL, vendor blobs, sysfs, kernel, EFS, or persistent device configuration.

Observer code is guarded and bounded. v0.3.11 retains only the last eight transition records per ZoomView. A PC build and SM-G780G runtime test are still required to establish actual compatibility on the user's port.

## v0.4.0 implementation note

The native curve list hand-off described above is now the active demo integration boundary. See `V0.4.0-DEMO-INJECTION.md` for the exact `C2.w` constructor/field contract, eligibility gates, fail-open rules, and on-device proof requirements. The historical v0.3.10/v0.3.11 statements above that the generator was offline-only describe those earlier versions and are not the v0.4.0 behavior.
