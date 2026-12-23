import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'

const source = readFileSync(new URL('../web-ui/public/theme-init.js', import.meta.url), 'utf8')

function runCase({ bridgeSnapshot, bridgeError, storedMode, storageError = false, systemDark = false }) {
  const classes = new Set()
  const root = {
    style: {},
    dataset: {},
    classList: {
      toggle(name, enabled) {
        if (enabled) classes.add(name)
        else classes.delete(name)
      },
    },
  }
  const window = {
    SmoothZoomNative: bridgeSnapshot || bridgeError ? {
      getSnapshot() {
        if (bridgeError) throw new Error('bridge unavailable')
        return JSON.stringify(bridgeSnapshot)
      },
    } : undefined,
    localStorage: {
      getItem() {
        if (storageError) throw new Error('storage blocked')
        return storedMode ?? null
      },
    },
    matchMedia() {
      return { matches: systemDark }
    },
  }
  const context = { window, document: { documentElement: root } }
  vm.runInNewContext(source, context, { timeout: 1000 })
  return { classes, root, window }
}

const snapshot = (mode) => ({ config: { themeMode: mode }, configRevision: 7 })

{
  const result = runCase({ bridgeSnapshot: snapshot('LIGHT'), systemDark: true })
  assert.equal(result.classes.has('dark'), false, 'saved LIGHT must override dark system')
  assert.equal(result.root.style.colorScheme, 'light')
  assert.equal(result.window.__smoothZoomInitialSnapshot.config.themeMode, 'LIGHT')
}
{
  const result = runCase({ bridgeSnapshot: snapshot('DARK'), systemDark: false })
  assert.equal(result.classes.has('dark'), true, 'saved DARK must override light system')
  assert.equal(result.root.style.colorScheme, 'dark')
}
{
  const result = runCase({ bridgeSnapshot: snapshot('SYSTEM'), systemDark: true })
  assert.equal(result.classes.has('dark'), true, 'SYSTEM must follow dark system')
}
{
  const result = runCase({ bridgeSnapshot: snapshot('SYSTEM'), systemDark: false })
  assert.equal(result.classes.has('dark'), false, 'SYSTEM must follow light system')
}
{
  const result = runCase({ storedMode: 'LIGHT', systemDark: true })
  assert.equal(result.classes.has('dark'), false, 'preview localStorage LIGHT must override system')
}
{
  const result = runCase({ storedMode: 'invalid', systemDark: true })
  assert.equal(result.root.dataset.themeMode, 'SYSTEM', 'invalid mode must fall back to SYSTEM')
  assert.equal(result.classes.has('dark'), true)
}
{
  const result = runCase({ bridgeError: true, storageError: true, systemDark: false })
  assert.equal(result.root.dataset.themeMode, 'SYSTEM', 'unavailable bridge and storage must fall back to SYSTEM')
  assert.equal(result.classes.has('dark'), false)
}

console.log('PASS theme bootstrap: 7/7 cases')
