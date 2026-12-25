import { defineConfig, devices } from '@playwright/test';

// 서버와 화면은 먼저 켜 둔다. 핸드 사이 시간(POKER_HAND_PAUSE_MS)은 공개가 끝난 뒤의 시간이다. 0이면 다음 핸드가 바로 시작돼 끝 화면을 놓치므로 0이 아니어야 한다. 주소는 E2E_BASE_URL로 바꾼다. 재시도로 통과시키지 않는다.
export default defineConfig({
  testDir: '.',
  timeout: 240_000,
  expect: { timeout: 10_000 },
  retries: 0,
  workers: Number(process.env.E2E_WORKERS ?? 2),
  fullyParallel: true,
  outputDir: process.env.E2E_OUT ?? 'test-results',
  reporter: [['list']],
  use: { baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:5173', viewport: { width: 1280, height: 800 }, screenshot: 'only-on-failure' },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'], viewport: { width: 1280, height: 800 } } },
    { name: 'webkit', use: { ...devices['Desktop Safari'], viewport: { width: 1280, height: 800 } } },
  ],
});
