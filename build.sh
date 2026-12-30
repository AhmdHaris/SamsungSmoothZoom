#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
VERSION="0.5.6-material-container-delete-alert"
DEBUG_APK="dist/SamsungSmoothZoom-v${VERSION}-debug.apk"
RELEASE_APK="dist/SamsungSmoothZoom-v${VERSION}-release.apk"

printf '\nSamsung Smooth Zoom v%s build\n' "$VERSION"
if ! command -v java >/dev/null 2>&1; then echo "ERROR: JDK 17+ was not found." >&2; exit 1; fi
JAVA_SPEC="$(java -XshowSettings:properties -version 2>&1 | awk -F'= ' '/java.specification.version/ {print $2; exit}')"
case "$JAVA_SPEC" in 1.*) JAVA_MAJOR="${JAVA_SPEC#1.}" ;; *) JAVA_MAJOR="${JAVA_SPEC%%.*}" ;; esac
case "$JAVA_MAJOR" in ''|*[!0-9]*) echo "ERROR: Cannot determine Java version (java.specification.version=$JAVA_SPEC)." >&2; exit 1 ;; esac
[ "$JAVA_MAJOR" -ge 17 ] || { echo "ERROR: JDK 17+ required; detected Java $JAVA_SPEC." >&2; exit 1; }
printf 'Java version: %s\n' "$JAVA_SPEC"

if [ ! -f gradle/wrapper/gradle-wrapper.jar ]; then
    printf '\n[1/5] Bootstrap the official Gradle Wrapper JAR...\n'
    ./tools/gradle-bootstrap.sh
else
    printf '\n[1/5] Wrapper JAR exists; verifying official checksum...\n'
    EXPECTED="3b8a25775a69158b5ad2b1d17a80a88dc7b40a352a73eb27d06c612a7ce68e98"
    if command -v sha256sum >/dev/null 2>&1; then ACTUAL="$(sha256sum gradle/wrapper/gradle-wrapper.jar | awk '{print $1}')"; else ACTUAL="$(shasum -a 256 gradle/wrapper/gradle-wrapper.jar | awk '{print $1}')"; fi
    [ "$ACTUAL" = "$EXPECTED" ] || { echo "ERROR: untrusted Gradle Wrapper JAR checksum: $ACTUAL" >&2; exit 1; }
fi

mkdir -p dist
# Remove stale artifacts so a failed/unsigned build cannot leave an old APK looking current.
rm -f "$DEBUG_APK" "$RELEASE_APK"
printf '\n[2/5] Running unit tests and compiling Debug APK...\n'
./gradlew :app:testDebugUnitTest :app:assembleDebug --no-configuration-cache --no-parallel
[ -f app/build/outputs/apk/debug/app-debug.apk ] || { echo "ERROR: expected Debug APK was not found." >&2; exit 1; }
cp app/build/outputs/apk/debug/app-debug.apk "$DEBUG_APK"

printf '\n[3/5] Checking Release signing configuration...\n'
if [ ! -f signing.properties ]; then
    printf 'SKIP: signing.properties was not found. No unsigned Release APK will be published.\n'
    printf 'See docs/RELEASE-SIGNING.md and signing.properties.example to configure a signed User APK.\n'
    printf '\n[5/5] DEBUG BUILD SUCCESS\nDebug APK: %s\n' "$PWD/$DEBUG_APK"
    exit 0
fi

printf '\n[4/5] Building signed Release APK...\n'
./gradlew :app:assembleRelease --no-configuration-cache --no-parallel
[ -f app/build/outputs/apk/release/app-release.apk ] || { echo "ERROR: expected Release APK was not found." >&2; exit 1; }
cp app/build/outputs/apk/release/app-release.apk "$RELEASE_APK"
printf '\n[5/5] BUILD SUCCESS\nDebug APK:   %s\nRelease APK: %s\n' "$PWD/$DEBUG_APK" "$PWD/$RELEASE_APK"
printf 'NOTE: Debug and Release use different signing identities unless configured with the same key. Export app config before switching signatures.\n'
