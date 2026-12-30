> Historical note: this document describes the initial `0.5.1-mochi.2` migration. The current UI/slider design is superseded by `0.5.2-curve-catalog`. See `CURVE-CATALOG-AND-BEZIER-MATH.md` and `VALIDATION-REPORT-MOCHI-NATIVE-UI.md` for current behavior.

# v0.5.1-mochi.2 · Native Compose / Mochi UI migration

## Scope

This is a presentation-layer migration from the compat.3 React/WebView shell to Native Jetpack Compose with Mochi Compose 0.8.5. It is not a camera-engine rewrite. Application identity, LSPosed target scope, compatibility routing, Universal Cubic runtime contract, observer list, math implementation and forensic reader are retained.

## Dependency contract

- `io.github.feice11:mochi-compose:0.8.5`
- `io.github.feice11:mochi-ios:0.8.5`
- `io.github.feice11:mochi-icons:0.8.5`
- AndroidX Compose BOM `2026.02.00`
- `androidx.activity:activity-compose:1.13.0`
- Android Gradle Plugin `9.4.1`, Gradle `9.8.1`, Compose compiler plugin `2.5.0`.

Mochi's current source exposes `MochiTheme(look = ...)`, `MochiLooks.Ios`, `MochiGraphicsLevel`, `MochiGlassSurface`, `MochiTabBar`, `MochiListRow`, `MochiSlider`, `MochiSwitch` and Lucide icon rendering. The app pins its Maven versions; no floating git dependency is used.

## Graphics quality contract

The app fixes Mochi to `MochiGraphicsLevel.High`. There is no user-facing Graphics Quality selector and no public UI control for GLSL/AGSL selection. The Activity applies the renderer policy at startup and migrates any prior `Mid`/`Extra` selection to High:

```text
graphicsLevel = High
glslEnabled = true
forceGlsl = false
legacyFullLiquidGlass = true
```

`High` enables Mochi's full device-supported shader/refraction path. It uses the normal blur scale (`1.0×`) and does not request the highest display refresh rate; those are `Extra` tier behaviors and are intentionally not selected. `forceGlsl=false` leaves the Android 13+ AGSL path preferred. The legacy GLSL/refraction path is enabled for supported Android 10–12 devices with OpenGL ES 3. The flags are renderer-internal and are unrelated to camera configuration.

Android capability boundary:

- API 33+: AGSL is the default shader path. GLSL is not forced.
- API 29–32: full refraction requires supported OpenGL ES 3 and `legacyFullLiquidGlass`.
- API 26–28: do not assume the complete backdrop-refraction path; Mochi uses its supported fallback.

No preference can create a GPU capability that the device does not have. The app does not offer a weaker graphics tier as a visual design choice; unsupported paths are handled by Mochi's runtime fallback.

## Rendering topology

1. One page-level `MochiBackdrop` is remembered from the current page background.
2. A background sibling is registered with `Modifier.mochiBackdropSource(backdrop)`.
3. Floating `MochiGlassSurface` panels and Mochi navigation render as siblings that read the shared backdrop. Glass surfaces must not be nested inside the backdrop source, preventing self-capture.
4. Content pages use `LazyColumn`; diagnostic snapshots are bounded in the UI. Source LSPosed logs are not streamed into Compose every frame; refresh remains explicit.
5. The MainActivity owns config/diagnostic operations. `SamsungSmoothZoomApp` owns only presentation and calls the same existing repository/action methods.

## Restored Zoom editor and optical controls

- `BezierCurveEditor` plots the actual parametric cubic path with direct P1/P2 drag handles. `CurveEditorMath.moveHandle` accepts only finite coordinates in `[0,1]` that pass `UniversalCubicBezier.validate`; invalid candidates are rejected before they reach the config repository.
- The preview wall-clock fraction is animated with `LinearEasing`. For elapsed fraction `x`, the marker uses `UniversalCubicBezier.transform(x, points)`, which solves `Bx(u)=x` and evaluates `By(u)`. The editor does not use a second approximate easing formula.
- Zoom In, Zoom Out, and Lens Switch each have independent duration/curve profiles, custom coordinates, presets, Test Curve and Reset Profile actions.
- Reset All Tuning calls the existing immutable `AppConfig.resetTuningToDefaults()` function. It keeps `themeMode`; saved named profiles remain in the separate `ConfigRepository` profile store.
- `MochiSlider` uses the original library-native `MochiSlider` component, restoring its standard interaction, semantics and accessibility behavior.

## State and threading

- Camera status reads run on a dedicated scheduled executor, not the UI thread.
- The UI receives camera status changes only when non-heartbeat fields change or connection state transitions. Fresh heartbeat timestamps are retained internally without forcing a full Compose recomposition each heartbeat.
- Package fingerprint, LSPosed log reads and root camera restart remain isolated on worker executors.
- Configuration operations and file-picker launch remain on the Activity boundary; large LSPosed source files remain capped by the existing reader.

## Camera-core protection

No source under the camera hook package, engine package, lens tracking, or universal Bezier solver is edited by this migration. The existing compat.3 policy remains:

- Camera 15.x locked;
- Camera 16.x universal adapter + full observer test lane;
- Camera 17.x except 17.5.x same test lane;
- Camera 17.5.x and newer unverified families generic observer-only.

The original Camera 16 legacy curve replacement remains disabled in the family-testing router. UI graphics settings cannot toggle camera compatibility, modify zoom mathematics or change lens selection.

## Validation boundary

Source-level checks can confirm the Android build graph no longer contains WebView/React/npm tasks and that protected camera-core hashes remain identical. They cannot establish that Kotlin sources compile, the device renders Mochi shaders correctly, the requested refresh rate is granted, or that target-device frame pacing is smooth. Those remain explicit owner build/device checks.
