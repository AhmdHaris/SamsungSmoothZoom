# Progressive Blur implementation notes

## Scope

This update adds a CSS-only progressive scroll-edge blur inside the existing React 19 WebView. It intentionally does not use Android `RenderEffect`, `WebView.draw(Canvas)`, bitmap capture, Compose, or a native overlay.

## Rendering

`ProgressiveBlurEdges.tsx` creates independent top and bottom fixed edge bands. Each band contains five stacked backdrop-filter layers with radii 4px, 8px, 14px, 22px, and 32px. Each layer has its own overlapping directional `mask-image` and `-webkit-mask-image` alpha gradient. The edge band uses `pointer-events: none` and fades its opacity when visibility changes.

The top band becomes visible when document scrollTop exceeds 2 CSS pixels. The bottom band remains visible while the document has more than 8 CSS pixels of scroll range remaining. Scroll updates are coalesced to one `requestAnimationFrame`; document/body resize is observed to handle page-content changes.

## Layering

- Progressive blur root: z-index 30.
- CNDY Liquid Glass bottom dock: z-index 45.
- Modal/dialog scrim: z-index 50.

The current app header is in normal document flow, not fixed. It scrolls beneath the top edge effect. This update does not change header positioning.

## Appearance

The tint is low-opacity white and becomes slightly stronger in light mode. The blur layers are hidden when CSS backdrop-filter is unsupported. No CNDY tab shader, renderer options, backdrop callback, or tab geometry was changed.

## Validation status

Source inspection and protected-camera-file hash checks are performed for this candidate. Full TypeScript/Vite build and Android WebView device testing remain required. In particular, verify backdrop-filter behavior and mask composition on the device's installed Android System WebView, scroll transitions, fixed tabs, modal stacking, and pointer transparency.
