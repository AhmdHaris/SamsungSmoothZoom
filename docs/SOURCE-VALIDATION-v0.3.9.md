# Source Validation — v0.3.9

## Changes checked

- `MakerConnectionInfo.getParameters()` is hooked as an observer and snapshots only the returned parameter object; it does not mutate the map or `DeviceConfiguration`.
- `MakerBase.setCapturePhysicalId(DynamicShotInfo, CamCapability)` and `setCaptureSubPhysicalId(DynamicShotInfo)` are hooked with exact signatures from the supplied Camera 16.0.00.74 DEX.
- Physical-ID transition events read selected standard Camera2 result/request keys only after the stored physical ID changes.
- Auto Lens policy caller stack is sampled before invoking the original method so the Samsung `PrepareMakerRequest` or `PrepareVideoMakerRequest` callsite can be identified when present.

- Choreographer method selection is based on runtime reflective method signatures, not a hard-coded SDK 36 guard.
- Main-thread validation uses identity against `Looper.getMainLooper()`.
- SurfaceView JankData is reflective and optional. Missing registration API or timestamp getters never become fabricated zero values.
- The observer resolves the SurfaceView through the reverse-engineered Samsung Camera callback receiver (`this$0` → `PreviewSurfaceManager.mSurfaceView`).
- SurfaceView listener registration is retained and a removal request is made on `surfaceDestroyed` when `removeAfter(long)` exists.
- Preview animation hide/cancel no longer immediately destroys the correlation session; the bounded idle timeout or next request finalizes it.

## Runtime assertions to inspect

1. `framework.choreographer.doFrame` log reports a discovered signature and `runtimeSdk=37`; no `expected Android 16/API 36` skip should occur.
2. `DISPLAY_FRAME` records show `mainLooper=true` and a non-zero `uiChoreographerFrames` count during a zoom session.
3. On platforms that expose the SurfaceView JankData listener, `SURFACE_JANK event=registered` is logged once per SurfaceView lifecycle.
4. On platforms that do not expose the API, `SURFACE_JANK event=registration_unavailable` is logged once and the SurfaceHolder lifecycle observer continues.
5. When presentation getters are available, `presentation=measured` appears only when desired and present timestamps are both valid.
6. The final session summary includes `surfaceJankSamples`, `surfaceJankNonZeroTypeSamples`, `surfacePresentationSamples`, and `maxSurfacePresentationLatenessMs`.
7. A preview-animation hide/cancel produces `event=terminal_milestone`; the final summary is deferred until the correlation window expires or another request supersedes the session.

## Validation boundaries

- Static source inspection does not replace compilation against Android SDK and libxposed dependencies.
- Full APK build requires JDK 17+, Gradle wrapper bootstrap, Android SDK API 37.1, and dependency access.
- Runtime validation requires the actual SM-G780G / Samsung Camera 16.0.00.74 environment.
- If runtime API 37.1 does not expose the JankData listener (documented as a later API 37 maintenance addition), no per-SurfaceView presentation timestamp can be measured by this optional path. The module reports this explicitly.

## Validation boundaries

The additional metadata fields are best-effort: unavailable keys, unsupported fields, or reflection failures are logged as null/unavailable and do not affect the original camera method. A metadata correlation is not proof of the HAL's internal decision rule.

## Local validation status for v0.3.9

- Source/DEX signature cross-check: **PASS** for the three added hook targets against the supplied Samsung Camera 16.0.00.74 smali.
- Static source inspection: **PASS** for the added observer paths and read-only behavior. A standalone `kotlinc` attempt without Android/libxposed/project dependencies was inconclusive and is not counted as compilation.
- Android Gradle unit tests and `assembleDebug`: **NOT RUN** in this container because Android SDK / `ANDROID_HOME` and a bootstrapped Gradle Wrapper JAR are unavailable.
- Target-device LSPosed runtime validation: **NOT RUN**.

A source archive is not an APK build. Do not install this version until the user has built the APK with the documented PC toolchain and confirmed successful Gradle tests/build.
