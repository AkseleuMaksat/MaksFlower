import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './tests',
  timeout: 60_000,
  expect: { timeout: 15_000 },
  workers: 1, // тесты делят один склад и один IP для лимитов
  reporter: 'list',
  use: {
    baseURL: process.env.BASE_URL ?? 'http://localhost:3000',
    // Системный Chrome, чтобы не скачивать браузер. PW_CHANNEL= использует встроенный Chromium
    channel: process.env.PW_CHANNEL ?? 'chrome',
    locale: 'ru-RU',
    // Для проверки публичной сборки на localhost, где сертификат самоподписанный
    ignoreHTTPSErrors: process.env.BASE_URL === 'https://localhost',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'desktop', use: { viewport: { width: 1440, height: 900 } } },
    { name: 'mobile', use: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true } },
  ],
});
