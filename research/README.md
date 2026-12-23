# Research archive

This folder preserves the raw v0.3.11 device logs used to establish the v0.4.0 integration baseline. The original observer implementations and historical reverse-engineering reports remain in `app/src/main/java/.../hook/` and `docs/`.

## v0.3.11 log segmentation

- `v0311.log` + `v0311p2.log`: one camera process, PID 19536, approximately 20:01:29–20:04:45 on 2026-12-18.
- `v0311AutoLens.log` + `v0311AutoLensp2.log`: a different camera process, PID 24208, approximately 20:07:44–20:08:05.
- A preceding portion of the PID 24208 process was not supplied. The first Auto Lens part begins at event ID `#08341`; therefore the Maker initialization and `enableAutoFallBack(true)` evidence is absent from this archive.
- The Auto Lens test label/time supplied by the tester places the intended ON test around 20:08, but the available files do not independently prove that `MakerConnectionInfo` received `true`. Treat that condition as **unverified** until a complete startup log shows the policy hand-off.
- Do not merge PID 19536 and PID 24208 into one test session.

## Known event-ID gaps from the supplied exports

- `v0311.log`: 23 internal event IDs absent.
- `v0311p2.log`: 82 internal event IDs absent.
- `v0311AutoLens.log`: 134 internal event IDs absent.
- `v0311AutoLensp2.log`: no internal event-ID gap detected.

Missing logger event IDs are missing log records, not proof of camera frame drops. Transition terminal summaries remain the authoritative count for callbacks observed by the trace; individual missing sample lines must not be reconstructed by interpolation.
