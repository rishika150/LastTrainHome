import { defineConfig, devices } from '@playwright/test';

// scripts/e2e.sh starts the backend and the built frontend, and then runs these tests.
export default defineConfig({
  testDir: 'e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    ...devices['Desktop Chrome'],
    baseURL: process.env.WEB_URL ?? 'http://localhost:5173',
    timezoneId: 'Asia/Kolkata',
    trace: 'retain-on-failure',
  },
});
