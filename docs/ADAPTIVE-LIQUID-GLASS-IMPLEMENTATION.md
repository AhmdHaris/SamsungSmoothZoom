# Adaptive Liquid Glass Implementation Report

## Source baseline

- Baseline archive: `SamsungSmoothZoom-v0.4.1-Progressive-Blur-Only-ROLLBACK.zip`
- Baseline archive SHA-256: `a71604c7027e7b604f49eeba60fcbe65385f8e4f97ac2c9062b7a8d99e848e83`
- Baseline source verifier before changes: `81/81 PASS`
- Work was performed in a separate extracted copy. The original rollback archive was not modified.
- A separate pre-implementation backup archive was created before the first source edit.

## Modified and added files

Modified:

- `web-ui/src/index.css`
- `web-ui/src/App.tsx`
- `web-ui/index.html`

Added:

- `web-ui/public/theme-init.js`
- `tools/test-theme-init.mjs`
- `docs/ADAPTIVE-LIQUID-GLASS-IMPLEMENTATION.md`

No other source files are intended to differ from the verified baseline.

## Implemented behavior

### Theme initialization

- A parser-blocking, same-origin classic script runs from the document head and is permitted by the existing `script-src 'self'` CSP.
- In Android WebView, the script reads `SmoothZoomNative.getSnapshot()` synchronously and stores the parsed initial snapshot on `window.__smoothZoomInitialSnapshot`.
- In browser preview, it reads the optional `ssz_theme_mode` localStorage key. Invalid or unavailable storage falls back to `SYSTEM`.
- `SYSTEM` follows `prefers-color-scheme`; `LIGHT` and `DARK` override it.
- React initializes its config and snapshot from the cached boot snapshot. Ref values are initialized through `useRef(initialValue)` and are not mutated in state initializers.
- React continues to own live theme changes and subscribes to system appearance changes.
- The Android WebView's native background/status/navigation bar color remains outside this change. A native dark frame before HTML paint in Light Mode is therefore still a device-side limitation.

### Adaptive material tokens

- Dark and Light themes share the same component structure and geometry.
- Surface, secondary surface, tint, border, highlight, text, button, shadow, blur tint, modal, accent, status, divider, focus, fallback dock, and graph colors are centralized as semantic custom properties.
- Home cards, metric boxes, status indicators, version chip, logs, graph, modal, and CSS fallback dock consume theme tokens.
- Narrow app-owned classes (`glass-btn-neutral`, `glass-btn-accent`, `glass-btn-active`, `glass-badge-accent`, `glass-pill-meta`, `glass-inset-box`, and `glass-divider-top`) replace the targeted hard-coded colors. Official Liquid Glass component source and engine are not rewritten.
- The previous unlayered `button,input { font: inherit }` reset is moved into Tailwind's `base` layer so it does not outrank normal utility-layer declarations.

### Progressive Blur

- Parent opacity fade was removed because parent opacity below 1 is a Backdrop Root trigger that can prevent descendant `backdrop-filter` layers from sampling the expected external backdrop.
- Edge visibility now uses a direct `visibility: hidden/visible` toggle. There is no opacity transition to introduce an intermediate compositing state.
- `isolation: isolate` on `.progressive-blur-root` and `contain: paint` on `.progressive-blur-edge` are intentionally retained pending reproducible browser evidence. They were not removed based on an unsupported Backdrop Root claim.
- Five radii (`4/8/14/22/32px`), masks, `overflow` clipping, pointer transparency, z-index hierarchy, and `ProgressiveBlurEdges.tsx` remain unchanged.
- Blur tint now uses `--glass-blur-tint` with separate Dark and Light values.

## Contrast calculation note

The solid accent foreground is `#f8fafc` on `#0369a1`. Its WCAG 2.1 contrast is **5.67:1**. Pure white `#ffffff` on the same solid background is **5.93:1**. The source uses `#f8fafc`, so 5.67:1 is the relevant value.

A local sRGB alpha-compositing calculation using five dark and five light representative backdrop colors, both primary surface gradient stops, the page tint, and nested inset/button/status backgrounds produced the following calculated ranges:

| Pair | Dark | Light |
|---|---:|---:|
| Primary text on panel | 11.13–14.91:1 | 13.08–14.95:1 |
| Secondary text on panel | 6.02–7.66:1 | 6.45–7.06:1 |
| Muted text on panel | 5.69–7.19:1 | 6.00–6.70:1 |
| Primary text on metric inset | 9.75–13.34:1 | 13.48–14.18:1 |
| Active preset text on composited soft accent | 7.43–9.99:1 | 5.35–6.10:1 |
| Healthy status text on composited status pill | 6.85–9.32:1 | 5.87–6.70:1 |
| Partial status text on composited status pill | 7.18–9.64:1 | 5.46–6.22:1 |
| Offline status text on composited status pill | 7.38–9.83:1 | 7.45–8.50:1 |

These are calculated values based on the authored color declarations and selected representative backdrops, not pixel samples from the rendered app. They do not verify the unknown internal sheen or focus rendering inside the external official Liquid Glass registry components. Rendered-pixel contrast and non-text boundary contrast remain part of full browser/device validation.

## Validation performed

- `tools/verify-v0.4.1-source.py`: **81/81 PASS** after changes.
- `tools/test-theme-init.mjs`: **7/7 PASS** (native LIGHT/DARK/SYSTEM precedence, preview localStorage, invalid preference fallback, unavailable bridge/storage fallback).
- Node syntax check for `theme-init.js`: PASS.
- CSS parser (`tinycss2`) parsed 80 top-level rules with no syntax errors: PASS.
- TypeScript transpile syntax check for `App.tsx`, `ProgressiveBlurEdges.tsx`, `LiquidBottomTabs.tsx`, and `main.tsx`: PASS.
- Protected hash comparison: **PASS**. Every file under `app/src/main/`, plus `ProgressiveBlurEdges.tsx` and `LiquidBottomTabs.tsx`, matches the extracted rollback baseline byte-for-byte.

## Validation not completed in this environment

- Full `tsc -p tsconfig.json` / Vite production build was **not completed**. The archive does not include `node_modules` or the generated official Liquid Glass registry sources. Network name resolution for `liquidglass.onemorethink.dev` failed in this environment, so those pinned dependencies could not be fetched. The `tsc` attempt consequently stopped on missing React and official registry modules; it did not establish a source type error or a clean typecheck.
- Android Gradle/APK build was not run.
- A headless Chromium screenshot attempt could not complete because the container Chromium process failed during its graphics/display initialization. Rendered screenshots are therefore unavailable from this environment.
- Internal `GlassButton`/`GlassInput` registry inspection, Android System WebView compositing, and SM-G780G Adreno 650 performance remain unverified. No visual/device success is claimed.

## Locked files

- `app/src/main/java/**` (including MainActivity and ConfigRepository)
- Camera hook targets, hook installer, engine, and trace source
- `web-ui/src/ProgressiveBlurEdges.tsx`
- `web-ui/src/LiquidBottomTabs.tsx`
- CNDY WebGL2 renderer/shaders and upstream package source
