# Samsung Camera version research notes

Research date: 25 December 2026 (WIB)

## What public APK listings establish

The package is `com.sec.android.app.camera`. Public catalog entries demonstrate that the four-part version string is not a single fixed value:

- Samsung Camera `16.5.00.55` is listed as version code `1650055020`, package `com.sec.android.app.camera`, uploaded 23 August 2026. Additional 16.5 builds include `16.5.01.26` (`1650126000`, uploaded 7 March 2026), `16.5.00.73`, `16.5.00.67`, and `16.5.02.31`.
- Samsung Camera `17.0.00.85` is listed as version code `1700085060`; another later branch example is `17.0.01.8` (`1700108020`, uploaded 9 October 2026). These are catalog records for package `com.sec.android.app.camera`.
- Samsung Camera `17.5.00.80` is listed as version code `1750080000`, package `com.sec.android.app.camera`, uploaded 12 December 2026. This is the concrete public example used for the project's explicit 17.5.x exclusion.

Sources:

1. APKMirror, Samsung Camera 16.5.00.55 APK details: <https://www.apkmirror.com/apk/samsung-electronics-co-ltd/samsung-camera/samsung-camera-16-5-00-55-release/samsung-camera-16-5-00-55-android-apk-download/>.
2. APKMirror, Samsung Camera version catalog with 16.5.03.2 and 17.0.00.85: <https://www.apkmirror.com/apk/samsung-electronics-co-ltd/samsung-camera/>.
3. APKMirror, Samsung Camera 17.0.00.85 details: <https://www.apkmirror.com/apk/samsung-electronics-co-ltd/samsung-camera/samsung-camera-17-0-00-85-release/samsung-camera-17-0-00-85-android-apk-download/>.
4. APKMirror, Samsung Camera 16.5.01.26 details: <https://www.apkmirror.com/apk/samsung-electronics-co-ltd/samsung-camera/samsung-camera-16-5-01-26-release/samsung-camera-16-5-01-26-android-apk-download/>.
5. APKMirror, Samsung Camera 17.0.01.8 details: <https://www.apkmirror.com/apk/samsung-electronics-co-ltd/samsung-camera/samsung-camera-17-0-01-8-release/samsung-camera-17-0-01-8-android-apk-download/>.
6. APKLinker, Samsung Camera 17.5.00.80 details: <https://www.apklinker.com/apk/samsung-electronics-co-ltd/camera/camera-17-5-00-80-release/samsung-camera-17-5-00-80-android-apk-download/>.

These are third-party APK catalog records, not a Samsung-published binary compatibility matrix. They establish example version strings and package identity, not internal class/method compatibility.

## Android version metadata contract

Android's `PackageInfo.versionName` is the package manifest's `versionName` and may be null. `versionCode` is deprecated from API 28; Android documents `getLongVersionCode()` as the replacement that includes the major portion. The implementation uses `versionName` for the readable major/minor family rule and retains version code separately for diagnostics.

Official Android reference: <https://developer.android.com/reference/android/content/pm/PackageInfo.html>.

## What cannot be verified from public version pages

A listing page cannot establish:

- whether a release keeps a Samsung obfuscated class name;
- whether the field types, constructors, or callback signatures are unchanged;
- whether the same method is reached by the same zoom transition;
- whether Camera 17's sample-list runner is still active rather than replaced;
- whether the fallback animator field still represents the target zoom animator;
- whether hook execution produces stable physical preview frames on any particular device.

The provided project's reverse-engineered reference sources are Camera `16.0.00.74` for the 79-target Camera 16 observer suite and Camera `17.0.00.43` for the Universal Cubic adapter and Camera 17 observer suites. This source release deliberately attempts those reference mappings across the user's requested family range, but reports missing/signature mismatch/contract rejection independently. It does not pretend that catalog version numbers prove structural compatibility.

## Routing policy in this source

- `15.*`: locked.
- `16.*`: Universal Cubic test attempt + Full Observer.
- `17.*` except `17.5.*`: Universal Cubic test attempt + Full Observer.
- `17.5.*`: generic Camera2/Choreographer observers only.
- `18.*` and above: generic Camera2/Choreographer observers only until a separate version-family policy is authorized and researched.

The policy uses the installed package `versionName`, not a list of APK version codes. Exact version codes are useful as log evidence and for future per-APK DEX audits, but they do not override this user-defined family policy.
