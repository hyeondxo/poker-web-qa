import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// 서버에 CORS가 없으므로 개발 서버가 대신 전달한다.
const server = `http://127.0.0.1:${process.env.POKER_PORT ?? '8080'}`;

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': server,
      '/ws': { target: server, ws: true },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: './src/test-setup.ts',
  },
});
