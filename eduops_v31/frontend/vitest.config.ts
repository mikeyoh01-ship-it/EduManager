import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'jsdom',
    // Keep local runs within the same concurrency and time budget as CI.
    maxWorkers: 2,
    testTimeout: 25000,
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
  },
});
