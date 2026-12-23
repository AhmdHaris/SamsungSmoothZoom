import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode, type PointerEvent } from 'react'
import {
  GlassBadge,
  GlassButton,
  GlassSlideToConfirm,
  GlassTabs,
} from '@/components/liquid-glass'
import { GlassInput } from '@/components/liquid-glass/glass-input'
import LiquidBottomTabs from './LiquidBottomTabs'
import ProgressiveBlurEdges from './ProgressiveBlurEdges'
import { RangeSlider } from '@/components/liquid-glass/controls/RangeSlider'
import { Switch } from '@/components/liquid-glass/controls/Switch'

type Page = 'home' | 'zoom' | 'appearance' | 'data'
type ThemeMode = 'SYSTEM' | 'LIGHT' | 'DARK'
type ZoomCurve = 'LINEAR' | 'EASE_IN' | 'EASE_OUT' | 'EASE_IN_OUT' | 'SMOOTH' | 'CUSTOM'
type ProfileKey = 'zoomIn' | 'zoomOut' | 'lensSwitch'
type CameraRuntimeMode = 'CAMERA16_ENGINE' | 'CAMERA17_ADAPTIVE_CUBIC' | 'UNKNOWN'
type CameraRuntimeProfile = 'CAMERA16_ENGINE' | 'CAMERA17_ADAPTIVE_CUBIC' | 'UNSUPPORTED'
type BezierPoints = { x1: number; y1: number; x2: number; y2: number }
type CurvePreviewPoint = { time: number; progress: number }
type CurveProfile = { durationMs: number; curve: ZoomCurve; bezier: BezierPoints }

type AppConfig = {
  schemaVersion: number
  app: string
  durationMs: number
  curve: ZoomCurve
  bezier: BezierPoints
  zoomOut: CurveProfile
  customEngineEnabled: boolean
  sampleIntervalMs: number
  lensSwitch: CurveProfile
  camera17: {
    enabled: boolean
    zoomIn: CurveProfile
    zoomOut: CurveProfile
    sampleIntervalMs: number
  }
  themeMode: ThemeMode
  profileName: string
}

type CameraStatus = {
  heartbeatSupported: boolean
  connected: boolean
  healthy: boolean
  lastHeartbeatAgeMs: number | null
  moduleVersion: string
  configBridgeReady: boolean
  hookInstallationCompleted: boolean
  hooksInstalled: number
  hooksSkipped: number
  hooksTotal: number
  observerSetupFailures: number
  runtimeMode: CameraRuntimeMode
}

type NativeSnapshot = {
  config: AppConfig
  configRevision: number
  camera: CameraStatus
  cameraPackageInstalled: boolean
  cameraVersionName: string
  cameraVersionCode: number
  cameraVersionFamily: 'CAMERA_16' | 'CAMERA_17' | 'OTHER' | 'NOT_INSTALLED'
  cameraVersionVerified: boolean
  cameraRuntimeProfile: CameraRuntimeProfile
  profiles: string[]
  logs: string[]
  restartBusy: boolean
  restartMessage: string | null
}

type NativeBridgeApi = {
  getSnapshot: () => string
  saveConfig: (json: string) => void
  saveProfile: (name: string, json: string) => void
  loadProfile: (name: string) => void
  refreshLogs: () => void
  clearLogs: () => void
  exportConfig: (json: string) => void
  importConfig: () => void
  exportLogs: () => void
  restartCamera: (requestId: string) => void
  openExternal: (url: string) => void
}

declare global {
  interface Window {
    SmoothZoomNative?: NativeBridgeApi
    __smoothZoomInitialSnapshot?: NativeSnapshot
    __smoothZoomReceiveState?: (snapshot: NativeSnapshot) => void
    __smoothZoomResolveAction?: (requestId: string, success: boolean, message: string) => void
  }
}

const DEFAULT_POINTS: BezierPoints = { x1: 0.42, y1: 0, x2: 0.58, y2: 1 }
const DEFAULT_CONFIG: AppConfig = {
  schemaVersion: 5,
  app: 'Samsung Smooth Zoom',
  durationMs: 650,
  curve: 'EASE_IN_OUT',
  bezier: DEFAULT_POINTS,
  zoomOut: { durationMs: 500, curve: 'EASE_IN_OUT', bezier: DEFAULT_POINTS },
  customEngineEnabled: false,
  sampleIntervalMs: 16,
  lensSwitch: { durationMs: 300, curve: 'EASE_IN_OUT', bezier: DEFAULT_POINTS },
  camera17: {
    enabled: false,
    zoomIn: { durationMs: 650, curve: 'EASE_IN_OUT', bezier: DEFAULT_POINTS },
    zoomOut: { durationMs: 500, curve: 'EASE_IN_OUT', bezier: DEFAULT_POINTS },
    sampleIntervalMs: 16,
  },
  themeMode: 'SYSTEM',
  profileName: 'Default',
}

function readInitialNativeSnapshot(): NativeSnapshot | null {
  try {
    const cached = window.__smoothZoomInitialSnapshot
    if (cached && cached.config && typeof cached.configRevision === 'number') return cached
    const bridge = window.SmoothZoomNative
    if (!bridge) return null
    const parsed = JSON.parse(bridge.getSnapshot()) as NativeSnapshot
    return parsed && parsed.config && typeof parsed.configRevision === 'number' ? parsed : null
  } catch {
    return null
  }
}

function readStoredThemeMode(): ThemeMode {
  try {
    const stored = window.localStorage.getItem('ssz_theme_mode')
    return stored === 'LIGHT' || stored === 'DARK' || stored === 'SYSTEM' ? stored : 'SYSTEM'
  } catch {
    return 'SYSTEM'
  }
}

const INITIAL_NATIVE_SNAPSHOT = readInitialNativeSnapshot()
const INITIAL_CONFIG: AppConfig = INITIAL_NATIVE_SNAPSHOT?.config ?? {
  ...DEFAULT_CONFIG,
  themeMode: readStoredThemeMode(),
}

const DEFAULT_CAMERA: CameraStatus = {
  heartbeatSupported: true,
  connected: false,
  healthy: false,
  lastHeartbeatAgeMs: null,
  moduleVersion: '',
  configBridgeReady: false,
  hookInstallationCompleted: false,
  hooksInstalled: 0,
  hooksSkipped: 0,
  hooksTotal: 0,
  observerSetupFailures: 0,
  runtimeMode: 'UNKNOWN',
}

const NAV_ITEMS: { id: Page; label: string; glyph: string }[] = [
  { id: 'home', label: 'Home', glyph: '⌂' },
  { id: 'zoom', label: 'Zoom', glyph: '◉' },
  { id: 'appearance', label: 'Appearance', glyph: '◐' },
  { id: 'data', label: 'Data & Logs', glyph: '≡' },
]

const PROFILE_OPTIONS = [
  { value: 'zoomIn', label: 'Zoom in' },
  { value: 'zoomOut', label: 'Zoom out' },
  { value: 'lensSwitch', label: 'Lens switch' },
]

const THEME_OPTIONS = [
  { value: 'SYSTEM', label: 'System' },
  { value: 'LIGHT', label: 'Light' },
  { value: 'DARK', label: 'Dark' },
]

const CURVE_OPTIONS = [
  { value: 'LINEAR', label: 'Linear' },
  { value: 'EASE_IN', label: 'Ease In' },
  { value: 'EASE_OUT', label: 'Ease Out' },
  { value: 'EASE_IN_OUT', label: 'In-Out' },
  { value: 'SMOOTH', label: 'Smooth' },
  { value: 'CUSTOM', label: 'Custom' },
]

const PRESET_POINTS: Record<Exclude<ZoomCurve, 'CUSTOM'>, BezierPoints> = {
  LINEAR: { x1: 0, y1: 0, x2: 1, y2: 1 },
  EASE_IN: { x1: 0.42, y1: 0, x2: 1, y2: 1 },
  EASE_OUT: { x1: 0, y1: 0, x2: 0.58, y2: 1 },
  EASE_IN_OUT: { x1: 0.42, y1: 0, x2: 0.58, y2: 1 },
  SMOOTH: { x1: 0.42, y1: 0, x2: 0.2, y2: 1 },
}

function profileFromConfig(config: AppConfig, key: ProfileKey, camera17Profile = false): CurveProfile {
  if (key === 'lensSwitch') return config.lensSwitch
  if (camera17Profile) return key === 'zoomOut' ? config.camera17.zoomOut : config.camera17.zoomIn
  if (key === 'zoomOut') return config.zoomOut
  return { durationMs: config.durationMs, curve: config.curve, bezier: config.bezier }
}

function withProfile(config: AppConfig, key: ProfileKey, profile: CurveProfile, camera17Profile = false): AppConfig {
  if (key === 'lensSwitch') return { ...config, lensSwitch: profile }
  if (camera17Profile) {
    return {
      ...config,
      camera17: {
        ...config.camera17,
        [key]: profile,
      },
    }
  }
  if (key === 'zoomOut') return { ...config, zoomOut: profile }
  return { ...config, durationMs: profile.durationMs, curve: profile.curve, bezier: profile.bezier }
}

function pointsForPreset(curve: ZoomCurve, current: BezierPoints): BezierPoints {
  return curve === 'CUSTOM' ? current : PRESET_POINTS[curve]
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value))
}

function cubic(t: number, p1: number, p2: number): number {
  const inv = 1 - t
  return 3 * inv * inv * t * p1 + 3 * inv * t * t * p2 + t * t * t
}

function bezierProgress(x: number, points: BezierPoints): number {
  const target = clamp(x, 0, 1)
  if (target <= 0 || target >= 1) return target
  let low = 0
  let high = 1
  let t = target
  for (let i = 0; i < 24; i += 1) {
    t = (low + high) / 2
    const currentX = cubic(t, points.x1, points.x2)
    if (currentX < target) low = t
    else high = t
    if (Math.abs(currentX - target) < 0.00001) break
  }
  return clamp(cubic(t, points.y1, points.y2), 0, 1)
}

function scheduleSummary(durationMs: number, intervalMs: number): { count: number; duration: number } {
  const times = [0]
  let elapsed = 0
  while (elapsed + intervalMs < durationMs) {
    elapsed += intervalMs
    times.push(elapsed)
    if (times.length > 1300) break
  }
  if (durationMs > 0) times.push(durationMs)
  return { count: times.length, duration: durationMs }
}

function formatAge(ageMs: number | null): string {
  if (ageMs === null) return 'No heartbeat received'
  if (ageMs < 2_000) return 'Last heartbeat: just now'
  return `Last heartbeat: ${Math.floor(ageMs / 1_000)}s ago`
}

function formatCurve(curve: ZoomCurve): string {
  return CURVE_OPTIONS.find((item) => item.value === curve)?.label ?? curve
}

function App() {
  const [page, setPage] = useState<Page>('home')
  const [activeProfile, setActiveProfile] = useState<ProfileKey>('zoomIn')
  const [config, setConfig] = useState<AppConfig>(() => INITIAL_CONFIG)
  const [snapshot, setSnapshot] = useState<NativeSnapshot | null>(() => INITIAL_NATIVE_SNAPSHOT)
  const [profileName, setProfileName] = useState(INITIAL_CONFIG.profileName || 'Default')
  const [restartDialogOpen, setRestartDialogOpen] = useState(false)
  const [resetDialogOpen, setResetDialogOpen] = useState(false)
  const [curvePreview, setCurvePreview] = useState<CurvePreviewPoint | null>(null)
  const [bridgeAvailable, setBridgeAvailable] = useState(() => Boolean(window.SmoothZoomNative))
  const [bridgeHydrated, setBridgeHydrated] = useState(() => INITIAL_NATIVE_SNAPSHOT !== null)
  const [webgl2Supported, setWebgl2Supported] = useState<boolean | null>(null)
  const [systemTheme, setSystemTheme] = useState<'light' | 'dark'>(() =>
    window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light',
  )
  const hydrated = useRef(INITIAL_NATIVE_SNAPSHOT !== null)
  const lastConfigRevision = useRef<number | null>(INITIAL_NATIVE_SNAPSHOT?.configRevision ?? null)
  const saveTimer = useRef<number | null>(null)
  const previewFrame = useRef<number | null>(null)
  const actionSequence = useRef(0)
  const applyNativeSnapshot = useCallback((next: NativeSnapshot) => {
    setSnapshot(next)
    if (!hydrated.current || lastConfigRevision.current !== next.configRevision) {
      hydrated.current = true
      lastConfigRevision.current = next.configRevision
      setConfig(next.config)
      setProfileName(next.config.profileName)
    }
    setBridgeHydrated(true)
  }, [])

  useEffect(() => {
    const receiveState = (next: NativeSnapshot) => applyNativeSnapshot(next)
    window.__smoothZoomReceiveState = receiveState
    const bridge = window.SmoothZoomNative
    setBridgeAvailable(Boolean(bridge))
    if (bridge) {
      try {
        const raw = bridge.getSnapshot()
        applyNativeSnapshot(JSON.parse(raw) as NativeSnapshot)
      } catch (error) {
        console.error('Smooth Zoom native snapshot failed', error)
      }
    }
    return () => {
      window.__smoothZoomReceiveState = undefined
    }
  }, [applyNativeSnapshot])

  useEffect(() => {
    if (!bridgeHydrated) return
    if (saveTimer.current !== null) window.clearTimeout(saveTimer.current)
    saveTimer.current = window.setTimeout(() => {
      window.SmoothZoomNative?.saveConfig(JSON.stringify(config))
    }, 220)
    return () => {
      if (saveTimer.current !== null) window.clearTimeout(saveTimer.current)
    }
  }, [config, bridgeHydrated])

  useEffect(() => {
    const canvas = document.createElement('canvas')
    const context = canvas.getContext('webgl2')
    setWebgl2Supported(Boolean(context))
    context?.getExtension('WEBGL_lose_context')?.loseContext()
  }, [])

  useEffect(() => {
    try {
      window.localStorage.setItem('ssz_theme_mode', config.themeMode)
    } catch {
      // Native SharedPreferences remains the source of truth when browser storage is unavailable.
    }
  }, [config.themeMode])

  useEffect(() => {
    const query = window.matchMedia('(prefers-color-scheme: dark)')
    const updateSystemTheme = () => {
      const nextSystemTheme = query.matches ? 'dark' : 'light'
      setSystemTheme(nextSystemTheme)
      const isDark = config.themeMode === 'DARK' || (config.themeMode === 'SYSTEM' && nextSystemTheme === 'dark')
      document.documentElement.classList.toggle('dark', isDark)
      document.documentElement.style.colorScheme = isDark ? 'dark' : 'light'
    }
    updateSystemTheme()
    query.addEventListener('change', updateSystemTheme)
    return () => query.removeEventListener('change', updateSystemTheme)
  }, [config.themeMode])

  useEffect(() => () => {
    if (previewFrame.current !== null) cancelAnimationFrame(previewFrame.current)
  }, [])

  const updateConfig = (next: AppConfig) => setConfig(next)

  const updateActiveProfile = (changes: Partial<CurveProfile>) => {
    const current = profileFromConfig(config, displayedProfile, isCamera17AdaptiveProfile)
    updateConfig(withProfile(config, displayedProfile, { ...current, ...changes }, isCamera17AdaptiveProfile))
  }

  const chooseCurve = (curve: ZoomCurve) => {
    updateActiveProfile({ curve, bezier: pointsForPreset(curve, activeProfileConfig.bezier) })
  }

  const changeBezierPoint = (point: 'p1' | 'p2', x: number, y: number) => {
    const bezier = { ...activeProfileConfig.bezier }
    if (point === 'p1') {
      bezier.x1 = clamp(x, 0, 1)
      bezier.y1 = clamp(y, 0, 1)
    } else {
      bezier.x2 = clamp(x, 0, 1)
      bezier.y2 = clamp(y, 0, 1)
    }
    updateActiveProfile({ curve: 'CUSTOM', bezier })
  }

  const testCurve = () => {
    if (previewFrame.current !== null) cancelAnimationFrame(previewFrame.current)
    const start = performance.now()
    const duration = activeProfileConfig.durationMs
    const points = { ...activeProfileConfig.bezier }
    const tick = (now: number) => {
      const t = clamp((now - start) / duration, 0, 1)
      setCurvePreview({ time: t, progress: bezierProgress(t, points) })
      if (t < 1) previewFrame.current = requestAnimationFrame(tick)
      else {
        previewFrame.current = null
        window.setTimeout(() => setCurvePreview(null), 500)
      }
    }
    previewFrame.current = requestAnimationFrame(tick)
  }

  const resetTuning = () => {
    const appearance = config.themeMode
    updateConfig({ ...DEFAULT_CONFIG, themeMode: appearance, profileName: 'Default' })
    setActiveProfile('zoomIn')
    setResetDialogOpen(false)
  }

  const restartCamera = () => new Promise<void>((resolve, reject) => {
    const bridge = window.SmoothZoomNative
    if (!bridge) {
      reject(new Error('Android bridge is unavailable.'))
      return
    }
    actionSequence.current += 1
    const requestId = `camera-restart-${Date.now()}-${actionSequence.current}`
    const timeout = window.setTimeout(() => {
      delete pendingActions[requestId]
      reject(new Error('The restart request did not return a result.'))
    }, 25_000)
    pendingActions[requestId] = {
      resolve: () => { window.clearTimeout(timeout); resolve() },
      reject: (message) => { window.clearTimeout(timeout); reject(new Error(message)) },
    }
    bridge.restartCamera(requestId)
  })

  const cancelPendingConfigSave = () => {
    if (saveTimer.current !== null) {
      window.clearTimeout(saveTimer.current)
      saveTimer.current = null
    }
  }
  const saveProfile = () => {
    cancelPendingConfigSave()
    window.SmoothZoomNative?.saveProfile(profileName.trim(), JSON.stringify(config))
  }
  const loadProfile = (name: string) => {
    cancelPendingConfigSave()
    window.SmoothZoomNative?.loadProfile(name)
  }
  const importConfig = () => {
    cancelPendingConfigSave()
    window.SmoothZoomNative?.importConfig()
  }
  const openExternal = (url: string) => window.SmoothZoomNative?.openExternal(url)
  const nativeSnapshot = snapshot
  const camera = nativeSnapshot?.camera ?? DEFAULT_CAMERA
  const cameraVersion = nativeSnapshot?.cameraVersionName || 'Not detected'
  const cameraFamily = nativeSnapshot?.cameraVersionFamily ?? 'NOT_INSTALLED'
  const cameraRuntimeProfile = nativeSnapshot?.cameraRuntimeProfile ?? 'UNSUPPORTED'
  const isCamera16EngineProfile = cameraRuntimeProfile === 'CAMERA16_ENGINE' && nativeSnapshot?.cameraVersionVerified === true
  const isCamera17AdaptiveProfile = cameraRuntimeProfile === 'CAMERA17_ADAPTIVE_CUBIC' && nativeSnapshot?.cameraVersionVerified === true
  const runtimeMode = camera.runtimeMode ?? 'UNKNOWN'
  const runtimeModeConfirmed = camera.connected && runtimeMode === cameraRuntimeProfile
  const runtimeModeMismatch = camera.connected && !runtimeModeConfirmed
  const runtimeHealthy = camera.healthy && runtimeModeConfirmed
  const canConfigureCustomEngine = (isCamera16EngineProfile || isCamera17AdaptiveProfile) && !runtimeModeMismatch
  const engineEnabled = isCamera17AdaptiveProfile ? config.camera17.enabled : config.customEngineEnabled
  const activeSampleInterval = isCamera17AdaptiveProfile ? config.camera17.sampleIntervalMs : config.sampleIntervalMs
  const displayedProfile: ProfileKey = isCamera17AdaptiveProfile && activeProfile === 'lensSwitch' ? 'zoomIn' : activeProfile
  const activeProfileOptions = isCamera17AdaptiveProfile
    ? PROFILE_OPTIONS.filter((option) => option.value !== 'lensSwitch')
    : PROFILE_OPTIONS
  const activeProfileConfig = useMemo(
    () => profileFromConfig(config, displayedProfile, isCamera17AdaptiveProfile),
    [config, displayedProfile, isCamera17AdaptiveProfile],
  )
  const maxDuration = displayedProfile === 'lensSwitch' ? 1500 : 5000
  const schedule = useMemo(
    () => scheduleSummary(activeProfileConfig.durationMs, activeSampleInterval),
    [activeProfileConfig.durationMs, activeSampleInterval],
  )
  const cameraSupportLabel = isCamera16EngineProfile
    ? 'Exact Camera 16 engine profile'
    : isCamera17AdaptiveProfile
      ? 'Exact Camera 17 adaptive cubic profile'
      : cameraFamily === 'NOT_INSTALLED'
        ? 'Camera package not detected'
        : 'Unsupported exact build · fail-closed'
  const statusWord = !camera.heartbeatSupported ? 'UNSUPPORTED' : runtimeModeMismatch ? 'MODE MISMATCH' : runtimeHealthy ? 'HEALTHY' : camera.connected ? 'PARTIAL' : 'OFFLINE'
  const pageTitle = NAV_ITEMS.find((item) => item.id === page)?.label ?? 'Home'
  const effectiveTheme: 'light' | 'dark' = config.themeMode === 'SYSTEM'
    ? systemTheme
    : config.themeMode === 'DARK' ? 'dark' : 'light'
  const selectPage = (nextPage: Page) => setPage(nextPage)

  useEffect(() => {
    if (isCamera17AdaptiveProfile && activeProfile === 'lensSwitch') setActiveProfile('zoomIn')
  }, [isCamera17AdaptiveProfile, activeProfile])

  return (
    <div className="app-shell relative min-h-dvh overflow-x-hidden">
      <div className="ambient ambient-one" aria-hidden="true" />
      <div className="ambient ambient-two" aria-hidden="true" />
      <div className="ambient ambient-three" aria-hidden="true" />

      <div className="relative mx-auto flex min-h-dvh w-full max-w-2xl flex-col px-4 pb-5 pt-4 sm:px-5 [padding-top:calc(env(safe-area-inset-top)+1rem)] [padding-bottom:calc(env(safe-area-inset-bottom)+7rem)]">
        <header className="mb-5 flex items-start justify-between gap-3">
          <div className="min-w-0">
            <p className="eyebrow">SAMSUNG SMOOTH ZOOM</p>
            <h1 className="mt-1 text-[31px] font-semibold tracking-[-0.045em]">{pageTitle}</h1>
            <p className="mt-1 text-xs text-secondary">Liquid Glass interface · v0.5.0</p>
          </div>
          <div className="pt-1 text-right">
            <span className="version-chip">0.5.0</span>
            <p className="mt-2 text-[10px] text-secondary">{bridgeAvailable ? 'NATIVE LINK READY' : 'NATIVE LINK WAITING'}</p>
          </div>
        </header>


        <main className="flex-1 space-y-4">
          {page === 'home' && (
            <>
              <section className="panel-surface p-5">
                <div className="flex items-center justify-between gap-3">
                  <p className="eyebrow">MODULE STATUS</p>
                  <span className={`status-state ${runtimeHealthy ? 'status-state-healthy' : camera.connected ? 'status-state-partial' : 'status-state-offline'}`} role="status">
                    <span className="status-state-dot" aria-hidden="true" />
                    {statusWord}
                  </span>
                </div>
                <h2 className="mt-4 text-xl font-semibold tracking-tight">
                  {runtimeModeMismatch
                    ? 'Installed camera and runtime mode do not match'
                    : runtimeHealthy
                      ? isCamera17AdaptiveProfile
                        ? 'Camera 17 adaptive cubic ready'
                        : 'Camera 16 hook pipeline ready'
                      : camera.connected
                        ? 'Camera process connected · partial readiness'
                      : camera.heartbeatSupported
                        ? 'Waiting for Samsung Camera'
                        : 'Live status requires Android 14+'}
                </h2>
                <p className="mt-2 text-sm leading-6 text-secondary">
                  {runtimeModeMismatch
                    ? 'The installed APK version and the backend reported by the live camera process differ. The UI will not report this runtime as ready.'
                    : runtimeHealthy
                      ? isCamera17AdaptiveProfile
                        ? 'The Camera 17 cubic adapter and observer hooks are registered, and the remote configuration bridge is ready. Curve application remains opt-in and gated by the runtime sample-list or fallback-animator checks; hook registration alone does not prove a smooth preview.'
                        : 'The Camera 16 hook pipeline and remote configuration bridge are ready. Custom curve injection still runs only when its runtime eligibility checks pass.'
                      : camera.connected
                        ? 'The camera process is alive, but at least one readiness condition is not satisfied. Check skipped hooks, observer failures, and the reported runtime mode.'
                      : 'Open Samsung Camera after enabling Samsung Smooth Zoom in LSPosed. Heartbeat confirms process liveness and hook registration, not camera sensor or preview readiness.'}
                </p>
                <div className="mt-5 grid grid-cols-2 gap-3">
                  <StatusMetric
                    label={camera.connected ? 'HOOKS INSTALLED' : 'LAST HOOK COUNT'}
                    value={camera.hooksTotal > 0 ? `${camera.hooksInstalled}/${camera.hooksTotal}` : 'NO DATA'}
                  />
                  <StatusMetric
                    label={camera.connected ? 'SKIPPED' : 'LAST SKIPPED'}
                    value={camera.hooksTotal > 0 ? `${camera.hooksSkipped}` : 'NO DATA'}
                  />
                  <StatusMetric
                    label={camera.connected ? 'HOOK SETUP FAILURES' : 'LAST HOOK ERRORS'}
                    value={camera.hooksTotal > 0 ? `${camera.observerSetupFailures}` : 'NO DATA'}
                  />
                  <StatusMetric
                    label="CONFIG BRIDGE"
                    value={runtimeModeMismatch ? 'MODE MISMATCH' : camera.connected ? camera.configBridgeReady ? 'READY' : 'UNAVAILABLE' : 'NO LIVE DATA'}
                  />
                </div>
                <p className="mt-3 text-[10px] leading-4 text-secondary">
                  Expected profile: {cameraRuntimeProfile.replaceAll('_', ' ')} · Runtime heartbeat: {runtimeMode.replaceAll('_', ' ')}{runtimeModeConfirmed ? ' · MATCH' : runtimeModeMismatch ? ' · MISMATCH' : ' · NOT CONFIRMED'}
                </p>
                <p className="mt-4 text-[11px] text-secondary">
                  {formatAge(camera.lastHeartbeatAgeMs)} · Module {camera.moduleVersion || 'unknown'}
                </p>
              </section>

              <section className="panel-surface p-5">
                <div className="flex items-center justify-between gap-3">
                  <div>
                    <p className="eyebrow">CAMERA PACKAGE</p>
                    <h2 className="mt-1 text-lg font-semibold">{cameraFamily === 'CAMERA_16' ? 'Samsung Camera 16' : cameraFamily === 'CAMERA_17' ? 'Samsung Camera 17' : 'Samsung Camera'}</h2>
                  </div>
                  <span className={`status-dot ${nativeSnapshot?.cameraPackageInstalled ? 'status-dot-on' : ''}`} />
                </div>
                <div className="mt-4 flex items-center justify-between gap-3 border-t border-current/10 pt-3">
                  <div>
                    <p className="text-[10px] text-secondary">INSTALLED VERSION</p>
                    <p className="mt-1 font-mono text-sm">{cameraVersion}</p>
                  </div>
                  <span className="max-w-[52%] text-right text-[11px] leading-4 text-secondary">{cameraSupportLabel}</span>
                </div>
                <p className="mt-3 text-xs leading-5 text-secondary">
                  {isCamera16EngineProfile
                    ? 'Exact source profile: 16.0.00.74. This selects the existing Camera 16 installer and engine path; the original 79-target installer remains unchanged.'
                    : isCamera17AdaptiveProfile
                      ? 'Exact source profile: 17.0.00.43. This selects the universal cubic adapter plus the Camera 17 zoom/Maker/transition observers. The adapter is device-independent but pinned to this verified Camera 17 app contract; Camera 16 hooks remain separate.'
                      : 'No exact source profile matches this installed build. The hook router fails closed and installs no camera hooks.'}
                </p>
              </section>

              <section className="panel-surface p-5">
                <p className="eyebrow">ACTIVE PROFILE</p>
                <h2 className="mt-1 text-lg font-semibold">{config.profileName}</h2>
                <div className="mt-4 grid grid-cols-2 gap-3">
                  <StatusMetric label="ZOOM IN" value={`${isCamera17AdaptiveProfile ? config.camera17.zoomIn.durationMs : config.durationMs} ms`} />
                  <StatusMetric label="ZOOM OUT" value={`${isCamera17AdaptiveProfile ? config.camera17.zoomOut.durationMs : config.zoomOut.durationMs} ms`} />
                  <StatusMetric
                    label={canConfigureCustomEngine ? 'SAVED ENGINE SETTING' : 'RUNTIME CAPABILITY'}
                    value={canConfigureCustomEngine ? (engineEnabled ? 'ON' : 'OFF') : 'LOCKED'}
                  />
                  <StatusMetric label="INTERVAL" value={`${activeSampleInterval} ms`} />
                </div>
                <p className="mt-3 text-xs leading-5 text-secondary">
                  {canConfigureCustomEngine
                    ? isCamera17AdaptiveProfile ? 'Camera 17 has an independent opt-in and independent zoom-in/out curves. The sample path uses the configured duration/interval; the ValueAnimator fallback keeps Samsung’s native duration.' : 'The saved switch is a configuration preference, not proof of active injection. Runtime injection still requires the Camera 16 eligibility checks to pass.'
                    : isCamera17AdaptiveProfile
                      ? 'Camera 17 is recognized, but the live adaptive runtime is not confirmed. Its separate configuration is preserved and will not be reported as active.'
                      : 'Custom zoom tuning is locked until an exact supported camera build is detected. Saved configuration is preserved.'}
                </p>
              </section>

              <section className="panel-surface p-5">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="eyebrow">CAMERA CONTROL</p>
                    <h2 className="mt-1 text-lg font-semibold">Restart Samsung Camera</h2>
                  </div>
                  <span className="text-xs text-secondary">ROOT</span>
                </div>
                <p className="mt-2 text-sm leading-6 text-secondary">
                  Force-stop and relaunch <span className="font-mono text-[11px]">com.sec.android.app.camera</span>. Camera data and settings are not cleared. Any active capture may be interrupted.
                </p>
                <div className="mt-4">
                  <GlassButton material="tinted" className="w-full bg-amber-500 text-black" onClick={() => setRestartDialogOpen(true)} disabled={Boolean(nativeSnapshot?.restartBusy)}>
                    {nativeSnapshot?.restartBusy ? 'Restarting camera…' : 'Restart camera'}
                  </GlassButton>
                </div>
                {nativeSnapshot?.restartMessage && <p className="mt-3 break-words text-xs leading-5 text-secondary">{nativeSnapshot.restartMessage}</p>}
              </section>

              <section className="panel-surface p-5">
                <p className="eyebrow">CAMERA TRACE SUITE</p>
                <h2 className="mt-1 text-lg font-semibold">{isCamera17AdaptiveProfile ? 'Camera 17 cubic adapter + observers' : 'Camera instrumentation'}</h2>
                {isCamera17AdaptiveProfile ? (
                  <>
                    <p className="mt-3 text-sm leading-6 text-secondary">
                      Four Camera 17 hooks cover the verified H2 exact-key sample injection, the post-range-selection bridge, the exact ValueAnimator fallback, and read-only runner-consumption verification. The six zoom observers and sixteen transition/metadata observers remain separate and read-only.
                    </p>
                    <p className="mt-3 text-xs leading-5 text-secondary">
                      The adapter never selects a physical lens or edits Camera2 requests. It changes only the zoom sample schedule or the exact H2 fallback animator's interpolator after the original Samsung method runs. A connectMaker return is not proof of preview completion.
                    </p>
                  </>
                ) : isCamera16EngineProfile ? (
                  <>
                    <p className="mt-3 text-sm leading-6 text-secondary">
                      Camera 16 uses the established hook pipeline and instrumentation associated with the exact 16.0.00.74 source profile.
                    </p>
                    <p className="mt-3 text-xs leading-5 text-secondary">
                      The Camera 16 installer and engine sources are preserved. Registration and runtime eligibility remain separate states; hook count alone does not prove that a curve injection occurred.
                    </p>
                  </>
                ) : (
                  <p className="mt-3 text-sm leading-6 text-secondary">
                    No observer or engine profile is selected for this camera build. The router remains fail-closed until an exact source mapping exists.
                  </p>
                )}
              </section>

              <section className="panel-surface p-5">
                <p className="eyebrow">PROJECT</p>
                <h2 className="mt-1 text-lg font-semibold">Samsung Smooth Zoom</h2>
                <p className="mt-2 text-sm text-secondary">Development, releases and community links.</p>
                <div className="mt-4 flex flex-wrap gap-2">
                  <GlassButton size="sm" className="glass-btn-neutral" onClick={() => openExternal('https://t.me/difprjct')}>Telegram</GlassButton>
                  <GlassButton size="sm" className="glass-btn-neutral" onClick={() => openExternal('https://github.com/AhmdHaris')}>GitHub</GlassButton>
                </div>
              </section>
            </>
          )}

          {page === 'zoom' && (
            !canConfigureCustomEngine ? (
              <section className="panel-surface p-5">
                <div className="flex items-center justify-between gap-3">
                  <div>
                    <p className="eyebrow">ZOOM CAPABILITY</p>
                    <h2 className="mt-1 text-lg font-semibold">{runtimeModeMismatch ? 'Runtime mode mismatch' : isCamera17AdaptiveProfile ? 'Camera 17 adapter not ready' : 'Tuning locked'}</h2>
                  </div>
                  <GlassBadge className={isCamera17AdaptiveProfile ? 'glass-badge-accent' : 'glass-badge-neutral'}>
                    {runtimeModeMismatch ? 'MISMATCH' : isCamera17AdaptiveProfile ? 'NOT READY' : 'UNSUPPORTED'}
                  </GlassBadge>
                </div>
                <p className="mt-3 text-sm leading-6 text-secondary">
                  {runtimeModeMismatch
                    ? 'The installed APK and live camera-process runtime report different backend modes. Curve controls stay locked until the exact Camera 17 adaptive runtime is confirmed.'
                    : isCamera17AdaptiveProfile
                      ? 'The exact Camera 17.0.00.43 package is recognized, but its live adapter/configuration bridge is not ready. Settings remain separate from Camera 16 and are preserved.'
                      : 'The custom zoom editor is enabled only for exact supported Camera 16 or Camera 17 builds. Other, missing, or unverified builds fail closed.'}
                </p>
                <div className="glass-inset-box mt-4 rounded-2xl p-3">
                  <p className="text-xs font-semibold tracking-wide text-secondary">{isCamera17AdaptiveProfile ? 'SAVED CAMERA 17 CONFIGURATION' : 'SAVED CAMERA 16 CONFIGURATION'}</p>
                  <div className="mt-3 grid grid-cols-2 gap-3">
                    <StatusMetric label="ZOOM IN" value={`${isCamera17AdaptiveProfile ? config.camera17.zoomIn.durationMs : config.durationMs} ms`} />
                    <StatusMetric label="ZOOM OUT" value={`${isCamera17AdaptiveProfile ? config.camera17.zoomOut.durationMs : config.zoomOut.durationMs} ms`} />
                    <StatusMetric label="ENGINE SWITCH" value={(isCamera17AdaptiveProfile ? config.camera17.enabled : config.customEngineEnabled) ? 'SAVED ON' : 'SAVED OFF'} />
                    <StatusMetric label="SAMPLE INTERVAL" value={`${activeSampleInterval} ms`} />
                  </div>
                  <p className="mt-3 text-xs leading-5 text-secondary">
                    {isCamera17AdaptiveProfile ? 'These settings are independent from Camera 16. They remain stored until the live Camera 17 adapter and configuration bridge are confirmed.' : 'These values remain stored. Opening this page in Camera 17 does not turn the Camera 16 engine on or off and does not rewrite the saved curve.'}
                  </p>
                </div>
                {isCamera17AdaptiveProfile && (
                  <div className="mt-4 space-y-2">
                    <p className="eyebrow">VERIFIED CAMERA 17 PATH</p>
                    <p className="text-xs leading-5 text-secondary font-mono">ZoomView.H2 · w9.c.a · l8.w · da.a.g · p8.n1 · p8.e0</p>
                    <p className="text-xs leading-5 text-secondary">This mapping is specific to Camera 17.0.00.43 and must be re-verified against any other APK build.</p>
                  </div>
                )}
              </section>
            ) : (
            <>
              <section className="panel-surface p-5">
                <div className="flex items-center justify-between gap-3">
                  <div>
                    <p className="eyebrow">CUSTOM ZOOM ENGINE</p>
                    <div className="mt-1 flex flex-wrap items-center gap-2">
                      <h2 className="text-lg font-semibold">{isCamera17AdaptiveProfile ? 'Universal cubic zoom adapter' : 'Experimental schedule injection'}</h2>
                      <GlassBadge className="glass-badge-accent">EARLY ACCESS</GlassBadge>
                    </div>
                  </div>
                  <Switch
                    label=""
                    checked={engineEnabled}
                    onChange={(checked) => updateConfig(isCamera17AdaptiveProfile
                      ? { ...config, camera17: { ...config.camera17, enabled: checked } }
                      : { ...config, customEngineEnabled: checked })}
                    size="md"
                  />
                </div>
                <p className="mt-3 text-sm leading-6 text-secondary">
                  {isCamera17AdaptiveProfile
                    ? "OFF keeps Samsung’s native Camera 17 curve. ON applies the independent Camera 17 Bézier profile: it temporarily supplies the exact from_to sample list to H2's normal LinkedHashMap lookup, restores the map immediately after H2 hands the list to Samsung's runner, or maps the exact H2 fallback ValueAnimator through the same logarithmic zoom curve. Runtime runner events verify sample consumption. It never forces physical lens selection or edits Camera2 requests."
                    : "OFF keeps Samsung’s original Camera 16 curve. ON replaces only the ZoomCurveData list after transition context, C2.w signature, profile, and schedule validation. It does not force physical lens selection or directly edit Camera2 requests."}
                </p>
                <p className="mt-2 text-[11px] leading-5 text-secondary">If runtime or schedule validation fails, the original Samsung curve/interpolator remains unchanged. Camera 17 settings are stored separately from Camera 16.</p>
              </section>

              <section className="panel-surface p-5">
                <div className="flex items-center justify-between gap-3">
                  <div>
                    <p className="eyebrow">ZOOM PROFILE</p>
                    <h2 className="mt-1 text-lg font-semibold">{isCamera17AdaptiveProfile ? 'Camera 17 independent curves' : 'Independent curve controls'}</h2>
                  </div>
                  <span className="text-[10px] text-secondary">1.0× ↔ 3.0×</span>
                </div>
                {isCamera17AdaptiveProfile && <p className="mt-2 text-[11px] text-secondary">Zoom-in and zoom-out profiles are independent from Camera 16. Sensor switching remains Samsung’s native responsibility.</p>}
                <div className="mt-4">
                  <GlassTabs
                    aria-label="Zoom curve profile"
                    value={displayedProfile}
                    onValueChange={(value) => setActiveProfile(value as ProfileKey)}
                    options={activeProfileOptions}
                    size="sm"
                  />
                </div>
                <div className="mt-5 flex items-end justify-between gap-3">
                  <div>
                    <p className="text-xs text-secondary">{displayedProfile === 'zoomIn' ? 'ZOOM IN · DYNAMIC RANGE' : displayedProfile === 'zoomOut' ? 'ZOOM OUT · DYNAMIC RANGE' : 'PHYSICAL LENS SWITCH · CONFIG ONLY'}</p>
                    <p className="mt-1 text-3xl font-semibold tabular-nums">{activeProfileConfig.durationMs}<span className="ml-1 text-sm font-normal text-secondary">ms</span></p>
                  </div>
                  <span className="glass-pill-meta rounded-full px-3 py-1.5 text-[11px]">{formatCurve(activeProfileConfig.curve)}</span>
                </div>
                <div className="mt-4">
                  <RangeSlider
                    label="Transition duration"
                    value={activeProfileConfig.durationMs}
                    onChange={(value) => updateActiveProfile({ durationMs: Math.round(value) })}
                    min={100}
                    max={maxDuration}
                    step={10}
                    showValue
                    size="md"
                  />
                </div>
                {isCamera17AdaptiveProfile && <p className="mt-2 text-[11px] leading-5 text-secondary">Camera 17 sample-list transitions use this duration. The ValueAnimator fallback retains Samsung’s native resource duration.</p>}
                <div className="mt-6">
                  <BezierEditor
                    points={activeProfileConfig.bezier}
                    preview={curvePreview}
                    onChange={changeBezierPoint}
                  />
                </div>
                <div className="mt-4">
                  <p className="mb-2 text-xs font-medium text-secondary">CURVE PRESET</p>
                  <div className="flex flex-wrap gap-2">
                    {CURVE_OPTIONS.map((option) => (
                      <GlassButton
                        key={option.value}
                        size="sm"
                        material={activeProfileConfig.curve === option.value ? 'tinted' : 'clear'}
                        className={activeProfileConfig.curve === option.value ? 'glass-btn-neutral glass-btn-active' : 'glass-btn-neutral'}
                        onClick={() => chooseCurve(option.value as ZoomCurve)}
                      >
                        {option.label}
                      </GlassButton>
                    ))}
                  </div>
                </div>
                <div className="mt-4 flex flex-wrap items-center justify-between gap-3 border-t border-current/10 pt-4">
                  <p className="text-xs text-secondary">{schedule.count} samples · {schedule.duration} ms scheduled</p>
                  <GlassButton size="sm" material="tinted" className="glass-btn-accent" onClick={testCurve}>
                    Test curve
                  </GlassButton>
                </div>
              </section>

              <section className="panel-surface p-5">
                <div className="flex items-center justify-between gap-3">
                  <div>
                    <p className="eyebrow">SAMPLE INTERVAL</p>
                    <h2 className="mt-1 text-lg font-semibold">Callback scheduling</h2>
                  </div>
                  <span className="text-xl font-semibold tabular-nums">{activeSampleInterval}<span className="ml-1 text-xs font-normal text-secondary">ms</span></span>
                </div>
                <div className="mt-4">
                  <RangeSlider
                    label="Nominal interval"
                    value={activeSampleInterval}
                    onChange={(value) => updateConfig(isCamera17AdaptiveProfile
                      ? { ...config, camera17: { ...config.camera17, sampleIntervalMs: clamp(Math.round(value), 4, 100) } }
                      : { ...config, sampleIntervalMs: clamp(Math.round(value), 4, 100) })}
                    min={4}
                    max={100}
                    step={1}
                    showValue
                    size="md"
                  />
                </div>
                <p className="mt-3 text-xs leading-5 text-secondary">
                  {isCamera17AdaptiveProfile
                    ? 'This interval is used by the Camera 17 l8.w sample-list path only. If Camera 17 falls back to ValueAnimator, Samsung’s native duration and frame scheduling remain in control.'
                    : 'This is a Handler delay request, not a guaranteed display-frame interval. Scheduler overhead can make the actual transition longer than the configured duration.'}
                </p>
              </section>

              <section className="panel-surface p-5">
                <p className="eyebrow">RESET CONFIGURATION</p>
                <h2 className="mt-1 text-lg font-semibold">Restore shipped tuning</h2>
                <p className="mt-2 text-sm leading-6 text-secondary">Reset Camera 16 and Camera 17 zoom-in/out curves, lens-switch settings, sample intervals, and both independent engine switches. Theme preference and saved profiles remain unchanged.</p>
                <div className="mt-4">
                  <GlassButton className="w-full glass-btn-neutral" onClick={() => setResetDialogOpen(true)}>Reset tuning to default</GlassButton>
                </div>
              </section>
            </>
            )
          )}

          {page === 'appearance' && (
            <>
              <section className="panel-surface p-5">
                <p className="eyebrow">LIQUID GLASS UI</p>
                <h2 className="mt-1 text-lg font-semibold">Single design system</h2>
                <p className="mt-2 text-sm leading-6 text-secondary">
                  The application uses the official Liquid Glass component system as its only interface layer. Android remains the native host for configuration, camera status, and privileged actions.
                </p>
                <div className="glass-inset-box mt-4 rounded-2xl p-3">
                  <div className="flex items-center justify-between gap-3">
                    <span className="text-sm">WebGL2 capability</span>
                    <span className={`status-text ${webgl2Supported === null ? 'status-text-pending' : webgl2Supported ? 'status-text-healthy' : 'status-text-fallback'}`} role="status">
                      {webgl2Supported === null ? 'CHECKING' : webgl2Supported ? 'SUPPORTED' : 'CSS FALLBACK'}
                    </span>
                  </div>
                  <p className="mt-2 text-xs leading-5 text-secondary">This reports browser WebGL2 support, not proof that every glass canvas has initialized. The official components fall back to their CSS appearance when WebGL2 is unavailable or reduced motion is requested.</p>
                </div>
              </section>

              <section className="panel-surface p-5">
                <p className="eyebrow">COLOR MODE</p>
                <h2 className="mt-1 text-lg font-semibold">Appearance preference</h2>
                <p className="mt-2 text-sm text-secondary">Choose how the Liquid Glass page reads the system theme.</p>
                <div className="mt-4">
                  <GlassTabs
                    aria-label="Color mode"
                    value={config.themeMode}
                    onValueChange={(value) => updateConfig({ ...config, themeMode: value as ThemeMode })}
                    options={THEME_OPTIONS}
                    size="md"
                  />
                </div>
              </section>
            </>
          )}

          {page === 'data' && (
            <>
              <section className="panel-surface p-5">
                <p className="eyebrow">CONFIGURATION PROFILES</p>
                <h2 className="mt-1 text-lg font-semibold">Save and switch profiles</h2>
                <label className="mt-4 block text-xs text-secondary" htmlFor="profile-name">Profile name</label>
                <div className="mt-2">
                  <GlassInput
                    id="profile-name"
                    className="w-full"
                    value={profileName}
                    maxLength={40}
                    onValueChange={setProfileName}
                    placeholder="Profile name"
                    aria-label="Profile name"
                    size="md"
                  />
                </div>
                <div className="mt-3">
                  <GlassButton material="tinted" className="w-full glass-btn-accent" onClick={saveProfile} disabled={!profileName.trim()}>
                    Save current profile
                  </GlassButton>
                </div>
                <div className="mt-4 space-y-2">
                  {(nativeSnapshot?.profiles ?? []).length === 0 && <p className="text-xs text-secondary">No named profiles saved yet.</p>}
                  {(nativeSnapshot?.profiles ?? []).map((name) => (
                    <GlassButton key={name} size="md" className={`w-full justify-between rounded-2xl glass-btn-neutral ${name === config.profileName ? 'glass-btn-active' : ''}`} onClick={() => loadProfile(name)}>
                      <span>{name}</span>
                      <span className="text-xs opacity-70">{name === config.profileName ? 'ACTIVE' : 'LOAD'}</span>
                    </GlassButton>
                  ))}
                </div>
              </section>

              <section className="panel-surface p-5">
                <p className="eyebrow">PORTABLE CONFIGURATION</p>
                <h2 className="mt-1 text-lg font-semibold">JSON backup</h2>
                <p className="mt-2 text-sm leading-6 text-secondary">Export a portable configuration or import an existing Samsung Smooth Zoom JSON profile.</p>
                <div className="mt-4 grid grid-cols-2 gap-2">
                  <GlassButton size="sm" className="glass-btn-neutral" onClick={() => window.SmoothZoomNative?.exportConfig(JSON.stringify(config))}>Export config</GlassButton>
                  <GlassButton size="sm" className="glass-btn-neutral" onClick={() => importConfig()}>Import config</GlassButton>
                </div>
                <div className="mt-2">
                  <GlassButton size="sm" className="glass-btn-neutral" onClick={() => window.SmoothZoomNative?.exportLogs()}>Export app event log</GlassButton>
                </div>
              </section>

              <section className="panel-surface p-5">
                <div className="flex items-center justify-between gap-3">
                  <div>
                    <p className="eyebrow">APP EVENT LOG</p>
                    <h2 className="mt-1 text-lg font-semibold">{nativeSnapshot?.logs.length ?? 0} local events</h2>
                  </div>
                  <span className="text-[10px] text-secondary">MOST RECENT 500</span>
                </div>
                <div className="mt-4 flex flex-wrap gap-2">
                  <GlassButton size="sm" className="glass-btn-neutral" onClick={() => window.SmoothZoomNative?.refreshLogs()}>Refresh</GlassButton>
                  <GlassButton size="sm" className="glass-btn-neutral" onClick={() => window.SmoothZoomNative?.clearLogs()}>Clear log</GlassButton>
                </div>
                <div className="mt-4 space-y-2">
                  {(nativeSnapshot?.logs ?? []).length === 0 && <p className="text-xs text-secondary">No app events yet.</p>}
                  {(nativeSnapshot?.logs ?? []).slice().reverse().map((line, index) => (
                    <p key={`${index}-${line}`} className="log-line">{line}</p>
                  ))}
                </div>
                <p className="mt-4 text-xs leading-5 text-secondary">Camera-process hook traces are written asynchronously to Android Logcat / LSPosed framework log. This screen shows app-process events; importing camera-process traces is a separate cross-process integration task.</p>
              </section>
            </>
          )}
        </main>

        <footer className="glass-divider-top mt-6 pt-3 text-center text-[10px] text-secondary">
          Samsung Smooth Zoom · Liquid Glass UI · native configuration bridge
        </footer>
      </div>

      <ProgressiveBlurEdges />

      <LiquidBottomTabs
        activePage={page}
        theme={effectiveTheme}
        accentColor="#38bdf8"
        webgl2Supported={webgl2Supported}
        onSelect={selectPage}
      />

      {restartDialogOpen && (
        <Modal title="Restart Samsung Camera?" onClose={() => setRestartDialogOpen(false)}>
          <p className="text-sm leading-6 text-secondary">The camera package will be force-stopped and launched again. Any active photo or video capture may be interrupted. Root access is required.</p>
          <div className="mt-5">
            <GlassSlideToConfirm
              size="md"
              onConfirm={restartCamera}
              pendingLabel="Restarting"
              successLabel="Restart requested"
              errorLabel="Restart failed · slide again"
              resetAfter={2200}
            >
              Slide to restart camera
            </GlassSlideToConfirm>
          </div>
          <div className="mt-4 flex justify-end">
            <GlassButton size="sm" className="glass-btn-neutral" onClick={() => setRestartDialogOpen(false)}>Close</GlassButton>
          </div>
        </Modal>
      )}

      {resetDialogOpen && (
        <Modal title="Reset zoom settings?" onClose={() => setResetDialogOpen(false)}>
          <p className="text-sm leading-6 text-secondary">Camera 16 and Camera 17 zoom-in/out curves, lens-switch settings, sample intervals, and both independent engine switches will return to shipped defaults. Appearance preference is kept. Saved named profiles are not deleted.</p>
          <div className="mt-5 flex justify-end gap-2">
            <GlassButton size="sm" className="glass-btn-neutral" onClick={() => setResetDialogOpen(false)}>Cancel</GlassButton>
            <GlassButton size="sm" material="tinted" className="glass-btn-accent" onClick={resetTuning}>Reset tuning</GlassButton>
          </div>
        </Modal>
      )}
    </div>
  )
}

const pendingActions: Record<string, { resolve: () => void; reject: (message: string) => void }> = {}

function StatusMetric({ label, value }: { label: string; value: string }) {
  return (
    <div className="metric-box">
      <p className="text-[9px] font-semibold tracking-[0.13em] text-secondary">{label}</p>
      <p className="mt-1 text-sm font-semibold tabular-nums">{value}</p>
    </div>
  )
}

function Modal({ title, children, onClose }: { title: string; children: ReactNode; onClose: () => void }) {
  return (
    <div className="modal-scrim" role="presentation" onPointerDown={(event) => { if (event.currentTarget === event.target) onClose() }}>
      <section className="modal-panel" role="dialog" aria-modal="true" aria-label={title}>
        <div className="flex items-start justify-between gap-3">
          <h2 className="text-lg font-semibold">{title}</h2>
          <GlassButton size="sm" className="w-8 !px-0 glass-btn-neutral" aria-label="Close dialog" onClick={onClose}>×</GlassButton>
        </div>
        <div className="mt-4">{children}</div>
      </section>
    </div>
  )
}

function BezierEditor({
  points,
  preview,
  onChange,
}: {
  points: BezierPoints
  preview: CurvePreviewPoint | null
  onChange: (point: 'p1' | 'p2', x: number, y: number) => void
}) {
  const activeHandle = useRef<'p1' | 'p2' | null>(null)
  const width = 320
  const height = 190
  const padX = 24
  const padY = 20
  const graphW = width - padX * 2
  const graphH = height - padY * 2
  const point = (x: number, y: number) => ({ x: padX + x * graphW, y: padY + (1 - y) * graphH })
  const p1 = point(points.x1, points.y1)
  const p2 = point(points.x2, points.y2)
  const start = point(0, 0)
  const end = point(1, 1)
  const marker = preview === null ? null : point(preview.time, preview.progress)
  const path = `M ${start.x} ${start.y} C ${p1.x} ${p1.y}, ${p2.x} ${p2.y}, ${end.x} ${end.y}`

  const updateFromPointer = (event: PointerEvent<SVGSVGElement>) => {
    if (!activeHandle.current) return
    const rect = event.currentTarget.getBoundingClientRect()
    const localX = ((event.clientX - rect.left) / rect.width) * width
    const localY = ((event.clientY - rect.top) / rect.height) * height
    const x = clamp((localX - padX) / graphW, 0, 1)
    const y = clamp(1 - (localY - padY) / graphH, 0, 1)
    onChange(activeHandle.current, x, y)
  }

  return (
    <div>
      <div className="flex items-center justify-between gap-2">
        <p className="eyebrow">CUBIC BÉZIER EDITOR</p>
        <span className="text-[10px] text-secondary">X = TIME · Y = PROGRESS</span>
      </div>
      <svg
        viewBox={`0 0 ${width} ${height}`}
        className="bezier-graph mt-3 w-full"
        role="img"
        aria-label="Cubic Bézier curve editor. Drag either control point."
        onPointerMove={updateFromPointer}
        onPointerUp={() => { activeHandle.current = null }}
        onPointerCancel={() => { activeHandle.current = null }}
        onLostPointerCapture={() => { activeHandle.current = null }}
      >
        <rect x={padX} y={padY} width={graphW} height={graphH} rx="15" className="graph-surface" />
        {Array.from({ length: 5 }, (_, index) => {
          const x = padX + (graphW * index) / 4
          const y = padY + (graphH * index) / 4
          return <g key={index}><line x1={x} y1={padY} x2={x} y2={height - padY} className="graph-grid" /><line x1={padX} y1={y} x2={width - padX} y2={y} className="graph-grid" /></g>
        })}
        <line x1={start.x} y1={start.y} x2={end.x} y2={end.y} className="graph-diagonal" />
        <line x1={start.x} y1={start.y} x2={p1.x} y2={p1.y} className="graph-handle-line" />
        <line x1={end.x} y1={end.y} x2={p2.x} y2={p2.y} className="graph-handle-line" />
        <path d={path} className="graph-curve" />
        <circle cx={p1.x} cy={p1.y} r="14" className="graph-handle-hit" onPointerDown={(event) => { activeHandle.current = 'p1'; event.currentTarget.ownerSVGElement?.setPointerCapture(event.pointerId); event.preventDefault() }} />
        <circle cx={p2.x} cy={p2.y} r="14" className="graph-handle-hit" onPointerDown={(event) => { activeHandle.current = 'p2'; event.currentTarget.ownerSVGElement?.setPointerCapture(event.pointerId); event.preventDefault() }} />
        <circle cx={p1.x} cy={p1.y} r="8" className="graph-handle" pointerEvents="none" />
        <circle cx={p2.x} cy={p2.y} r="8" className="graph-handle" pointerEvents="none" />
        {marker && <circle cx={marker.x} cy={marker.y} r="6" className="graph-marker" pointerEvents="none" />}
      </svg>
      <div className="mt-2 flex justify-between gap-2 font-mono text-[10px] text-secondary">
        <span>P1 ({points.x1.toFixed(2)}, {points.y1.toFixed(2)})</span>
        <span>P2 ({points.x2.toFixed(2)}, {points.y2.toFixed(2)})</span>
      </div>
      <p className="mt-2 text-[11px] leading-5 text-secondary">Drag either control handle to shape the curve. The x-axis represents elapsed time; the y-axis represents zoom progress.</p>
    </div>
  )
}

export default App

window.__smoothZoomResolveAction = (requestId, success, message) => {
  const action = pendingActions[requestId]
  if (!action) return
  delete pendingActions[requestId]
  if (success) action.resolve()
  else action.reject(message)
}
