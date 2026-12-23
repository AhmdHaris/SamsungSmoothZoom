import { useEffect, useRef, useState } from 'react'
import {
  createLiquidTabs,
  type LiquidTabs,
} from 'liquid-glass-surfaces/glass'

type Page = 'home' | 'zoom' | 'appearance' | 'data'
type GlassTheme = 'light' | 'dark'

type Props = {
  activePage: Page
  theme: GlassTheme
  accentColor: string
  webgl2Supported: boolean | null
  onSelect: (page: Page) => void
}

const TAB_IDS: Page[] = ['home', 'zoom', 'appearance', 'data']
const TAB_LABELS = ['Home', 'Zoom', 'Appearance', 'Data & Logs']

// Filled 24px paths. CNDY's drawIcon callback supplies the color and origin.
const ICON_PATHS = [
  // Home
  'M11.47 3.841a.75.75 0 0 1 1.06 0l8.69 8.69a.75.75 0 1 0 1.06-1.061l-8.689-8.69a2.25 2.25 0 0 0-3.182 0l-8.69 8.69a.75.75 0 1 0 1.061 1.06l8.69-8.689Z M12 5.432l8.159 8.159c.03.03.06.058.091.086v6.198c0 1.035-.84 1.875-1.875 1.875H15a.75.75 0 0 1-.75-.75v-4.5a.75.75 0 0 0-.75-.75h-3a.75.75 0 0 0-.75.75V21a.75.75 0 0 1-.75.75H5.625a1.875 1.875 0 0 1-1.875-1.875v-6.198a2.29 2.29 0 0 0 .091-.086L12 5.432Z',
  // Zoom / camera lens
  'M12 5.25a6.75 6.75 0 1 0 0 13.5 6.75 6.75 0 0 0 0-13.5Zm0 2.25a4.5 4.5 0 1 1 0 9 4.5 4.5 0 0 1 0-9Zm0 1.5a3 3 0 1 0 0 6 3 3 0 0 0 0-6Zm8.25 3a.75.75 0 0 1 .75.75v1.5a.75.75 0 0 1-1.5 0v-1.5a.75.75 0 0 1 .75-.75Z',
  // Appearance / sun
  'M12 2.25a.75.75 0 0 1 .75.75v1.5a.75.75 0 0 1-1.5 0V3a.75.75 0 0 1 .75-.75Zm0 5.25a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9Zm0 10.5a.75.75 0 0 1 .75.75v1.5a.75.75 0 0 1-1.5 0v-1.5a.75.75 0 0 1 .75-.75ZM4.5 11.25a.75.75 0 0 1 0 1.5H3a.75.75 0 0 1 0-1.5h1.5Zm16.5 0a.75.75 0 0 1 0 1.5h-1.5a.75.75 0 0 1 0-1.5H21ZM5.47 4.72a.75.75 0 0 1 1.06 0l1.06 1.06a.75.75 0 1 1-1.06 1.06L5.47 5.78a.75.75 0 0 1 0-1.06Zm12 12a.75.75 0 0 1 1.06 0l1.06 1.06a.75.75 0 0 1-1.06 1.06l-1.06-1.06a.75.75 0 0 1 0-1.06Zm1.06-12a.75.75 0 0 1 0 1.06l-1.06 1.06a.75.75 0 1 1-1.06-1.06l1.06-1.06a.75.75 0 0 1 1.06 0Zm-12 12a.75.75 0 0 1 0 1.06l-1.06 1.06a.75.75 0 1 1-1.06-1.06l1.06-1.06a.75.75 0 0 1 1.06 0Z',
  // Data & logs
  'M4.5 3.75A1.5 1.5 0 0 0 3 5.25v1.5a1.5 1.5 0 0 0 1.5 1.5h15A1.5 1.5 0 0 0 21 6.75v-1.5a1.5 1.5 0 0 0-1.5-1.5h-15Zm0 6.75A1.5 1.5 0 0 0 3 12v1.5A1.5 1.5 0 0 0 4.5 15h15a1.5 1.5 0 0 0 1.5-1.5V12a1.5 1.5 0 0 0-1.5-1.5h-15Zm0 6.75A1.5 1.5 0 0 0 3 18.75v.0A1.5 1.5 0 0 0 4.5 20.25h15a1.5 1.5 0 0 0 1.5-1.5v-.0a1.5 1.5 0 0 0-1.5-1.5h-15Z',
]

function hexToRgba(hex: string, alpha: number): string {
  const normalized = hex.replace('#', '').trim()
  if (!/^[0-9a-fA-F]{6}$/.test(normalized)) return `rgba(56,189,248,${alpha})`
  const value = Number.parseInt(normalized, 16)
  const r = (value >> 16) & 255
  const g = (value >> 8) & 255
  const b = value & 255
  return `rgba(${r},${g},${b},${alpha})`
}

/**
 * Bottom tabs use the upstream CNDY WebGL2 renderer. The supplied backdrop is
 * intentionally a raster of the app's theme background, not a DOM screenshot:
 * readable React cards/text remain ordinary DOM and are not captured.
 */
export default function LiquidBottomTabs({
  activePage,
  theme,
  accentColor,
  webgl2Supported,
  onSelect,
}: Props) {
  const sceneRef = useRef<HTMLDivElement>(null)
  const hostRef = useRef<HTMLDivElement>(null)
  const tabsRef = useRef<LiquidTabs | null>(null)
  const latestRef = useRef({ theme, accentColor, onSelect, activePage })
  const [glassReady, setGlassReady] = useState(false)
  const [glassFailed, setGlassFailed] = useState(false)
  const selectedIndexRef = useRef(Math.max(0, TAB_IDS.indexOf(activePage)))

  latestRef.current = { theme, accentColor, onSelect, activePage }

  useEffect(() => {
    if (webgl2Supported !== true) return
    const scene = sceneRef.current
    const host = hostRef.current
    if (!scene || !host) return

    const canvas = document.createElement('canvas')
    const context = canvas.getContext('2d', { alpha: false })
    if (!context) {
      setGlassFailed(true)
      return
    }

    let tabs: LiquidTabs | null = null
    let resizeObserver: ResizeObserver | null = null
    const handleViewportChange = () => tabs?.refresh()

    const renderBackdrop = (requestedWidth: number, requestedHeight: number): CanvasImageSource => {
      const width = Math.max(1, Math.ceil(requestedWidth))
      const height = Math.max(1, Math.ceil(requestedHeight))
      if (canvas.width !== width || canvas.height !== height) {
        canvas.width = width
        canvas.height = height
      }

      const { theme: currentTheme, accentColor: currentAccent } = latestRef.current
      const dark = currentTheme === 'dark'
      const appShell = scene.closest<HTMLElement>('.app-shell')
      const sceneRect = scene.getBoundingClientRect()
      const shellRect = appShell?.getBoundingClientRect()
      const shellWidth = Math.max(1, appShell?.clientWidth ?? window.innerWidth)
      const shellHeight = Math.max(1, appShell?.scrollHeight ?? window.innerHeight)
      const scaleX = width / Math.max(1, sceneRect.width)
      const scaleY = height / Math.max(1, sceneRect.height)
      const sceneLeft = sceneRect.left - (shellRect?.left ?? 0)
      const sceneTop = sceneRect.top - (shellRect?.top ?? 0)
      const localX = (shellX: number) => (shellX - sceneLeft) * scaleX
      const localY = (shellY: number) => (shellY - sceneTop) * scaleY

      context.setTransform(1, 0, 0, 1, 0, 0)
      context.clearRect(0, 0, width, height)
      context.fillStyle = dark ? '#0c1018' : '#f2f6fb'
      context.fillRect(0, 0, width, height)

      // Recreate the .app-shell background at the dock's current document offset.
      // This keeps the sampled strip aligned while the page is scrolled, not just
      // color-matched to a fixed wallpaper at the top of the document.
      const base = context.createLinearGradient(0, localY(0), 0, localY(shellHeight))
      if (dark) {
        base.addColorStop(0, '#0c1018')
        base.addColorStop(0.54, '#101725')
        base.addColorStop(1, '#0b1018')
      } else {
        base.addColorStop(0, '#f2f6fb')
        base.addColorStop(0.55, '#eaf0f7')
        base.addColorStop(1, '#f4f7fb')
      }
      context.fillStyle = base
      context.fillRect(0, 0, width, height)

      const glow = (
        x: number,
        y: number,
        radiusCss: number,
        inner: string,
        middle: string,
      ) => {
        const cx = localX(x)
        const cy = localY(y)
        const radius = Math.max(1, radiusCss * Math.max(scaleX, scaleY))
        const gradient = context.createRadialGradient(cx, cy, 0, cx, cy, radius)
        gradient.addColorStop(0, inner)
        gradient.addColorStop(0.58, middle)
        gradient.addColorStop(1, 'rgba(0,0,0,0)')
        context.fillStyle = gradient
        context.fillRect(0, 0, width, height)
      }

      // Background radial layers mirror the CSS .app-shell gradients.
      glow(
        shellWidth * 0.04,
        0,
        544,
        dark ? 'rgba(25,88,157,.24)' : 'rgba(54,145,225,.16)',
        dark ? 'rgba(25,88,157,.09)' : 'rgba(54,145,225,.055)',
      )
      glow(
        shellWidth * 0.96,
        shellHeight * 0.27,
        480,
        dark ? 'rgba(110,61,157,.18)' : 'rgba(160,110,210,.12)',
        dark ? 'rgba(110,61,157,.06)' : 'rgba(160,110,210,.04)',
      )

      // Ambient circles are mapped to their .app-shell document positions.
      glow(0, 224, 265, dark ? 'rgba(25,130,220,.11)' : 'rgba(25,130,220,.07)', 'rgba(25,130,220,0)')
      glow(shellWidth - 16, 752, 270, dark ? 'rgba(140,75,210,.08)' : 'rgba(140,75,210,.05)', 'rgba(140,75,210,0)')
      glow(shellWidth * 0.24 + 96, shellHeight - 128, 245, dark ? 'rgba(0,160,180,.12)' : 'rgba(0,160,180,.07)', 'rgba(0,160,180,0)')

      // The selected tab tint uses the same accent token as the UI controls.
      glow(
        shellWidth * 0.5,
        sceneTop + sceneRect.height * 0.5,
        210,
        hexToRgba(currentAccent, dark ? 0.075 : 0.05),
        'rgba(0,0,0,0)',
      )
      return canvas
    }

    try {
      const initialIndex = Math.max(0, TAB_IDS.indexOf(latestRef.current.activePage))
      selectedIndexRef.current = initialIndex
      const initialWidth = Math.max(56, Math.min(82, Math.floor((scene.clientWidth - 16) / TAB_IDS.length)))
      tabs = createLiquidTabs({
        host,
        labels: TAB_LABELS,
        selected: initialIndex,
        height: 56,
        tabWidth: Math.max(56, initialWidth),
        resolution: 1.5,
        frost: 0.68,
        accentColor: latestRef.current.accentColor,
        theme: latestRef.current.theme,
        label: 'Samsung Smooth Zoom navigation',
        backdrop: {
          element: scene,
          render: renderBackdrop,
        },
        drawIcon(drawContext, index, size) {
          const pathData = ICON_PATHS[index]
          if (!pathData) return
          drawContext.save()
          drawContext.scale(size / 24, size / 24)
          drawContext.fill(new Path2D(pathData), 'evenodd')
          drawContext.restore()
        },
        onSelect(index) {
          const selected = TAB_IDS[index]
          if (selected) {
            selectedIndexRef.current = index
            latestRef.current.onSelect(selected)
          }
        },
      })

      tabsRef.current = tabs
      setGlassReady(true)
      setGlassFailed(false)

      resizeObserver = new ResizeObserver(() => tabs?.refresh())
      resizeObserver.observe(scene)
      window.addEventListener('resize', handleViewportChange, { passive: true })
      window.addEventListener('scroll', handleViewportChange, { passive: true, capture: true })

    } catch (error) {
      console.error('CNDY Liquid Glass tabs initialization failed; using accessible fallback.', error)
      host.replaceChildren()
      setGlassFailed(true)
      setGlassReady(false)
    }

    return () => {
      resizeObserver?.disconnect()
      window.removeEventListener('resize', handleViewportChange)
      window.removeEventListener('scroll', handleViewportChange, true)
      tabs?.destroy()
      host.replaceChildren()
      if (tabsRef.current === tabs) tabsRef.current = null
    }
  }, [webgl2Supported, accentColor])

  useEffect(() => {
    const tabs = tabsRef.current
    if (!tabs) return
    tabs.setTheme(theme)
    tabs.refresh()
  }, [theme, accentColor])

  useEffect(() => {
    const index = TAB_IDS.indexOf(activePage)
    if (index >= 0 && index !== selectedIndexRef.current) {
      selectedIndexRef.current = index
      tabsRef.current?.select(index, { animate: false })
    }
  }, [activePage])

  const showFallback = webgl2Supported !== true || glassFailed || !glassReady

  return (
    <div className="bottom-tabs-dock" ref={sceneRef}>
      <div
        className="bottom-tabs-mount"
        ref={hostRef}
        aria-hidden={showFallback ? 'true' : undefined}
        style={{ visibility: showFallback ? 'hidden' : 'visible' }}
      />
      {showFallback && (
        <nav className="bottom-tabs-fallback" aria-label="Main navigation">
          {TAB_IDS.map((page, index) => (
            <button
              key={page}
              type="button"
              aria-current={activePage === page ? 'page' : undefined}
              className={activePage === page ? 'bottom-tabs-fallback-item is-active' : 'bottom-tabs-fallback-item'}
              onClick={() => onSelect(page)}
            >
              <span className="bottom-tabs-fallback-icon" aria-hidden="true">{['⌂', '◎', '◐', '≡'][index]}</span>
              <span>{TAB_LABELS[index]}</span>
            </button>
          ))}
        </nav>
      )}
    </div>
  )
}
