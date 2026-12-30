#!/usr/bin/env sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TMP="${TMPDIR:-/tmp}/ssz-compatibility-core"
rm -rf "$TMP"
mkdir -p "$TMP"

kotlinc \
  "$ROOT/tools/compatibility-smoke/Stubs.kt" \
  "$ROOT/tools/compatibility-smoke/StatusStub.kt" \
  "$ROOT/tools/compatibility-smoke/ConfigStub.kt" \
  "$ROOT/tools/compatibility-smoke/SmokeMain.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/hook/CameraVersionProfile.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/hook/CameraCompatibilityPolicy.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/root/LsposedVerboseLogParser.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/util/CubicBezier.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/util/CubicBezierPolynomial.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/util/CubicBezierInverseSolver.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/util/CubicBezierMonotonicity.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/util/UniversalCubicBezier.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/engine/ZoomCurveSampleGenerator.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/engine/LogZoomTrajectory.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/engine/ZoomSampleTimeline.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/engine/ZoomSampleScheduleValidator.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/engine/UniversalCubicZoomEngine.kt" \
  "$ROOT/app/src/main/java/dev/haris/smoothzoom/engine/Camera17ZoomLevelSchedule.kt" \
  -include-runtime -d "$TMP/compatibility-core.jar"

if [ "$#" -gt 0 ]; then
  java -jar "$TMP/compatibility-core.jar" "$1"
else
  java -jar "$TMP/compatibility-core.jar"
fi
