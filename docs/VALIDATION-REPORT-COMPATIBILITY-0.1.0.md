# Validation Report · Compatibility Architecture 0.5.0-compat.1

## Input baseline

- `SamsungSmoothZoom-LensSwitch-Animation-Experiment-0.1.1-FULL-SOURCE.zip`
- User-confirmed last local build from that source: 24 December 2026, 20:14 WIB.
- New application/module version: `0.5.0-compat.1`, `versionCode=20`.
- Application ID / namespace and LSPosed target package are unchanged.

## Implemented in this full source

- Explicit Camera 15 LOCKED policy in the real `CameraVersionRouter` path.
- Exact Camera 16.0.00.74 and Camera 17.0.00.43 branches remain separate.
- Unknown Camera 16+ builds can only enter generic read-only Camera2 and Choreographer observer mode.
- Older, malformed, unreadable, and wrong-package cases fail closed.
- Diagnostic package identity reader collects `versionName`, `longVersionCode`, signer digest(s), and deterministic DEX digests from base/split APKs. No expected trusted signer/DEX pins are invented or claimed.
- Read-only LSPosed verbose reader/parser integrated into MainActivity snapshot, explicit native refresh/export bridge, and separate Liquid Glass UI panel.
- APP EVENT LOG remains separate. Its Clear action does not touch LSPosed data.
- Mathematical, parser, policy, trajectory and primary transition-correlation regression tests added.

## Baseline preservation results

**PASS** 14/14 protected source files compared byte-identically with the confirmed 0.1.1 baseline.

**PASS** `installCamera16()` and `installCamera17()` function bodies in `CameraVersionRouter.kt` compared byte-identically with the baseline. Their SHA-256 values are recorded in `BASELINE-PROTECTED-SHA256.txt` and checked by `tools/verify-protected-baseline.py`.

## Executed checks in this authoring environment

| Check | Result | Exact scope |
|---|---|---|
| Protected source hash verifier | PASS | 14 files + 2 router function bodies |
| Compatibility policy core harness | PASS | Camera 15, exact 16/17, unverified 16+, unsupported, package mismatch |
| LSPosed parser synthetic harness | PASS | UID, PID mapping, process stop/PID reuse, exact LSPosed envelope, explicit client field, arbitrary text exclusion |
| Actual uploaded LSPosed verbose sample | PASS | 1,089 matched records from 1,092 lines in first 512 KiB of `verbose_2026-12-24T134759.602593.log`; target UID taken from the supplied sample (`10119`) |
| Bézier independent reference parity | PASS | 40,004 comparisons over four profiles × 10,001 time points against a separate 100-iteration bisection reference; tolerance `2.5e-6` |
| Camera 16/Camera 17 trajectory law | PASS | 1x→4x at linear easing midpoint: 2.5x vs 2.0x; endpoint and direction checks |
| Camera 17 quantizer harness | PASS | Four zoom-in/out schedules, exact integer truncation, monotonicity, duration conservation, terminal sentinel, ULP representation |
| `LsposedVerboseLogReader.kt` compile smoke | PASS | Kotlin 1.9 with minimal Android Context/PackageManager API stubs |
| `CameraPackageFingerprintReader.kt` compile smoke | PASS | Kotlin 1.9 with minimal Android/JSON API stubs |
| Kotlin source syntax sweep | PASS | All 58 main Kotlin files parsed without parser-level syntax diagnostics; unresolved Android/libxposed/Gradle symbols mean this is not a complete Kotlin compile |
| Liquid Glass `App.tsx` syntax parse | PASS | TypeScript AST parse: 49 top-level statements; this is syntax parsing, not full type-check/build |

The core harness command is `tools/verify-compatibility-core.sh [optional-verbose-log-path]`. The baseline check is `python tools/verify-protected-baseline.py`.

## Not executed / not claimed

| Check | Status | Reason |
|---|---|---|
| Full Android Gradle/JUnit build | NOT RUN | Authoring container has no configured Android SDK Platform 37 Extension 1, Gradle wrapper distribution/cache, or Android build environment |
| Full Vite/TypeScript type-check and production bundle | NOT RUN | `node_modules` and the external Liquid Glass source snapshot are not present in this archive; only the TypeScript parser pass was run |
| APK signing verification | NOT RUN | No new APK was built or signed |
| On-device root permission test of LSPosed reader | NOT RUN | Requires the user's device and superuser prompt |
| Camera 15 physical runtime check | NOT RUN | No Camera 15 device/build was available in this authoring session |
| Camera 16/17 physical device regression | NOT RUN | No new device test was run in this session |
| Max zoom → physical lens transition → 0.5x preview smoothness | NOT PROVEN | The correlator regression is synthetic state/event ordering, not a device sensor/preview test |
| Multi-device compatibility L6 | NOT CLAIMED | Only exact source-mapped Camera 16/17 versions are registered; no multi-device matrix is available |

## Build reproducibility boundary

The baseline archive does not include `web-ui/src/components/liquid-glass/` or a generated `package-lock.json`. The existing Gradle build obtains missing official UI source from the pinned `shadcn@4.24.1` command and installs declared npm packages. This requires network/dependencies on first build and is not a byte-identical immutable UI source snapshot. Preserve the exact component folder from the user's known-good local V5.1 working tree for exact visual reproducibility.

## Release status

This is a **full Android Studio source project**, not an APK and not a device-stable release. Run the full Gradle build and device regression on the user's Android Studio environment before installing or distributing a new APK.
