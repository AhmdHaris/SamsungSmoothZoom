#!/usr/bin/env python3
"""Structural checks for the 0.5.6 card container navigation, destructive Mochi alerts and graphics defaults."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]


def read(rel: str) -> str:
    path = ROOT / rel
    if not path.is_file():
        raise AssertionError(f"Missing required source: {rel}")
    return path.read_text(encoding="utf-8")


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def main() -> int:
    activity = read("app/src/main/java/dev/haris/smoothzoom/ui/MainActivity.kt")
    ui = read("app/src/main/java/dev/haris/smoothzoom/ui/SamsungSmoothZoomApp.kt")
    palette = read("app/src/main/java/dev/haris/smoothzoom/ui/SszPalette.kt")
    editor = read("app/src/main/java/dev/haris/smoothzoom/ui/components/BezierCurveEditor.kt")
    editor_math = read("app/src/main/java/dev/haris/smoothzoom/ui/components/CurveEditorMath.kt")
    build = read("app/build.gradle.kts")
    entry = read("app/src/main/java/dev/haris/smoothzoom/SmoothZoomEntry.kt")
    manifest = read("app/src/main/AndroidManifest.xml")

    require("setContent {" in activity and "SamsungSmoothZoomApp(" in activity,
            "Launcher Activity must render the native Compose app")
    require("android.webkit" not in activity and "WebView" not in activity,
            "MainActivity must not contain a WebView bridge")
    require(
        "private val AppLook: MochiLook = MochiLooks.Ios.customize {" in ui and
        re.search(
            r"MochiTheme\(\s*look\s*=\s*AppLook,\s*isDark\s*=\s*isDark,\s*transition\s*=\s*themeReveal\s*\)",
            ui,
        ) is not None,
        "Root must use Mochi's iOS look",
    )
    require("lists = MochiListStyle.Grouped" in ui and "MochiTopBarStyle.GradientBlur" in ui,
            "iOS grouped list and floating navigation material are required")
    require("val Light = SszColors(" in palette and "val Dark = SszColors(" in palette and
            "pageBackground = Color(0xFF000000)" in palette and
            "0xFF007AFF" in palette and "0xFF0A84FF" in palette,
            "Fixed semantic light/dark iOS palette is missing")
    require("LocalSszColors provides palette" in ui and "BoxWithConstraints(Modifier.fillMaxSize().background(palette.pageBackground))" in ui,
            "App must provide a fixed color canvas rather than a wallpaper image")
    require("MochiLookColors.Wallpaper" not in ui and "MochiLookColors.wallpaper(" not in ui and "ColorSchemeMode.Monet" not in ui,
            "Wallpaper-derived theme inputs must not be used")
    require("GroupedPanel(" in ui and "CurveProfileCatalogRow(" in ui and "CurvePresetCatalogRow(" in ui,
            "Solid inset-grouped catalog/list UI is incomplete")
    require('"Zoom In"' in ui and '"Zoom Out"' in ui and '"Lens Transition"' in ui,
            "All three curve profiles must be visible in the catalog")
    require("BezierCurveEditor(" in ui and "Test curve" in ui and "Stop test" in ui and "Reset" in ui and "CurveEditorMath.evaluate" in editor,
            "Editable Bézier graph, preview and per-profile reset are required")
    require("MochiSlider(" in ui and "onValueChangeFinished" in ui,
            "The original library-native slider must be restored")
    require("SszLiquidGlassSlider" not in ui and "SszSliderMath" not in editor_math,
            "Experimental custom glass slider must be removed")
    require("detectDragGestures" in editor and "CurveEditorMath.moveHandle" in editor,
            "Bézier handles must remain directly draggable")
    require("UniversalCubicBezier.transform" in editor_math and "UniversalCubicBezier.validate" in editor_math,
            "UI curve evaluation must use the same runtime solver and validation contract")
    require("resetTuningToDefaults()" in ui and "Reset Profile" in ui,
            "Reset all tuning action is missing")
    require("MochiDialog(" in ui and "MochiTabScaffold(" in ui,
            "Mochi native dialogs and floating glass tab scaffold must remain integrated")
    require("MochiTabScaffoldDefaults.contentBottomPadding()" in ui and "MochiScrollEdgeDefaults.progress(" in ui,
            "Mochi tab insets and shared top-edge progress must be wired")
    require("mochiScrollEdgeFade(" in ui and "mochiScrollEdgeBlur(top = headerBottom, alpha = headerProgress)" in ui,
            "Progressive blur must sit behind the fixed top header, not at the first card")
    require("BackHandler(enabled = !appNavigator.canPop && tabHistory.isNotEmpty())" in ui and
            "MochiNavHost(appNavigator" in ui,
            "The app-level Mochi route stack must pop profile detail before previous-tab history")
    require('android:enableOnBackInvokedCallback="true"' in manifest,
            "Android system predictive-back callback path must be opted in")
    require("MochiBackButton(onClick = onBack)" in ui and "CatalogBackButton" not in ui,
            "Curve detail must use Mochi's native current back control")
    require("MochiPageTransition.MaterialContainerTransform" in ui and
            "Modifier.mochiNavSource(" in ui and "navigator.push(" in ui and
            "from = target.sourceKey" in ui and "curve-profile-source/" in ui,
            "Each Zoom In/Zoom Out/Lens Transition profile card must morph into its route with MaterialContainerTransform")
    require("AnimatedContent(" not in ui and "zoom-profile-navigation" not in ui,
            "The old parallel AnimatedContent profile navigation must be removed")
    require('title = "Delete saved profile?"' in ui and
            'MochiDialogAction("Delete", MochiDialogActionRole.Destructive)' in ui and
            'title = "Reset profile settings?"' in ui and
            'MochiDialogAction("Reset", MochiDialogActionRole.Destructive' in ui,
            "Saved-profile deletion and Reset Profile must use native Mochi destructive alerts")
    require("pendingDeleteProfile?.let { name ->" in ui and "activity.deleteProfile(name)" in ui,
            "Delete alert must retain the safe snapshot-only delete action")
    require('import androidx.compose.ui.window.Dialog' not in ui and 'Dialog(onDismissRequest' not in ui,
            "Saved-profile deletion and Reset Profile must not fall back to a custom Foundation Dialog")
    require("LazyColumn(" in ui and "takeLast(48)" in ui and "height(64.dp).verticalScroll(appLogScroll)" in ui,
            "Long diagnostic lists must remain bounded/lazy")
    require("revealIfShadeChanges" in ui and "centerRevealOrigin" in ui,
            "Shared center-origin theme reveal is missing")
    require("MochiScrollEdgeDefaults.progress(" in ui, "Progressive scroll-edge blur progress is missing")
    require("deleteProfile(name: String)" in read("app/src/main/java/dev/haris/smoothzoom/data/ConfigRepository.kt"),
            "Saved profile deletion is missing")
    require("MochiGraphics.level = MochiGraphicsLevel.Extra" in activity,
            "Mochi Extra highest graphics policy must remain fixed")
    require("MochiGraphics.forceGlsl = false" in activity and "MochiGraphics.glslEnabled = true" in activity and
            "MochiGraphics.legacyFullLiquidGlass = true" in activity,
            "Force GLSL must stay off while legacy GLES refraction stays enabled where supported")
    require("pureBlackDark = true" in ui,
            "Pure-black background must remain enabled for dark appearance")
    action_button = ui[ui.index("private fun ActionButton("):ui.index("@Composable\nprivate fun SszText(")]
    require("MochiText(" in action_button and "BasicText(" not in action_button,
            "Mochi-native Text must inherit theme-aware foreground colors inside buttons")
    require('confirmBeforeCommit = true' in ui and 'defaultValue = 16' in ui and
            'MochiDialogAction("Use Default"' in ui and 'MochiDialogAction("Apply Change"' in ui,
            "Sample interval slider must confirm changes and offer the 16 ms default")
    require("MochiSwitch(" in ui and "MochiRadioButton(selected = selected, onClick = null)" in ui and
            "role = Role.RadioButton" in ui and "selectableGroup()" in ui,
            "Switches and single-choice controls must use native Mochi components and radio semantics")
    require("MochiDialog(" in ui and "MochiDialogDismissReason.Action" in ui and
            'title = "Change sample interval?"' in ui and
            'If you\'re not sure what this setting does, use the default value of ' in ui,
            "Sample interval changes must require the iOS-style default-value warning")
    require('versionName = "0.5.6-material-container-delete-alert"' in build and "versionCode = 29" in build,
            "App version metadata mismatch")
    require('MODULE_VERSION = "0.5.6-material-container-delete-alert"' in entry,
            "Camera process heartbeat/module version metadata mismatch")
    require('io.github.feice11:mochi-compose:0.8.5' in build and
            'io.github.feice11:mochi-ios:0.8.5' in build and
            'io.github.feice11:mochi-icons:0.8.5' in build,
            "Mochi artifacts must remain pinned to the audited 0.8.5 API")

    java_sources = "\n".join(p.read_text(encoding="utf-8") for p in
                              (ROOT / "app/src/main/java").rglob("*.kt"))
    require("SszLiquidGlassSlider" not in java_sources,
            "Deleted experimental slider is still referenced")
    require("android.webkit" not in java_sources,
            "Retired WebView renderer is still referenced by Android source")
    print("PASS: iOS-native buttons, radios and switches; sample-interval confirmation; pure-black dark appearance; refraction/Force GLSL policy; curve, navigation and compatibility structure")
    print("NOTE: structural validation is not an Android/Compose semantic compile or a device-render test.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"FAIL: {error}", file=sys.stderr)
        raise SystemExit(1)
