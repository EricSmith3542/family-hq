import react from '@vitejs/plugin-react'
import { VitePWA } from 'vite-plugin-pwa'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [
    react(),
    VitePWA({
      // Asks before switching to a new version, so nobody loses what they are typing.
      registerType: 'prompt',
      injectRegister: false,
      // Our own service worker, because it also shows notifications.
      strategies: 'injectManifest',
      srcDir: 'src',
      // Never rename this. Installed copies look for updates at /sw.js.
      filename: 'sw.ts',
      manifest: {
        id: '/',
        name: 'Family HQ',
        short_name: 'Family HQ',
        description: 'A self-hosted app for one household',
        display: 'standalone',
        start_url: '/',
        theme_color: '#1f5f8b',
        background_color: '#121212',
        icons: [
          { src: '/icon-192.png', sizes: '192x192', type: 'image/png' },
          { src: '/icon-512.png', sizes: '512x512', type: 'image/png' },
          { src: '/icon-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
        ],
      },
      injectManifest: {
        // Keep the page itself for offline use, including SQLite, the on-device
        // database.
        globPatterns: ['**/*.{html,js,css,svg,png,woff2}', 'assets/wa-sqlite-*.wasm'],
        // Builds of SQLite this app does not use.
        globIgnores: ['**/*wa-sqlite-async-*', '**/mc-wa-sqlite-*'],
        maximumFileSizeToCacheInBytes: 3_000_000,
      },
    }),
  ],
  build: {
    // Small fonts would otherwise be put inside the CSS as data: addresses, which the
    // Content-Security-Policy in Caddyfile blocks.
    assetsInlineLimit: (file) => (file.endsWith('.woff2') ? false : undefined),
  },
  server: {
    // Only this computer can open the development page.
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    // The browser talks to one address, and Vite passes these requests on to the
    // preview copy running in Docker.
    proxy: Object.fromEntries(
      ['/actuator', '/api', '/sync', '/write-checkpoint2.json'].map((path) => [
        path,
        process.env.APP_URL ?? 'http://localhost:8003',
      ]),
    ),
  },
  // PowerSync runs SQLite in a background worker, which Vite must not rearrange.
  worker: { format: 'es' },
  optimizeDeps: { exclude: ['@powersync/web'] },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}'],
  },
})
