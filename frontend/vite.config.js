import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    // Dev: the Spring Boot service is expected on :8080 (see docker-compose.yml / backend/README).
    proxy: { '/api': process.env.VITE_BACKEND_URL ?? 'http://localhost:8080' },
  },
  test: { environment: 'node', include: ['src/**/*.test.{js,jsx}'] },
});
