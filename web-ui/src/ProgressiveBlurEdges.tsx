import { useEffect, useState, type CSSProperties } from 'react'

type EdgeState = {
  topVisible: boolean
  bottomVisible: boolean
}

const LAYERS = [
  { id: '1', radius: '4px' },
  { id: '2', radius: '8px' },
  { id: '3', radius: '14px' },
  { id: '4', radius: '22px' },
  { id: '5', radius: '32px' },
]

function readEdgeState(): EdgeState {
  const root = document.documentElement
  const body = document.body
  const scrollTop = Math.max(window.scrollY, root.scrollTop, body.scrollTop)
  const viewportHeight = window.visualViewport?.height ?? window.innerHeight
  const scrollHeight = Math.max(root.scrollHeight, body.scrollHeight)
  const maxScroll = Math.max(0, scrollHeight - viewportHeight)

  return {
    topVisible: scrollTop > 2,
    bottomVisible: maxScroll > 8 && maxScroll - scrollTop > 8,
  }
}

/**
 * CSS-only progressive edge blur. It samples the actual WebView backdrop via
 * backdrop-filter; no bitmap capture, native overlay, or Liquid Glass shader
 * modifications are involved.
 */
export default function ProgressiveBlurEdges() {
  const [edges, setEdges] = useState<EdgeState>({ topVisible: false, bottomVisible: false })

  useEffect(() => {
    let frame = 0
    let disposed = false

    const update = () => {
      if (disposed) return
      const next = readEdgeState()
      setEdges((current) => (
        current.topVisible === next.topVisible && current.bottomVisible === next.bottomVisible
          ? current
          : next
      ))
    }

    const scheduleUpdate = () => {
      if (frame !== 0) return
      frame = window.requestAnimationFrame(() => {
        frame = 0
        update()
      })
    }

    update()
    window.addEventListener('scroll', scheduleUpdate, { passive: true })
    window.addEventListener('resize', scheduleUpdate, { passive: true })
    window.visualViewport?.addEventListener('resize', scheduleUpdate, { passive: true })

    const resizeObserver = typeof ResizeObserver !== 'undefined'
      ? new ResizeObserver(scheduleUpdate)
      : null
    resizeObserver?.observe(document.documentElement)
    if (document.body) resizeObserver?.observe(document.body)

    return () => {
      disposed = true
      if (frame !== 0) window.cancelAnimationFrame(frame)
      window.removeEventListener('scroll', scheduleUpdate)
      window.removeEventListener('resize', scheduleUpdate)
      window.visualViewport?.removeEventListener('resize', scheduleUpdate)
      resizeObserver?.disconnect()
    }
  }, [])

  return (
    <div className="progressive-blur-root" aria-hidden="true">
      <div className={`progressive-blur-edge progressive-blur-top${edges.topVisible ? ' is-visible' : ''}`}>
        {LAYERS.map((layer) => (
          <div
            key={`top-${layer.id}`}
            className={`progressive-blur-layer progressive-blur-layer-${layer.id}`}
            style={{ '--progressive-blur-radius': layer.radius } as CSSProperties}
          />
        ))}
        <div className="progressive-blur-tint" />
      </div>
      <div className={`progressive-blur-edge progressive-blur-bottom${edges.bottomVisible ? ' is-visible' : ''}`}>
        {LAYERS.map((layer) => (
          <div
            key={`bottom-${layer.id}`}
            className={`progressive-blur-layer progressive-blur-layer-${layer.id}`}
            style={{ '--progressive-blur-radius': layer.radius } as CSSProperties}
          />
        ))}
        <div className="progressive-blur-tint" />
      </div>
    </div>
  )
}
