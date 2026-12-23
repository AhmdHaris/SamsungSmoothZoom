# Camera 16 / Camera 17 Capability UI — Source Validation

## Intended architecture

The app keeps one Liquid Glass WebView UI. The native host reports the exact installed
Samsung Camera build and the backend mode that the camera process actually started.
The UI uses those two values to expose capabilities:

| Exact installed build | Runtime mode | UI behavior |
|---|---|---|
| `16.0.00.74` | `CAMERA16_ENGINE` | Existing Camera 16 curve editor may be configured. Runtime injection still depends on the existing eligibility checks and remote config bridge. |
| `17.0.00.43` | `CAMERA17_OBSERVER` | Observer-only capability panel. Camera 16 curve controls are not exposed or applied. Saved Camera 16 values are retained. |
| Any other / unreadable build | `UNSUPPORTED` / `UNKNOWN` | Tuning is locked and the version router fails closed. |

The UI requires the live heartbeat mode to match the exact installed profile before it
reports the runtime as healthy. A stale heartbeat is not presented as a live status; retained
hook counters are labelled as the last observed values.

## Source isolation checks

The following Camera 16 files have identical SHA-256 values to the retained source baseline:

| File | SHA-256 |
|---|---|
| `app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt` | `a8a6856d9bbdcdec8b2349da0cb808d9ea2d1f5e532023c22a575ba22af76550` |
| `app/src/main/java/dev/haris/smoothzoom/hook/HookTargets.kt` | `1263859c9b7a8a370b1e46db05f2cfe4a8e3f86235460d44678c3f2d0af62d3c` |
| `app/src/main/java/dev/haris/smoothzoom/engine/CustomZoomCurveInjector.kt` | `620a1b9106b09344871e3511f4dce7dfeea9dbb1912d43a979fe361352834804` |
| `app/src/main/java/dev/haris/smoothzoom/hook/ZoomCurveTrace.kt` | `ed4afa0d2b6c08f06ad2ce5cb9414e405937a623518cae94c6b3cc187780ca9e` |
| `app/src/main/java/dev/haris/smoothzoom/hook/CameraZoomPayloadTrace.kt` | `aac004125909d9cfe9f461bcaa5023c518962fca8408cc9a91587100e659416c` |
| `app/src/main/java/dev/haris/smoothzoom/hook/RemoteZoomConfigReader.kt` | `1c8f33afa5de15eecbcb9616ae35ac89ff8e7ccc9a43c3a3913c1c4e2eb4a5f5` |

Static call-site inspection shows `RemoteZoomConfigReader.install()` and the original
`CameraHookInstaller` are called only inside the Camera 16 router branch. Camera 17 calls only
`Camera17ZoomObserver.install()` and `Camera17TransitionObserver.install()`; the aggregate
Camera 17 observer profile contains 6 zoom/apply observers plus 13 transition/Maker/preview
observers (19 total). Neither Camera 17 observer invokes the Camera 16 engine or writes camera
settings.

## Validation performed in the source workspace

- `tools/verify-v0.4.1-source.py`: **81/81 checks passed**.
- Capability routing and backend-health harness against the current status/profile sources:
  **14 assertions passed**.
- Kotlin compile-smoke: version router, Camera 17 zoom observer, Camera 17 transition observer,
  heartbeat, status contract and profile compiled against Android/libxposed API stubs.
- Camera 17 transition forensics verifier: **80 exact-Dex/source checks passed** against the supplied
  Camera `17.0.00.43` decompile; synthetic reflection registration smoke resolved all 13 newly added
  transition targets against signature-matching stubs (**13/13**).
- Re-run Kotlin compile-smoke for both Camera 17 observer classes and the version router passed against
  Android, Camera2, Samsung Core2 and LibXposed stubs. These are syntax/signature-shape checks, not an
  Android Gradle build or actual target-process registration test.
- Kotlin compile-smoke: status receiver and status reader compiled against Android API stubs.
- `web-ui/src/App.tsx`: TSX syntax parse passed and strict TypeScript check passed with local
  declarations for the imported Liquid Glass components. This validates the changed app
  component, not the complete dependency graph or Vite output.
- ZIP integrity and patch application are checked separately when the release archive is made.

## Not validated — do not treat this source as an installable APK yet

- No complete Android Gradle `assembleDebug` or Gradle unit-test run was performed.
- No full npm dependency install, complete project TypeScript build, or Vite production build
  completed. The dependency fetch previously failed with a registry DNS/network `EAI_AGAIN`.
- No physical-device runtime test was performed for Camera 16 or Camera 17.
- Camera 17 hook mapping remains specific to `17.0.00.43`; other releases require fresh DEX
  inspection and new exact-version tests.

The local build environment did not have a global Gradle installation, a checked-in Gradle
Wrapper JAR, or a configured Android SDK. The project bootstrap expects network access to obtain
the pinned Gradle wrapper/distribution and npm dependencies. No APK is included in this source ZIP.

## Android sender-identity API references

Heartbeat sender verification uses Android 14 / API 34 APIs: `BroadcastOptions.setShareIdentityEnabled`,
`BroadcastReceiver.getSentFromPackage`, and `BroadcastReceiver.getSentFromUid`. The camera-side
sender opts in to sharing identity; the app-side receiver checks both package name and UID.

- https://developer.android.com/reference/android/app/BroadcastOptions#setShareIdentityEnabled(boolean)
- https://developer.android.com/reference/android/content/BroadcastReceiver#getSentFromPackage()
- https://developer.android.com/reference/android/content/BroadcastReceiver#getSentFromUid()
