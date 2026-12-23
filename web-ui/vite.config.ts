import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  // Relative asset URLs are required because the built page is served by AndroidX WebViewAssetLoader.
  base: './',
  build: {
    outDir: '../app/src/main/assets/liquidglass',
    emptyOutDir: true,
  },
})
