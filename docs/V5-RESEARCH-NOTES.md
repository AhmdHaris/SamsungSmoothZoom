# V5 Research Notes — Source Evidence and Reasoning

## Primary material analyzed

- User-provided `SamsungCamera_src.zip`, decompiled for Samsung Camera `17.0.00.43`.
- `smali_classes2/com/sec/android/app/camera/layer/keyscreen/zoom/ZoomView.smali`.
- `smali_classes2/w9/c.smali`.
- `smali_classes4/w9/a.smali` and `smali_classes4/w9/b.smali`.
- `smali_classes4/v9/m.smali`.
- `smali_classes2/com/samsung/android/camera/core2/container/p.smali` (initialization of `w9.c` and its `LinkedHashMap`).
- User-provided V4 `camera17test4.log` (V4's hooks registered but sample/animator application was skipped).

## Call-chain reconstruction

### ZoomView.H2

The method first checks `x2()`. For an eligible category it builds the exact key from the two integer arguments, then runs a key-set stream over `w9.c.a`:

- `tb.i` splits each key into its two numeric components.
- `w9.a` applies two directional predicates.
- `findFirst()` selects the first key that covers the requested transition.
- `w9.b.accept()` calls `w9.c.a(rangeList, selectedKey, from, to)`.
- H2 then executes `LinkedHashMap.getOrDefault(exactKey, rangeList)`.

The exact lookup is not equivalent to the range-profile selection. The exact key may have a mapping independent from the first selected covering profile.

### Range-key predicate

`w9.a`'s switch branches encode the bound comparisons. For zoom-in, the first key component must be less than/equal to `from` and the second greater than/equal to `to`. For zoom-out, the first must be greater than/equal to `from` and the second less than/equal to `to`. Components must not be sorted because reverse-direction keys are intentionally stored in descending order (for example `30000_500`).

### w9.c sample expansion

The four-argument `w9.c.a` retrieves the selected profile list from the map, iterates its profile samples through a consumer, and appends a terminal sample with delay zero when the last sample does not match the transition endpoint. This method populates an auxiliary list; it is not the final exact-key decision by itself.

### Exact map initialization

The supplier in `com.samsung.android.camera.core2.container.p` creates `new LinkedHashMap()` with the no-argument constructor, then populates ordered zoom-in and zoom-out profile keys. Default Android `LinkedHashMap` is insertion-ordered. Replacing a value for an existing key does not change its order; adding a new key does change the key set and must not happen before H2's range selection.

### v9.m runner

H2 passes the selected `ArrayList` into the runner constructor. The constructor stores it directly in field `c`, together with the transition generation and sample index. `run()` reads a sample, computes `(ratio * 1000f).toInt()`, dispatches `ZOOM_VALUE`, then schedules the next runner using the current sample's delay. A zero-delay terminal sample causes the completion callback to be posted instead of another delayed sample.

### ValueAnimator fallback

When H2's sample list is empty or its Maker capability test does not pass, it calls `da.a.g(...)` to configure the view's `ValueAnimator`, sets the resource-derived duration afterwards, attaches listeners, and starts the animator. The hook's `setInterpolator` is therefore inserted after Samsung's path setup but before Samsung sets duration and starts the animator.

## V4 → V5 correction

V4's exact-key string equality check treated the selected range key as if it had to equal the transition key. The log demonstrated that this assumption was false for normal transitions. More importantly, a callback that only edits the range-derived auxiliary list still loses whenever H2's exact-key mapping exists.

V5 uses two exact timing points:

- Exact key already exists: replace its value before H2 proceeds; key ordering is unchanged.
- Exact key absent: wait for the nested range expansion to return, which means H2 has completed its `findFirst()` key selection; insert the exact mapping before H2 resumes at `getOrDefault`.

The mapping is restored immediately after H2 returns. The original runner retains the same list reference, so it does not require the temporary map entry to persist.

## Mathematical notes

- The easing engine solves the parametric Bézier x coordinate for elapsed-time input and then evaluates y; it does not misuse input progress as the Bézier parameter.
- A bracketed Newton solver is used for fast convergence, with bisection preserving a robust bracket in flat-derivative regions.
- The derivative of each coordinate is checked analytically by locating the minimum of its quadratic on `[0,1]`.
- Zoom ratio uses logarithmic interpolation to preserve multiplicative behavior.
- The ValueAnimator fallback maps desired exponential ratios back into linear integer-animator fractions.
- The native schedule is quantized to Camera17's exact float×1000/truncate integer domain; duplicate levels coalesce delays and terminal zero-delay behavior is retained.

## External API contracts consulted

- libxposed Hooker and Chain APIs: the interceptor calls `proceed()` and continues post-processing within the same intercept callback. The chain must not escape that callback.
- Android Looper API: `getMainLooper()` identifies the app's main looper; V5 uses identity comparison to gate UI-owned map mutation.
- Android ValueAnimator API: `setInterpolator(TimeInterpolator)` supplies the elapsed-fraction mapping; V5 does not mutate animator duration or values.
- Android LinkedHashMap API: insertion order is defined; replacing an existing mapping does not reorder it in an insertion-ordered map.
- Java Map API: `getOrDefault` returns the mapped value when the key exists, otherwise the supplied default value.

Reference URLs:

- https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.Hooker.html
- https://ahmoze.github.io/libxposed-api/io/github/libxposed/api/XposedInterface.Chain.html
- https://developer.android.com/reference/android/os/Looper
- https://developer.android.google.cn/reference/android/animation/ValueAnimator
- https://developer.android.com/reference/java/util/LinkedHashMap
- https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/Map.html

## Explicit unknowns

- Whether every Samsung Camera build named `17.x` retains the same class names, signatures, method order, fields, and semantics.
- Whether a second Samsung model uses a byte-identical or behaviorally equivalent Camera17 implementation.
- Whether a device chooses the sample-list path or `ValueAnimator` fallback for each transition.
- Whether all generated schedules lead to visible smoothness under real sensor switching, HAL latency, thermal load, and preview scheduling.
- Whether a third-party/vendor camera app can use this adapter. It cannot without a separate adapter matching that app's internal contract.
