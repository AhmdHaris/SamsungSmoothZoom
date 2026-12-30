package dev.haris.smoothzoom.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.haris.smoothzoom.config.AppConfig
import dev.haris.smoothzoom.config.BezierPoints
import dev.haris.smoothzoom.config.Camera17ZoomProfile
import dev.haris.smoothzoom.config.ThemeMode
import dev.haris.smoothzoom.config.ZoomCurve
import dev.haris.smoothzoom.ui.components.BezierCurveEditor
import dev.haris.smoothzoom.ui.components.CurveEditorMath
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogDismissReason
import ui.feice.mochi.basic.MochiRadioButton
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiPageTransition
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.navigation.mochiScrollEdgeFade
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.effect.content.rememberMochiThemeRevealState
import ui.feice.mochi.effect.content.revealIfShadeChanges
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiGlassDefaults
import ui.feice.mochi.theme.MochiListStyle
import ui.feice.mochi.theme.MochiLooks
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.MochiLook
import ui.feice.mochi.ios.Ios

private enum class SszTab(val title: String, val glyph: String) {
    Home("Home", "house"),
    Zoom("Zoom", "zoom-in"),
    Appearance("Appearance", "palette"),
    Data("Data", "activity")
}

private val AppHeaderContentHeight = 72.dp

private val AppLook: MochiLook = MochiLooks.Ios.customize {
    lists = MochiListStyle.Grouped
    glass = MochiGlassDefaults.Regular
    topBar = MochiTopBarStyle.GradientBlur
    pureBlackDark = true
}

@Composable
fun SamsungSmoothZoomApp(state: SszUiState, activity: MainActivity) {

    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val isDark = when (state.config.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = if (isDark) SszColors.Dark else SszColors.Light
    // One reveal controller owns the theme transition for the whole app.
    val themeReveal = rememberMochiThemeRevealState()

    MochiTheme(
        look = AppLook,
        isDark = isDark,
        transition = themeReveal
    ) {
        CompositionLocalProvider(LocalSszColors provides palette) {
            BoxWithConstraints(Modifier.fillMaxSize().background(palette.pageBackground)) {
                val density = LocalDensity.current
                val centerRevealOrigin = with(density) { Offset(maxWidth.toPx() / 2f, maxHeight.toPx() / 2f) }
                val statusBarInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val headerBottom = statusBarInset + AppHeaderContentHeight

                // The app-level Mochi navigator owns full-screen profile pages. This lets each
                // profile card morph into its detail page and gives Android/predictive Back one
                // coherent stack rather than a parallel AnimatedContent state machine.
                val appNavigator = rememberMochiNavigator(root = MainRoute)
                val tabState = rememberMochiTabScaffoldState(initialIndex = SszTab.Home.ordinal)
                val tabHistory = remember { mutableStateListOf<Int>() }
                var lastSelectedTab by remember { mutableIntStateOf(tabState.selectedIndex) }

                val homeListState = rememberLazyListState()
                val zoomListState = rememberLazyListState()
                val zoomDetailListState = rememberLazyListState()
                val appearanceListState = rememberLazyListState()
                val dataListState = rememberLazyListState()

                // Progress is shared by the scrolling content blur and the floating top header.
                val homeHeaderProgress = MochiScrollEdgeDefaults.progress(homeListState)
                val zoomHeaderProgress = MochiScrollEdgeDefaults.progress(zoomListState)
                val appearanceHeaderProgress = MochiScrollEdgeDefaults.progress(appearanceListState)
                val dataHeaderProgress = MochiScrollEdgeDefaults.progress(dataListState)

                val activeHeaderProgress = when (tabState.selectedIndex.coerceIn(SszTab.entries.indices)) {
                    SszTab.Home.ordinal -> homeHeaderProgress
                    SszTab.Zoom.ordinal -> zoomHeaderProgress
                    SszTab.Appearance.ordinal -> appearanceHeaderProgress
                    SszTab.Data.ordinal -> dataHeaderProgress
                    else -> homeHeaderProgress
                }

                // When no full-screen route is open, Back returns to the previously selected tab.
                // MochiNavHost handles profile-page Back and predictive-back before this handler.
                BackHandler(enabled = !appNavigator.canPop && tabHistory.isNotEmpty()) {
                    val previousTab = tabHistory.removeAt(tabHistory.lastIndex)
                    tabState.select(previousTab)
                    lastSelectedTab = previousTab
                }

                val tabs = remember {
                    persistentListOf(
                        MochiTabItem(SszTab.Home.title, icon = { tint -> MochiLucideIcon(SszTab.Home.glyph, tint = tint, size = 23.dp) }),
                        MochiTabItem(SszTab.Zoom.title, icon = { tint -> MochiLucideIcon(SszTab.Zoom.glyph, tint = tint, size = 23.dp) }),
                        MochiTabItem(SszTab.Appearance.title, icon = { tint -> MochiLucideIcon(SszTab.Appearance.glyph, tint = tint, size = 23.dp) }),
                        MochiTabItem(SszTab.Data.title, icon = { tint -> MochiLucideIcon(SszTab.Data.glyph, tint = tint, size = 23.dp) })
                    )
                }

                MochiNavHost(appNavigator, modifier = Modifier.fillMaxSize()) { route ->
                    if (route == MainRoute) {
                        Box(Modifier.fillMaxSize()) {
                            MochiTabScaffold(
                                items = tabs,
                                adaptiveNavigation = false,
                                state = tabState,
                                onSelect = { index ->
                                    if (index != lastSelectedTab) {
                                        tabHistory.add(lastSelectedTab)
                                        if (tabHistory.size > 32) tabHistory.removeAt(0)
                                        lastSelectedTab = index
                                    }
                                },
                                collapseOnScroll = false,
                                background = palette.pageBackground,
                                modifier = Modifier.fillMaxSize()
                            ) { index ->
                                when (SszTab.entries[index]) {
                                    SszTab.Home -> HomeScreen(
                                        state = state,
                                        activity = activity,
                                        listState = homeListState,
                                        headerBottom = headerBottom,
                                        headerProgress = homeHeaderProgress
                                    )
                                    SszTab.Zoom -> ZoomScreen(
                                        state = state,
                                        activity = activity,
                                        navigator = appNavigator,
                                        listState = zoomListState,
                                        headerBottom = headerBottom,
                                        headerProgress = zoomHeaderProgress
                                    )
                                    SszTab.Appearance -> AppearanceScreen(
                                        state = state,
                                        activity = activity,
                                        listState = appearanceListState,
                                        headerBottom = headerBottom,
                                        headerProgress = appearanceHeaderProgress,
                                        onThemeModeSelected = { mode ->
                                            val nextDark = when (mode) {
                                                ThemeMode.SYSTEM -> systemDark
                                                ThemeMode.LIGHT -> false
                                                ThemeMode.DARK -> true
                                            }
                                            themeReveal.revealIfShadeChanges(isDark, nextDark, centerRevealOrigin) {
                                                activity.updateConfig { it.copy(themeMode = mode) }
                                            }
                                        }
                                    )
                                    SszTab.Data -> DataScreen(
                                        state = state,
                                        activity = activity,
                                        listState = dataListState,
                                        headerBottom = headerBottom,
                                        headerProgress = dataHeaderProgress
                                    )
                                }
                            }

                            // Keep the shared app header inside the root navigation page so it
                            // participates in source-card transitions instead of disappearing abruptly.
                            AppHeader(
                                state = state,
                                modifier = Modifier.align(Alignment.TopCenter),
                                backgroundProgress = activeHeaderProgress
                            )
                        }
                    } else {
                        val target = CurveProfileTarget.entries.firstOrNull { it.route == route }
                        if (target == null) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                SszText("Page unavailable", 14, SszPalette.current.secondaryText)
                            }
                        } else {
                            val cfg = state.config
                            val lensProfile = remember(
                                cfg.lensSwitchDurationMs, cfg.lensSwitchCurve,
                                cfg.lensX1, cfg.lensY1, cfg.lensX2, cfg.lensY2
                            ) {
                                Camera17ZoomProfile(
                                    durationMs = cfg.lensSwitchDurationMs,
                                    curve = cfg.lensSwitchCurve,
                                    bezier = BezierPoints(cfg.lensX1, cfg.lensY1, cfg.lensX2, cfg.lensY2)
                                )
                            }
                            val profile = when (target) {
                                CurveProfileTarget.ZOOM_IN -> cfg.camera17.zoomIn
                                CurveProfileTarget.ZOOM_OUT -> cfg.camera17.zoomOut
                                CurveProfileTarget.LENS_SWITCH -> lensProfile
                            }
                            val defaultProfile = when (target) {
                                CurveProfileTarget.ZOOM_IN -> Camera17ZoomProfile()
                                CurveProfileTarget.ZOOM_OUT -> Camera17ZoomProfile(durationMs = 500)
                                CurveProfileTarget.LENS_SWITCH -> Camera17ZoomProfile(durationMs = 300)
                            }
                            CurveProfileDetailScreen(
                                target = target,
                                profile = profile,
                                defaultProfile = defaultProfile,
                                durationRange = if (target == CurveProfileTarget.LENS_SWITCH)
                                    AppConfig.MIN_LENS_DURATION_MS..AppConfig.MAX_LENS_DURATION_MS
                                else AppConfig.MIN_DURATION_MS..AppConfig.MAX_DURATION_MS,
                                listState = zoomDetailListState,
                                statusBarInset = statusBarInset,
                                onBack = { appNavigator.pop() },
                                onChange = { updated ->
                                    when (target) {
                                        CurveProfileTarget.ZOOM_IN -> activity.updateConfig {
                                            it.copy(camera17 = it.camera17.copy(zoomIn = updated))
                                        }
                                        CurveProfileTarget.ZOOM_OUT -> activity.updateConfig {
                                            it.copy(camera17 = it.camera17.copy(zoomOut = updated))
                                        }
                                        CurveProfileTarget.LENS_SWITCH -> activity.updateConfig {
                                            it.copy(
                                                lensSwitchDurationMs = updated.durationMs,
                                                lensSwitchCurve = updated.curve,
                                                lensX1 = updated.bezier.x1,
                                                lensY1 = updated.bezier.y1,
                                                lensX2 = updated.bezier.x2,
                                                lensY2 = updated.bezier.y2
                                            )
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val MainRoute = "main"

@Composable
private fun AppHeader(
    state: SszUiState,
    modifier: Modifier = Modifier,
    backgroundProgress: () -> Float
) {
    Box(
        modifier
            .fillMaxWidth()
            .mochiScrollEdgeFade(
                color = SszPalette.current.pageBackground,
                alpha = backgroundProgress
            )
            .statusBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().height(AppHeaderContentHeight).padding(horizontal = 22.dp)
                .padding(top = 18.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SszText("SAMSUNG SMOOTH ZOOM", 12, SszPalette.current.secondaryText, FontWeight.SemiBold, letterSpacing = 1.8.sp)
                SszText("Camera motion toolkit", 21, SszPalette.current.primaryText, FontWeight.Bold)
            }
            StatusCapsule(
                label = if (state.cameraStatus.isConnected()) "CAMERA ONLINE" else "STANDBY",
                accent = if (state.cameraStatus.isConnected()) SszPalette.current.positive else SszPalette.current.warning
            )
        }
    }
}

@Composable
private fun HomeScreen(
    state: SszUiState,
    activity: MainActivity,
    listState: LazyListState,
    headerBottom: Dp,
    headerProgress: () -> Float
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().mochiScrollEdgeBlur(top = headerBottom, alpha = headerProgress),
        contentPadding = PaddingValues(
            top = headerBottom + 8.dp,
            bottom = MochiTabScaffoldDefaults.contentBottomPadding() + 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        SszText("UNIVERSAL CUBIC", 11, SszPalette.current.accent, FontWeight.Bold, letterSpacing = 1.5.sp)
                        StatusCapsule("TESTING FAMILY", SszPalette.current.warning)
                    }
                    SszText("Zoom that follows\na continuous curve.", 29, SszPalette.current.primaryText, FontWeight.Bold)
                    SszText(
                        if (state.cameraInstalled) "Samsung Camera ${state.cameraVersionName.ifBlank { "version unavailable" }}"
                        else "Samsung Camera package not detected",
                        14,
                        SszPalette.current.secondaryText
                    )
                    CompatibilityBadge(state.compatibilityMode)
                }
            }
        }
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("CAMERA PROCESS", "Live heartbeat and hook summary")
                Spacer(Modifier.height(9.dp))
                MetricLine("Connection", if (state.cameraStatus.isConnected()) "Connected" else "Not connected")
                MetricLine("Runtime mode", state.cameraStatus.runtimeMode)
                MetricLine("Hooks installed", "${state.cameraStatus.hooksInstalled} / ${state.cameraStatus.hooksTotal}")
                MetricLine("Hooks skipped", state.cameraStatus.hooksSkipped.toString())
                MetricLine("Observer failures", state.cameraStatus.observerSetupFailures.toString())
                MetricLine("Config bridge", if (state.cameraStatus.configBridgeReady) "Ready" else "Not ready")
            }
        }
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("BUILD IDENTITY", "Evidence only · never selects a hook")
                Spacer(Modifier.height(8.dp))
                MetricLine("Fingerprint", state.fingerprintStatus)
                MetricLine("DEX SHA-256", state.fingerprintDexSha256?.take(24)?.plus("…") ?: "Not available")
                MetricLine("Signer count", state.fingerprintSignerSha256.size.toString())
                SszText(state.fingerprintDetail, 12, SszPalette.current.secondaryText)
                Spacer(Modifier.height(9.dp))
                ActionButton("Refresh package fingerprint", onClick = activity::refreshPackageFingerprint)
            }
        }
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("NATIVE CAMERA CONTROL", "Explicit action · requires root")
                state.restartMessage?.let {
                    SszText(it, 12, if (it.startsWith("SUCCESS")) SszPalette.current.positive else SszPalette.current.negative)
                    Spacer(Modifier.height(6.dp))
                }
                ActionButton(
                    label = if (state.restartBusy) "Restarting camera…" else "Restart Samsung Camera",
                    enabled = state.cameraInstalled && !state.restartBusy,
                    onClick = activity::restartCamera
                )
            }
        }
    }
}

private enum class CurveProfileTarget(val title: String, val subtitle: String) {
    ZOOM_IN("Zoom In", "Acceleration profile for increasing zoom"),
    ZOOM_OUT("Zoom Out", "Deceleration profile for decreasing zoom"),
    LENS_SWITCH("Lens Transition", "Independent animation profile; native lens choice is untouched");

    val route: String get() = "curve-profile/${name.lowercase(java.util.Locale.ROOT)}"
    val sourceKey: String get() = "curve-profile-source/${name.lowercase(java.util.Locale.ROOT)}"
}

@Composable
private fun ZoomScreen(
    state: SszUiState,
    activity: MainActivity,
    navigator: MochiNavigator,
    listState: LazyListState,
    headerBottom: Dp,
    headerProgress: () -> Float
) {
    var showResetAll by remember { mutableStateOf(false) }
    val cfg = state.config

    val lensProfile = remember(cfg.lensSwitchDurationMs, cfg.lensSwitchCurve, cfg.lensX1, cfg.lensY1, cfg.lensX2, cfg.lensY2) {
        Camera17ZoomProfile(
            durationMs = cfg.lensSwitchDurationMs,
            curve = cfg.lensSwitchCurve,
            bezier = BezierPoints(cfg.lensX1, cfg.lensY1, cfg.lensX2, cfg.lensY2)
        )
    }

    LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().mochiScrollEdgeBlur(top = headerBottom, alpha = headerProgress),
            contentPadding = PaddingValues(
                top = headerBottom + 8.dp,
                bottom = MochiTabScaffoldDefaults.contentBottomPadding() + 8.dp
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SszText("ZOOM CONTROL", 11, SszPalette.current.accent, FontWeight.Bold, letterSpacing = 1.4.sp)
                    SszText("Curve Library", 29, SszPalette.current.primaryText, FontWeight.Bold)
                    SszText(
                        "Choose a motion profile, then tune its Bézier curve. Runtime eligibility remains guarded by the camera compatibility router.",
                        13, SszPalette.current.secondaryText
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusCapsule("UNIVERSAL CUBIC · TESTING", SszPalette.current.warning)
                        Spacer(Modifier.width(8.dp))
                        StatusCapsule("CAMERA 15 · LOCKED", SszPalette.current.negative)
                    }
                    SszText(
                        "Camera 16.x and 17.x except 17.5.x: Universal Cubic testing. Camera 15.x is locked; Camera 17.5.x and newer unverified families remain observer-only.",
                        11, SszPalette.current.secondaryText
                    )
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeading("CURVE PROFILES", "Three independent motion channels")
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CurveProfileTarget.entries.forEach { target ->
                            val active = when (target) {
                                CurveProfileTarget.ZOOM_IN -> cfg.camera17.zoomIn
                                CurveProfileTarget.ZOOM_OUT -> cfg.camera17.zoomOut
                                CurveProfileTarget.LENS_SWITCH -> lensProfile
                            }
                            CatalogGroup(
                                modifier = Modifier.mochiNavSource(
                                    key = target.sourceKey,
                                    cornerRadius = 24.dp,
                                    color = SszPalette.current.groupedSurface
                                )
                            ) {
                                CurveProfileCatalogRow(
                                    target = target,
                                    profile = active,
                                    onClick = {
                                        navigator.push(
                                            route = target.route,
                                            transition = MochiPageTransition.MaterialContainerTransform,
                                            from = target.sourceKey
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeading("ENGINE SCHEDULE", "Sampling cadence for the Universal Cubic adapter")
                    CatalogGroup {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            IntSliderSetting(
                                label = "Sample interval",
                                value = cfg.camera17.sampleIntervalMs,
                                valueRange = AppConfig.MIN_SAMPLE_INTERVAL_MS..AppConfig.MAX_SAMPLE_INTERVAL_MS,
                                suffix = " ms",
                                confirmBeforeCommit = true,
                                defaultValue = 16,
                                onCommit = { v -> activity.updateConfig { it.copy(camera17 = it.camera17.copy(sampleIntervalMs = v)) } }
                            )
                            SszText(
                                "Lower intervals create denser schedules and increase work in the camera process. Runtime guards and schedule validation remain active.",
                                11, SszPalette.current.secondaryText
                            )
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeading("LENS TRANSITION", "Keep Samsung's native physical lens selection")
                    CatalogGroup {
                        MochiListRow(
                            title = "Apply transition curve",
                            subtitle = "Curve timing only · no forced lens switch",
                            trailing = {
                                MochiSwitch(
                                    checked = cfg.camera17.lensTransitionCurveEnabled,
                                    onCheckedChange = { enabled ->
                                        activity.updateConfig { it.copy(camera17 = it.camera17.copy(lensTransitionCurveEnabled = enabled)) }
                                    }
                                )
                            }
                        )
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeading("RESTORE", "Return zoom and lens profiles to shipped defaults")
                    CatalogGroup {
                        CatalogActionRow(
                            title = "Reset Profile",
                            subtitle = "Restore all zoom and lens tuning defaults",
                            value = "Reset",
                            destructive = true,
                            onClick = { showResetAll = true }
                        )
                    }
                }
            }
        }

    if (showResetAll) {
        ResetAllTuningDialog(
            onDismiss = { showResetAll = false },
            onConfirm = {
                activity.updateConfig { it.resetTuningToDefaults() }
                showResetAll = false
            }
        )
    }
}

@Composable
private fun CurveProfileDetailScreen(
    target: CurveProfileTarget,
    profile: Camera17ZoomProfile,
    defaultProfile: Camera17ZoomProfile,
    durationRange: IntRange,
    listState: LazyListState,
    statusBarInset: Dp,
    onBack: () -> Unit,
    onChange: (Camera17ZoomProfile) -> Unit
) {
    var draft by remember(target, profile) { mutableStateOf(profile) }
    val latestDraft by rememberUpdatedState(draft)
    val preview = remember(target, profile) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var previewJob by remember { mutableStateOf<Job?>(null) }
    var previewGeneration by remember { mutableIntStateOf(0) }
    val previewRunning = previewJob?.isActive == true
    LaunchedEffect(target, profile) {
        previewGeneration += 1
        previewJob?.cancel()
        previewJob = null
        preview.snapTo(0f)
    }
    val valid = CurveEditorMath.isValid(draft.bezier)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = statusBarInset + 8.dp,
            bottom = MochiTabScaffoldDefaults.contentBottomPadding() + 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MochiBackButton(onClick = onBack)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    SszText("CURVE PROFILE", 10, SszPalette.current.accent, FontWeight.Bold, letterSpacing = 1.3.sp)
                    SszText(target.title, 25, SszPalette.current.primaryText, FontWeight.Bold)
                }
                StatusCapsule(if (valid) "VALID" else "INVALID", if (valid) SszPalette.current.positive else SszPalette.current.negative)
            }
            SszText(target.subtitle, 12, SszPalette.current.secondaryText, modifier = Modifier.padding(horizontal = 20.dp))
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                SectionHeading("CURVE PREVIEW", "Drag P1 or P2 to shape the easing response")
                CatalogGroup {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BezierCurveEditor(
                            points = draft.bezier,
                            previewElapsed = preview.value.takeIf { valid },
                            onPointsChange = { points -> draft = draft.copy(curve = ZoomCurve.CUSTOM, bezier = points) },
                            onEditFinished = { onChange(latestDraft) }
                        )
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            SszText("P1  ${draft.bezier.x1.format3()}, ${draft.bezier.y1.format3()}", 11, SszPalette.current.secondaryText)
                            SszText("P2  ${draft.bezier.x2.format3()}, ${draft.bezier.y2.format3()}", 11, SszPalette.current.secondaryText)
                        }
                        SszText(
                            "The graph is the parametric cubic itself. The evaluator solves Bx(t)=time, then returns By(t); invalid or reversing curves cannot be committed.",
                            11, SszPalette.current.secondaryText
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                            ActionButton(
                                label = if (previewRunning) "Stop test" else "Test curve",
                                enabled = valid,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (previewRunning) {
                                        previewGeneration += 1
                                        previewJob?.cancel()
                                        previewJob = null
                                        scope.launch { preview.snapTo(0f) }
                                    } else {
                                        previewGeneration += 1
                                        val runId = previewGeneration
                                        previewJob = scope.launch {
                                            preview.snapTo(0f)
                                            try {
                                                preview.animateTo(
                                                    targetValue = 1f,
                                                    animationSpec = tween(durationMillis = latestDraft.durationMs, easing = LinearEasing)
                                                )
                                            } finally {
                                                if (previewGeneration == runId) previewJob = null
                                            }
                                        }
                                    }
                                }
                            )
                            ActionButton(
                                label = "Reset",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    previewGeneration += 1
                                    previewJob?.cancel()
                                    previewJob = null
                                    draft = defaultProfile
                                    onChange(defaultProfile)
                                    scope.launch { preview.snapTo(0f) }
                                }
                            )
                        }
                        SszText(
                            "The moving marker is evaluated from this exact curve. Test is local to the editor and never sends zoom commands to Samsung Camera.",
                            10, SszPalette.current.secondaryText
                        )
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("CURVE CATALOG", "Select an easing family")
                CatalogGroup(Modifier.selectableGroup()) {
                    ZoomCurve.entries.forEachIndexed { index, curve ->
                        CurvePresetCatalogRow(
                            curve = curve,
                            points = if (curve == ZoomCurve.CUSTOM) draft.bezier else curve.pointsFor(draft.bezier),
                            selected = draft.curve == curve,
                            description = curve.description(),
                            onClick = {
                                val next = draft.withCurve(curve)
                                if (CurveEditorMath.isValid(next.bezier)) {
                                    draft = next
                                    onChange(next)
                                }
                            }
                        )
                        if (index != ZoomCurve.entries.lastIndex) CatalogDivider()
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading("TRANSITION TIMING", "Duration is independent from curve shape")
                CatalogGroup {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IntSliderSetting(
                            label = "Duration",
                            value = draft.durationMs,
                            valueRange = durationRange,
                            suffix = " ms",
                            onCommit = { value ->
                                draft = draft.copy(durationMs = value)
                                onChange(draft)
                            }
                        )
                        SszText("${durationRange.first}–${durationRange.last} ms permitted for this profile", 10, SszPalette.current.tertiaryText)
                    }
                }
            }
        }
        item {
            SszText(
                "Preview runs only inside this app. It does not send zoom commands to Samsung Camera.",
                10, SszPalette.current.secondaryText,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
    }
}

@Composable
private fun CurveProfileCatalogRow(
    target: CurveProfileTarget,
    profile: Camera17ZoomProfile,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 78.dp).padding(horizontal = 15.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CurvePreviewGlyph(profile.bezier, Modifier.size(58.dp, 42.dp))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SszText(target.title, 15, SszPalette.current.primaryText, FontWeight.SemiBold)
            SszText(target.subtitle, 11, SszPalette.current.secondaryText, maxLines = 2)
            SszText("${profile.curve.label()}  ·  ${profile.durationMs} ms", 10, SszPalette.current.accent, FontWeight.Medium)
        }
        SszText("›", 26, SszPalette.current.tertiaryText)
    }
}

@Composable
private fun CurvePresetCatalogRow(
    curve: ZoomCurve,
    points: BezierPoints,
    selected: Boolean,
    description: String,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .selectable(selected = selected, enabled = true, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 68.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CurvePreviewGlyph(points, Modifier.size(56.dp, 38.dp))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SszText(curve.label(), 14, SszPalette.current.primaryText, FontWeight.Medium)
            SszText(description, 11, SszPalette.current.secondaryText, maxLines = 2)
        }
        MochiRadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun CurvePreviewGlyph(points: BezierPoints, modifier: Modifier = Modifier) {
    val valid = remember(points) { CurveEditorMath.isValid(points) }
    val accent = SszPalette.current.accent
    val axis = SszPalette.current.separator
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val left = 2.dp.toPx()
        val top = 2.dp.toPx()
        val right = w - left
        val bottom = h - top
        drawLine(axis, Offset(left, bottom), Offset(right, top), 1.dp.toPx())
        if (!valid) return@Canvas
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(left, bottom)
            cubicTo(
                left + (right - left) * points.x1,
                bottom - (bottom - top) * points.y1,
                left + (right - left) * points.x2,
                bottom - (bottom - top) * points.y2,
                right,
                top
            )
        }
        drawPath(path, accent.copy(alpha = 0.16f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawPath(path, accent, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

@Composable
private fun CatalogGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = SszPalette.current
    Column(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.groupedSurface)
            .border(1.dp, colors.separator.copy(alpha = 0.55f), RoundedCornerShape(24.dp)),
        content = content
    )
}

@Composable
private fun CatalogDivider() {
    Spacer(
        Modifier.fillMaxWidth().padding(start = 84.dp, end = 14.dp)
            .height(0.7.dp).background(SszPalette.current.separator.copy(alpha = 0.65f))
    )
}

@Composable
private fun CatalogActionRow(
    title: String,
    subtitle: String,
    value: String,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 62.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SszText(title, 14, if (destructive) SszPalette.current.negative else SszPalette.current.primaryText, FontWeight.Medium)
            SszText(subtitle, 11, SszPalette.current.secondaryText)
        }
        SszText(value, 12, if (destructive) SszPalette.current.negative else SszPalette.current.accent, FontWeight.SemiBold)
    }
}

private fun Float.format3(): String = String.format(java.util.Locale.US, "%.3f", this)

private fun ZoomCurve.pointsFor(current: BezierPoints): BezierPoints =
    when (this) {
        ZoomCurve.LINEAR ->
            BezierPoints(0f, 0f, 1f, 1f)

        ZoomCurve.EASE_IN ->
            BezierPoints(0.42f, 0f, 1f, 1f)

        ZoomCurve.EASE_OUT ->
            BezierPoints(0f, 0f, 0.58f, 1f)

        ZoomCurve.EASE_IN_OUT ->
            BezierPoints(0.42f, 0f, 0.58f, 1f)

        ZoomCurve.SMOOTH ->
            BezierPoints(0.42f, 0f, 0.20f, 1f)

        ZoomCurve.CUSTOM -> current
    }

private fun ZoomCurve.label(): String = when (this) {
    ZoomCurve.LINEAR -> "Linear"
    ZoomCurve.EASE_IN -> "Ease In"
    ZoomCurve.EASE_OUT -> "Ease Out"
    ZoomCurve.EASE_IN_OUT -> "Ease In-Out"
    ZoomCurve.SMOOTH -> "Smooth"
    ZoomCurve.CUSTOM -> "Custom Bézier"
}

private fun ZoomCurve.description(): String = when (this) {
    ZoomCurve.LINEAR -> "Constant progress across the full duration"
    ZoomCurve.EASE_IN -> "Starts gently, then accelerates"
    ZoomCurve.EASE_OUT -> "Starts quickly, then settles smoothly"
    ZoomCurve.EASE_IN_OUT -> "Soft acceleration and soft deceleration"
    ZoomCurve.SMOOTH -> "Long natural ramp with a gradual finish"
    ZoomCurve.CUSTOM -> "User-defined P1 and P2 control points"
}

@Composable
private fun ResetAllTuningDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    MochiDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "Reset profile settings?",
        message = "All Zoom In, Zoom Out and Lens Transition curves, durations and sample schedules will return to their shipped defaults. Your Light/Dark appearance and saved named profiles will remain untouched.",
        icon = {
            MochiLucideIcon("rotate-ccw", tint = SszPalette.current.negative, size = 44.dp)
        },
        actions = persistentListOf(
            MochiDialogAction("Cancel", MochiDialogActionRole.Cancel),
            MochiDialogAction("Reset", MochiDialogActionRole.Destructive, onClick = onConfirm)
        )
    )
}

private fun Camera17ZoomProfile.withCurve(curve: ZoomCurve): Camera17ZoomProfile {
    val points = when (curve) {
        ZoomCurve.LINEAR -> BezierPoints(0f, 0f, 1f, 1f)
        ZoomCurve.EASE_IN -> BezierPoints(0.42f, 0f, 1f, 1f)
        ZoomCurve.EASE_OUT -> BezierPoints(0f, 0f, 0.58f, 1f)
        ZoomCurve.EASE_IN_OUT -> BezierPoints(0.42f, 0f, 0.58f, 1f)
        ZoomCurve.SMOOTH -> BezierPoints(0.42f, 0f, 0.20f, 1f)
        ZoomCurve.CUSTOM -> bezier
    }
    return copy(curve = curve, bezier = points)
}

@Composable
private fun IntSliderSetting(
    label: String,
    value: Int,
    valueRange: IntRange,
    suffix: String = "",
    confirmBeforeCommit: Boolean = false,
    defaultValue: Int? = null,
    onCommit: (Int) -> Unit
) {
    var pending by remember(value) { mutableFloatStateOf(value.toFloat()) }
    var pendingCommit by remember(value) { mutableIntStateOf(value) }
    var showConfirmation by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        SszText(label, 12, SszPalette.current.primaryText)
        SszText("${pending.toInt()}$suffix", 12, SszPalette.current.accent, FontWeight.SemiBold)
    }
    MochiSlider(
        value = pending,
        onValueChange = { pending = it },
        valueRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
        onValueChangeFinished = {
            val selected = pending.toInt().coerceIn(valueRange)
            if (selected != value) {
                if (confirmBeforeCommit && defaultValue != null) {
                    pendingCommit = selected
                    showConfirmation = true
                } else {
                    onCommit(selected)
                }
            }
        }
    )
    MochiDialog(
        visible = showConfirmation,
        onDismiss = { reason ->
            showConfirmation = false
            if (reason != MochiDialogDismissReason.Action) {
                pending = value.toFloat()
                pendingCommit = value
            }
        },
        title = "Change sample interval?",
        message = "Are you sure you want to change the sample interval? If you're not sure what this setting does, use the default value of ${defaultValue ?: value} ms.",
        actions = persistentListOf(
            MochiDialogAction("Use Default", MochiDialogActionRole.Default) {
                onCommit((defaultValue ?: value).coerceIn(valueRange))
            },
            MochiDialogAction("Apply Change", MochiDialogActionRole.Primary) {
                onCommit(pendingCommit.coerceIn(valueRange))
            }
        )
    )
}


@Composable
private fun AppearanceScreen(
    state: SszUiState,
    activity: MainActivity,
    listState: LazyListState,
    headerBottom: Dp,
    headerProgress: () -> Float,
    onThemeModeSelected: (ThemeMode) -> Unit
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().mochiScrollEdgeBlur(top = headerBottom, alpha = headerProgress),
        contentPadding = PaddingValues(
            top = headerBottom + 8.dp,
            bottom = MochiTabScaffoldDefaults.contentBottomPadding() + 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("IOS SYSTEM MATERIALS", "Solid grouped content with restrained glass navigation")
                SszText("The app uses a fixed iOS-inspired semantic palette. Content cards and catalog rows stay solid; Mochi glass is reserved for floating navigation and modal chrome. No wallpaper image or wallpaper-derived color is used.", 12, SszPalette.current.secondaryText)
                Spacer(Modifier.height(10.dp))
                StatusCapsule("FIXED IOS PALETTE", SszPalette.current.accent)
            }
        }
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("COLOR APPEARANCE", "Choose how the interface follows light and dark mode")
                Column(Modifier.selectableGroup()) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = state.config.themeMode == mode
                        MochiListRow(
                            title = when (mode) {
                                ThemeMode.SYSTEM -> "Follow system"
                                ThemeMode.LIGHT -> "Light"
                                ThemeMode.DARK -> "Dark"
                            },
                            subtitle = when (mode) {
                                ThemeMode.SYSTEM -> "Match the device appearance"
                                ThemeMode.LIGHT -> "Always use the light appearance"
                                ThemeMode.DARK -> "Always use the dark appearance"
                            },
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { onThemeModeSelected(mode) },
                            trailing = { MochiRadioButton(selected = selected, onClick = null) },
                            chevron = false
                        )
                    }
                }
            }
        }

    }
}

@Composable
private fun DataScreen(
    state: SszUiState,
    activity: MainActivity,
    listState: LazyListState,
    headerBottom: Dp,
    headerProgress: () -> Float
) {
    var profileName by remember(state.config.profileName) { mutableStateOf(state.config.profileName) }
    var pendingDeleteProfile by remember { mutableStateOf<String?>(null) }
    val appLogScroll = rememberScrollState()
    LaunchedEffect(state.appLogs.lastOrNull()) { appLogScroll.animateScrollTo(appLogScroll.maxValue) }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().mochiScrollEdgeBlur(top = headerBottom, alpha = headerProgress),
        contentPadding = PaddingValues(
            top = headerBottom + 8.dp,
            bottom = MochiTabScaffoldDefaults.contentBottomPadding() + 8.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("LSPOSED FORENSICS", "Read-only · scoped to Samsung Camera process")
                MetricLine("Read status", state.lsposedStatus)
                MetricLine("Matched records", state.lsposedMatchedRecords.toString())
                MetricLine("Input lines", state.lsposedInputLines.toString())
                MetricLine("Truncated", if (state.lsposedTruncated) "Yes" else "No")
                MetricLine("Source", state.lsposedSource ?: "Not resolved")
                SszText(state.lsposedDetail, 11, SszPalette.current.secondaryText)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ActionButton("Refresh log", enabled = !state.lsposedLoading, onClick = activity::refreshLsposedLogs, modifier = Modifier.weight(1f))
                    ActionButton("Export", onClick = activity::exportLsposedLogs, modifier = Modifier.weight(1f))
                }
            }
        }
        if (state.lsposedLines.isNotEmpty()) {
            item {
                GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                    SectionHeading("FILTERED CAMERA EVENTS", "Newest retained records")
                    state.lsposedLines.takeLast(48).forEach { line ->
                        SszText(line, 10, SszPalette.current.secondaryText, maxLines = 3)
                        Spacer(Modifier.height(5.dp))
                    }
                }
            }
        }
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("APP EVENT LOG", "Bounded display · source log remains in app storage")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ActionButton("Export", onClick = activity::exportAppLogs, modifier = Modifier.weight(1f))
                    ActionButton("Clear app log", onClick = activity::clearAppLogs, modifier = Modifier.weight(1f))
                }
                Column(
                    Modifier.fillMaxWidth().height(64.dp).verticalScroll(appLogScroll),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    state.appLogs.forEach { line ->
                        SszText(line, 10, SszPalette.current.secondaryText, maxLines = 1)
                    }
                }
            }
        }
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("CONFIGURATION", "Portable JSON and named profiles")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ActionButton("Export config", onClick = activity::exportConfig, modifier = Modifier.weight(1f))
                    ActionButton("Import config", onClick = activity::importConfig, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                BasicTextField(
                    value = profileName,
                    onValueChange = { profileName = it.take(40) },
                    singleLine = true,
                    textStyle = TextStyle(color = SszPalette.current.primaryText, fontSize = 14.sp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(SszPalette.current.secondaryGroupedSurface)
                        .border(1.dp, SszPalette.current.separator.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        Box {
                            if (profileName.isEmpty()) SszText("Profile name", 13, SszPalette.current.secondaryText)
                            inner()
                        }
                    }
                )
                Spacer(Modifier.height(8.dp))
                ActionButton("Save current profile", enabled = profileName.isNotBlank(), onClick = { activity.saveCurrentProfile(profileName) })
                state.profiles.forEach { name ->
                    MochiListRow(
                        title = name,
                        subtitle = if (name == state.config.profileName) "Current configuration · saved snapshot" else "Tap to load this snapshot",
                        value = if (name == state.config.profileName) "Active" else null,
                        onClick = { activity.loadProfile(name) },
                        trailing = {
                            MochiButton(
                                onClick = { pendingDeleteProfile = name },
                                style = MochiButtonStyle.Tonal,
                                minHeight = 36.dp
                            ) { MochiText("Delete", style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)) }
                        },
                        chevron = name != state.config.profileName
                    )
                }
            }
        }
        item {
            GroupedPanel(Modifier.padding(horizontal = 16.dp)) {
                SectionHeading("DIAGNOSTIC SAFETY", "No log mutation or camera-engine command")
                SszText("LSPosed source logs are read only. Clear affects only the local app event log. Restart Camera is an explicit root action and does not alter physical-lens selection policy.", 11, SszPalette.current.secondaryText)
            }
        }
    }
    pendingDeleteProfile?.let { name ->
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingDeleteProfile = null },
            title = "Delete saved profile?",
            message = "Delete ‘$name’? This removes only the saved snapshot. The currently loaded configuration will remain active and unchanged.",
            icon = {
                MochiLucideIcon("trash-2", tint = SszPalette.current.negative, size = 44.dp)
            },
            actions = persistentListOf(
                MochiDialogAction("Cancel", MochiDialogActionRole.Cancel),
                MochiDialogAction("Delete", MochiDialogActionRole.Destructive) {
                    activity.deleteProfile(name)
                }
            )
        )
    }
}

@Composable
private fun GroupedPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = SszPalette.current
    Column(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(colors.groupedSurface)
            .border(1.dp, colors.separator.copy(alpha = 0.55f), RoundedCornerShape(26.dp))
            .padding(horizontal = 18.dp, vertical = 17.dp),
        content = content
    )
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        SszText(title, 11, SszPalette.current.accent, FontWeight.Bold, letterSpacing = 1.4.sp)
        SszText(subtitle, 12, SszPalette.current.secondaryText)
    }
}

@Composable
private fun MetricLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        SszText(label, 12, SszPalette.current.secondaryText)
        Box(Modifier.width(160.dp), contentAlignment = Alignment.CenterEnd) {
            SszText(value, 12, SszPalette.current.primaryText, FontWeight.SemiBold, maxLines = 2)
        }
    }
}

@Composable
private fun StatusCapsule(label: String, accent: Color) {
    Row(
        Modifier.clip(CircleShape)
            .background(accent.copy(alpha = 0.13f))
            .border(1.dp, accent.copy(alpha = 0.34f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(6.dp))
        SszText(label, 9, accent, FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun CompatibilityBadge(mode: String) {
    val (label, color) = when (mode) {
        "CAMERA15_LOCKED" -> "CAMERA 15 · LOCKED" to SszPalette.current.negative
        "UNIVERSAL_CUBIC_TESTING" -> "UNIVERSAL CUBIC · TESTING" to SszPalette.current.warning
        "OBSERVER_ONLY" -> "OBSERVER ONLY" to SszPalette.current.accent
        "CUBIC_SUPPORTED" -> "REFERENCE PROFILE" to SszPalette.current.positive
        else -> "UNVERIFIED" to SszPalette.current.tertiaryText
    }
    StatusCapsule(label, color)
}

@Composable
private fun ActionButton(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    MochiButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        style = MochiButtonStyle.Tonal,
        minHeight = 43.dp
    ) {
        MochiText(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

@Composable
private fun SszText(
    text: String,
    size: Int,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: androidx.compose.ui.unit.TextUnit = 0.sp,
    maxLines: Int = Int.MAX_VALUE,
    modifier: Modifier = Modifier
) {
    BasicText(
        text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight, letterSpacing = letterSpacing, lineHeight = (size * 1.38f).sp)
    )
}
