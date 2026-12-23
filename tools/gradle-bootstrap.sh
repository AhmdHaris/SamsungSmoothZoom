#!/usr/bin/env sh
set -eu

# Download only the small official Wrapper JAR. The wrapper itself downloads the
# pinned Gradle distribution and verifies distributionSha256Sum from properties.
GRADLE_VERSION="9.8.1"
WRAPPER_JAR_SHA256="3b8a25775a69158b5ad2b1d17a80a88dc7b40a352a73eb27d06c612a7ce68e98"
PROJECT_ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
WRAPPER_DIR="$PROJECT_ROOT/gradle/wrapper"
WRAPPER_JAR="$WRAPPER_DIR/gradle-wrapper.jar"
TEMP_JAR="$WRAPPER_JAR.download"
WRAPPER_URL="https://raw.githubusercontent.com/gradle/gradle/dcc5ee0ec88270575344e6afd490f96d96f84ab3/gradle/wrapper/gradle-wrapper.jar"

fail() { printf 'ERROR: %s\n' "$1" >&2; exit 1; }

mkdir -p "$WRAPPER_DIR"
rm -f "$TEMP_JAR"
printf 'Downloading checksum-pinned Gradle Wrapper JAR for %s...\n' "$GRADLE_VERSION"
if command -v curl >/dev/null 2>&1; then
    curl --fail --location --retry 3 --retry-delay 2 --output "$TEMP_JAR" "$WRAPPER_URL"
elif command -v wget >/dev/null 2>&1; then
    wget --tries=3 --output-document="$TEMP_JAR" "$WRAPPER_URL"
else
    fail "Install curl or wget to download the Gradle Wrapper JAR."
fi

if command -v sha256sum >/dev/null 2>&1; then
    ACTUAL_SHA="$(sha256sum "$TEMP_JAR" | awk '{print $1}')"
elif command -v shasum >/dev/null 2>&1; then
    ACTUAL_SHA="$(shasum -a 256 "$TEMP_JAR" | awk '{print $1}')"
else
    rm -f "$TEMP_JAR"
    fail "sha256sum or shasum is required to verify the Wrapper JAR."
fi
[ "$ACTUAL_SHA" = "$WRAPPER_JAR_SHA256" ] || {
    rm -f "$TEMP_JAR"
    fail "Gradle Wrapper JAR checksum mismatch. Expected $WRAPPER_JAR_SHA256, got $ACTUAL_SHA."
}
mv "$TEMP_JAR" "$WRAPPER_JAR"
printf 'Pinned Wrapper JAR checksum verified. The Wrapper will download the pinned Gradle distribution.\n'
