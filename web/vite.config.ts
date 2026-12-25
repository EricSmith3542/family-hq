import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react()],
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
