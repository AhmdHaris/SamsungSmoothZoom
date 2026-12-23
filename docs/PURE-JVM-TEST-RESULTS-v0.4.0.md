# Focused pure-JVM test results: v0.4.0-demo1

**Result: 46 passed, 0 failed.**

The harness compiled the pure Kotlin engine/config/trace/context sources with JDK 21 and a test fixture named `C2.w` matching the inspected Samsung DEX public constructor/field shape. A focused `org.json.JSONObject` stub was used only to compile and exercise AppConfig map-like schema/migration logic. JUnit annotations/assertions were provided by a minimal test runner because the Android Gradle dependency graph and SDK are not installed in this environment.

Coverage:
- AppConfig schema v4 round-trip, schema v2/v3 migration, clamping, custom engine default OFF.
- Custom injection enabled/disabled, independent zoom-in/out timing, invalid ranges, invalid duration/interval/control points, malformed native list, native list too short, wrong sample class, and IEEE-754 final endpoint correction.
- ThreadLocal transition context, nested context restoration, missing arguments, FOV/unknown category gates, smooth-support gate, config availability and explicit opt-in.
- Native/effective curve accounting, scheduling, callback/Presenter correlation, cancellation/supersession and stale callback attribution.
- Cubic Bézier x-to-t solving and monotonic progression.
- Sample schedule endpoints, monotonicity, duration sum, interval remainder, Samsung float-to-int truncation, and invalid input rejection.

This harness does not compile Compose UI against Android, does not compile CameraHookInstaller against the actual libxposed artifact, and does not execute LSPosed on the phone. Full Android Gradle build and device tests remain required.
