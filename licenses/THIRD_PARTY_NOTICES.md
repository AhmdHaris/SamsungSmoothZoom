# Third-party notices

## Mochi Compose

- Project: https://github.com/feice11/mochi-compose
- Maven artifacts: `io.github.feice11:mochi-compose:0.8.5`, `mochi-ios:0.8.5`, `mochi-icons:0.8.5`
- License: Apache License 2.0 for Mochi Compose project sources.
- Icons: bundled Lucide icon collection (Lucide 1.86.0), ISC License.
- The app consumes pinned Maven artifacts; it does not vendor or modify Mochi source files in this source ZIP. License and copyright notices are distributed by the upstream artifacts.

## AndroidX / Jetpack Compose

- AndroidX and Jetpack Compose dependencies are resolved from Google Maven under their respective upstream licenses.
- Dependency versions are pinned directly or by the AndroidX Compose BOM in `app/build.gradle.kts`.

## libxposed

- Project: https://github.com/libxposed
- API and service artifacts are consumed from Maven Central; their upstream notices remain with the resolved artifacts.
