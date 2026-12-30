#!/usr/bin/env python3
"""Fast structural guard for the Samsung Smooth Zoom v0.5.6 source package."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]

def read(rel: str) -> str:
    path = ROOT / rel
    if not path.is_file():
        raise AssertionError(f"missing required source: {rel}")
    return path.read_text(encoding="utf-8")

def need(rel: str, *tokens: str) -> None:
    body = read(rel)
    for token in tokens:
        if token not in body:
            raise AssertionError(f"{rel}: required token absent: {token}")


def main() -> int:
    need("app/build.gradle.kts", 'versionCode = 29', 'versionName = "0.5.6-material-container-delete-alert"')
    need("app/src/main/java/dev/haris/smoothzoom/hook/CameraCompatibilityPolicy.kt",
         'if (major == 15)', 'if (major == 16)', 'if (major == 17 && minor != null && minor != 5)',
         'if (major == 17 && minor == 5)', 'Mode.UNIVERSAL_CUBIC_TESTING')
    need("app/src/main/java/dev/haris/smoothzoom/hook/CameraVersionRouter.kt",
         'installUniversalCubicTesting(owner, classLoader, versionName.orEmpty())',
         'enableCustomCurveInjection = false', 'adapterMode = "UNIVERSAL_CUBIC_TESTING"',
         'Camera17ZoomObserver.install', 'Camera17TransitionObserver.install',
         'Camera17LensSelectionObserver.install', 'TraceLog.beginDiagnosticSession(runId)')
    need("app/src/main/java/dev/haris/smoothzoom/hook/Camera17CubicCurveHook.kt",
         'adapterMode == "UNIVERSAL_CUBIC_TESTING"', 'verifyRuntimeContract(',
         'fail_open=true native_curve_untouched=true')
    need("app/src/main/java/dev/haris/smoothzoom/engine/UniversalCubicZoomEngine.kt",
         'createLinearRatioMapper', 'LogZoomTrajectory(', 'ZoomSampleTimeline.create(',
         'ZoomSampleScheduleValidator.validate(')
    need("app/src/main/java/dev/haris/smoothzoom/engine/LogZoomTrajectory.kt",
         'ln(', 'exp(', 'ratioAtDouble')
    need("app/src/main/java/dev/haris/smoothzoom/util/UniversalCubicBezier.kt",
         'CubicBezierInverseSolver.solveParameter', 'CubicBezierMonotonicity.validate')
    need("app/src/main/java/dev/haris/smoothzoom/util/CubicBezierInverseSolver.kt",
         'NEWTON_ITERATIONS', 'BISECTION_ITERATIONS', 'PARAMETER_EPSILON')
    need("docs/UNIVERSAL-CUBIC-MATHEMATICAL-CONTRACT.md",
         '2⁻⁴⁸', 'safeguarded Newton', 'logarithmic ratio space', 'fallback',
         'CubicBezierInverseSolver', 'ZoomSampleTimeline', 'ZoomSampleScheduleValidator')
    need("docs/CAMERA_16_17_UNIVERSAL_CUBIC_TESTING.md",
         'for every `16.*` build', '`17.5.*`', '79 source targets', 'runId')
    ui_path = "app/src/main/java/dev/haris/smoothzoom/ui/SamsungSmoothZoomApp.kt"
    ui_source = read(ui_path)
    need(ui_path,
         'UNIVERSAL CUBIC · TESTING', 'CAMERA 15 · LOCKED',
         'private val AppLook: MochiLook = MochiLooks.Ios.customize {',
         'MochiDialog(', 'MochiTabScaffold(', 'Curve Library')
    if not re.search(
        r"MochiTheme\(\s*look\s*=\s*AppLook,\s*isDark\s*=\s*isDark,\s*transition\s*=\s*themeReveal\s*\)",
        ui_source,
    ):
        raise AssertionError(
            f"{ui_path}: required MochiTheme(look = AppLook, isDark = isDark, transition = themeReveal) call absent"
        )
    need("app/src/main/java/dev/haris/smoothzoom/ui/MainActivity.kt",
         'setContent {', 'SamsungSmoothZoomApp(', 'MochiGraphicsLevel.Extra', 'Context.RECEIVER_EXPORTED')
    need("tools/verify-compatibility-core.sh", 'kotlinc', 'compatibility-core.jar')
    print("PASS: compat.3 family policy, guarded Cubic adapter, math, native Mochi UI, and docs")
    return 0

if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        raise SystemExit(1)
