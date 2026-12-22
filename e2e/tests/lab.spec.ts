import { expect, test } from '@playwright/test';
import { audit, expectFits, shot, watchConsole } from './helpers';

test.afterEach(async ({ page }) => {
  await page.getByTestId('bank-mode-NORMAL').click();
});

test('Тест 8 Марта: 20 заказов на последний букет, продан один', async ({ page }, info) => {
  const errors = watchConsole(page);
  await page.goto('/lab');
  await page.getByTestId('race-run').click();
  await expect(page.getByTestId('race-result')).toBeVisible({ timeout: 45_000 });
  await expect(page.getByTestId('race-passed')).toHaveText('1');
  await expect(page.getByTestId('race-rejected')).toHaveText('19');
  await expect(page.getByTestId('race-stock')).toHaveText('0');
  await expect(page.getByTestId('race-oversold')).toHaveText('0');
  await expectFits(page);
  await audit(page);
  await shot(page, info, 'system-ai-lab');
  expect(errors).toEqual([]);
});

test('отказ банка откатывает сагу', async ({ page }, info) => {
  const errors = watchConsole(page);
  await page.goto('/lab');
  await page.getByTestId('bank-mode-DECLINE').click();
  await expect(page.getByTestId('bank-mode-DECLINE')).toHaveAttribute('aria-pressed', 'true');
  await page.getByTestId('saga-demo-run').click();
  const timeline = page.getByTestId('saga-timeline').first();
  await expect(timeline.locator('[data-status=CANCELLED]')).toHaveAttribute('data-state', /done|active|failed/, { timeout: 30_000 });
  await expect(timeline.locator('[data-status=STOCK_RELEASED]')).toBeVisible();
  await shot(page, info, 'saga-rollback');
  expect(errors).toEqual([]);
});
