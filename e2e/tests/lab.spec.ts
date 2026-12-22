import { expect, test } from '@playwright/test';
import { audit, expectFits, shot, watchConsole } from './helpers';

test.afterEach(async ({ page }) => {
  await page.getByTestId('bank-mode-NORMAL').click();
  // Без ожидания страница закроется раньше запроса, и банк ещё 2 минуты будет отклонять карты следующих тестов
  await expect(page.getByTestId('bank-mode-NORMAL')).toHaveAttribute('aria-pressed', 'true');
});

test('Тест 8 Марта: 20 заказов на последний букет, продан один', async ({ page }, info) => {
  const errors = watchConsole(page);
  await page.goto('/lab');
  await page.getByTestId('saga-demo-run').click();
  await expect(page.getByTestId('saga-demo-log')).toContainText('Сценарий завершён', { timeout: 30_000 });
  await page.getByTestId('race-run').click();
  await expect(page.getByTestId('race-result')).toBeVisible({ timeout: 45_000 });
  await expect(page.getByTestId('race-passed')).toHaveText('1');
  await expect(page.getByTestId('race-rejected')).toHaveText('19');
  await expect(page.getByTestId('race-stock')).toHaveText('0');
  await expect(page.getByTestId('race-oversold')).toHaveText('0');
  await expectFits(page);
  await audit(page);
  await shot(page, info, 'system-ai-lab', true);
  expect(errors).toEqual([]);
});

test('отказ банка откатывает сагу', async ({ page }, info) => {
  const errors = watchConsole(page);
  await page.goto('/lab');
  await page.getByTestId('bank-mode-DECLINE').click();
  await expect(page.getByTestId('bank-mode-DECLINE')).toHaveAttribute('aria-pressed', 'true');
  const bouquets = () => page.request.get('/api/bouquets').then((r) => r.json());
  const total = async () => (await bouquets()).reduce((sum: number, b: { available: number }) => sum + b.available, 0);
  const before = await total();
  await page.getByTestId('saga-demo-run').click();
  await expect(page.getByTestId('saga-demo-log')).toContainText('Сценарий завершён', { timeout: 30_000 });
  await expect(page.getByTestId('saga-demo-log')).toContainText('→ CANCELLED');
  const timeline = page.getByTestId('saga-timeline').first();
  await expect(timeline.locator('[data-status=CANCELLED]')).toHaveAttribute('data-state', /done|failed/);
  await expect(timeline.locator('[data-status=STOCK_RELEASED]')).toBeVisible();
  await expect.poll(total).toBe(before);
  await shot(page, info, 'saga-rollback');
  expect(errors).toEqual([]);
});
