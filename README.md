# Samsung Smooth Zoom

**A configurable smooth-zoom and camera-transition research module for Samsung Camera.**

Samsung Smooth Zoom is an Android application and modern libxposed module designed to inspect and experiment with Samsung Camera's zoom-transition pipeline.

It provides configurable zoom curves, Bézier-based easing profiles, runtime camera diagnostics, and experimental custom zoom scheduling. The project also includes camera-version routing and read-only observers to help investigate zoom behavior, preview timing, and lens-transition events.

The goal is to provide a controlled environment for studying and tuning zoom transitions without replacing Samsung's camera application or taking control of its physical camera-selection policy.

> **Development status:** Experimental. Camera-version routing and runtime adapters are not equivalent to confirmed device compatibility. Physical-device validation is required.

---

## Overview

Samsung Smooth Zoom consists of two connected parts:

- **Companion application:** A native Android interface for configuring zoom profiles, managing settings, viewing camera status, and inspecting diagnostic information.
- **Runtime module:** A libxposed module that operates inside the Samsung Camera process and applies version-dependent instrumentation and experimental zoom behavior.

The module targets Samsung's stock camera package:

`com.sec.android.app.camera`

It does not replace the Samsung Camera application.

## Features

### Configurable zoom profiles

Create and tune separate transition profiles:

- **Zoom In:** Easing and duration for zoom-in transitions.
- **Zoom Out:** Independent easing and duration for zoom-out transitions.
- **Lens Transition:** A separate experimental profile for correlated lens-selection transitions.

Each profile supports Bézier curve configuration and preview.

### Bézier curve editor

- Interactive cubic Bézier control points.
- Preset easing curves.
- Curve preview with an animated progress marker.
- Profile-specific duration settings.
- Validation that rejects invalid or non-monotone curve configurations.

### Zoom scheduling engine

The Universal Cubic engine provides:

- Logarithmic zoom-ratio trajectories.
- Deterministic sample timelines.
- Bounded sample scheduling.
- Endpoint and direction validation.
- Quantization-aware sample generation.
- A ValueAnimator fallback mapping.

The mathematical implementation is separated into independently testable components.

### Camera diagnostics

The project includes instrumentation for investigating:

- Camera process lifecycle and heartbeat.
- Samsung Camera version identification.
- Runtime hook registration and failures.
- Zoom transition events.
- Camera2 metadata.
- Preview and frame-timing observations.
- Lens-selection event correlation.
- LSPosed diagnostic logs.

Diagnostic observations are not automatically proof that a custom zoom schedule was consumed or that displayed frames are smooth.

### Native Android interface

The current source uses:

- Jetpack Compose.
- Mochi Compose and Mochi iOS design components.
- Light, Dark, and System appearance modes.
- Native navigation and profile transitions.
- Saved configuration profiles.
- Configuration import/export and diagnostic screens.

---

## Camera compatibility

The current source implements the following experimental routing policy:

| Samsung Camera version | Current routing policy |
|---|---|
| 15.x | Locked. No camera feature hooks or observer bundle after version identification. |
| 16.x | Universal Cubic testing lane with observer instrumentation. |
| 17.x, excluding 17.5.x | Universal Cubic testing lane with observer instrumentation. |
| 17.5.x | Generic read-only observer mode. |
| 18.x and newer | Generic read-only observer mode. |
| Unsupported or unreadable versions | Unsupported / fail closed. |

**Important compatibility limitations**

- Camera 16 observer mappings originate from Camera `16.0.00.74`.
- The Universal Cubic adapter and Camera 17 observer mappings use Camera `17.0.00.43` as their reference.
- Runtime structural checks do not prove semantic compatibility with every Samsung Camera release.
- The testing lane deliberately attempts the reference adapter across multiple version families. This is an experiment, not a compatibility guarantee.
- Individual hook registration and runtime logs must be inspected to establish what actually works.

The module does not intentionally force physical camera IDs, override Samsung's lens-selection policy, or directly modify HAL, autofocus, auto-exposure, OIS, or EIS behavior.

The Lens Transition profile changes the easing behavior of a correlated transition. It does not provide physical sensor control or complete field-of-view compensation.

---

## Requirements

| Requirement | Details |
|---|---|
| Operating system | Android 8.0 or newer |
| Minimum SDK | 26 |
| Target SDK | 36 |
| Runtime framework | Modern libxposed-compatible environment |
| Target application | Samsung Camera |
| Package name | `dev.haris.smoothzoom` |
| Camera package | `com.sec.android.app.camera` |

Actual runtime support depends on the installed Samsung Camera version, its internal implementation, and the runtime hook contracts.

---

## Installation

### 1. Prepare the runtime environment

Install and configure a compatible modern libxposed environment on the device.

### 2. Install Samsung Smooth Zoom

Install the APK built from a source revision appropriate for your intended test.

### 3. Enable the module

Enable Samsung Smooth Zoom in the runtime framework and target the Samsung Camera package:

`com.sec.android.app.camera`

### 4. Restart the camera process

Restart Samsung Camera so the module can initialize its version detection and runtime routing.

### 5. Inspect diagnostics

Open the companion application and inspect camera status and runtime logs before evaluating experimental behavior.

Do not assume that successful module activation means the custom zoom adapter has registered or executed successfully.

---

## Building from source

### Build requirements

- JDK 17 or newer.
- Android SDK Platform 37 Extension 1.
- Compatible Android Build Tools.
- Android Gradle Plugin 9.4.1.
- Gradle Wrapper 9.8.1.
- Kotlin / Compose compiler plugin 2.5.0.
- Internet access for dependency resolution.

### Windows

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
```

If the Gradle Wrapper JAR is absent, use the repository's bootstrap script first:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\gradle-bootstrap.ps1
```

### Linux / macOS

```bash
./tools/gradle-bootstrap.sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

See [BUILD-AND-TEST.md](docs/BUILD-AND-TEST.md) for the detailed build procedure.

Release builds require a locally configured signing key. See [RELEASE-SIGNING.md](docs/RELEASE-SIGNING.md).

---

## Project architecture

```text
Samsung Smooth Zoom
│
├── Companion Application
│   ├── Native Compose UI
│   ├── Zoom Profile Editor
│   ├── Appearance Settings
│   ├── Configuration Management
│   └── Diagnostics
│
├── Runtime Integration
│   ├── libxposed Entry
│   ├── Camera Version Router
│   ├── Compatibility Policy
│   ├── Camera Hook Installer
│   └── Runtime Observers
│
├── Zoom Engine
│   ├── Cubic Bézier Mathematics
│   ├── Logarithmic Zoom Trajectory
│   ├── Sample Timeline
│   └── Schedule Validation
│
└── Lens Research
    ├── Lens Selection Observation
    ├── Transition Correlation
    └── Experimental Lens Profile
```

The runtime integration is intentionally separated from the companion application's UI and mathematical components.

---

## Documentation

Detailed technical documentation is maintained separately from this introduction.

| Document | Description |
|---|---|
| [CHANGELOG.md](CHANGELOG.md) | Version-by-version changes |
| [BUILD-AND-TEST.md](docs/BUILD-AND-TEST.md) | Build and test instructions |
| [CURVE-CATALOG-AND-BEZIER-MATH.md](docs/CURVE-CATALOG-AND-BEZIER-MATH.md) | Curve editor and Bézier mathematics |
| [UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md](docs/UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md) | Zoom engine mathematical contract |
| [CAMERA_16_17_UNIVERSAL_CUBIC_TESTING.md](docs/CAMERA_16_17_UNIVERSAL_CUBIC_TESTING.md) | Camera 16/17 experimental routing |
| [CAMERA17-TRANSITION-FORENSICS-V3.md](docs/CAMERA17-TRANSITION-FORENSICS-V3.md) | Camera 17 transition investigation |
| [V0.5.6-CARD-CONTAINER-DELETE-ALERT.md](docs/V0.5.6-CARD-CONTAINER-DELETE-ALERT.md) | Current UI revision details |
| [RELEASE-SIGNING.md](docs/RELEASE-SIGNING.md) | Release signing instructions |

---

## Releases and source status

The GitHub Releases page contains the published binary releases:

[View Samsung Smooth Zoom Releases](https://github.com/AhmdHaris/SamsungSmoothZoom/releases)

The current `main` source revision identifies itself as:

- Version: `0.5.6-material-container-delete-alert`
- Version code: `29`

The latest published GitHub release and the latest source revision are not necessarily the same.

The current `main` source revision is a source package, not a claim that a matching release APK has been built and validated.

---

## Development and validation policy

This project distinguishes between:

- **Source-level verification:** Static checks, source contracts, and isolated mathematical tests.
- **Build verification:** Successful Android Gradle compilation, unit tests, and APK assembly.
- **Runtime verification:** Actual hook registration and execution in the Samsung Camera process.
- **Device verification:** Real camera preview, zoom transition, and frame-continuity behavior on physical hardware.

Passing one level does not automatically prove the next.

No universal smoothness, cross-device compatibility, or physical lens-switch improvement is claimed without corresponding device evidence.

---

## License

See the repository's license files and third-party notices for applicable licensing information.

---

**Repository:** [AhmdHaris/SamsungSmoothZoom](https://github.com/AhmdHaris/SamsungSmoothZoom)
