# Liquid Glass Rebuild — Source Validation Record

**Date:** 2026-12-20  
**Source baseline:** Samsung Smooth Zoom v0.4.1 / versionCode 16

## Scope validated

- Miuix, Jetpack Compose UI and Android Material 3 are removed from the app UI build path.
- `ui.MainActivity` is the only launcher and hosts the React Liquid Glass page from packaged local WebView assets.
- There is no separate preview Activity and no setup-instruction placeholder.
- The official Liquid Glass registry source block is fetched by the Gradle build when required source files are missing; Vite output is generated before Android `preBuild` completes.
- The Android package task checks for HTML, JavaScript and CSS outputs before APK packaging.
- Configuration, profiles, JSON import/export, app logs, camera status, remote configuration publishing and root camera restart remain native Kotlin operations behind the restricted WebView bridge.
- Old `designSystem` JSON keys are ignored during migration; theme mode and camera tuning are retained.
- HookTargets remain at 79. The custom zoom engine remains OFF by default.

## Validation results

- Static source-integrity verifier: **70/70 checks passed**.
- TypeScript/TSX parser: `App.tsx`, `main.tsx` and `vite.config.ts` parsed without syntax diagnostics. This is a syntax parse, not a complete TypeScript typecheck.
- Shell syntax: Gradle wrapper, Unix build script and Unix bootstrap script passed `sh -n`.
- Python syntax: source verifier passed `py_compile`.
- Android manifest: valid XML.
- Baseline reconciliation: 37 baseline app-main files; exactly 4 expected files modified, 1 Compose-only Bézier view removed, no unexpected application source additions. All other application main-source files are byte-identical to baseline.
- Protected camera-core SHA-256 checks and HookTargets count passed through the source verifier.

## Not claimed

A full Gradle build, Android APK assembly, full TypeScript typecheck, actual WebView/WebGL2 initialization, and on-device touch/layout/performance tests were **not run in this environment**. The environment used for source reconstruction has no Android SDK configured and no installed Gradle distribution or npm dependency cache. Build and device testing must be completed on the Windows/Android Studio workstation.

The first build needs internet access for Gradle/Maven/npm and the official Liquid Glass registry. This source bundle does not include a generated `package-lock.json`; npm resolves the declared semver ranges at install time. The official Liquid Glass UI SDK packages are pinned to `0.1.0-beta.13`, and the shadcn CLI is pinned to `4.24.1`.
