#!/usr/bin/env python3
"""Verify source files that must remain byte-identical to Lens Switch Experiment 0.1.1."""
from __future__ import annotations

import hashlib
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PROTECTED = {
    "app/src/main/java/dev/haris/smoothzoom/hook/HookTargets.kt": "1263859c9b7a8a370b1e46db05f2cfe4a8e3f86235460d44678c3f2d0af62d3c",
    "app/src/main/java/dev/haris/smoothzoom/hook/CustomZoomEligibility.kt": "ec7da427c822582e9fc2299f3f3a3b7cf1e738f67386484631cb7282cb95c65b",
    "app/src/main/java/dev/haris/smoothzoom/hook/CustomZoomEngineContext.kt": "9f175de927634c5001c4dbbef243c1874d12fcdf41639ea8dd31977f02bc4c66",
    "app/src/main/java/dev/haris/smoothzoom/engine/CustomZoomCurveInjector.kt": "620a1b9106b09344871e3511f4dce7dfeea9dbb1912d43a979fe361352834804",
    "app/src/main/java/dev/haris/smoothzoom/engine/ZoomCurveSampleGenerator.kt": "3b4f29d7d1c1df64822ad6caa14332573a0f4f10bc5213007284e274bbbf2985",
    "app/src/main/java/dev/haris/smoothzoom/util/CubicBezier.kt": "753eb6221a7c825a604f03776030ab1621fffc326aed81f6cc8d495210369d39",
    "app/src/main/java/dev/haris/smoothzoom/engine/Camera17ZoomLevelSchedule.kt": "480e768497772655305aeacaee3aeda6ece2a040e62310843ffcb785270e3b48",
    "app/src/main/java/dev/haris/smoothzoom/hook/TemporaryLinkedHashMapOverride.kt": "d0b36f63eb804ec7e9d23a66659e44caa489d541a6f555edee18b7790f37ba76",
    "app/src/main/java/dev/haris/smoothzoom/lens/LensSwitchTracker.kt": "ca6c1d1539210be9d0bd19a1a33fcca69a5555dcda2d3b05aea427d6ccab6ce1",
    "app/src/main/java/dev/haris/smoothzoom/lens/LensHandoffPlanner.kt": "d3d6f837253a0f43f8ee75c952895cc88aa598a8320ba258f24bde74c4ebcf2b",
    "app/src/main/java/dev/haris/smoothzoom/lens/LensFrameAnalyzer.kt": "5de1b29129f9c5b94179f7bb8d65c3bb9043252f7d16b9ff0d3c1434eba44daa",
}
ROUTER = "app/src/main/java/dev/haris/smoothzoom/hook/CameraVersionRouter.kt"
ROUTER_FUNCTION_SHA256 = {
    "installCamera16": "92b9faf6c7821af5f8421f9867893ca269590a0bb35220867233918e4875fbcd",
    "installCamera17": "bbdd54d97e704ee323712ad0f0388a514470fe767eed564dd422d0e34a798f21",
}
CAMERA17_CONTRACT_FUNCTION_SHA256 = {
    "verifyRuntimeContract": "1554e0b0472e5756ab4e9d8492d74afc4f99e73a7bdfca669a5292dc721feb2b",
}


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def function_body(source: str, name: str) -> str:
    pattern = re.compile(r"\bprivate\s+fun\s+" + re.escape(name) + r"\s*\([^)]*\)\s*\{")
    match = pattern.search(source)
    if not match:
        raise ValueError(f"Missing private function: {name}")
    start = match.start()
    index = source.find("{", match.start())
    depth = 0
    in_string = False
    triple = False
    escaped = False
    while index < len(source):
        if source.startswith('"""', index) and not in_string:
            triple = not triple
            index += 3
            continue
        char = source[index]
        if triple:
            index += 1
            continue
        if in_string:
            if escaped:
                escaped = False
            elif char == "\\":
                escaped = True
            elif char == '"':
                in_string = False
        else:
            if char == '"':
                in_string = True
            elif char == "{":
                depth += 1
            elif char == "}":
                depth -= 1
                if depth == 0:
                    return source[start:index + 1]
        index += 1
    raise ValueError(f"Unclosed function body: {name}")


def main() -> int:
    failures = 0
    print("Protected source hashes:")
    for relative, expected in PROTECTED.items():
        path = ROOT / relative
        actual = sha256(path.read_bytes()) if path.is_file() else "MISSING"
        passed = actual == expected
        print(f"{'PASS' if passed else 'FAIL'}  {relative}")
        failures += not passed

    print("Router adapter function bodies:")
    router_path = ROOT / ROUTER
    source = router_path.read_text(encoding="utf-8") if router_path.is_file() else ""
    for name, expected in ROUTER_FUNCTION_SHA256.items():
        try:
            actual = sha256(function_body(source, name).encode("utf-8"))
        except ValueError:
            actual = "MISSING"
        passed = actual == expected
        print(f"{'PASS' if passed else 'FAIL'}  {name}()")
        failures += not passed

    camera17_path = ROOT / "app/src/main/java/dev/haris/smoothzoom/hook/Camera17CubicCurveHook.kt"
    camera17_source = camera17_path.read_text(encoding="utf-8") if camera17_path.is_file() else ""
    print("Camera 17 structural contract:")
    for name, expected in CAMERA17_CONTRACT_FUNCTION_SHA256.items():
        try:
            actual = sha256(function_body(camera17_source, name).encode("utf-8"))
        except ValueError:
            actual = "MISSING"
        passed = actual == expected
        print(f"{'PASS' if passed else 'FAIL'}  {name}()")
        failures += not passed

    installer_path = ROOT / "app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt"
    installer_source = installer_path.read_text(encoding="utf-8") if installer_path.is_file() else ""
    router_source = source
    policy_path = ROOT / "app/src/main/java/dev/haris/smoothzoom/hook/CameraCompatibilityPolicy.kt"
    policy_source = policy_path.read_text(encoding="utf-8") if policy_path.is_file() else ""
    ui_source = (ROOT / "app/src/main/java/dev/haris/smoothzoom/ui/SamsungSmoothZoomApp.kt").read_text(encoding="utf-8")
    test_lane_gate_checks = {
        "Camera16 legacy injector remains default ON only in its legacy installer": "private val enableCustomCurveInjection: Boolean = true" in installer_source,
        "Universal family lane explicitly disables Camera16 legacy curve replacement": "if (!enableCustomCurveInjection)" in installer_source and "disabled:read_only_observer_bundle_universal_adapter_owns_experiment" in installer_source,
        "Camera16 exact legacy helper remains available but family policy no longer selects it": "private fun installCamera16(" in router_source and "major == 16" in policy_source and "Mode.UNIVERSAL_CUBIC_TESTING" in policy_source,
        "Camera17 reference adapter remains available and guarded": "private fun installCamera17(" in router_source and "verifyRuntimeContract" in camera17_source,
        "Universal test mode force-enables Cubic in memory": 'adapterMode == "UNIVERSAL_CUBIC_TESTING"' in camera17_source and "forceEnabledForTesting = forceEnabledForTesting" in camera17_source,
        "Camera17 sample schedule and fallback use effective test enable": camera17_source.count("isEngineEnabled(context)") >= 4 and "context.forceEnabledForTesting || context.config?.camera17?.enabled == true" in camera17_source,
        "Saved Camera17 engine preference is logged separately from test override": "savedEnabled=${activeConfig.camera17.enabled} forcedTestEnable=${context.forceEnabledForTesting}" in camera17_source,
        "Native Compose UI exposes AUTO ON testing state": "UNIVERSAL CUBIC · TESTING" in ui_source,
        "Native Compose UI documents Camera16 and Camera17 family exclusion": "Camera 16.x and 17.x except 17.5.x" in ui_source,
        "Policy locks every Camera15 and tests all Camera16": "camera15_all_versions_locked_no_camera_hooks_or_observers" in policy_source and "camera16_all_minors_universal_cubic_testing_full_observer" in policy_source,
        "Policy excludes all Camera17.5 minor versions from Cubic": "camera17_5_explicitly_excluded_from_cubic_generic_observers_only" in policy_source,
        "Run summary records family coverage and saved preference preservation": "coverage=CAMERA16_ALL+CAMERA17_EXCEPT_17_5" in router_source and "savedCamera17PreferencePreserved=true" in router_source,
    }
    print("Experimental isolation contracts:")
    for label, passed in test_lane_gate_checks.items():
        print(f"{'PASS' if passed else 'FAIL'}  {label}")
        failures += not passed

    if failures:
        print(f"FAILED: {failures} protected item(s) changed or contract checks failed.")
        return 1
    print(f"PASS: {len(PROTECTED)} protected files, {len(ROUTER_FUNCTION_SHA256)} router adapter bodies, the Camera17 structural contract, and all test-lane isolation checks.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
