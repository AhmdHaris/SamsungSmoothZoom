# Changelog

## v0.5.6-material-container-delete-alert

- Replaced the profile editor's local `AnimatedContent` slide/fade with Mochi 0.8.5 `MochiNavHost` navigation. Each Zoom In, Zoom Out, and Lens Transition catalog card registers a stable `mochiNavSource` key and opens its editor with `MochiPageTransition.MaterialContainerTransform` (`push(route, transition, from = key)`). The reverse morph returns to the originating card.
- Unified profile detail navigation and Android system Back/predictive Back in the app-level `MochiNavigator`. The existing previous-tab history handler runs only after the profile route has been popped; the shared app header remains part of the root route during the card morph.
- Replaced the custom saved-profile delete window with Mochi's native iOS `MochiDialog` alert. Cancel dismisses without mutation; Delete uses `MochiDialogActionRole.Destructive` and removes only the saved snapshot, leaving the active configuration unchanged.
- Replaced the custom Reset Tuning panel with a native Mochi destructive alert. The Zoom screen action is now labelled `Reset Profile`; the alert clearly states that tuning returns to shipped defaults while theme preference and separately saved named profiles remain untouched.
- Bumped app/module metadata to versionCode 29 / `0.5.6-material-container-delete-alert`.
- Direct v0.5.5-to-v0.5.6 comparison: all 46 Kotlin files under `hook/`, `engine/`, and `lens/` remain byte-identical (see `docs/PROTECTED-CAMERA-SOURCE-DIFF-v0.5.6.txt`).
- Mochi 0.8.5 navigation/dialog API signatures were checked against the pinned upstream tag. Android Gradle/Compose compilation and physical-device rendering were not run in this environment; no APK is included.

## v0.5.5-ios-controls-sample-warning

- Replaced Foundation `BasicText` inside shared Mochi action buttons with Mochi `Text`, so button labels inherit the active iOS Light/Dark foreground color instead of rendering black on dark tonal surfaces.
- Replaced hand-drawn curve preset circles/checkmarks with native `MochiRadioButton` controls and proper radio-group semantics; Appearance mode now uses the same iOS radio selection treatment.
- Kept Lens Transition on native `MochiSwitch` inside `MochiListRow`.
- Added a native Mochi iOS alert before committing a changed sample interval. The alert explains that users unsure of the setting should keep the default `16 ms`; the user can restore that default, apply the selected value, or dismiss and discard the uncommitted change.
- Re-verified and retained the renderer policy: `MochiGraphicsLevel.Extra`; `forceGlsl=false`; `glslEnabled=true` for the supported fallback path; `legacyFullLiquidGlass=true` for GLES refraction on supported Android 10–12 devices; and `pureBlackDark=true` for the dark appearance.
- Updated app/module metadata to versionCode 28 / `0.5.5-ios-controls-sample-warning`.
- Direct v0.5.4-to-v0.5.5 comparison: all 46 Kotlin files under `hook/`, `engine/`, and `lens/` are byte-identical (see `docs/PROTECTED-CAMERA-SOURCE-DIFF-v0.5.5.txt`).
- Android Gradle/Compose compilation and physical-device rendering were not run in this environment; no APK is included.

## v0.5.4-ui-navigation-refinement

- Moved Gradient Blur to the actual fixed top header: each tab scrolls beneath it, and the same Mochi scroll progress drives the header fade and content blur.
- Replaced manually swapped root-tab content with `MochiTabScaffold`, using Mochi's retained page state and spring-driven tab transitions.
- Added a previous-tab history handler so Android Back and committed predictive-Back gestures return to the previous tab; Back from a curve detail returns to the Zoom list first.
- Replaced the custom legacy-looking curve back capsule with Mochi's native `MochiBackButton`.
- Added a directional spring transition when opening and closing a curve-profile detail.
- Fixed the app's renderer default at `MochiGraphicsLevel.Extra`, the highest public Mochi graphics level.
- Bumped app/module metadata to versionCode 27 / `0.5.4-ui-navigation-refinement`.
- Camera hook, engine, lens and routing source remains protected and unchanged.


## v0.5.3-ios-reveal-progressive-ui

- Unified Light/Dark circular reveal with Mochi's shared theme transition controller; reveal starts at the root center.
- Switched iOS top edge material to progressive Gradient Blur and enabled Mochi scroll-edge blur on scroll screens.
- Moved Curve Test beside the Bézier graph, added Stop behavior, and retained the same mathematical evaluator for the moving marker.
- Reduced the visible App Event Log viewport to four rows with internal scrolling; retained stored log/export behavior.
- Added saved-profile deletion with confirmation; deleting a snapshot does not mutate the active configuration.
- Kept all 46 hook/engine/lens Kotlin files byte-identical to v0.5.2.
- Gradle compilation and device rendering remain unverified in this environment.


## v0.5.2-curve-catalog (versionCode 25) — iOS curve catalog and Cubic core refactor

- Replaced the crowded Curve editor with a profile catalog: Zoom In, Zoom Out, and Lens Transition now open focused detail screens with curve graph, presets, duration, preview, and per-profile reset.
- Removed decorative wallpaper-style image/gradient backgrounds. The application canvas uses a fixed semantic iOS-inspired Light/Dark palette; content surfaces use solid grouped-list treatments.
- Removed the experimental optical `SszLiquidGlassSlider` and its pointer math. Restored the original Mochi `MochiSlider` interaction for duration and sample-interval settings.
- Refactored Universal Cubic into explicit polynomial, analytic monotonicity, safeguarded inverse solver, logarithmic zoom trajectory, deterministic sample timeline, and schedule-validator components while preserving the public facade used by the camera adapter.
- Kept Mochi `0.8.5`, iOS-look floating navigation/modal chrome, and fixed `MochiGraphicsLevel.High`. No wallpaper-derived Monet palette is used by the application canvas.
- Preserved the Camera 15 lock and Camera 16/17 family-testing policy. Camera hook targets, version router install bodies, Samsung observers, lens tracking, Camera 16 legacy injector, Camera 17 quantizer/map override, and runtime adapter call sites remain protected.
- Updated app/module metadata and Linux/Windows build output names to `0.5.2-curve-catalog` (`versionCode=25`).
- APK is not included. Full Android Gradle/Compose compilation and physical-device rendering remain unverified in this source-only handoff.

### Validation boundary

- Native UI and family-policy structural verifiers: **PASS**.
- Protected baseline verifier: **PASS** for 11 protected files and the Camera 16/17 installer/runtime-contract bodies.
- Pure Kotlin compatibility/math harness: **40,004** independent Bézier comparisons and **30,015** sample-list/ValueAnimator parity comparisons passed; routing, parser, trajectory, quantization, and sample-schedule checks passed.
- These checks do not replace Android Gradle compilation, Compose semantic compilation, APK packaging, or device/GPU testing.

## v0.5.1-mochi.2 (versionCode 24) — Cubic editor and optical slider restoration

- Restored a direct-manipulation Bézier graph editor for Zoom In, Zoom Out, and Lens Switch profiles.
- The curve graph uses the parametric cubic control polygon; the animated test marker evaluates `UniversalCubicBezier.transform` with a `LinearEasing` wall clock, so the preview uses the same inverse-Bx/By easing function as the adapter without double-easing time.
- Control-handle movement rejects non-finite or runtime-invalid candidates. Numeric P1/P2 controls remain available for precision editing.
- Added per-profile Reset Profile and a confirmed Reset All Tuning to Default action. Reset preserves the selected theme and does not mutate separately stored named profiles.
- Replaced conventional Mochi sliders in curve/schedule settings with an SSZ optical slider. Its moving thumb is a real `MochiGlassSurface` using the shared backdrop, not a fake blur overlay.
- Fixed Mochi graphics at `MochiGraphicsLevel.High`; migrated stored Mid/Extra selections and disabled legacy glass toggles to the fixed High policy. Removed Graphics Quality and renderer switches from Appearance.
- Camera hooks, compatibility routing, Cubic adapters/solvers, observers, lens tracking and injector files are unchanged from v0.5.1-mochi.1.
- APK is not included. Full Gradle/Kotlin compilation and device/GPU profiling remain the user's build/test step.


## v0.5.1-mochi.1 (versionCode 23) — Native Mochi Compose UI

- Replaced the React/WebView application renderer with Native Jetpack Compose.
- Integrated Mochi Compose, iOS look and Lucide icon artifacts, all pinned to `0.8.5`.
- Set the premium graphics default to `MochiGraphicsLevel.Extra`; enabled GLSL fallback and legacy full Liquid Glass where supported; left `forceGlsl=false` so AGSL remains the Android 13+ default.
- Added Home, Zoom, Appearance and Data/Diagnostics native screens with Mochi glass surfaces, spring tab navigation, grouped settings, sliders and switches.
- Reworked the Activity UI host so camera status polling, package fingerprint collection, LSPosed log reads and root restart work stay off the UI thread.
- Reduced status-driven UI invalidation: heartbeat timestamps are retained internally; Compose state is published for meaningful status changes and connection transitions rather than every heartbeat.
- Removed WebView/React/Vite/npm and external Liquid Glass registry tasks from the Android build graph.
- Preserved compat.3 Camera 15 lock, Camera 16.x / Camera 17.x except 17.5.x Universal Cubic test policy, Full Observer suite, runtime guards and mathematical implementation.
- No APK was built or included. Kotlin/Gradle compilation and on-device GPU/frame-pacing validation remain the owner's build/device checks.

## v0.5.0-compat.3 (versionCode 22) — Camera 16.x / Camera 17.x Universal Cubic TESTING + FULL OBSERVER

- Replaces exact-version / Camera-16.5-only policy with the requested family policy: every Camera 16.x build and every Camera 17.x build except 17.5.x enters `UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER`.
- Camera 15 remains `CAMERA15_LOCKED` across all 15.x builds. Camera 17.5.x is explicitly excluded from Cubic and Samsung-obfuscated hook bundles; it receives generic read-only Camera2/Choreographer observers only. Camera 18+ remains generic observer-only.
- All Camera 16/17 test-lane versions attempt the same guarded Camera 17.0.00.43 reference adapter. The 79-target Camera 16 observation suite, six Camera 17 zoom targets, sixteen Camera 17 transition/preview/Maker targets, and one lens-selection target are attempted. Camera 16's legacy curve-list injector is OFF in this lane.
- Universal Cubic is force-enabled in memory in the testing lane even when the saved `camera17.enabled` value is false; saved preferences are preserved.
- Version routing parses numeric major/minor fields and accepts normal four-segment Samsung version names plus a trailing build suffix. It no longer treats exact APK version equality as a compatibility whitelist.
- Strengthens the Bézier inverse solver with safeguarded Newton-Raphson and a 48-step bisection tail. The solver checks the analytic minimum of the quadratic derivative for both x(t) and y(t), preserves endpoints, and rejects non-monotone easing profiles.
- Adds mathematical parity tests ensuring the sample-list trajectory and ValueAnimator fallback share the same log-ratio curve, including zoom-in and zoom-out over wide ratio ranges.
- No APK was built. This release artifact is a source project for the user to build and test.

### Validation boundary

- Compatibility-core Kotlin smoke harness: **40,004 independent Bézier reference comparisons passed**, along with version-family routing, parser, trajectory, quantization, and duration checks.
- The full Android Gradle project was not built and no APK was produced. No physical Camera 16.x/17.x device test is claimed. Runtime DEX mappings on versions other than the supplied reference builds remain to be verified by the user-provided one-shot logs.

## v0.5.0-compat.2 (versionCode 21) — Camera 16.5 Universal Cubic TESTING + FULL OBSERVER

- Adds a dedicated numeric `16.5.x` compatibility lane named `UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER`; it is never reported as verified or healthy.
- Attempts the Camera 17 Universal Cubic adapter against its guarded runtime structure on Camera 16.5.x. The Camera 17 class/member names remain reference candidates, not a verified Camera 16.5 DEX mapping. Any contract rejection fails open and leaves Samsung's native curve untouched.
- Installs the full Camera 16.0.00.74-derived 79-target observation bundle for Camera 16.5.x, but explicitly disables the legacy Camera 16 curve-list replacement. The same bundle adds the generic Camera2 topology and Choreographer observers; their three registrations are now included in experimental coverage counts.
- Attempts all six Camera 17 zoom observers, sixteen transition-observer targets, and the Camera 17 lens-selection observer. The duplicate public `CameraManager.getCameraCharacteristics(String)` target is deliberately deduplicated because the Camera 16 bundle already installs the identical Android method; Core2 logical/physical characteristic supplier targets remain active.
- Keeps camera 15 locked, exact Camera 16.0.00.74 on its original Camera 16 path, exact Camera 17.0.00.43 on its original Camera 17 path, and other unverified versions observer-only.
- Adds a diagnostic run ID to every SSZ trace event after the experimental run begins. The bounded asynchronous logger now holds up to 8,192 pending events and drains in batches of 128; dropped events are reported in the install summary.
- Expands the read-only LSPosed filtered-log export window from 1 MiB / 2,000 records to 4 MiB / 10,000 records, so a single export is more likely to retain the install summary and the complete max-zoom → lens-handoff → zoom-out diagnostic run.
- Automatically attempts Cubic in the Camera 16.5 test lane: the adapter is force-enabled in memory after its guarded contract check, even if the saved `camera17.enabled` preference is OFF. The UI shows `AUTO ON · TESTING`; the saved preference is neither overwritten nor persisted. Exact Camera 17 retains its original opt-in behavior.

### Validation boundary

- Compatibility/math/parser smoke harness: **40,004 independent Bézier comparisons passed**; compatibility policy, parser, trajectory law, quantization, and schedule checks passed.
- The full Gradle unit-test/build could not run in this environment because the checksum-pinned Gradle Wrapper JAR was absent and `raw.githubusercontent.com` was not resolvable. Vite/TypeScript production checks could not run because npm dependencies and the retained Liquid Glass component snapshot are absent from the archive and the environment could not fetch them.
- No APK build, Camera 16.5 DEX audit, or physical-device test is claimed. This is a full-source experimental iteration, not a tested binary.


## v0.5.0-compat.1 (versionCode 20) — explicit compatibility and forensic reader

- Uses the user-confirmed `SamsungSmoothZoom-LensSwitch-Animation-Experiment-0.1.1-FULL-SOURCE.zip` / 24 December 2026 20:14 WIB local build as the input baseline.
- Adds explicit `CAMERA15_LOCKED`: no Camera feature hooks, Samsung observers, generic telemetry observers, cubic injection, or remote configuration after version detection. The pre-existing `ContextWrapper.attachBaseContext` bootstrap remains solely for context/version discovery and proceeds the original method unchanged.
- Keeps Camera 16 exact `16.0.00.74` and Camera 17 exact `17.0.00.43` adapters separate. The `installCamera16()` and `installCamera17()` function bodies remain byte-identical to the input baseline.
- Routes unverified Camera 16+ builds to only generic Camera2 metadata and runtime-discovered Choreographer observers; no Samsung obfuscated hooks or cubic adapter.
- Adds read-only camera package version/signer/DEX diagnostics. No trusted signer/DEX digest pins are claimed until independently sourced and reviewed.
- Adds a distinct LSPosed verbose reader and Liquid Glass panel. It filters by Camera UID, Camera PID mapping, and exact LSPosed client/package correlations; no LSPosed clear/delete is available.
- Keeps APP EVENT LOG separate. Existing Clear control applies only to app-owned events.
- Adds tests for Camera 15 locking, exact adapter registry decisions, parser filtering/PID reuse, observer-only health state, independent Bézier reference checks, Camera 16 vs Camera 17 trajectory laws, and the max-zoom/lens-handoff/0.5x transition correlator scenario.
- Does not claim the synthetic transition test proves physical lens switching, preview-buffer continuity, or a device-level stutter fix.

### Validation boundary

- Protected Camera 16 / Camera 17 / Lens Core source hashes compared byte-identically with the 0.1.1 baseline.
- `installCamera16()` and `installCamera17()` router bodies compared byte-identically.
- Core Kotlin harness and actual uploaded LSPosed verbose sample checks are reported separately from Android Gradle/Vite builds.
- Full Android Studio build and device test status must be reported from the user's build environment; source packaging is not a build result.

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

## 0.1.1
- Removed invalid `PreviewAnimationLayerView.startSeamlessLensChangingAnimation` / `mSeamlessAnimator` target.
- Added read-only Camera 17 `d8.a.a()` branch-6 lens-selection observer.
- Added a branch-6 `onLensSelect` marker and a runtime-gated Lens Switch profile selector for the existing Camera 17 `ZoomView.H2(II)V` curve path.
- Static DEX confirms `vc.j.V()` invokes a registered callback directly; actual callback-to-H2 thread correlation remains a device-runtime validation gate.
- Default OFF; no Camera 16 hook or baseline v0.5.0 files changed.

## Lens Switch Experiment 0.1.1 — development-only, not a release
- Replaced the disproven Camera 16-era snapshot animator target with a read-only Camera 17.0.00.43 `d8.a.a()` branch-6 (`onLensSelect`) observer.
- Added an opt-in profile selector around the existing Camera 17 `ZoomView.H2(II)V` transition adapter; default remains OFF.
- Corrected DEX field validation: `d8.a.c` is declared as `java.lang.Enum`, while branch 6 checks it as runtime type `l9.j0`.
- Documented the `vc.j` preprocessing and `ba.n` UI-thread settings-notification path; the final listener-to-H2 correlation remains a runtime gate.
- Explicitly records that LensSwitchTracker/LensHandoffPlanner/Camera2 adapters are not yet wired into runtime and do not provide physical-camera control or FOV compensation.
- This experiment is not v0.6.0. No APK build or device validation is claimed.
