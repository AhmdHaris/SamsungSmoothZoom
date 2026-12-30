# Validation Report — v0.5.0-compat.2

Date: 25 December 2026 (WIB)
Source: `SamsungSmoothZoom-0.5.0-compat.2-Universal-Cubic-Testing-Full-Observer`
Input baseline: user-confirmed `SamsungSmoothZoom-LensSwitch-Animation-Experiment-0.1.1-FULL-SOURCE.zip`, reported built locally at 24 December 2026 20:14 WIB.

## Scope implemented

- Numeric Camera 16.5.x is routed to `UNIVERSAL_CUBIC_TESTING_FULL_OBSERVER`, explicitly unverified.
- Camera 16-derived 79 observer mappings plus Camera2 and Choreographer observers are attempted. The Camera 16 legacy curve-list injector is disabled on this lane.
- Camera 17 Universal Cubic adapter is attempted using the strict Camera 17.0.00.43 reference contract. When the router uses `UNIVERSAL_CUBIC_TESTING`, the adapter is automatically enabled in memory after contract setup. The saved `camera17.enabled` preference is logged separately and is not rewritten.
- Six Camera 17 zoom observers, sixteen transition-observer targets (with the shared CameraManager method deduplicated), and the lens-selection observer are attempted.
- Test UI reports `AUTO ON · TESTING`; this mode is never reported as healthy/verified. It identifies the app as Samsung Camera 16.5.
- Trace events include a run ID, sequence number, wall clock, monotonic timestamp, thread ID and thread name. The asynchronous queue is bounded to 8,192 events and drains in batches of 128.
- The read-only LSPosed log reader uses a bounded 4 MiB tail and parses up to 10,000 records; it does not modify LSPosed logs.

## Checks passed

- `sh tools/verify-compatibility-core.sh`
  - 40,004 independent Bézier reference comparisons passed.
  - Compatibility policy, parser, trajectory law, schedule and quantization checks passed.
- `python tools/verify-protected-baseline.py`
  - 12 protected baseline source files remain byte-identical.
  - Original `installCamera16()` and `installCamera17()` router function bodies remain byte-identical.
  - Camera 17 `verifyRuntimeContract()` body remains byte-identical.
  - Camera 16 exact-path injector default, Camera 16.5 legacy-injector disable, Camera 16/17 route isolation, Camera 16.5 in-memory auto-enable, UI state, and documentation checks passed.
- TypeScript `transpileModule` syntax check for `web-ui/src/App.tsx`: passed with zero syntax diagnostics. This is not a full type-check or Vite production build.
- Source review confirms that the test lane's Camera 16 injector mutation is explicitly skipped and the Universal Cubic adapter is the only component in this lane intended to alter the zoom animation curve.

## Not verified in this environment

- Full Gradle unit tests and Android build were not run. The source archive does not contain the checksum-pinned Gradle Wrapper JAR, and the environment could not resolve `raw.githubusercontent.com` to bootstrap it.
- TypeScript/Vite production build was not run. The source archive does not contain installed npm dependencies or the retained local `web-ui/src/components/liquid-glass/` snapshot; dependency retrieval was unavailable.
- No APK was built in this environment and no device-side runtime test was performed.
- No Camera 16.5.x APK/DEX was supplied for exact symbol provenance. Camera 17.0.00.43 class/member mappings remain experimental candidates. Even if the structural reflection contract passes on Camera 16.5, semantic compatibility is not proven.
- No claim is made that Cubic works on Camera 16.5 or that the max-zoom → lens handoff → zoom-down stutter is fixed.

## Required device evidence

A valid result requires an actual runtime log from this lane. `contractValidated=true` alone only proves reflected structure. Sample-path application needs the schedule, temporary exact-key map override, restoration, runner dispatch and completion markers. Fallback application needs the exact fallback interpolator and animator-start markers. Those must be correlated with physical/logical camera ID, lens-selection events, capture-result timing and preview continuity. The one-shot LSPosed export should be retained unedited.
