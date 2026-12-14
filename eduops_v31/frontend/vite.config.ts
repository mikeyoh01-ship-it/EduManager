import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { notices } from './scripts/notices.mjs';

export default defineConfig({
  plugins: [react(), {
    name: 'production-notices',
    apply: 'build',
    generateBundle() {
      this.emitFile({ type: 'asset', fileName: 'THIRD-PARTY-NOTICES.txt', source: notices(process.cwd()) });
    },
  }],
  build: {
    rollupOptions: {
      output: {
        onlyExplicitManualChunks: true,
        manualChunks(id) {
          if (id.includes('/node_modules/zrender/')) return 'chart-renderer';
        },
      },
    },
  },
  server: {
    host: '127.0.0.1',
    port: 5173,
    proxy: {
      '/api': 'http://127.0.0.1:8080',
    },
  },
});
