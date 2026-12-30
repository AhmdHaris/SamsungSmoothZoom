# Curve Catalog and Native Slider · 0.5.2

This document supersedes the experimental optical-thumb implementation from `0.5.1-mochi.2`.

- Curve profiles are now presented as grouped catalog rows: Zoom In, Zoom Out, Lens Transition.
- Each profile opens a dedicated editor with a live parametric Bézier graph, preset catalog, duration, in-app preview and per-profile reset.
- The graph uses the shared runtime Bézier evaluator and rejects invalid/non-monotone candidate points.
- The custom optical glass slider has been deleted. Duration and sample-interval controls use Mochi's original native `MochiSlider` implementation.
- The page background is a fixed semantic iOS-inspired palette with solid grouped surfaces; no image wallpaper or wallpaper-derived palette is used.

See `CURVE-CATALOG-AND-BEZIER-MATH.md` and `UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md` for complete UI and numerical contracts.
