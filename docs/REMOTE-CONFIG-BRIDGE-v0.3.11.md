# v0.3.11 — libxposed remote configuration bridge

## Purpose

The Compose module app and the hooked Samsung Camera run in separate processes. Normal app `SharedPreferences` are not a direct cross-process configuration channel. v0.3.11 adds a read/write bridge using the libxposed Service API in the module app and the libxposed remote-preferences API in the hooked process.

This bridge is transport-only in v0.3.11. `RemoteZoomConfigReader` logs the loaded immutable `AppConfig` snapshot, but no camera hook applies its curve or duration values yet.

## API surface

The project compiles against libxposed API `102.0.0` and the official libxposed Service artifact `102.0.0`. The Service README describes this library as the communication interface between the Xposed framework and module app. The API README specifies `compileOnly("io.github.libxposed:api:102.0.0")` for module developers. See:

- https://github.com/libxposed/api
- https://github.com/libxposed/service

Remote preferences are available only when `getFrameworkProperties()` includes `XposedInterface.PROP_CAP_REMOTE`. In hooked apps, `XposedInterface.getRemotePreferences(group)` is read-only. The module application receives a service-side preferences object through `XposedService.getRemotePreferences(group)` and writes the values there.

## Writer: module app

`SmoothZoomApplication`:

1. Registers an `XposedServiceHelper.OnServiceListener` from `Application.onCreate()`.
2. On service bind, checks `XposedService.PROP_CAP_REMOTE` in the framework properties.
3. Opens group `dev.haris.smoothzoom.zoom`.
4. Accepts a config snapshot when `MainActivity` loads local settings and whenever the UI persists an update.
5. Debounces frequent slider/Bézier edit updates by 180 ms.
6. Serializes commits on a single background executor and uses synchronous `commit()` on that worker, not on the UI thread.
7. Retains only the latest pending snapshot if a newer UI state arrives during a commit.
8. Reads the existing revision/payload from one `getAll()` result during service bind.
9. Reconciles the locally pending revision with the framework's existing revision under a shared lock, so `onServiceBind()` cannot overwrite a newer UI snapshot observed concurrently.

The writer sends all fields through one `SharedPreferences.Editor` and one `commit()` call. The camera reader obtains the preference map through one `getAll()` invocation rather than issuing independent `getString()`/`getLong()` calls. This reduces torn-read exposure; the public API documentation does not promise a cross-key transactional snapshot, so v0.3.11 still logs revision and payload metadata for live consistency verification.

The app writes:

| Key | Value |
|---|---|
| `config_json` | `AppConfig.toJson()` snapshot |
| `profile_name` | Active profile name |
| `published_at_ms` | Wall-clock publish timestamp |
| `revision` | Process-local incrementing revision |
| `publisher_version` | Module version string |

The service library is Direct-Boot aware. The Application callback therefore avoids reading credential-protected settings at service-bind time. `MainActivity` loads the local config only after user unlock and then publishes the snapshot.

## Reader: Samsung Camera process

`RemoteZoomConfigReader.install(XposedModule)`:

1. Checks `module.getFrameworkProperties()` for `PROP_CAP_REMOTE`.
2. Obtains the same group from `module.getRemotePreferences()`.
3. Registers a `SharedPreferences.OnSharedPreferenceChangeListener`.
4. Reads the initial snapshot after listener registration to close the publish-between-read-and-register race.
5. Parses `config_json` with `AppConfig.fromJson()` and reads revision/publisher metadata.
6. Stores the parsed config in an `AtomicReference<Snapshot?>`.
7. Ignores callbacks delivered by an obsolete preferences instance after service recovery.
8. Emits `CONFIG_BRIDGE` logs when a new revision is loaded or parsing fails.

The reader exposes `currentSnapshot()` and `currentConfig()` for a later implementation. v0.3.11 deliberately does not pass these values to `CameraHookInstaller` or change Samsung behavior.

## Runtime states to expect

- `state=unavailable reason=framework_remote_capability_missing` — the framework does not provide remote-preferences capability. Core camera observers may still install.
- `state=waiting_for_config` — remote group is readable but no app snapshot has been published yet. Open the module app once.
- `state=loaded` — a valid config snapshot was parsed. Confirm `revision`, `publisherVersion`, `profile`, `durationMs`, Bézier coordinates, and lens settings.
- `state=invalid_config` — JSON or schema parsing failed. The previous in-memory snapshot, if any, is not silently replaced by an invalid parse.
- app log `remote config published` — the writer committed a revision. This is separate from the camera process confirming `state=loaded`.

## Operational sequence for device testing

1. Enable module scope only for `com.sec.android.app.camera` in LSPosed.
2. Launch Samsung Smooth Zoom once after unlock.
3. Confirm the module app event/log output reports a successful remote config publish.
4. Restart Samsung Camera so the reader initializes with the target process.
5. Confirm the camera process logs `CONFIG_BRIDGE state=loaded` and the expected revision/profile.
6. Change a profile setting in the app while Samsung Camera remains open. Confirm a new revision appears in the camera log. This validates the listener update path.

If the framework lacks remote-preferences capability, do not treat this as a camera hook failure. Record the capability state; a supported framework is a prerequisite for this bridge.

## Safety / v0.4.0 boundary

- The writer publishes data only; it does not issue camera commands.
- The reader parses and stores a snapshot only; it does not mutate camera settings.
- The target process does not write to the remote preferences.
- The bridge does not depend on `XSharedPreferences` or legacy Xposed APIs.
- No custom curve is active merely because `CONFIG_BRIDGE state=loaded` appears.

In v0.4.0, the validated snapshot can become input to the custom curve engine only after the sample injection boundary, lifecycle, cancellation, and native fallback have been proven on the target device.
