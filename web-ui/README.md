# Liquid Glass Web UI

This React 19 application is the main UI for Samsung Smooth Zoom. Vite compiles it into `app/src/main/assets/liquidglass/`, where AndroidX `WebViewAssetLoader` serves it from the APK.

The official component folder is fetched from `https://liquidglass.onemorethink.dev/r/liquid-glass.json` via `shadcn@4.24.1` by the Android Gradle build when required source files are missing. The component sources must remain verbatim. Application pages, native bridge types and layout styling are authored in `src/App.tsx` and `src/index.css`.

For a standalone UI build, first run `npm install`, then `npx --yes shadcn@4.24.1 add https://liquidglass.onemorethink.dev/r/liquid-glass.json --yes --overwrite`, then `npm run build`. Normal Android Studio builds perform these steps automatically through Gradle.
