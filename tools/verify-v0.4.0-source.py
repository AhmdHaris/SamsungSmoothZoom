#!/usr/bin/env python3
from pathlib import Path
import re
import sys

root = Path(__file__).resolve().parents[1]
checks = []

def check(name, condition, detail=""):
    checks.append((name, bool(condition), detail))

build = (root / "app/build.gradle.kts").read_text()
entry = (root / "app/src/main/java/dev/haris/smoothzoom/SmoothZoomEntry.kt").read_text()
config = (root / "app/src/main/java/dev/haris/smoothzoom/config/AppConfig.kt").read_text()
hooks = (root / "app/src/main/java/dev/haris/smoothzoom/hook/HookTargets.kt").read_text()
installer = (root / "app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt").read_text()
eligibility = (root / "app/src/main/java/dev/haris/smoothzoom/hook/CustomZoomEligibility.kt").read_text()
trace = (root / "app/src/main/java/dev/haris/smoothzoom/hook/ZoomCurveTrace.kt").read_text()
target_count = len(re.findall(r"^\s*Target\(", hooks, re.M))

check("versionName", 'versionName = "0.4.0-demo1"' in build)
check("versionCode", "versionCode = 15" in build)
check("module version", 'MODULE_VERSION = "0.4.0-demo1"' in entry)
check("LSPosed scope", "com.sec.android.app.camera" in (root / "app/src/main/resources/META-INF/xposed/scope.list").read_text())
check("79 hook targets", target_count == 79, f"count={target_count}")
check("custom engine defaults OFF", "val customEngineEnabled: Boolean = false" in config)
check("independent zoom-out config", "val zoomOutDurationMs: Int = 500" in config and "val zoomOutX1" in config)
check("sample interval config", "val sampleIntervalMs: Int = 16" in config)
check("native method always proceeds", "chain.proceed()" in installer and "result = outcome.replacement" in installer)
check("curve list target retained", 'Target("view.curve.data.list"' in hooks)
check("FOV and unknown category gated", 'context.category == "FOV"' in eligibility and 'context.category == "unknown"' in eligibility)
check("smooth support gated", "!context.smoothSupported" in eligibility)
check("native fallback documented", "returns the original native list" in (root / "docs/V0.4.0-DEMO-INJECTION.md").read_text())
check("native/effective observer split", "recordEffectiveCurve" in trace and "effectiveCurveSize" in trace)
check("four raw v0.3.11 logs", len(list((root / "research/logs/v0.3.11").glob("*.log"))) == 4)
check("46/46 test report", "46/46 PASS" in (root / "docs/SOURCE-VALIDATION-v0.4.0.md").read_text())

failed = 0
for name, ok, detail in checks:
    print(f"{'PASS' if ok else 'FAIL'} {name}" + (f" ({detail})" if detail else ""))
    if not ok:
        failed += 1
print(f"RESULT {len(checks)-failed}/{len(checks)} checks passed")
sys.exit(1 if failed else 0)
