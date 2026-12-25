import { defineConfig, devices } from '@playwright/test';

// The tests run against the real image, with a throwaway PostgreSQL next to it (e2e/global-setup.ts).
// The port is fixed, because the configuration is read before the global setup runs. Change it with E2E_PORT.
const port = Number(process.env.E2E_PORT ?? 18480);

export default defineConfig({
  testDir: 'e2e',
  testMatch: '**/*.spec.ts',
  globalSetup: './e2e/global-setup.ts',
  // All specs share one demo database, so they run one after another, and each one starts with a reset.
  workers: 1,
  fullyParallel: false,
  forbidOnly: !!process.env.CI,
  retries: 0,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: [['list'], ['junit', { outputFile: 'reports/e2e-junit.xml' }]],
  outputDir: 'reports/e2e-results',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? `http://127.0.0.1:${port}`,
    acceptDownloads: true,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
});
