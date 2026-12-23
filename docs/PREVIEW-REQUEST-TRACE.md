# Preview / Record Repeating-Request Trace — v0.3.4

## Why this was added

The v0.3.3 logs appeared to show a mismatch between `engine.apply.request.execute`, `maker.base.apply.settings`, and `device.preview.apply.settings`. Counting only the Preview class was incomplete: the existing hook matrix already contains a separate Record repeating-state observer.

Recounting the supplied v0.3.3 logs gives:

| Event | Auto Lens Switching ON log | OFF log |
|---|---:|---:|
| `engine.apply.request.execute` | 353 | 570 |
| `engine.common.apply.updater` | 322 | 528 |
| `maker.base.apply.settings` | 341 | 539 |
| `device.preview.apply.settings` | 341 | 5 |
| `device.record.apply.settings` | 2 | 535 |

The Preview/Record split accounts for the apparent discrepancy in the two supplied test logs. It does **not** establish why the active repeating state differs between the ON and OFF captures. In particular, it is not enough to claim that Auto Lens Switching itself caused the state change; mode/session context needs to be controlled and logged.

## DEX-verified request path

1. `MakerBase.applySettings()` validates that the maker session is `CONNECTED` and calls `mCamDevice.c()`.
2. `CamDeviceImpl.c()` reads its current repeating state (`f0`) and dispatches `applySettings()` to that state.
3. `CamDeviceRepeatingStatePreview.applySettings()` invokes `CamDeviceImpl.m0()` to restart the preview repeating request path.
4. The preview path selects the normal/high-speed branch (`I(...)` / `G(...)`) and reaches `CamDeviceImpl.s0(...)`.
5. `CamDeviceImpl.s0(...)` builds a `CamDeviceCaptureRequestGroup` and calls `CameraCaptureSession.setRepeatingBurst(...)` with a preview capture callback.
6. `CamDeviceRepeatingStateRecord.applySettings()` has its own restart path and reaches `CamDeviceImpl.t0(...)`.
7. `CamDeviceImpl.t0(...)` also builds repeating requests and calls `CameraCaptureSession.setRepeatingBurst(...)` with a record capture callback.

The `Record` label identifies the active Core2 repeating-state class. It does not, on its own, prove that video recording is currently being saved to a file.

## New observer hooks

- `device.repeating.state.dispatch` — observes `CamDeviceImpl.c()` and reports the active `f0` repeating-state class.
- `device.preview.camera2.submit` — observes `CamDeviceImpl.s0(...)`, including repeating-request counts, high-speed flag, session mode and returned sequence ID.
- `device.record.camera2.submit` — observes `CamDeviceImpl.t0(...)` with the same fields.

Existing hooks retained:

- `engine.apply.request.execute`
- `maker.base.apply.settings`
- `device.preview.apply.settings`
- `device.record.apply.settings`

`CamDeviceRepeatingRequestCnt.toString()` exposes named stream counters in the inspected DEX, so v0.3.4 records its output without assigning undocumented meanings to the individual obfuscated integer fields.

## How to run a useful A/B trace

1. Keep the camera mode, resolution, frame rate, lens, zoom range, and test duration identical between runs.
2. Change only Auto Lens Switching between OFF and ON.
3. Begin each trace after the camera preview has stabilized, then perform the same zoom sequence.
4. Compare, in order: `maker.base.apply.settings` → `device.repeating.state.dispatch` → Preview/Record state `applySettings` → Preview/Record `camera2.submit`.
5. Check the returned Camera2 sequence IDs and any thrown exceptions. A returned sequence ID means the API call returned; it is not proof of HAL acceptance or a displayed frame.

The v0.3.4 observers do not alter request counters, request builders, capture callbacks, session mode or repeating state.
