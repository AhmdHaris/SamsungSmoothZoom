# Changelog

## v0.5.0 (versionCode 17) — Camera 17 Cubic first feature release

- Exposes the V5.1 Camera 17 Cubic Bézier implementation to users through the existing Liquid Glass Zoom page, labeled **EARLY ACCESS**.
- Keeps Camera 17 custom zoom OFF by default; users explicitly enable the independent `camera17.enabled` switch after the exact `17.0.00.43` adapter is detected.
- Restores the legacy Camera 16 `CubicBezier.kt` byte-for-byte from the FIX1 baseline and moves the high-precision V5.1 solver to `UniversalCubicBezier.kt`.
- Keeps the Camera 17 native runner, quantizer, exact-key injection/restoration, Maker callback, fallback mapping, Camera2 requests, and Samsung physical-lens policy unchanged.
- Keeps the Liquid Glass React/WebGL2 visual implementation unchanged; only the app-version labels and existing feature badge text are updated.
- Adds a first-release user guide, explicit support boundary, runtime-evidence summary, and post-release stabilization plan.
- Bumps app/module version to `0.5.0` / versionCode `17` and updates build output filenames.

### Validation boundary

- Source-integrity checks include the FIX1 Camera 16 helper hash and all previously protected Camera 16 core hashes.
- V5.1 runtime evidence shows native sample-list consumption in one user test session; it is not cross-device or frame-pacing proof.
- Full Android Gradle/Vite build and physical-device validation of this v0.5.0 source still require the project owner's build environment and device.

## Camera 17 zoom-transition forensics V3 (v0.4.1, source-only)

- Expanded Camera 17 from 19 to **22 read-only observer targets**: retained six zoom observers, added `CamCapability$1.a()` logical characteristics and `b(String)` physical characteristics supplier observers, and retained the `CameraManager.getCameraCharacteristics(String)` result observer alongside the 13 Maker/state/Camera2 preview observers.
- Verified the two Core2 supplier methods in the pinned `17.0.00.43` DEX. They cover the logical/physical characteristics cache path; the underlying CameraManager hook records actual framework lookups.
- Armed each `p8.n1.e(float)` zoom-target correlation marker before the original callback so nested Maker setting calls can be observed afterward. Wrapped observer bookkeeping so a tracing exception does not prevent the original camera method from proceeding.
- Added a bounded zoom transition correlator: six-frame prebuffer, four pending windows, twelve post-result frames per transition, and three consecutive frame numbers required to confirm an output-metadata plateau.
- Plateau detection uses result-side metadata only (`resultCameraId`, result zoom, result crop, active physical ID, focal length). Request echo is retained as separate context and cannot alone mark a transition as settled. When available, the observed `onCaptureStarted` callback time is preferred over `onCaptureCompleted` callback time to reject frames already observed in flight before the marker; the fallback is explicitly callback-order evidence, not sensor-time proof.
- Maker zoom-ratio setter association is limited to the newest pending marker and explicitly labeled as temporal / observation-order correlation, not proof of a direct causal call relationship.
- Added CameraCharacteristics metadata inventory: logical multi-camera capability, physical camera IDs, available result keys, active-physical-ID key support, timestamp source, sensor sync type, lens facing, focal lengths, active/pixel array sizes, orientation, and info version when supplied by the platform.
- Optimized idle preview instrumentation: six-frame prebuffer metadata is retained in memory without per-frame log spam; result-key and physical-result-map detail is read only while a zoom transition or generic preview sample window is active.
- Added a V3 exact-Dex/source verifier and `docs/CAMERA17-TRANSITION-FORENSICS-V3.md` describing identifier semantics, timestamp domains, bounded-buffer behavior, log interpretation, and a controlled device test plan.
- Camera 16 core files and the `installCamera16()` router body remain byte-identical to the FIX1 capability-integrated baseline.

### Validation boundary
- Camera 17 V3 exact-Dex/source verifier: **76 checks passed** against the supplied `17.0.00.43` DEX.
- Existing v0.4.1 source verifier: **81/81 checks passed**.
- Kotlin compile-smoke passed for the two observer classes and correlator using local Android / Samsung Core2 / LibXposed signature stubs.
- Synthetic reflection registration: **6/6 zoom + 16/16 transition targets = 22/22** against signature-matching stubs.
- Correlator unit scenarios: **11/11 passed**, including an explicit pre-marker capture-start callback whose result callback arrives after the marker.
- Correlator and observer contract scenarios: **10/10 passed** in a local test harness.
- Full Gradle build, React/Vite production build, and physical-device V3 runtime validation were not run. This is a source-only iteration, not a tested APK.

## Camera 17 transition-forensics source iteration (v0.4.1, source-only)

- Expanded the exact Camera `17.0.00.43` observer profile from six zoom/apply hooks to 19 read-only hooks: the original six plus 13 Maker state-queue, Maker lifecycle, and Camera2 preview start/partial/result/failure/sequence observers.
- Added bounded preview sampling windows: up to 12 frame starts, first partial result for up to 12 frames, and up to 12 total results per transition window. Added monotonic event markers; records request/result zoom, crop region, start/result timestamps, focal length, frame duration, sensor timestamp cadence, result camera ID, physical-result metadata IDs, active-physical-ID key status, and lens state when available.
- Kept Maker enum targets, Core2 `camDeviceId`, Camera2 `resultCameraId`, `physicalResultMetadataIds`, and active physical sensor ID as distinct identifiers.
- Confirmed `onCaptureStarted()` has a no-op Samsung override but retained it as an observer because Camera2 supplies a timestamp and frame number when the framework invokes it; added `onCaptureProgressed()` for bounded partial-result telemetry.
- Added an exact-Dex/source verifier and `docs/CAMERA17-TRANSITION-FORENSICS.md` with API semantics, evidence boundaries, and a controlled test plan.
- Camera 16 source core files and its router branch remain byte-for-byte unchanged relative to the FIX1 capability-integrated baseline.

### Validation boundary
- Exact Camera 17 DEX/source contract verifier: 73 checks passed.
- Existing v0.4.1 source verifier: 81/81 checks passed.
- Kotlin compile-smoke for both Camera 17 observer files and the version router passed against local Android / Samsung Core2 / LibXposed stubs.
- Synthetic reflection registration smoke: 13/13 new transition targets resolved and registered against signature-matching stubs.
- The actual Camera 17 process has not yet been tested with these 13 additional hooks; the prior user log predates this iteration and validates only the original six zoom observers.
- Full Gradle/Android APK build and real-device runtime validation were not run in this environment; do not treat this source iteration as a tested APK.

## v0.4.1 (versionCode 16) — Liquid Glass UI rebuild

### Main interface migration
- Replaced the app's launcher UI with the official Liquid Glass React/WebGL2 component system hosted in a local-origin Android WebView.
- Removed the Miuix and Android Material 3 UI dependencies and the Jetpack Compose UI implementation; no preview-only Activity remains.
- Added a restricted `SmoothZoomNative` bridge for configuration, named profiles, JSON import/export, app event logs, camera status, and confirmed camera restart.
- Replaced the top navigation links with CNDY1390 draggable WebGL2 Liquid Glass Bottom Tabs, pinned to npm package `liquid-glass-surfaces@0.1.0-rc.0`.
- Synced the tabs' Canvas backdrop with the effective System/Light/Dark theme and the app accent; refreshes after theme, viewport, and scroll changes, and releases the WebGL instance on unmount.
- Added `touch-action: none` to the drag surface and safe-area-aware content clearance for the floating bottom bar; kept an accessible CSS navigation fallback when WebGL2 is unavailable.
- Moved all first-run Liquid Glass source installation and React production bundling into the Gradle `preBuild` dependency graph.
- Added build-time and runtime checks that reject incomplete UI bundles instead of displaying setup instructions or silently packaging a placeholder.
- Removed the old `designSystem` selection while continuing to ignore that legacy JSON key during import; System / Light / Dark appearance preference remains.
- Preserved the camera engine, hook targets and observer code. The only previously authorized hook compatibility adapter remains `args.toTypedArray()` at the existing engine-context call.

### Validation boundary
- Static source verifier: 70 checks passed after the UI rewrite.
- React TypeScript/TSX syntax was parser-checked, including the new bottom-tab controller; the production typecheck/bundle was not run in this environment because npm dependencies could not be downloaded.
- Android Gradle compilation and target-device WebView/WebGL2 validation remain unverified because this environment has no Android SDK or Gradle distribution.

### Original v0.4.1 feature notes

### UI and user experience
- Replaced the always-green static Home status indicator with a camera-process heartbeat state.
- Added API 34+ sender identity validation using the source package and UID.
- Propagated Camera2 metadata and Choreographer observer registration failures into the live status model, preventing false-green health state.
- Added an 8-second heartbeat expiry so a stopped camera process is not shown as connected indefinitely.
- Registered the status receiver only while the companion app is visible, avoiding periodic background app wake-ups.
- Added a clear unsupported-status state below Android 14 without disabling the existing camera hooks.
- Made the Bézier curve, handle outlines and preview marker theme-aware for light and dark appearances.
- Added a confirmed Reset to Default action for zoom/lens tuning; preserves appearance settings and separately saved profiles.
- Added Telegram and GitHub project links to Home.

### Build and release workflow
- Bumped app version to `0.4.1` / versionCode `16`.
- Added secure optional Release signing from ignored `signing.properties`.
- Build scripts now always run unit tests and build Debug; they build/copy Release only when signing is configured.
- Added release-signing, keystore-backup and signature-switching documentation.
- Added v0.4.1 status and UI regression test coverage.

### Core camera behavior
- Preserved the v0.4.0 native curve replacement boundary, eligibility gates, custom sample generation, native fallback and observer traces.
- Added a pass-through `ContextWrapper.attachBaseContext` hook for status-context capture. It does not change method arguments or return values.
- No change to Camera2 requests, HAL state, physical camera selection, Auto Lens policy, AF/AE or OIS/EIS.

### Validation note
- Static/source checks and portable tests are reported in `docs/SOURCE-VALIDATION-v0.4.1.md`.
- Full Android Gradle build and target-device heartbeat/UI regression remain pending because the authoring environment has no Android SDK Platform 37.1 or cached Android build dependencies.

## v0.4.0-demo1 (versionCode 15)

### Active custom zoom demo
- Replaces the result of Samsung `ZoomCurveData.getZoomCurveDataList(int,int)` only when the opt-in engine is enabled and the surrounding `ZoomView.startZoomTransition()` context is verified.
- Constructs Samsung `C2.w` sample objects through the inspected public `(float,int)` constructor.
- Applies cubic Bézier time easing by solving x(t) before evaluating y(t).
- Adds independent zoom-in and zoom-out durations and Bézier control points.
- Adds configurable sample interval (4–100 ms).
- Adds monotonicity, endpoint, delay, count, constructor, field-type, and readback validation.
- Preserves native curve as fail-open fallback; custom engine defaults OFF.
- Adds final IEEE-754 ULP correction to ensure Samsung's float-to-int conversion reaches the requested final zoom level exactly.
- Separates native and effective curve summaries in the retained observer trace.
- Retains all v0.3.11 observer hooks and archives the four raw v0.3.11 logs.

### Explicit non-goals
- Does not force physical camera IDs or alter Auto Lens Switching policy.
- Does not modify Camera2 Builder values directly.
- Does not modify AF/AE, OIS/EIS, recording profile, or physical lens overlay animation.
- Does not claim visual smoothness until tested on-device.

## v0.3.11
- Final observer baseline: transition lifecycle, Maker payload, Camera2 Builder readback, still-capture path, and remote configuration bridge.
- Added observer coverage for late scheduling/cancellation and physical-key readback.

## Progressive Blur UI candidate

- Added React/WebView-only top and bottom scroll-edge progressive blur.
- Uses five stacked CSS `backdrop-filter` layers (4px, 8px, 14px, 22px, 32px) with overlapping directional CSS alpha masks and WebKit-prefixed properties.
- Edge visibility follows document scroll position: top appears after scrolling away from the top; bottom remains visible while more content exists below.
- Overlay is pointer-transparent and layered below CNDY Bottom Tabs (z-index 45) and modal dialogs (z-index 50).
- Added a subtle theme-compatible tint; no native bitmap capture or native overlay is used.
- No CNDY renderer, WebGL shader, camera hook, zoom engine, or HookTargets source was modified.
- Build and device rendering validation are pending; this is a candidate source update, not a known-good baseline replacement.


## V4 - Universal Camera 17 Cubic Bézier Adapter
- Added device-independent log-ratio cubic Bézier schedule engine.
- Added Camera 17.0.00.43 adapter using the verified `l8.w` sample contract and Maker smooth-zoom capability gate.
- Added fail-open runtime structural checks; custom curve remains opt-in.
- Fixed V3 frame attribution by superseding older pending transitions and deduplicating frame identities.

- Added AppConfig schema 5 with isolated Camera17 opt-in, zoom-in/out Bézier profiles, and sample interval; Camera16 preferences remain separate.
- Updated Liquid Glass runtime controls to expose Camera17 curves only for the exact verified Camera17.0.00.43 profile.
- Added Camera17 ValueAnimator fallback adapter with exact `ZoomView.w` identity guard; native fallback duration is retained.

## V5 — Camera 17 exact-key Cubic Bézier injection

- Fixes V4's incorrect range-key equality assumption using Camera 17's directional covering predicates.
- Supplies the custom `from_to` schedule through H2's actual `LinkedHashMap.getOrDefault` lookup, with temporary identity-checked restoration.
- Adds quantization matching `v9.m`'s `(ratio * 1000f).toInt()` behavior, duplicate-level delay coalescing, and a distinct terminal zero-delay sample.
- Improves Bézier precision and validates monotonic x/y derivatives analytically.
- Adds a read-only `v9.m.run()` observer and stronger fallback animator start evidence.
- Keeps Camera 16 protected files and Liquid Glass rendering components unchanged.
- Device runtime and full APK build remain unverified.
