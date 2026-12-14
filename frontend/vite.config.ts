import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  devtools: {
    // Remove this `apply` property to enable devtools for build as well
    apply: 'serve',
  },
  plugins: [react()],
  server: {
    // Same origin as in Docker (nginx.conf): call fetch('/api/...'), no CORS needed.
    proxy: { '/api': 'http://localhost:8080' },
  },
})
