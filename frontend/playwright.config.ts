import { defineConfig, devices } from '@playwright/test';

// scripts/e2e.sh starts the backend and the built frontend, and then runs these tests.
// BROWSERS=chromium,firefox,webkit chooses the browsers. Playwright's WebKit is close to Safari, but is not Safari.
export default defineConfig({
  testDir: 'e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  reporter: [['list'], ['html', { open: 'never' }]],
  projects: (process.env.BROWSERS ?? 'chromium').split(',').map((name) => {
    const device = { chromium: devices['Desktop Chrome'], firefox: devices['Desktop Firefox'], webkit: devices['Desktop Safari'] }[name];
    if (!device) throw new Error(`Unknown browser ${name}`);
    // Recording a trace makes WebKit stop answering for minutes on macOS.
    return { name, use: { ...device, trace: name === 'webkit' ? 'off' : 'retain-on-failure' } };
  }),
  use: {
    baseURL: process.env.WEB_URL ?? 'http://localhost:5173',
    timezoneId: 'Asia/Kolkata',
    trace: 'retain-on-failure',
  },
});
