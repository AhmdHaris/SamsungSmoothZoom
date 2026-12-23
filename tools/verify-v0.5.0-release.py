#!/usr/bin/env python3
"""Static source-integrity checks for Samsung Smooth Zoom v0.5.0 first feature release.

This checks source structure and protected camera-core hashes. It does not replace
Gradle compilation, browser bundling, or physical-device validation.
"""
from __future__ import annotations

import hashlib
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
checks: list[tuple[str, bool, str]] = []


def read(relative: str) -> str:
    return (ROOT / relative).read_text(encoding="utf-8")


def digest(relative: str) -> str:
    return hashlib.sha256((ROOT / relative).read_bytes()).hexdigest()


def check(name: str, condition: bool, detail: str = "") -> None:
    checks.append((name, bool(condition), detail))


BUILD = read("app/build.gradle.kts")
ROOT_BUILD = read("build.gradle.kts")
MANIFEST = read("app/src/main/AndroidManifest.xml")
ENTRY = read("app/src/main/java/dev/haris/smoothzoom/SmoothZoomEntry.kt")
ACTIVITY = read("app/src/main/java/dev/haris/smoothzoom/ui/MainActivity.kt")
CONFIG = read("app/src/main/java/dev/haris/smoothzoom/config/AppConfig.kt")
CONFIG_TESTS = read("app/src/test/java/dev/haris/smoothzoom/config/AppConfigTest.kt")
HOOKS = read("app/src/main/java/dev/haris/smoothzoom/hook/HookTargets.kt")
INSTALLER = read("app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt")
HEARTBEAT = read("app/src/main/java/dev/haris/smoothzoom/hook/CameraProcessHeartbeat.kt")
RECEIVER = read("app/src/main/java/dev/haris/smoothzoom/status/CameraStatusReceiver.kt")
STATUS = read("app/src/main/java/dev/haris/smoothzoom/status/CameraProcessStatus.kt")
WEB_APP = read("web-ui/src/App.tsx")
WEB_TABS = read("web-ui/src/LiquidBottomTabs.tsx")
WEB_MAIN = read("web-ui/src/main.tsx")
WEB_CSS = read("web-ui/src/index.css")
WEB_PACKAGE = read("web-ui/package.json")
WEB_VITE = read("web-ui/vite.config.ts")
WEB_HTML = read("web-ui/index.html")
PROPERTIES = read("gradle/wrapper/gradle-wrapper.properties")
BOOTSTRAP_PS = read("tools/gradle-bootstrap.ps1")
BOOTSTRAP_SH = read("tools/gradle-bootstrap.sh")
CHECK_WRAPPER = read("tools/check-wrapper.ps1")
WIN_BUILD = read("BUILD-WINDOWS.bat")
UNIX_BUILD = read("build.sh")

# Original app identity and LSPosed targeting.
scope = [line.strip() for line in read("app/src/main/resources/META-INF/xposed/scope.list").splitlines() if line.strip()]
target_count = len(re.findall(r"^\s*Target\(", HOOKS, re.M))
check("app version is 0.5.0 / versionCode 17", 'versionName = "0.5.0"' in BUILD and "versionCode = 17" in BUILD)
check("application ID retained", 'applicationId = "dev.haris.smoothzoom"' in BUILD)
check("libxposed module entry version is 0.5.0", 'MODULE_VERSION = "0.5.0"' in ENTRY)
check("LSPosed scope remains Samsung Camera only", scope == ["com.sec.android.app.camera"], str(scope))
check("all 79 original HookTargets retained", target_count == 79, f"count={target_count}")
check("custom zoom engine remains opt-in and OFF by default", "val customEngineEnabled: Boolean = false" in CONFIG)
check("original Samsung curve chain remains", "chain.proceed()" in INSTALLER)
check("only explicit List-to-Array compatibility call is present", INSTALLER.count("CustomZoomEngineContext.begin(receiver, args.toTypedArray())") == 1)

# Byte-level guardrails for the camera algorithm and observer implementation.
protected_hashes = {
    "app/src/main/java/dev/haris/smoothzoom/engine/CustomZoomCurveInjector.kt": "620a1b9106b09344871e3511f4dce7dfeea9dbb1912d43a979fe361352834804",
    "app/src/main/java/dev/haris/smoothzoom/engine/ZoomCurveSampleGenerator.kt": "3b4f29d7d1c1df64822ad6caa14332573a0f4f10bc5213007284e274bbbf2985",
    "app/src/main/java/dev/haris/smoothzoom/hook/CustomZoomEligibility.kt": "ec7da427c822582e9fc2299f3f3a3b7cf1e738f67386484631cb7282cb95c65b",
    "app/src/main/java/dev/haris/smoothzoom/hook/CustomZoomEngineContext.kt": "9f175de927634c5001c4dbbef243c1874d12fcdf41639ea8dd31977f02bc4c66",
    "app/src/main/java/dev/haris/smoothzoom/util/CubicBezier.kt": "753eb6221a7c825a604f03776030ab1621fffc326aed81f6cc8d495210369d39",
    "app/src/main/java/dev/haris/smoothzoom/hook/HookTargets.kt": "1263859c9b7a8a370b1e46db05f2cfe4a8e3f86235460d44678c3f2d0af62d3c",
    "app/src/main/java/dev/haris/smoothzoom/hook/ZoomCurveTrace.kt": "ed4afa0d2b6c08f06ad2ce5cb9414e405937a623518cae94c6b3cc187780ca9e",
    "app/src/main/java/dev/haris/smoothzoom/hook/CameraZoomPayloadTrace.kt": "aac004125909d9cfe9f461bcaa5023c518962fca8408cc9a91587100e659416c",
}
for file, expected in protected_hashes.items():
    actual = digest(file)
    check(f"protected camera core unchanged: {Path(file).name}", actual == expected, actual)
expected_installer = "a8a6856d9bbdcdec8b2349da0cb808d9ea2d1f5e532023c22a575ba22af76550"
check("hook installer contains only the approved argument adapter revision", digest("app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt") == expected_installer, digest("app/src/main/java/dev/haris/smoothzoom/hook/CameraHookInstaller.kt"))

# Native UI removal and WebView-main-UI architecture.
check("Gradle has no Compose/Miuix/Material 3 UI plugin or dependencies", not re.search(r"(?i)miuix|material3|compose", BUILD + ROOT_BUILD))
check("no Jetpack Compose UI sources remain under app/src/main", not any("androidx.compose" in p.read_text(encoding="utf-8", errors="ignore") for p in (ROOT / "app/src/main").rglob("*.kt")))
check("legacy Compose-only Bezier editor has been removed", not (ROOT / "app/src/main/java/dev/haris/smoothzoom/ui/BezierCurveEditor.kt").exists())
check("only one launcher Activity is declared", MANIFEST.count('android.intent.action.MAIN') == 1 and '.ui.MainActivity' in MANIFEST and 'LiquidGlassPreviewActivity' not in MANIFEST)
check("MainActivity is a native WebView host, not a Compose screen", "class MainActivity : ComponentActivity()" in ACTIVITY and "WebView(this)" in ACTIVITY and "WebViewAssetLoader" in ACTIVITY and "addJavascriptInterface" in ACTIVITY)
check("WebView uses a local appassets origin", 'LOCAL_UI_URL = "https://$ASSET_HOST/assets/liquidglass/index.html"' in ACTIVITY)
check("file access and mixed content are disabled", "settings.allowFileAccess = false" in ACTIVITY and "settings.allowUniversalAccessFromFileURLs = false" in ACTIVITY and "MIXED_CONTENT_NEVER_ALLOW" in ACTIVITY)
check("native bridge validates config JSON size", "MAX_CONFIG_BYTES" in ACTIVITY and "if (rawJson.length > MAX_CONFIG_BYTES) return" in ACTIVITY)
check("JavaScript snapshot reads a volatile immutable cache", "@Volatile private var snapshotJsonCache" in ACTIVITY and "fun getSnapshot(): String = snapshotJsonCache" in ACTIVITY and "snapshotJsonCache = currentSnapshot().toString()" in ACTIVITY)
check("native UI does not contain the old npm setup placeholder", "Liquid Glass UI belum di-build" not in ACTIVITY and "npx shadcn" not in ACTIVITY)
check("missing assets display packaging error, not setup instructions", "refusing to show a setup-instruction placeholder" in ACTIVITY)

# Liquid Glass React app and official-source acquisition.
for name, token in {
    "native configuration bridge is declared": "SmoothZoomNative" in WEB_APP,
    "curve and profile controls use official components": "<RangeSlider" in WEB_APP and "<Switch" in WEB_APP and "<GlassTabs" in WEB_APP,
    "text entry uses official GlassInput": "<GlassInput" in WEB_APP,
    "restart uses official slide-to-confirm component": "<GlassSlideToConfirm" in WEB_APP,
    "Liquid Glass badge labels the first release as Early Access": "<GlassBadge" in WEB_APP and ">EARLY ACCESS</GlassBadge>" in WEB_APP,
    "critical camera and WebGL2 statuses use static readable indicators": "status-state" in WEB_APP and "status-text" in WEB_APP and "getContext('webgl2')" in WEB_APP and "CSS FALLBACK" in WEB_APP,
    "all four app destinations exist": all(f"id: '{page}'" in WEB_APP for page in ("home", "zoom", "appearance", "data")),
    "config hydration gates initial native save": "if (!bridgeHydrated) return" in WEB_APP,
    "Bézier preview marker follows time and eased progress axes": "setCurvePreview({ time: t, progress: bezierProgress(t, points) })" in WEB_APP and "point(preview.time, preview.progress)" in WEB_APP,
    "profile and JSON/log actions are bridged": all(token in WEB_APP for token in ("saveProfile(", "loadProfile(", "exportConfig(JSON.stringify(config))", "const importConfig = () =>", "exportLogs()", "clearLogs()")),
}.items():
    check(name, token)
# CNDY bottom navigation integration. Package version is exact (not the moving @next tag).
check("CNDY liquid-glass-surfaces dependency is pinned to 0.1.0-rc.0", '"liquid-glass-surfaces": "0.1.0-rc.0"' in WEB_PACKAGE)
check("CNDY license and attribution are retained for source and APK", (ROOT / "licenses/liquid-glass-surfaces-APACHE-2.0.txt").is_file() and (ROOT / "licenses/THIRD_PARTY_NOTICES.md").is_file() and (ROOT / "app/src/main/assets/licenses/liquid-glass-surfaces-APACHE-2.0.txt").is_file() and (ROOT / "app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt").is_file())
check("Bottom tabs import the upstream glass API and stylesheet", "from 'liquid-glass-surfaces/glass'" in WEB_TABS and "liquid-glass-surfaces/glass.css" in WEB_MAIN)
check("Bottom tabs use createLiquidTabs with the documented host/labels/backdrop contract", "createLiquidTabs({" in WEB_TABS and "host," in WEB_TABS and "labels: TAB_LABELS" in WEB_TABS and "element: scene" in WEB_TABS and "render: renderBackdrop" in WEB_TABS)
check("Backdrop canvas is derived from the current theme and accent state", "latestRef.current.theme" in WEB_TABS and "latestRef.current.accentColor" in WEB_TABS and "context.createRadialGradient" in WEB_TABS)
check("Theme updates call upstream setTheme and refresh", "tabs.setTheme(theme)" in WEB_TABS and "tabs.refresh()" in WEB_TABS)
check("Tab component destroys WebGL tabs and observes viewport changes", "tabs?.destroy()" in WEB_TABS and "resizeObserver?.disconnect()" in WEB_TABS and "addEventListener('scroll'" in WEB_TABS)
check("Bottom tab drag surface disables competing touch gestures", ".bottom-tabs-dock" in WEB_CSS and ".liquid-tabs" in WEB_CSS and "touch-action: none" in WEB_CSS)
check("Floating bottom tabs account for Android safe area and page clearance", "env(safe-area-inset-bottom" in WEB_CSS and "padding-bottom:calc(env(safe-area-inset-bottom)+7rem)" in WEB_APP)
check("All four page labels are defined in the CNDY tab controller", all(label in WEB_TABS for label in ("Home", "Zoom", "Appearance", "Data & Logs")))
check("React app delegates page navigation to the bottom tab component", "<LiquidBottomTabs" in WEB_APP and "onSelect={selectPage}" in WEB_APP and '<nav aria-label="Main navigation"' not in WEB_APP)
check("WebGL-unavailable path retains accessible fallback navigation", "bottom-tabs-fallback" in WEB_TABS and "webgl2Supported !== true" in WEB_TABS)
check("React app has no native HTML button or input controls", not re.search(r"<\s*(button|input|select|textarea)\b", WEB_APP))
check("React production output uses relative asset paths", "base: './'" in WEB_VITE and "../app/src/main/assets/liquidglass" in WEB_VITE)
check("web page declares mobile viewport-fit", "viewport-fit=cover" in WEB_HTML)
check("WebView CSP disallows inline scripts and remote content", "script-src 'self';" in WEB_HTML and "connect-src 'self';" in WEB_HTML and "frame-src" not in WEB_HTML)
check("React 19 and pinned Liquid Glass UI SDK dependencies declared", '"react": "^19.0.0"' in WEB_PACKAGE and '"@ui-sdk/core": "0.1.0-beta.13"' in WEB_PACKAGE and '"@ui-sdk/react": "0.1.0-beta.13"' in WEB_PACKAGE)
check("Three.js dependency included for the official glass controls", '"three": "^0.180.0"' in WEB_PACKAGE)
check("local app styles do not replace official component engine", '"src/components/liquid-glass/' not in WEB_CSS)

# Gradle must acquire all required sources and build them before Android packaging.
required_sources = [
    "src/components/liquid-glass/controls/Checkbox.tsx",
    "src/components/liquid-glass/controls/Icon.tsx",
    "src/components/liquid-glass/controls/RangeSlider.tsx",
    "src/components/liquid-glass/controls/Switch.tsx",
    "src/components/liquid-glass/controls/glass/draw.ts",
    "src/components/liquid-glass/controls/glass/physics.ts",
    "src/components/liquid-glass/controls/glass/runtime.ts",
    "src/components/liquid-glass/controls/glass/tokens.ts",
    "src/components/liquid-glass/controls/glass/useGlassCanvas.ts",
    "src/components/liquid-glass/controls/shared.ts",
    "src/components/liquid-glass/dom-snapshot.ts",
    "src/components/liquid-glass/engine.ts",
    "src/components/liquid-glass/glass-accordion.tsx",
    "src/components/liquid-glass/glass-action-button.tsx",
    "src/components/liquid-glass/glass-badge.tsx",
    "src/components/liquid-glass/glass-button-group.tsx",
    "src/components/liquid-glass/glass-button.tsx",
    "src/components/liquid-glass/glass-card.tsx",
    "src/components/liquid-glass/glass-counter.tsx",
    "src/components/liquid-glass/glass-date-reel.tsx",
    "src/components/liquid-glass/glass-dialog.tsx",
    "src/components/liquid-glass/glass-dropdown-menu.tsx",
    "src/components/liquid-glass/glass-gather.ts",
    "src/components/liquid-glass/glass-input.tsx",
    "src/components/liquid-glass/glass-layer.tsx",
    "src/components/liquid-glass/glass-lens.tsx",
    "src/components/liquid-glass/glass-menu.tsx",
    "src/components/liquid-glass/glass-popover.tsx",
    "src/components/liquid-glass/glass-popup.tsx",
    "src/components/liquid-glass/glass-search.tsx",
    "src/components/liquid-glass/glass-select.tsx",
    "src/components/liquid-glass/glass-slide-to-confirm.tsx",
    "src/components/liquid-glass/glass-sweep.ts",
    "src/components/liquid-glass/glass-tabs.tsx",
    "src/components/liquid-glass/glass-toast.tsx",
    "src/components/liquid-glass/glass-wave-model.ts",
    "src/components/liquid-glass/glass-wave-renderer.ts",
    "src/components/liquid-glass/index.ts",
]
check("Gradle task checks the complete official registry source block", all(x in BUILD for x in required_sources))
check("official registry URL and pinned shadcn CLI are in Gradle", "https://liquidglass.onemorethink.dev/r/liquid-glass.json" in BUILD and '"shadcn@4.24.1"' in BUILD)
check("official component installer permits deterministic overwrite", '"--overwrite"' in BUILD)
check("React TypeScript production build is wired into preBuild", 'commandLine(npmCommand("run", "build"))' in BUILD and 'dependsOn(buildLiquidGlassUi)' in BUILD)
check("APK packaging requires generated HTML, JavaScript and CSS", 'src/main/assets/liquidglass' in BUILD and 'index.html' in BUILD and 'index.length() < 200L' in BUILD and 'hasJavaScript' in BUILD and 'hasStylesheet' in BUILD and 'dependsOn(buildLiquidGlassUi)' in BUILD)
check("runtime refuses incomplete WebView bundles", 'assets.list("liquidglass/assets")' in ACTIVITY and 'endsWith(".js"' in ACTIVITY and 'endsWith(".css"' in ACTIVITY)
check("AndroidX Activity, Core and WebKit dependencies declared", all(x in BUILD for x in ('androidx.activity:activity:1.13.0', 'androidx.core:core:1.19.1', 'androidx.webkit:webkit:1.14.0')))
check("only compileOnly libxposed API plus module-side Service API retained", 'compileOnly("io.github.libxposed:api:102.0.0")' in BUILD and 'implementation("io.github.libxposed:service:102.0.0")' in BUILD)

# Legacy configuration migration.
check("DesignSystem has been removed from the active config model", "enum class DesignSystem" not in CONFIG and "val designSystem" not in CONFIG and 'put("designSystem"' not in CONFIG)
check("legacy designSystem JSON key is intentionally ignored", 'put("designSystem", "MATERIAL3")' in CONFIG_TESTS and "legacyDesignSystemKeyIsIgnoredAndNoLongerSerialized" in CONFIG_TESTS)
check("theme mode and camera tuning data remain in config", "enum class ThemeMode" in CONFIG and "zoomOutDurationMs" in CONFIG and "lensSwitchDurationMs" in CONFIG)

# Camera heartbeat and data path retained.
check("remote camera heartbeat is sent from package-scoped camera context", "setPackage(MODULE_PACKAGE)" in HEARTBEAT)
check("heartbeat receiver validates sender package and UID", "getSentFromPackage()" in RECEIVER and "getSentFromUid()" in RECEIVER and "senderUid != expectedUid" in RECEIVER)
check("heartbeat expiry remains eight seconds", "HEARTBEAT_TIMEOUT_MS = 8_000L" in STATUS)
check("native snapshot distinguishes Camera 16 and Camera 17", 'cameraVersionName.startsWith("16.")' in ACTIVITY and 'cameraVersionName.startsWith("17.")' in ACTIVITY)
check("native bridge retains config/profile/log/restart operations", all(x in ACTIVITY for x in ("repository.save", "repository.saveProfile", "repository.loadProfile", "eventLog.read()", "eventLog.clear()", "RootCommandRunner.restartSamsungCamera()", "publishConfig(next)")))

# Release/build scripts and metadata.
wrapper_sha = "3b8a25775a69158b5ad2b1d17a80a88dc7b40a352a73eb27d06c612a7ce68e98"
wrapper_zip_sha = "dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f"
pinned_wrapper_url = "https://raw.githubusercontent.com/gradle/gradle/dcc5ee0ec88270575344e6afd490f96d96f84ab3/gradle/wrapper/gradle-wrapper.jar"
check("wrapper pins Gradle 9.8.1 and the official binary distribution SHA-256", "gradle-9.8.1-bin.zip" in PROPERTIES and wrapper_zip_sha in PROPERTIES and "gradleVersion = \"9.8.1\"" in ROOT_BUILD)
check("PowerShell and Unix bootstrap use the pinned immutable Gradle source URL", pinned_wrapper_url in BOOTSTRAP_PS and pinned_wrapper_url in BOOTSTRAP_SH)
check("PowerShell and Unix wrapper bootstrap use the official Wrapper JAR checksum", wrapper_sha in BOOTSTRAP_PS and wrapper_sha in BOOTSTRAP_SH and wrapper_sha in CHECK_WRAPPER)
check("Windows build runs unit tests and Debug assembly", ":app:testDebugUnitTest :app:assembleDebug" in WIN_BUILD)
check("Windows build invokes Gradle wrapper instead of requiring manual JAR copy", "gradlew.bat" in WIN_BUILD)
check("Unix build script assembles Debug", ":app:assembleDebug" in UNIX_BUILD)
check("Unix build script uses release version 0.5.0", 'VERSION="0.5.0"' in UNIX_BUILD and "SamsungSmoothZoom-v${VERSION}-debug.apk" in UNIX_BUILD)
check("Windows build uses release version 0.5.0", 'set "VERSION=0.5.0"' in WIN_BUILD)
check("signing guide and first-release guide retained", (ROOT / "docs/RELEASE-SIGNING.md").is_file() and (ROOT / "docs/V0.5.0-FIRST-RELEASE.md").is_file())


# v0.5.0 release boundary: independent Camera 16/17 math, exact support version, and opt-in.
CAMERA16_GENERATOR = read("app/src/main/java/dev/haris/smoothzoom/engine/ZoomCurveSampleGenerator.kt")
CAMERA16_INJECTOR = read("app/src/main/java/dev/haris/smoothzoom/engine/CustomZoomCurveInjector.kt")
CAMERA17_ENGINE = read("app/src/main/java/dev/haris/smoothzoom/engine/UniversalCubicZoomEngine.kt")
CAMERA17_HOOK = read("app/src/main/java/dev/haris/smoothzoom/hook/Camera17CubicCurveHook.kt")
CAMERA17_SCHEDULE = read("app/src/main/java/dev/haris/smoothzoom/engine/Camera17ZoomLevelSchedule.kt")
CAMERA_PROFILE = read("app/src/main/java/dev/haris/smoothzoom/hook/CameraVersionProfile.kt")
CAMERA17_SETTINGS = read("app/src/main/java/dev/haris/smoothzoom/config/AppConfig.kt")
LEGACY_BEZIER = read("app/src/main/java/dev/haris/smoothzoom/util/CubicBezier.kt")
UNIVERSAL_BEZIER = read("app/src/main/java/dev/haris/smoothzoom/util/UniversalCubicBezier.kt")

check("Camera 16 schedule generator still imports and calls legacy CubicBezier",
      "import dev.haris.smoothzoom.util.CubicBezier" in CAMERA16_GENERATOR and
      "CubicBezier.transform" in CAMERA16_GENERATOR and "UniversalCubicBezier" not in CAMERA16_GENERATOR)
check("Camera 17 universal engine imports and calls only UniversalCubicBezier",
      "import dev.haris.smoothzoom.util.UniversalCubicBezier" in CAMERA17_ENGINE and
      "UniversalCubicBezier.transform" in CAMERA17_ENGINE and "import dev.haris.smoothzoom.util.CubicBezier" not in CAMERA17_ENGINE)
check("Camera 17 hook is explicitly tied to inspected 17.0.00.43 contract",
      "17.0.00.43" in CAMERA17_HOOK and "camera17.enabled" in CAMERA17_HOOK)
check("Camera profile exact-match allowlist contains Camera 16 and Camera 17 builds",
      'CAMERA_16("16.0.00.74"' in CAMERA_PROFILE and 'CAMERA_17("17.0.00.43"' in CAMERA_PROFILE)
check("Camera 17 engine remains OFF by default and has an independent settings object",
      "data class Camera17ZoomSettings" in CAMERA17_SETTINGS and
      "val enabled: Boolean = false" in CAMERA17_SETTINGS and
      "val camera17: Camera17ZoomSettings = Camera17ZoomSettings()" in CAMERA17_SETTINGS)
check("Camera 17 profile defaults match documented 650/500 ms and 16 ms interval",
      "val durationMs: Int = 650" in CAMERA17_SETTINGS and
      "Camera17ZoomProfile(durationMs = 500)" in CAMERA17_SETTINGS and
      "val sampleIntervalMs: Int = 16" in CAMERA17_SETTINGS)
check("Camera 17 quantizer and native hook path are preserved by pinned source hashes",
      digest("app/src/main/java/dev/haris/smoothzoom/engine/Camera17ZoomLevelSchedule.kt") ==
      "480e768497772655305aeacaee3aeda6ece2a040e62310843ffcb785270e3b48" and
      digest("app/src/main/java/dev/haris/smoothzoom/hook/Camera17CubicCurveHook.kt") ==
      "7c2b39ac1e1a86ef3f70516e4d6b3d0fc0bc0acbb60e07e64f2992cee8b90375")
check("Camera 17 range-key and temporary map-injection implementations are preserved",
      digest("app/src/main/java/dev/haris/smoothzoom/hook/Camera17RangeKey.kt") ==
      "19eab89d5c62b7f529ba9d8f12ea5ec04abb87574ffbea0e4bb0eb081b1b7c2d" and
      digest("app/src/main/java/dev/haris/smoothzoom/hook/TemporaryLinkedHashMapOverride.kt") ==
      "d0b36f63eb804ec7e9d23a66659e44caa489d541a6f555edee18b7790f37ba76")
check("Camera 17 transition correlator and observers are unchanged",
      digest("app/src/main/java/dev/haris/smoothzoom/hook/Camera17ZoomTransitionCorrelator.kt") ==
      "a1358f8286e6251d9b5a246d32d87ee86df5b8df908d324ea2a62aa0a941ac81" and
      digest("app/src/main/java/dev/haris/smoothzoom/hook/Camera17ZoomObserver.kt") ==
      "e1e9fe1ce0c5151e80097eb6c360e683d59e80f1388ed333cd618d24607dd6e6" and
      digest("app/src/main/java/dev/haris/smoothzoom/hook/Camera17TransitionObserver.kt") ==
      "03b9a9daf1025440f4c175ce5394ed465df58f26a63b7e802f92aa81539fddff")
check("Camera 16 legacy helper matches FIX1 SHA-256 exactly",
      digest("app/src/main/java/dev/haris/smoothzoom/util/CubicBezier.kt") ==
      "753eb6221a7c825a604f03776030ab1621fffc326aed81f6cc8d495210369d39")
check("Camera 16 generator and injector match protected baseline hashes",
      digest("app/src/main/java/dev/haris/smoothzoom/engine/ZoomCurveSampleGenerator.kt") ==
      "3b4f29d7d1c1df64822ad6caa14332573a0f4f10bc5213007284e274bbbf2985" and
      digest("app/src/main/java/dev/haris/smoothzoom/engine/CustomZoomCurveInjector.kt") ==
      "620a1b9106b09344871e3511f4dce7dfeea9dbb1912d43a979fe361352834804")
check("Universal Bézier solver has pinned V5.1 high-precision implementation content",
      digest("app/src/main/java/dev/haris/smoothzoom/util/UniversalCubicBezier.kt") ==
      "af3970cdd0dfc86cff74a1f1f4ffd3ab8e619e8da020574e0d90ce3b50c50c73" and
      "NEWTON_ITERATIONS = 8" in UNIVERSAL_BEZIER and "BISECTION_ITERATIONS = 32" in UNIVERSAL_BEZIER)
check("New universal Bézier tests are present and cover monotonicity and endpoint behavior",
      (ROOT / "app/src/test/java/dev/haris/smoothzoom/util/UniversalCubicBezierTest.kt").is_file() and
      "smoothCurveHasExactEndpointsAndMonotoneProgress" in read("app/src/test/java/dev/haris/smoothzoom/util/UniversalCubicBezierTest.kt"))
check("Camera 16 helper retains its original legacy iteration strategy",
      "0 until 24" in LEGACY_BEZIER and "UniversalCubicBezier" not in LEGACY_BEZIER)

# The UI's version badge is the only intended UI-facing release-label adjustment.
check("UI exposes the existing Camera 17 adapter toggle and Early Access label",
      "Universal cubic zoom adapter" in WEB_APP and ">EARLY ACCESS</GlassBadge>" in WEB_APP)
check("Liquid Glass tabs, styling, and WebGL entry point remain byte-identical to V5.1",
      digest("web-ui/src/LiquidBottomTabs.tsx") == "7e54373bfc75e4a383de9370eb2993c97c982f00fdb9e2902cbd2a6b888333d1" and
      digest("web-ui/src/index.css") == "01a3352f98211b7a5ce8a25f971a2f46afcda9b5a784c995d08b3a92896a48f9" and
      digest("web-ui/src/main.tsx") == "8a575e57130ed0e4fd6cd6175fa611e1b57aff951c7be784075efbba8b7f5945")
check("React package dependency manifest and Vite config remain pinned to V5.1",
      digest("web-ui/package.json") == "9ff830c797b274207335f9bc2044c081de14355a1cfbc836f3936d55e29e34d0" and
      digest("web-ui/vite.config.ts") == "22e1a91c6a21b80409f01f279ba565e0d698b2f35186c8ce4890caf82b0db675")
check("App and module version metadata are synchronized to 0.5.0 / 17",
      'versionName = "0.5.0"' in BUILD and "versionCode = 17" in BUILD and
      'MODULE_VERSION = "0.5.0"' in ENTRY and 'VERSION="0.5.0"' in UNIX_BUILD and
      'set "VERSION=0.5.0"' in WIN_BUILD)
check("first-release, validation and research reports exist", (ROOT / "docs/V0.5.0-FIRST-RELEASE.md").is_file() and
      (ROOT / "docs/V0.5.0-VALIDATION-REPORT.md").is_file() and
      (ROOT / "docs/V0.5.0-RELEASE-RESEARCH.md").is_file())

# XML syntax.
try:
    ET.fromstring(MANIFEST)
    manifest_ok, manifest_error = True, ""
except ET.ParseError as error:
    manifest_ok, manifest_error = False, str(error)
check("AndroidManifest.xml is valid XML", manifest_ok, manifest_error)

failed = 0
for name, ok, detail in checks:
    print(f"{'PASS' if ok else 'FAIL'} {name}" + (f" ({detail})" if detail else ""))
    if not ok:
        failed += 1
print(f"RESULT {len(checks) - failed}/{len(checks)} source checks passed")
if failed:
    print(f"FAILED {failed} checks")
sys.exit(1 if failed else 0)
