import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

// In production the built files are served by Spring Boot on the same origin,
// so the app uses relative URLs (no base URL config). The dev proxy sends
// /api and /ws to the local backend.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
      '/ws': { target: 'http://localhost:8080', ws: true },
    },
  },
  test: {
    environment: 'jsdom',
  },
});
