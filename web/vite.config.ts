import react from '@vitejs/plugin-react'
import { VitePWA } from 'vite-plugin-pwa'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [
    react(),
    VitePWA({
      // Installs new versions by itself and reloads the page. Change this to ask
      // first once there are forms, so nobody loses what they are typing.
      registerType: 'autoUpdate',
      injectRegister: false,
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
      workbox: {
        // Start using a new version right away. Without these two, it waits until
        // every window is closed.
        skipWaiting: true,
        clientsClaim: true,
        // Keep the page itself for offline use. Requests to the server are never
        // kept, so the page cannot show an old status as if it were current.
        globPatterns: ['**/*.{html,js,css,svg,png}'],
        navigateFallbackDenylist: [/^\/actuator/],
      },
    }),
  ],
  server: {
    // Only this computer can open the development page.
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    // The browser talks to one address, and Vite passes these requests on.
    proxy: {
      '/actuator': process.env.SERVER_URL ?? 'http://127.0.0.1:8080',
    },
  },
  test: {
    environment: 'jsdom',
  },
})
