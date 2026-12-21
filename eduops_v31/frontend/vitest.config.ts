import { configDefaults, defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

const largePages = [
  'src/features/auth/LoginPage.test.tsx',
  'src/features/course/MasterListRecovery.test.tsx',
  'src/features/education/CourseRunPage.test.tsx',
  'src/features/payment/InstructorPaymentPage.test.tsx',
  'src/features/platform/PlatformBillingModal.test.tsx',
];

export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'jsdom',
    // Avoid concurrent jsdom workers and process startup overhead on Windows.
    ...(process.platform === 'win32'
      ? { pool: 'threads' as const, maxWorkers: 1 }
      : { maxWorkers: 2 }),
    testTimeout: 25000,
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    // Avoid overlapping render-heavy jsdom suites with other files.
    projects: [
      {
        extends: true,
        test: { name: 'parallel', exclude: [...configDefaults.exclude, ...largePages] },
      },
      ...largePages.map((file, i) => ({
        extends: true as const,
        test: {
          name: file.split('/').pop()!.split('.')[0],
          include: [file],
          sequence: { groupOrder: i + 1 },
        },
      })),
    ],
  },
});
