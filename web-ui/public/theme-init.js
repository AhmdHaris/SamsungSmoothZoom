(function () {
  'use strict';

  var root = document.documentElement;
  var validModes = ['SYSTEM', 'LIGHT', 'DARK'];
  var mode = null;

  try {
    var bridge = window.SmoothZoomNative;
    if (bridge && typeof bridge.getSnapshot === 'function') {
      var parsed = JSON.parse(bridge.getSnapshot());
      if (parsed && parsed.config && validModes.indexOf(parsed.config.themeMode) !== -1) {
        mode = parsed.config.themeMode;
        window.__smoothZoomInitialSnapshot = parsed;
      }
    }
  } catch (error) {
    // The React app will retry bridge hydration after mount if the early read fails.
  }

  if (mode === null) {
    try {
      var storedMode = window.localStorage.getItem('ssz_theme_mode');
      if (validModes.indexOf(storedMode) !== -1) mode = storedMode;
    } catch (error) {
      // Storage may be disabled in browser previews; system preference is the fallback.
    }
  }

  if (mode === null) mode = 'SYSTEM';

  var systemDark = false;
  try {
    systemDark = !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches);
  } catch (error) {
    systemDark = false;
  }

  var isDark = mode === 'DARK' || (mode === 'SYSTEM' && systemDark);
  root.classList.toggle('dark', isDark);
  root.style.colorScheme = isDark ? 'dark' : 'light';
  root.dataset.themeMode = mode;
})();
