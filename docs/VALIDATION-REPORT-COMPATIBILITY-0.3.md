# Source Validation Report — Samsung Smooth Zoom 0.5.0-compat.3

Date: 25 December 2026 (WIB)  
Project: `SamsungSmoothZoom-0.5.0-compat.3-Universal-Cubic-Family-Testing`  
Android package: `dev.haris.smoothzoom`  
Target package: `com.sec.android.app.camera`  
Version code/name: `22` / `0.5.0-compat.3`

## 1. Source provenance

This project continues from the user-confirmed `SamsungSmoothZoom-LensSwitch-Animation-Experiment-0.1.1-FULL-SOURCE.zip`, which the user identified as the source of their 24 December 2026 20:14 WIB local build. GitHub `main` was not used as the current source baseline.

The Camera 16 legacy core, its 79-target definitions, the Camera 17 reference adapter, lens/transition analysis, and Liquid Glass application identity were retained. The new family policy changes routing and test isolation; it does not rewrite the user's baseline by taking a different remote branch.

## 2. Requested family policy implemented

| Samsung Camera versionName | Result | Cubic behavior |
|---|---|---|
| Every `15.x` | `CAMERA15_LOCKED` | Disabled; no feature hooks or camera observers after bootstrap version detection |
| Every `16.x` | `UNIVERSAL_CUBIC_TESTING` | Universal adapter attempted; Full Observer bundle attempted |
| Every `17.x` except `17.5.x` | `UNIVERSAL_CUBIC_TESTING` | Same test lane |
| Every `17.5.x` | `OBSERVER_ONLY` | No Cubic or Samsung-obfuscated observer hooks; generic Camera2/Choreographer only |
| `18.x` and newer | `OBSERVER_ONLY` | Generic Camera2/Choreographer only |
| malformed / unreadable / wrong package | `UNSUPPORTED` | Fail closed |

This is a user-defined experiment policy, not a declaration that Samsung's internal APIs are compatible across the family. The parser uses numeric major/minor components from `PackageInfo.versionName`, not exact APK version codes or the two older exact reference profiles.

## 3. Runtime test lane

For every in-scope Camera 16/17 build, the router attempts:

- Camera 16 observer mapping: 79 target definitions based on reference `16.0.00.74`. The legacy Camera 16 curve-list replacement is explicitly disabled in this lane.
- Universal Cubic adapter based on reference `17.0.00.43`, including runtime reflection/structure validation before the adapter hooks can modify a curve.
- Camera 17 zoom observers (6), transition/preview/Maker observers (16), and lens-selection observer (1).
- Generic Android Camera2 metadata (2) and Choreographer (1) observers.

The Camera 16 observer bundle and Camera 17 observer/adapter are all attempted independently. A target can be absent or have a signature mismatch on a given Samsung build. Individual target outcomes are logged rather than silently treated as installed.

Only the Universal Cubic adapter may attempt a curve mutation in this lane. It is force-enabled in memory for this experiment, without changing the user's saved `camera17.enabled` preference. Native physical lens selection, Camera2 requests, HAL, AF/AE, OIS/EIS, and camera ID selection are not modified. Any failed runtime contract or transition guard must fail open and preserve Samsung's native curve.

## 4. Mathematical implementation

The mathematical core and derivation are in `docs/UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md`.

- Cubic Bézier easing solves `Bx(u)=x`, then evaluates `By(u)`; it does not incorrectly substitute normalized time directly as the Bézier parameter.
- Both coordinate derivatives are checked for monotonicity using the quadratic derivative minimum.
- The inverse uses up to 12 safeguarded Newton iterations and up to 48 bisection iterations, maintaining a valid bracket. The documented final bracket target is `2^-48` in parameter space.
- Zoom interpolation is performed in logarithmic ratio space: `z(t)=exp(ln(z0)+(ln(z1)-ln(z0))*E(t))`.
- The fallback animator mapper is algebraically derived so that the linear animator reproduces the same target ratio function, subject to ordinary Float and animator quantization.
- Samsung's reference integer conversion remains `(ratio * 1000f).toInt()`, with ULP correction, duplicate-level delay coalescing, exact endpoints, and final zero-delay sentinel.

## 5. Source-level checks performed

The following checks were run locally against this source tree:

- `tools/verify-protected-baseline.py`: PASS for all 12 protected files.
- The same verifier confirmed the original `installCamera16()` and `installCamera17()` router installer function bodies remain identical to their protected baseline hashes.
- Camera 17 runtime contract hash check: PASS.
- Experimental isolation checks: PASS, including Camera 16 legacy injector disabled in the family lane, in-memory test activation, saved preference preservation, Camera 15 lock, and whole-17.5 exclusion.
- `tools/verify-compatibility-core.sh`: PASS.
- Version family grid: 50 major/minor combinations across major versions 15–19.
- Independent Bézier reference comparisons: 40,004 PASS.
- Sample-list / ValueAnimator log-ratio parity comparisons: 30,015 PASS.
- Schedule endpoint, exact integer quantization, monotonicity, duration, and terminal sentinel checks: PASS.
- Shell syntax checks for `build.sh` and `tools/verify-compatibility-core.sh`: PASS.
- Python syntax check for `tools/verify-protected-baseline.py`: PASS.

These are source-level and JVM mathematical/policy checks. They do not execute Samsung Camera DEX, the LSPosed runtime, Android's real ValueAnimator on a device, or the camera preview pipeline.

## 6. Build and device-test boundary

No APK was built, by design, as requested. No Gradle Android build, Vite production build, or physical-device test is claimed for this revision.

The full Android Studio project source is included. The original 0.1.1 archive did not include the generated Liquid Glass component snapshot or `web-ui/package-lock.json`; the existing build pipeline fetches the configured official Liquid Glass registry component and resolves declared npm dependencies on the first build. Network access is required unless those exact files/dependencies already exist in the local working tree. Preserve the pinned `shadcn@4.24.1` source acquisition; do not replace it with a floating or unrelated component.

## 7. Compatibility limitations / next evidence required

The Universal Cubic adapter's Samsung DEX mapping is referenced from Camera `17.0.00.43`. Public APK catalog entries establish example version strings and package identity, not that every release retains the same obfuscated classes, fields, constructors, method signatures, runner semantics, or fallback animator identity. Runtime reflection is a guard, not a semantic proof.

The first user-built install on the target device must confirm:

1. router selects the correct family and prints a `runId`;
2. observer targets report `registered`, `not_found`, `signature_mismatch`, or `target_failed` individually;
3. the adapter logs `contract_validated` or the exact `contract_rejected` cause;
4. a zoom transition reaches `schedule_generated`;
5. either `sample_map_override` followed by runner consumption, or `fallback_animator_applied` and animator start, is observed;
6. correlated lens-selection and preview/frame events allow the maximum-zoom → native lens handoff → zoom-down-to-0.5x stutter scenario to be diagnosed.

A family router result, installed hook count, or generated schedule alone is not evidence that Cubic was consumed by Samsung or that visible stutter was fixed.

## 8. Build instruction

Open the project root in Android Studio and build it locally. This validation process intentionally does not create or include an APK, signing key, keystore, or `signing.properties`.
