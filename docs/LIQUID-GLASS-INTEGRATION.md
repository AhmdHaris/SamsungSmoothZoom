# Liquid Glass UI integration notes

## Source of truth

The UI uses the official React component files from the Liquid Glass registry at `https://liquidglass.onemorethink.dev/r/liquid-glass.json`. The registry is installed with the version-pinned `shadcn@4.24.1` CLI. Component source is kept verbatim; app-specific layout, text, state and callbacks live in `web-ui/src/App.tsx` and `web-ui/src/index.css`.

Liquid Glass is not an Android-native widget package. The official documentation describes React controls rendered with WebGL2, with CSS rendering retained as a fallback when WebGL2 is unavailable. Android therefore hosts the React app in one local-origin `WebView`; this is the launch UI, not a secondary preview Activity.

## Runtime architecture

- `ui.MainActivity` is the only launcher Activity and creates the WebView.
- `WebViewAssetLoader` serves the generated page from `https://appassets.androidplatform.net/assets/liquidglass/`.
- Gradle installs npm dependencies, fetches missing official component sources, compiles TypeScript/React with Vite, then packages the result into Android assets before `preBuild` completes.
- A restricted `SmoothZoomNative` JavaScript interface delegates only the app operations that remain native: config, profile management, JSON import/export, app event logs, camera version/heartbeat snapshot, external URL handoff and root camera restart. The synchronous snapshot getter reads a volatile JSON cache; repository and event-log reads stay on the Activity thread.
- WebView file/content access and mixed content are disabled. Navigation is limited to the local appassets origin; external links are handed to Android intents after URL validation.

## UI surface

- Home: module/camera heartbeat state, Camera 16 versus Camera 17 detection, installed-hook counts, configuration bridge status, active tuning summary, restart confirmation and observer scope.
- Zoom: engine opt-in, independent zoom-in/zoom-out/lens-switch profiles, durations, curve presets, Bézier handles, sample interval and local curve preview.
- Appearance: single Liquid Glass design system, WebGL2 capability status and System/Light/Dark theme.
- Data & Logs: named profiles, configuration JSON import/export, and app event-log refresh/clear/export.

Primary navigation uses CNDY1390 `liquid-glass-surfaces` Bottom Tabs, pinned to the exact npm version `0.1.0-rc.0` (never the moving `@next` tag). The component is rendered inside the existing React/WebView UI; it does not add Compose, Miuix, or Material 3. In-page segmented choices continue to use the official `GlassTabs` component. Camera and WebGL2 status remain static readable indicators rather than animated badges. Restart uses the official slide-to-confirm control because it is a disruptive action.

The Bottom Tabs backdrop is an app-owned Canvas generated from the same effective System/Light/Dark theme and accent color passed to the tab renderer. `backdrop.render(width, height)` returns that Canvas; it does not attempt to screenshot DOM cards or text. On theme/accent changes the component updates the renderer theme and refreshes its backdrop; it also refreshes after viewport/scroll changes and destroys the WebGL instance on unmount. The current Appearance screen exposes System/Light/Dark only, while the selected tab accent matches the app's existing sky-blue accent. If accent or wallpaper controls are added later, their state must be wired into the same backdrop props.

The floating tab dock uses `touch-action: none` so horizontal dragging cannot be interpreted as page scrolling. The content column reserves space for the fixed dock and `env(safe-area-inset-bottom)` so the last card/footer remains reachable above it. If WebGL2 is unavailable or initialization fails, an accessible CSS fallback nav is shown.

## Preserved native behavior

No UI migration changes HookTargets, the Samsung curve implementation, eligibility gates, sample generation, fallback behavior, observer payloads, or LSPosed scope. Custom zoom remains OFF by default. The existing authorized `List<Any?>` to `Array<Any?>` adapter remains the only compatibility edit at the hook installer call site.

## Verification boundary

The source verifier checks structural invariants, app identity, 79 HookTargets, protected core SHA-256 values, config migration, WebView restrictions and asset-packaging guards. It is not an APK build. Android Gradle compilation, the npm production bundle, actual WebGL2 initialization and on-device touch/layout performance must still be verified on a workstation with JDK, Android SDK and internet access.
