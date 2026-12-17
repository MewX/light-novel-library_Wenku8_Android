import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

function disableRocketLoaderForModules() {
  return {
    name: 'disable-rocket-loader-for-modules',
    transformIndexHtml: {
      order: 'post',
      handler(html) {
        return html.replace(
          /<script\b(?![^>]*\bdata-cfasync=)(?=[^>]*\btype="module")/g,
          '<script data-cfasync="false"',
        )
      },
    },
  }
}

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), disableRocketLoaderForModules()],
  build: {
    rollupOptions: {
      input: {
        main: fileURLToPath(new URL('./index.html', import.meta.url)),
        privacy: fileURLToPath(new URL('./privacy/index.html', import.meta.url)),
      },
    },
  },
})
