import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// The browser sees one origin, so cookies and CSRF protection work as they do behind a real proxy.
const proxy = { '/api': process.env.API_URL ?? 'http://localhost:8090' };

export default defineConfig({
  plugins: [react()],
  // The licences of the bundled libraries have to be passed on with them.
  build: { license: { fileName: 'licenses.md' } },
  server: { port: 5173, strictPort: true, proxy },
  preview: { port: 5173, strictPort: true, proxy },
  test: { environment: 'jsdom', setupFiles: './src/test-setup.ts', include: ['src/**/*.test.{ts,tsx}'] },
});
