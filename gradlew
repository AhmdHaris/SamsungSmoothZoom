#!/usr/bin/env sh
set -eu

APP_HOME="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
WRAPPER_JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
EXPECTED_WRAPPER_SHA="3b8a25775a69158b5ad2b1d17a80a88dc7b40a352a73eb27d06c612a7ce68e98"

if [ ! -f "$WRAPPER_JAR" ]; then
    "$APP_HOME/tools/gradle-bootstrap.sh"
fi

if command -v sha256sum >/dev/null 2>&1; then
    ACTUAL_WRAPPER_SHA="$(sha256sum "$WRAPPER_JAR" | awk '{print $1}')"
elif command -v shasum >/dev/null 2>&1; then
    ACTUAL_WRAPPER_SHA="$(shasum -a 256 "$WRAPPER_JAR" | awk '{print $1}')"
else
    echo "ERROR: sha256sum or shasum is required to verify gradle-wrapper.jar." >&2
    exit 1
fi

[ "$ACTUAL_WRAPPER_SHA" = "$EXPECTED_WRAPPER_SHA" ] || {
    echo "ERROR: Gradle Wrapper JAR checksum mismatch: $ACTUAL_WRAPPER_SHA" >&2
    exit 1
}

command -v java >/dev/null 2>&1 || {
    echo "ERROR: Java was not found. Install JDK 17 or newer." >&2
    exit 1
}

exec java -classpath "$WRAPPER_JAR" org.gradle.wrapper.GradleWrapperMain "$@"
