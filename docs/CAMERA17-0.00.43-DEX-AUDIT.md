# Samsung Camera 17.0.00.43 DEX Audit: Lens Selection and Zoom Transition

**Source basis:** `SamsungCamera_src.zip`, supplied by the user for this conversation. This is an APKTool decompile of Samsung Camera 17.0.00.43. The findings below are specific to that artifact and must not be generalized to other camera versions.

## Verified from the supplied DEX

| Owner | Member | Verified behavior |
|---|---|---|
| `d8.a` | field `a:I` | Synthetic switch discriminator used by `a()`. |
| `d8.a` | field `c:Ljava/lang/Enum;` | Declared field type is `java.lang.Enum`; branch 6 casts the stored value to `l9.j0`. |
| `d8.a` | `a()Z` | Packed-switch branch index 6 maps to `:pswitch_28`, the `onLensSelect` command handler. |
| `vc.j` | `V(int, l9.f0)` | For a setting with a registered callback in its `EnumMap`, invokes `vc.q0.a(int)` directly; otherwise calls the generic setting path. |
| `v9.i` | `h(int)` | Reads the current `ZOOM_VALUE`; when it differs from the supplied value, invokes `ZoomView.H2(old, new)` and then `ZoomView.J2(new)`. The concrete callback/listener edge that calls this method after `onLensSelect` remains unconfirmed. |
| `ZoomView` | `H2(int, int)` | Logs `startZoomTransition`, reads category from field `f`, then routes to the sample-list runner or the `ValueAnimator` fallback. |
| `ZoomView` | fields `f`, `k`, `l`, `p`, `w` | Category, curve data, runner generation, sample-run state, and current fallback `ValueAnimator`, respectively. |
| `v9.m` | `run()` | Executes the sample-list route and dispatches quantized zoom values through `vc.j.V(..., ZOOM_VALUE)`. |
| `da.a` | `g(float,float,float,float,ValueAnimator)` | Helper called by H2 to set the fallback animator's native interpolator. |

## Control-flow detail

`ZoomView.H2(II)V` first checks `x2()`. If false, it directly applies the target zoom value. If true, it derives an exact `from_to` key and a range-based sample list. For category `FOV`, an empty selected list, or a Samsung capability condition, it uses the `ValueAnimator` fallback. Otherwise it schedules a `v9.m` runner through a `Handler`.

The existing Camera17 Cubic adapter targets this H2 method and its exact-key/sample path. The Lens Switch experiment does not add a second competing zoom engine; it adds a gated profile selector around the existing adapter.

## Runtime correlation: not yet proven

The DEX shows `d8.a.a()` branch 6 dispatching a `ZOOM_VALUE` update through `vc.j.V()`. It also shows `vc.j.V()` directly invoking the currently registered `vc.q0` callback. Separately, `v9.i.h()` invokes `ZoomView.H2()`.

The supplied DEX audit did not fully identify the concrete callback object registered for `ZOOM_VALUE`. Therefore, the exact callback-to-`v9.i.h()` connection and whether it executes synchronously on the same thread must be confirmed at runtime. The experiment uses a `ThreadLocal` marker only; it deliberately does not use a global time-window queue that could mislabel an unrelated pinch/slider transition as a lens selection.

**Activation gate:** require `CAMERA17_LENS_SELECT lens_select_begin/end` and a matching `CAMERA17_CUBIC transition_summary` with the same `lensSelectCommand` and a small nonnegative `lensSelectAgeMs`. Until that evidence exists, leave the Lens selection curve OFF.


## Additional verified setting-notification path

The `d8.a.a()` branch-6 handler is not a direct call to `ZoomView.H2()`. Its `onLensSelect` body resolves the command through `d8.r` and, on the relevant branch, sends a zoom setting through `vc.j.V(value, ZOOM_VALUE)`. Other branches can update a different setting, so not every `onLensSelect` command is guaranteed to produce a zoom transition.

For `ZOOM_VALUE`, the `vc.j` constructor registers a preprocessing callback `vc.u0` with discriminator `0x13` (decimal 19). In normal, non-custom-setting mode, that callback calls `vc.e0.l(value, ZOOM_VALUE)`, which routes to `vc.j.a0(...)` and the stored value object. The value object notifies through `ba.n.f(ZOOM_VALUE, old, new)`. `ba.n.f()` constructs `com.samsung.android.camera.core2.callback.forwarder.x` and calls `Camera.runOnUiThread(runnable)`. That runnable iterates the registered `Ll9.b0` listeners and dispatches `v(ZOOM_VALUE, old, new)`.

This establishes the settings-notification path and the UI-thread handoff, but does **not** identify in this audit which concrete listener eventually causes the zoom presenter to invoke `v9.i.h(int)` and `ZoomView.H2(int,int)`. `runOnUiThread()` may execute inline when already on the UI thread or enqueue the runnable when called off-thread. Therefore, the ThreadLocal marker used by the experiment is intentionally accepted only when the corresponding H2 call is actually observed in the same call context. Do not replace it with an unbounded global time-window match. The concrete callback-to-H2 edge and thread behavior remain runtime-validation items.

**Evidence artifact:** user-supplied `SamsungCamera_src.zip`, SHA-256 `7c29d56b9b9942ca174d9c8375dbb2bb7deb06fa8564b4f333253e984bfccdba`.

## Disproven Camera 16-era target

The Camera 17.0.00.43 artifact does not contain `PreviewAnimationLayerView.startSeamlessLensChangingAnimation()` or a `mSeamlessAnimator` field. The previous runtime `NoSuchMethodException` is therefore consistent with this DEX. Older Camera 16-era notes in this repository are not valid Camera 17 hook contracts.

## Scope and limits

- The experiment changes easing of a correlated zoom-value transition only.
- It does not force physical camera IDs, alter `CaptureRequest`, drive the camera HAL, identify the active physical sensor, or calculate optical FOV compensation.
- A smooth zoom-number trajectory is not proof of a visually continuous sensor handoff.
- Re-audit this contract for every different Samsung Camera build.
