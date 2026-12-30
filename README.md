# Samsung Smooth Zoom

**Experimental smooth-zoom and transition-timing module for Samsung Camera.**

Samsung Smooth Zoom is an Android companion app and modern `libxposed` module that integrates with Samsung Camera (`com.sec.android.app.camera`) to explore custom Cubic Bézier zoom interpolation and collect zoom-transition diagnostics.

Samsung Camera ships fixed zoom-transition curves and internal scheduling behavior that vary across Camera versions. This project studies those transitions and, only where its runtime contract checks pass, experiments with replacing the easing curve in logarithmic zoom-ratio space without replacing the stock Camera app or overriding Samsung's physical lens-selection policy.

**Status:** Experimental (`v0.5.6` / `0.5.6-material-container-delete-alert`, version code `29`, package `dev.haris.smoothzoom`). Source implementation exists, but physical-device compatibility across Samsung devices and Camera versions is **UNVERIFIED**.

---

## What It Does

Samsung Smooth Zoom has two parts:

- **Companion app (`dev.haris.smoothzoom`):** A native Jetpack Compose interface built with Mochi Compose `0.8.5` (iOS look) for editing easing curves, configuring transition timing, monitoring camera process status, managing saved profiles, and inspecting read-only diagnostics.
- **Runtime module (`dev.haris.smoothzoom.SmoothZoomEntry`):** A `libxposed` API `102` module scoped exclusively to `com.sec.android.app.camera` that detects the installed Camera version family, routes to either the experimental testing lane or read-only observers, and guards every hook behind protective exception handling and runtime contract validation.

It does **not** force physical camera IDs, replace HAL/AF/AE/OIS/EIS behavior, or guarantee compatibility across every Samsung device or Camera release.

---

## Features (Confirmed in Source)

- **Three independent Curve Profiles (`Zoom` tab):**
  - `Zoom In` — acceleration profile for increasing zoom (default `650 ms`, range `100–5000 ms`).
  - `Zoom Out` — deceleration profile for decreasing zoom (default `500 ms`, range `100–5000 ms`).
  - `Lens Transition` — separate easing profile for transitions correlated with `onLensSelect` (default `300 ms`, range `100–1500 ms`). Native physical lens choice stays untouched.
- **Curve Catalog & Bézier Editor:**
  - Interactive Cubic Bézier editor with draggable `P1` and `P2` control handles and real-time monotonicity/validity checks (`VALID` / `INVALID`).
  - Built-in presets in `CURVE CATALOG`: `Linear`, `Ease In`, `Ease Out`, `Ease In-Out`, `Smooth`, and `Custom Bézier`.
  - Local curve preview (`Test curve` / `Stop test`) driven by the same mathematical solver used by the engine. Preview never sends commands to Samsung Camera.
  - Per-profile `Reset` and profile-level `TRANSITION TIMING` duration slider.
- **Engine Schedule & Lens Transition Controls:**
  - `ENGINE SCHEDULE` → `Sample interval` slider (`4–100 ms`, default `16 ms`) with a confirmation dialog (`Change sample interval?`) offering `Use Default` and `Apply Change`.
  - `LENS TRANSITION` → `Apply transition curve` toggle (`lensTransitionCurveEnabled`). Applies the `Lens Transition` curve timing only, with no forced lens switch.
- **Restore & Reset Safety:**
  - `RESTORE` → `Reset Profile` opens a destructive confirmation alert (`Reset profile settings?`) returning Zoom In, Zoom Out, Lens Transition, durations, and sample schedules to shipped defaults while leaving theme mode and saved named profiles untouched.
- **Appearance (`Appearance` tab):**
  - Fixed iOS-inspired semantic palette (`Follow system`, `Light`, `Dark`) with Mochi pure-black dark canvas and circular reveal transition.
- **Diagnostics & Data (`Data` tab):**
  - `LSPOSED FORENSICS`: manual, read-only tail reader and filtered exporter for `/data/adb/lspd/log/verbose_*.log` scoped to Samsung Camera.
  - `APP EVENT LOG`: bounded in-app log viewport with `Export` and `Clear app log` actions.
  - `CONFIGURATION`: JSON `Export config` / `Import config` (schema versions `1–5`), named profile snapshots (`Save current profile`, tap to load, `Delete` with destructive confirmation).
- **Home Monitoring (`Home` tab):**
  - `CAMERA PROCESS`: live heartbeat and hook summary (`Connection`, `Runtime mode`, `Hooks installed`, `Hooks skipped`, `Observer failures`, `Config bridge`).
  - `BUILD IDENTITY`: asynchronous, read-only APK signer and combined `classes*.dex` SHA-256 fingerprint (`Refresh package fingerprint`). Used as evidence only; never selects a hook.
  - `NATIVE CAMERA CONTROL`: explicit root action `Restart Samsung Camera` (`am start --user current -S -W`).

---

## What's New in v0.5.6

`v0.5.6` (`0.5.6-material-container-delete-alert`, version code `29`) is a UI-only continuation of `v0.5.5`. All 46 Kotlin files under `app/src/main/java/dev/haris/smoothzoom/{hook,engine,lens}/` remain byte-identical to `v0.5.5` (see [PROTECTED-CAMERA-SOURCE-DIFF-v0.5.6.txt](docs/PROTECTED-CAMERA-SOURCE-DIFF-v0.5.6.txt)).

- **Mochi `MaterialContainerTransform` navigation:** The `Zoom In`, `Zoom Out`, and `Lens Transition` catalog cards each register a stable `mochiNavSource` key and morph into their detail editor via `MochiNavHost` and `MochiPageTransition.MaterialContainerTransform`. Returning pops smoothly back to the originating card.
- **Unified Back handling:** Profile detail routes and Android Back / predictive Back share the app-level `MochiNavigator`. Previous-tab history runs only after the profile route stack is at its root. The shared header sits inside the root route so the card morph covers it cleanly.
- **Destructive Delete confirmation:** Deleting a saved profile snapshot under `Data` → `CONFIGURATION` now shows a native Mochi `MochiDialog` titled `Delete saved profile?` with `Cancel` and destructive `Delete`. Removing a snapshot leaves the currently active configuration unchanged.
- **Destructive Reset confirmation:** The `Zoom` → `RESTORE` action is labeled `Reset Profile` and shows a native Mochi `MochiDialog` titled `Reset profile settings?` with `Cancel` and destructive `Reset`. Theme mode and saved named profiles are preserved.
- **Version metadata update:** Bumped `versionCode` to `29` and `versionName` to `0.5.6-material-container-delete-alert`.

See [V0.5.6-CARD-CONTAINER-DELETE-ALERT.md](docs/V0.5.6-CARD-CONTAINER-DELETE-ALERT.md) and [CHANGELOG.md](CHANGELOG.md) for full details.

---

## Requirements

**Device and runtime:**

- Android `8.0` or newer (`minSdk = 26`; `targetSdk = 36`).
- Android `14` or newer (API `34+`) for live camera-process heartbeat status (`ACTION_HEARTBEAT` receiver).
- Samsung device with stock Samsung Camera (`com.sec.android.app.camera`).
- Modern LSPosed / `libxposed` framework supporting API `102` (`minApiVersion=102`, `targetApiVersion=102`, `staticScope=true`, `exceptionMode=protective`).
- Framework remote-preferences capability (`PROP_CAP_REMOTE`) for live configuration updates to the Camera process.
- Optional root access (`su`): required only for `Restart Samsung Camera` and read-only `LSPOSED FORENSICS` log reading.
- Application package name: `dev.haris.smoothzoom`.

**Building from source:**

- JDK `17` or newer.
- Android SDK Platform `37` Extension `1` (`compileSdk` release `37`, minor API level `1`).
- Android Gradle Plugin `9.4.1` and Gradle `9.8.1` (pinned in the Gradle Wrapper).
- Kotlin Compose compiler plugin `2.5.0` (built-in Kotlin supplied by AGP 9).
- Internet access to resolve Maven dependencies (including Mochi `0.8.5` and AndroidX Compose BOM `2026.02.00`).
- Node.js, npm, and Vite are **not** required for the active native Compose application build. (`web-ui/` is retained strictly as legacy `v0.5.0` reference/validation material.)

---

## Installation

1. Install a `libxposed` API `102`-compatible LSPosed environment on your device.
2. Install the Samsung Smooth Zoom APK (`dev.haris.smoothzoom`). Debug and Release variants share the same application ID; switching signing keys requires uninstalling the old variant first (export your config JSON before uninstalling).
3. Open LSPosed Manager, enable **Samsung Smooth Zoom**, and confirm the module scope includes `com.sec.android.app.camera` (declared statically in `META-INF/xposed/scope.list`).
4. Force-stop and relaunch Samsung Camera (or use `Restart Samsung Camera` on the `Home` tab if root is granted) so the module initializes in the Camera process. Reboot only if LSPosed requires a reboot to activate the module or framework change.
5. Open **Samsung Smooth Zoom** and check the `Home` tab:
   - Read the detected Samsung Camera version and compatibility badge (`CAMERA 15 · LOCKED`, `UNIVERSAL CUBIC · TESTING`, `OBSERVER ONLY`, or `UNVERIFIED`).
   - Wait for `CAMERA PROCESS` to show `Connection: Connected`, and inspect `Runtime mode`, `Hooks installed`, `Hooks skipped`, `Observer failures`, and `Config bridge`.
6. Only tune curve features when your Camera version enters the testing lane and runtime logs confirm the adapter contract passed. On locked or observer-only versions, leave tuning untouched.

---

## Usage Guide

All UI labels below match the active native Compose interface:

- **`Home` tab:**
  - Review the hero badge (`TESTING FAMILY`) and detected Camera version/compatibility badge.
  - Check `CAMERA PROCESS` for live heartbeat, hook counts, and `Config bridge` status.
  - Use `BUILD IDENTITY` → `Refresh package fingerprint` to inspect APK signer count and DEX SHA-256.
  - Use `NATIVE CAMERA CONTROL` → `Restart Samsung Camera` (requires root) to stop and relaunch Samsung Camera cleanly.
- **`Zoom` tab (`Curve Library`):**
  - Under `CURVE PROFILES`, tap `Zoom In`, `Zoom Out`, or `Lens Transition` to open its editor card with `MaterialContainerTransform`.
  - Inside a profile editor:
    - Drag `P1` / `P2` in `CURVE PREVIEW`, or pick a preset from `CURVE CATALOG` (`Linear`, `Ease In`, `Ease Out`, `Ease In-Out`, `Smooth`, `Custom Bézier`).
    - Tap `Test curve` (or `Stop test`) to preview easing locally inside the app.
    - Tap `Reset` to revert only that profile to its default curve and duration.
    - Adjust `Duration` under `TRANSITION TIMING` (`100–5000 ms` for Zoom In/Out; `100–1500 ms` for Lens Transition).
    - Use the native back button or system Back to return to `Curve Library`.
  - Under `ENGINE SCHEDULE`, adjust `Sample interval` (`4–100 ms`, default `16 ms`) and confirm in the `Change sample interval?` alert (`Use Default` or `Apply Change`).
  - Under `LENS TRANSITION`, toggle `Apply transition curve` if you want the `Lens Transition` curve applied to `onLensSelect`-correlated transitions.
  - Under `RESTORE`, tap `Reset Profile` and confirm in `Reset profile settings?` to restore shipped defaults for all zoom and lens tuning.
- **`Appearance` tab:**
  - Under `COLOR APPEARANCE`, choose `Follow system`, `Light`, or `Dark`.
- **`Data` tab:**
  - Under `LSPOSED FORENSICS`, tap `Refresh log` (requires root) to inspect filtered Samsung Camera records from the newest `verbose_*.log`, or `Export` to save them via the Android document picker.
  - Under `APP EVENT LOG`, tap `Export` or `Clear app log`.
  - Under `CONFIGURATION`, use `Export config` / `Import config` for JSON backups, enter a `Profile name` and tap `Save current profile` to store a snapshot, tap any saved profile row to load it, or tap `Delete` and confirm in `Delete saved profile?` to remove only that snapshot.

Note: In the `UNIVERSAL_CUBIC_TESTING` lane, the adapter force-enables Universal Cubic in memory without overwriting the saved `camera17.enabled` JSON preference. There is no separate master enable switch in the native UI; `Apply transition curve` controls only the correlated `Lens Transition` profile.

---

## Compatibility

This documentation strictly separates three different claims:

1. **Source implementation exists** in this repository.
2. **Runtime contract validation succeeds** inside the target Camera process at launch.
3. **Actual physical-device compatibility has been tested** with real preview and log evidence.

Passing (1) does **not** prove (2), and passing (2) does **not** prove (3).

**Camera 17.x, excluding 17.5.x:**

- Policy mode: `UNIVERSAL_CUBIC_TESTING` (runtime profile `UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER`).
- Reference DEX mapping: Samsung Camera `17.0.00.43`.
- Behavior in source:
  - Force-enables Universal Cubic in memory (`forceEnabledForTesting = true` when `adapterMode == "UNIVERSAL_CUBIC_TESTING"`), preserving the saved `camera17.enabled` preference.
  - Installs the 79-target Camera 16 observer bundle with legacy curve injection disabled (`enableCustomCurveInjection = false`, `READ_ONLY_OBSERVER`), plus Camera 17 zoom (`6` targets), transition (`16` targets), and lens-selection (`1` target) observers.
  - Attempts `Camera17CubicCurveHook` after `verifyRuntimeContract()` checks the pinned Camera 17 DEX members (`ZoomView` `H2`/`x2`/`f`/`k`/`w`/`l`/`p`, `w9.c.a`, `l8.w`, `v9.m`, `u8.e.z`).
  - Native sample-list injection uses `TemporaryLinkedHashMapOverride` on `w9.c.a` for the exact `from_to` key inside `ZoomView.H2`, restoring immediately when `H2` returns.
  - `ValueAnimator` `TimeInterpolator` fallback hooks `da.a.g` and applies only to `ZoomView.w`.
- Runtime contract validation on devices other than verified `17.0.00.43` checks: **UNVERIFIED**.
- Physical-device compatibility: **UNVERIFIED**.

**Camera 17.5.x:**

- Policy mode: `OBSERVER_ONLY`.
- Behavior in source: Explicitly excluded from Universal Cubic and all Samsung-obfuscated hook bundles (`camera17_5_explicitly_excluded_from_cubic_generic_observers_only`). Runs only three generic Android read-only observers (`Camera2MetadataObserver` × 2 and `ChoreographerObserver` × 1) with `configBridgeReady = false`.
- Custom curve injection: **None**.
- Physical-device compatibility: **UNVERIFIED**.

**Camera 16.x:**

- Policy mode: `UNIVERSAL_CUBIC_TESTING` (runtime profile `UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER`).
- Reference observer mapping: Samsung Camera `16.0.00.74`.
- Behavior in source:
  - Legacy `CustomZoomCurveInjector` is **disabled** (`enableCustomCurveInjection = false`).
  - All 79 Samsung targets from `HookTargets` run in `READ_ONLY_OBSERVER` mode, alongside the 2 Camera2 and 1 Choreographer observers.
  - `Camera17CubicCurveHook` is **attempted** using the Camera `17.0.00.43` DEX contract.
  - The Camera 17 DEX contract has **not** been verified for Camera 16. If `verifyRuntimeContract()` rejects the class/member layout, it logs `contract_rejected ... fail_open=true native_curve_untouched=true` and leaves the native Camera 16 curve untouched.
- Functional custom Cubic interpolation on Camera 16: **NOT CONFIRMED / UNVERIFIED**.
- Physical-device compatibility: **UNVERIFIED**.

**Camera 18.x and newer:**

- Policy mode: `OBSERVER_ONLY` (`newer_unverified_major_generic_observers_only`).
- Behavior in source: Installs only the three generic Android read-only observers (`Camera2MetadataObserver` × 2 and `ChoreographerObserver` × 1), with `configBridgeReady = false` and no custom curve injection.
- Physical-device compatibility: **UNVERIFIED**.

**Camera 15.x:**

- Policy mode: `CAMERA15_LOCKED` (`camera15_all_versions_locked_no_camera_hooks_or_observers`).
- Behavior in source: Bootstrap context capture only for identity/version detection; **zero** camera feature hooks, **zero** Samsung observers, **zero** generic observers, and no remote config bridge.

**Older, unreadable, or mismatched packages:**

- Policy mode: `UNSUPPORTED`.
- Behavior in source: Fails closed with zero hooks and zero observers.

---

## Troubleshooting

- **Do I need to reboot after changing curves or durations?**
  - **No.** Normal tuning changes (curves, durations, sample interval, `Apply transition curve`, profile load/reset) are published live via `libxposed` remote preferences (`dev.haris.smoothzoom.zoom`, debounced at `180 ms`) and received by `RemoteZoomConfigReader`'s change listener inside the running Camera process.
  - **Restart Samsung Camera** (`Home` → `Restart Samsung Camera`, or force-stop and reopen) when initializing hooks after installing/updating the module, changing scope, or resetting a stuck diagnostic session.
  - **Full device reboot** is only needed if LSPosed itself requires one to activate the module or after framework changes.
- **`CAMERA PROCESS` shows `Not connected`:**
  - Verify Android is `14+` (API `34+`), since `CameraProcessStatusReader` marks heartbeat support available only from `UPSIDE_DOWN_CAKE` upward.
  - Confirm the module is enabled in LSPosed, `com.sec.android.app.camera` is checked in scope, and Samsung Camera has been opened after restarting it.
- **`Config bridge` shows `Not ready`:**
  - Expected on `OBSERVER_ONLY` (`17.5.x`, `18.x+`) and `CAMERA15_LOCKED` (`15.x`), where `RemoteZoomConfigReader` is intentionally not installed.
  - On `UNIVERSAL_CUBIC_TESTING` versions, check `LSPOSED FORENSICS` for `CONFIG_BRIDGE` messages confirming `PROP_CAP_REMOTE` is present in your `libxposed` framework.
- **No curve change happens in the testing lane:**
  - Check `LSPOSED FORENSICS` for `contract_rejected` or `transition_gate` entries. Any missing DEX member, non-main-thread call, `FOV` category (without correlated lens-switch profile), invalid zoom range, or `ZoomView.x2() == false` fails open and leaves Samsung's native curve untouched.
- **`LSPOSED FORENSICS` or `Restart Samsung Camera` fails:**
  - Both features invoke `su -c`. Ensure root is granted to `dev.haris.smoothzoom` and check for a timed-out superuser prompt. On LSPosed forensics, verify `/data/adb/lspd/log/verbose_*.log` exists.
- **APK fails to install over an existing build:**
  - Debug and Release builds share `dev.haris.smoothzoom` but use different signing keys. Export your config JSON first, uninstall the previous variant, and install the new one.

---

## Building from Source

**Linux / macOS:**

```bash
./build.sh
```

Or run Gradle directly after bootstrapping the wrapper JAR if missing:

```bash
./tools/gradle-bootstrap.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

**Windows:**

```bat
BUILD-WINDOWS.bat
```

Or manually:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\gradle-bootstrap.ps1
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

Outputs are copied into `dist/` as `SamsungSmoothZoom-v0.5.6-material-container-delete-alert-debug.apk` (and `-release.apk` only when local signing is configured in `signing.properties`). Release signing is documented in [RELEASE-SIGNING.md](docs/RELEASE-SIGNING.md). Never commit `signing.properties`, `.signing/`, or any keystore files.

---

## Technical Architecture

```text
Samsung Smooth Zoom (dev.haris.smoothzoom)
├── Companion App (Native Jetpack Compose + Mochi 0.8.5)
│   ├── MainActivity & SamsungSmoothZoomApp (Home, Zoom, Appearance, Data)
│   ├── BezierCurveEditor & CurveEditorMath (monotonicity & live preview)
│   ├── ConfigRepository (local SharedPreferences + named JSON snapshots)
│   ├── SmoothZoomApplication (libxposed remote-preferences writer)
│   ├── CameraStatusReceiver / Reader (API 34+ heartbeat status)
│   └── Diagnostics (CameraPackageFingerprintReader, LsposedVerboseLogReader)
├── Runtime Entry & Routing (inside com.sec.android.app.camera)
│   ├── SmoothZoomEntry (libxposed API 102 module entry)
│   ├── CameraCompatibilityPolicy (family/minor policy classifier)
│   ├── CameraVersionRouter (locked / testing / observer-only dispatcher)
│   └── RemoteZoomConfigReader (read-only live config snapshot bridge)
├── Zoom Engine & Contract Guards
│   ├── UniversalCubicBezier / CubicBezierInverseSolver (safeguarded Newton + bisection)
│   ├── LogZoomTrajectory / ZoomSampleTimeline / ZoomSampleScheduleValidator
│   ├── UniversalCubicZoomEngine (device-independent schedule & animator mapper)
│   ├── Camera17ZoomLevelSchedule & Camera17CubicCurveHook (DEX-contract-guarded adapter)
│   ├── TemporaryLinkedHashMapOverride (scoped compare-and-restore on w9.c.a)
│   └── CustomZoomCurveInjector (legacy Camera 16 injector; disabled in testing lane)
└── Observers & Lens Research
    ├── CameraHookInstaller (79 Camera 16 targets; READ_ONLY_OBSERVER in testing lane)
    ├── Camera17ZoomObserver, Camera17TransitionObserver, Camera17LensSelectionObserver
    ├── Camera2MetadataObserver & ChoreographerObserver (generic read-only fallback)
    └── Lens tracking, handoff planning, and frame analysis utilities
```

---

## Project Status and Limitations

- **Experimental release:** No claim of universal smoothness, cross-device stability, or verified Camera 16/17 compatibility is made without corresponding physical-device logs and testing.
- **Build and device status:** This repository handoff is audited at the source level. No APK binary or physical-device validation run is claimed here.
- **Protected camera baseline:** `BASELINE-PROTECTED-SHA256.txt` pins 14 production files from `SamsungSmoothZoom-LensSwitch-Animation-Experiment-0.1.1-FULL-SOURCE.zip` (`2026-12-24 20:14 WIB`). In the current tree, 11 of those 14 files match byte-for-byte; `CameraHookInstaller.kt`, `Camera17CubicCurveHook.kt`, and `UniversalCubicZoomEngine.kt` carry newer functional changes (byte-identical to `v0.5.5`) and must not be reverted. `tools/verify-protected-baseline.py` hashes only the 11 unchanged files plus separate function-body/isolation checks.
- **Legacy `web-ui/`:** Retained for `v0.5.0` historical validation compatibility (`tools/verify-v0.5.0-release.py`). It is not part of the active `v0.5.6` native Compose build.

---

## Documentation and Links

- [CHANGELOG.md](CHANGELOG.md) — Version history including `v0.5.6`.
- [docs/V0.5.6-CARD-CONTAINER-DELETE-ALERT.md](docs/V0.5.6-CARD-CONTAINER-DELETE-ALERT.md) — `v0.5.6` UI navigation and alert details.
- [docs/BUILD-AND-TEST.md](docs/BUILD-AND-TEST.md) — Detailed build steps and device UI checklist.
- [docs/RELEASE-SIGNING.md](docs/RELEASE-SIGNING.md) — Local release keystore and signing setup.
- [docs/CAMERA_16_17_UNIVERSAL_CUBIC_TESTING.md](docs/CAMERA_16_17_UNIVERSAL_CUBIC_TESTING.md) — Family testing lane design.
- [docs/UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md](docs/UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md) — Mathematical invariants and solver contract.
- [docs/CURVE-CATALOG-AND-BEZIER-MATH.md](docs/CURVE-CATALOG-AND-BEZIER-MATH.md) — Curve catalog and Bézier editor math.
- [docs/CAMERA17-TRANSITION-FORENSICS-V3.md](docs/CAMERA17-TRANSITION-FORENSICS-V3.md) — Camera 17 transition forensics.
- [docs/PROTECTED-CAMERA-SOURCE-DIFF-v0.5.6.txt](docs/PROTECTED-CAMERA-SOURCE-DIFF-v0.5.6.txt) — `v0.5.5` to `v0.5.6` SHA-256 comparison across 46 camera files.
- [licenses/THIRD_PARTY_NOTICES.md](licenses/THIRD_PARTY_NOTICES.md) — Third-party licensing notices.
- [GitHub Releases](https://github.com/AhmdHaris/SamsungSmoothZoom/releases) — Published binary releases (may differ from the latest source revision).
- [Repository](https://github.com/AhmdHaris/SamsungSmoothZoom) — `AhmdHaris/SamsungSmoothZoom`.
