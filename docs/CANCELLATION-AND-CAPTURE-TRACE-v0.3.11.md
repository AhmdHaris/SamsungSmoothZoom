# v0.3.11 — Native transition cancellation and late-callback tracing

## Scope

This note is bound to the supplied Samsung Camera 16.0.00.74 DEX, especially `smali_classes4/.../ZoomView.smali`. It records the exact callback gate and teardown behavior relevant to a future custom scheduler. It does not establish identical behavior on another Samsung Camera build.

## Exact delayed-callback path

`ZoomView.handleSmoothZoomTransitionData(long, ArrayList, C2.w, int)` creates a `ZoomView.h` Runnable containing:

- the `ZoomView` instance;
- the captured transition ID (`long`);
- the curve `ArrayList`;
- the next sample index.

It reads the delay from `C2.w.b` and calls `mZoomCurveHandler.postDelayed(runnable, delayMs)`.

`ZoomView.h.run()` delegates to static synthetic `ZoomView.r(ZoomView,long,ArrayList,int)`, which delegates to the private instance method `lambda$handleSmoothZoomTransitionData$18(long,ArrayList,int)`.

The private lambda performs these checks in this order:

1. Compare the captured `long` against `mActivatedSmoothZoomTransitionId` widened to `long`; return immediately on mismatch.
2. Check `mIsTransitionAnimationRunning`; if false, skip the sample and post the native animation-end Runnable.
3. Call `mPresenter.isSmoothZoomTransitionAvailable()`; if false, skip the sample and post the native animation-end Runnable.
4. Read `C2.w.a`, multiply by 1000, convert to `int`, and call `Presenter.onZoomValueChangeRequested(int)`.
5. Post a UI update Runnable to `mMainHandler`.
6. If the current sample's delay is nonzero and a next sample exists, recursively schedule the next sample; otherwise post the animation-end Runnable.

**Interpretation:** `handleSmoothZoomTransitionData()` is a scheduling function, not the stale-callback gate. The captured transition ID is checked when the Runnable executes in `lambda$handleSmoothZoomTransitionData$18()`.

## Cancellation and teardown behavior from DEX

### `cancelZoomTransitionAnimation()`

The inspected method:

1. Sets `mActivatedSmoothZoomTransitionId` to `0`.
2. Cancels `mZoomValueAnimator` if it is running.
3. Calls `handleZoomTransitionAnimationEnd()`.
4. Calls `Presenter.onZoomTransitionAnimationCancel()`.

The active-ID reset is the crucial invalidation step for already-posted curve callbacks. A callback that later reaches the private lambda should fail gate 1 and return before requesting a zoom value.

### `handleZoomTransitionAnimationEnd()`

It calls `Presenter.onZoomTransitionAnimationEnd()`, notifies an optional transition-animation listener, restores scroll interaction, updates the shortcut button, and sets `mIsTransitionAnimationRunning=false`.

### `clear()` and `stopZoomCurveHandler()`

The inspected `clear()`:

1. Calls `mZoomCurveHandler.removeCallbacksAndMessages(null)`.
2. Calls `stopZoomCurveHandler()`.
3. Clears the slider/list components and curve data.
4. Removes callbacks/messages from `mMainHandler` and clears listener references.

`stopZoomCurveHandler()` calls `HandlerThread.quitSafely()`, joins the thread, and clears `mZoomCurveHandlerThread`.

`makeZoomCurveHandler()` creates a `HandlerThread` named `ZoomCurveHandlerThread` only when the field is null, starts it, then creates a Handler from its Looper.

## v0.3.11 observer behavior

The per-View observer history is bounded to eight transitions.

When a new `startZoomTransition(from,to)` begins while the prior observer transition is still active, the prior transition is marked:

`terminalReason=superseded_by_transition_N`

The old state is retained with its Samsung transition ID. This matters because a delayed callback can arrive after the observer has already seen a newer transition. Instead of reporting only `unmatched` or incorrectly incrementing the current transition, v0.3.11 attempts to find the historical state with the callback's captured Samsung ID.

Separate counters are maintained for:

- `callbacksAfterTerminal` — callbacks entered after the associated transition was canceled, ended, cleared, or superseded;
- `presenterRequestsAfterTerminal` — Presenter requests observed while the callback context was already terminal;
- `scheduleAttemptsAfterTerminal` — a scheduling method entered after its associated transition was terminal;
- `scheduleReturnsAfterTerminal` — the scheduling method returned after the associated transition was terminal.

The callback observer also reports the Samsung gate state at method entry:

- `reject_transition_id` — active Samsung transition ID does not match the captured ID;
- `animation_not_running` — ID matches but the animation-running flag is false;
- `id_and_running_pass_smooth_gate_still_unknown` — both observed gates pass; the Presenter availability gate is evaluated inside Samsung code and is not inferred from these two values;
- `gate_state_unknown` — insufficient state to classify.

These are observer-side classifications. They do not change Samsung's behavior.

## Limits

- `Handler.postDelayed()` being called does not prove that its Runnable later ran.
- A callback method being entered does not prove that it reached the Presenter; the method can return at its ID/running/availability gate.
- An observer terminal state is based on methods observed by this module. A missed/unhooked alternate teardown path could leave the observer state stale.
- The eight-transition history is intentionally bounded. Very late callbacks after history eviction may become unmatched.
- `pendingCallbackEstimate` is a diagnostic estimate (`successful schedule method returns - callbacks entered`), not a Handler queue query.
- A successful Presenter request does not prove the resulting frame was displayed. Correlate it with Maker payload, Camera2 submission, capture result, and presentation diagnostics.

## Required device experiment

1. Start a normal Photo Mode `1x → 3x` transition.
2. Before it completes, immediately request `1x`.
3. Repeat in the opposite direction: `3x → 1x`, then quickly request `3x`.
4. Preserve the complete `ZOOM_CURVE` sequence and compare:
   - previous transition terminal/superseded marker;
   - new Samsung transition ID;
   - late callback's captured ID;
   - active ID at callback entry;
   - `samsungGateAtEntry`;
   - whether a Presenter request followed;
   - whether the old callback scheduled another next sample;
   - the terminal transition summary at `ZoomView.clear()`.
5. Do not infer cancellation correctness from an animation-end log alone. The key result is whether an old callback passes the ID gate and reaches the Presenter after the newer transition has begun.
