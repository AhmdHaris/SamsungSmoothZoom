# Curve Catalog and Bézier Editor · 0.5.2

## Navigation model

The Zoom tab is a catalog, not an all-controls-at-once form. Its first screen contains three profile rows:

- **Zoom In**: increasing-ratio motion.
- **Zoom Out**: decreasing-ratio motion.
- **Lens Transition**: timing curve for the correlated lens-transition pathway; it never selects or forces a physical lens.

Each row displays a curve thumbnail, the selected preset, and the profile duration. Selecting a row opens its own detail page. The detail page contains one large graph, a vertically grouped preset list, a duration control, an in-app preview, and a per-profile reset. This separates discovery, editing, and timing instead of placing every editor into one dense viewport.

## Graph contract

The editor plots the actual parametric cubic with `P0=(0,0)`, `P1=(x1,y1)`, `P2=(x2,y2)`, `P3=(1,1)`. Dragging P1 or P2 edits one normalized control point. It does not approximate the path with a separate UI easing function.

Before an edit is committed, the candidate is passed through `UniversalCubicBezier.validate`. Both `Bx(u)` and `By(u)` must be monotone on `[0,1]`. A rejected candidate leaves the last valid profile unchanged. The editor evaluates preview progress with the exact same public `UniversalCubicBezier.transform` used by the zoom engine.

## Slider restoration

The experimental custom `SszLiquidGlassSlider` and its thumb-center pointer math are removed. Duration and sample-interval settings use the original `ui.feice.mochi.basic.MochiSlider` call shape from the earlier `0.5.1-mochi.1` implementation. This restores the library component's native drag, semantics, accessibility and interaction behavior. There is no custom refractive thumb in this revision.

## Reset behavior

- `Reset Profile` restores only the selected profile's shipped duration, preset and control points.
- `Reset All Tuning` is a separate confirmed action. It restores tuning and sample interval defaults while retaining the theme preference and named profiles through the existing `AppConfig.resetTuningToDefaults()` behavior.

## Presentation tokens

App content uses a fixed Light/Dark palette in `SszPalette.kt`: page background, grouped surface, secondary grouped surface, primary/secondary/tertiary text, separator, accent, accent container, positive, warning and negative. The palette is independent from wallpaper photos and Monet extraction. Content groups are solid; Mochi glass is reserved for floating navigation and modal presentation.
