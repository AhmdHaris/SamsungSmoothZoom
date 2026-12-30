# Camera 16.x / 17.x Universal Cubic + Full Observer TESTING contract

Version: `0.5.0-compat.3` (`versionCode=22`)

## 1. Scope and routing rule

This release uses the numeric `versionName` major/minor family, not an exact-version whitelist.

| Installed package `versionName` | Router mode | Samsung-internal adapter/observers | Generic Camera2 / Choreographer observers |
|---|---|---|---|
| `15.*` | `CAMERA15_LOCKED` | None | None |
| `16.*` | `UNIVERSAL_CUBIC_TESTING` | Camera 16 observer candidates + Camera 17 reference adapter and observers attempted | Attempted |
| `17.*`, minor other than `5` | `UNIVERSAL_CUBIC_TESTING` | Same combined test lane | Attempted |
| `17.5.*` | `OBSERVER_ONLY` | None | Attempted |
| `18.*` and later | `OBSERVER_ONLY` | None | Attempted |
| malformed / unreadable / wrong package / older than 15 | `UNSUPPORTED` | None | None |

The package must be `com.sec.android.app.camera`. The parser reads numeric `major` and `minor` from `PackageInfo.versionName`. The remaining numeric components and an optional suffix do not select the lane. The whole `17.5` minor family is excluded, not only `17.5.00.80`.

This is the requested experiment policy. It is **not** a Samsung compatibility statement. For example, public APK catalog entries list `16.5.00.55`, `16.5.03.2`, `17.0.00.85`, and `17.5.00.80` as distinct releases of `com.sec.android.app.camera`; their existence validates the need to parse version families, but does not validate the internal DEX layout. Reference sources are listed in `SAMSUNG-CAMERA-VERSION-RESEARCH.md`.

## 2. What the test lane installs

The router enters `installUniversalCubicTesting()` for every `16.*` build and every `17.*` build except `17.5.*`.

1. **Camera 16 observer bundle:** `HookTargets.all` (79 source targets derived from Camera `16.0.00.74`). `CameraHookInstaller(..., enableCustomCurveInjection=false)` calls the original Samsung methods and records the same lens/zoom/preview/request context, but the legacy Camera 16 curve-list replacement is expressly disabled.
2. **Universal Cubic adapter:** `Camera17CubicCurveHook` attempts the Camera `17.0.00.43` reference contract. It checks the runtime classes, fields, method signatures, constructor shape, sample object, runner, and helper before registering the four mutation/runner hooks. Failure is open: the Samsung method proceeds and the native curve is retained.
3. **Camera 17 zoom observers:** six reference targets are attempted individually.
4. **Camera 17 transition/preview/Maker observers:** sixteen reference targets are attempted individually. The shared public `CameraManager.getCameraCharacteristics(String)` target is de-duplicated because the Camera 16 bundle already registers it.
5. **Camera 17 lens-selection observer:** one reference target is attempted. It observes state; it does not select a physical camera.
6. **Platform observers:** two Camera2 metadata observers and one Choreographer observer are installed through the Camera 16 observer installer.

The raw source target accounting is 79 + 4 + 6 + 16 + 1 + 3 = 109. One of the sixteen Camera 17 transition targets is the same public `CameraManager.getCameraCharacteristics(String)` method already registered by the Camera2 observer, so that target is deliberately skipped as a duplicate. The expected maximum unique registration count is therefore 108; actual `installed/skipped/failures` depends on the APK's runtime symbols. Individual `target_registered`, `not_found`, `target_failed`, `contract_rejected`, and component summary records matter more than a single total. A hook count is not proof of Cubic consumption.

## 3. Runtime mutation boundary

- The old Camera 16 curve injector is disabled in this lane.
- Only `Camera17CubicCurveHook` may attempt to modify the zoom curve path.
- The adapter is force-enabled in memory for the test lane even when the saved `camera17.enabled` value is false. It does not persist or overwrite that saved preference.
- The adapter still requires a usable remote configuration, eligible zoom category, main-thread transition, valid endpoints, sample-path gate or exact fallback identity, and a valid generated schedule.
- A missing class/member, contract mismatch, invalid schedule, stale transition, or gate failure must fail open and leave Samsung's native zoom path in place.
- No forced physical lens selection, Camera2 request mutation, camera-ID mutation, HAL change, AF/AE/OIS/EIS change, or Samsung lens-policy override is introduced.

**Important provenance:** the Camera 16 observer target mapping is derived from `16.0.00.74`; the Universal Cubic adapter and Camera 17 observer names are derived from `17.0.00.43`. The source archive does not contain a DEX audit for every Camera 16/17 APK. The version-family rule deliberately tries the adapter on all in-scope versions, but runtime reflection only proves structural matching, not semantic equivalence. The first physical-device log is therefore required before calling any non-reference build compatible.

## 4. Fast one-shot log design

A test session starts with a diagnostic `runId` of the form `UC-<wallMs>-<monoNs>-<pid>`. After `TraceLog.beginDiagnosticSession(runId)`, every SSZ trace line carries:

- a global monotonic sequence number;
- wall-clock milliseconds;
- `System.nanoTime()` monotonic timestamp;
- thread ID and thread name;
- the same diagnostic `runId`;
- source area/tag and event payload.

Camera hook threads do not write files. They enqueue a formatted event to a bounded in-memory queue (`8,192` pending records); a dedicated `SSZ-TraceLogger` thread drains batches of `128` to Logcat and the libxposed logger. The in-memory snapshot is also bounded. Queue overflow increments `pendingLogDrops`, which is reset at the beginning of a new diagnostic session and printed in the installation summary. This makes the count a per-run signal rather than a lifetime process counter.

The app's LSPosed reader is separate and read-only. It reads the newest `/data/adb/lspd/log/verbose_*.log` using a 4 MiB tail/read cap, filters to the camera UID/PID and explicit LSPosed client/package correlation, parses up to 10,000 records, and uses a bounded root timeout. It does not clear or modify LSPosed logs. Generic `CameraService` messages that merely mention the package are not sufficient to be attributed to the camera process.

## 5. Required event sequence for Cubic proof

### Sample-list path

A strong positive trace should show, for the same transition ID and `runId`:

1. `transition_gate ... reason=none` (or absence of a non-success gate after configuration is captured);
2. `schedule_generated ... space=log_ratio`;
3. `sample_map_override=installed`;
4. `sample_map_override=restored` after the original `ZoomView.H2` returns;
5. one or more `runner_sample_dispatched` records for the registered replacement list;
6. `runner_sequence_completed`.

`sample_map_override=installed` alone is not enough. The asynchronous runner must be tied to the exact injected `ArrayList` and its sample events must match the expected monotone quantized schedule.

### ValueAnimator fallback path

A strong positive trace should show, for the same transition:

1. `fallback_interpolator=applied`;
2. `fallback_animator_start_observed ... started=true`;
3. no later identity or cancellation mismatch that invalidates the transition.

The fallback mapper converts the same desired log-ratio trajectory into the linear fraction expected by the existing integer `ValueAnimator`; see `UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md`.

Neither path alone proves displayed-frame smoothness. Preview and lens telemetry must be correlated with the same transition. Choreographer callbacks report UI-thread cadence, not SurfaceFlinger presentation or camera-buffer delivery.

## 6. One-shot test scenario

Use the target regression sequence, not the ordinary Wide-to-Ultra-Wide transition:

1. Start with the rear camera and a stable preview.
2. Zoom upward to the maximum supported magnification.
3. Let Samsung perform its normal physical-lens handoff. Do not force or select a Camera ID.
4. After the preview returns, zoom down continuously toward `0.5x`.
5. Capture any visible pause/jump and the approximate UI point where it happens.
6. Immediately export **Data → Refresh LSPosed log → Export filtered log**. Keep the exported text untouched.

For one-shot diagnosis, preserve all records carrying the run ID and adjacent package/client records. The first pass should determine which of these classes applies:

- adapter structural contract rejected;
- hook target missing/signature mismatch;
- adapter transition gate rejected;
- schedule/quantization/object construction failed;
- exact sample-map override not reached;
- override reached but runner did not consume the list;
- fallback animator was not the expected `ZoomView.w` object;
- Cubic was consumed, but the observed post-lens-switch preview still stuttered.

## 7. Evidence levels

| Evidence | What can be concluded |
|---|---|
| Family router selected test lane | The policy parsed the requested major/minor family. No adapter compatibility conclusion. |
| Runtime class/member contract passed | The expected structural API exists. Not proof of identical semantics. |
| Observer registered | That observer's reflected method was hooked. Not proof that it was called. |
| Schedule generated | Mathematics and sample conversion succeeded for the transition. Not proof Samsung consumed it. |
| Map override + runner samples + completion | Strong evidence the generated sample list reached and ran through the observed Samsung runner. Not proof of actual displayed frames. |
| Fallback applied + animator started | Strong evidence the exact animator received the fallback interpolator and started. Not proof of preview frame continuity. |
| Cubic path + stable correlated preview | Device-session evidence that the tested build executed Cubic without the observed stutter in that scenario. It does not establish universal compatibility across other APKs/devices. |

## 8. Validation boundary

The source-only Kotlin smoke harness validates the version policy, parser, Bézier solver, trajectory, quantization, schedule duration, endpoints, and sample/fallback parity. The complete Android Gradle build, Android unit tests, Vite production build, Samsung DEX review across all APK versions, and physical-device tests are not performed by this source-generation step. The user builds the APK and supplies the first device log for runtime diagnosis.
