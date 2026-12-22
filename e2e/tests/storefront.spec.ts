import { expect, test } from '@playwright/test';
import { audit, card, expectFits, fillOrder, restock, shot, watchConsole } from './helpers';

test('витрина: фильтры, карточка, источник ответа', async ({ page }, info) => {
  const errors = watchConsole(page);
  await page.goto('/');
  const cards = page.getByTestId('bouquet-card');
  await expect(cards).toHaveCount(12);
  await expect(page.getByTestId('cache-badge')).toContainText(/мс.*(HIT|MISS)/);
  await audit(page);
  await shot(page, info, 'storefront');

  await page.getByTestId('search').fill('пионы');
  await expect(cards).toHaveCount(3);
  await page.getByTestId('search').fill('');
  await page.getByTestId('occasion-MARCH_8').click();
  await expect(card(page, 'spring-tulips')).toBeVisible();
  await expect(card(page, 'red-roses')).toBeHidden();
  await page.getByTestId('price-range').fill('15000');
  await expect(card(page, 'spring-tulips')).toBeHidden();
  await expect(card(page, 'yellow-tulips')).toBeVisible();

  await card(page, 'yellow-tulips').getByRole('heading').click();
  await expect(page.getByTestId('bouquet-modal')).toContainText('вод');
  await expectFits(page);
  await page.keyboard.press('Escape');
  await expect(page.getByTestId('bouquet-modal')).toBeHidden();
  expect(errors).toEqual([]);
});

test('повтор заказа с тем же ключом возвращает тот же заказ', async ({ page }) => {
  await restock(page, 'white-roses', 1);
  const errors = watchConsole(page);
  await page.goto('/');
  await card(page, 'white-roses').getByTestId('order-now').click();
  await fillOrder(page, 1);
  const first = page.waitForResponse((r) => r.url().endsWith('/api/orders') && r.request().method() === 'POST');
  await page.getByTestId('submit-order').click();
  const created = await first;
  await expect(page.getByTestId('open-order')).toBeVisible();

  if (!(await page.getByTestId('resend-same-key').isVisible())) {
    await page.getByTestId('idempotency-details').locator('summary, button').first().click();
  }
  const second = page.waitForResponse((r) => r.url().endsWith('/api/orders') && r.request().method() === 'POST');
  await page.getByTestId('resend-same-key').click();
  const repeated = await second;
  expect(repeated.request().headers()['idempotency-key']).toBe(created.request().headers()['idempotency-key']);
  expect((await repeated.json()).id).toBe((await created.json()).id);
  await expect(page.getByTestId('resend-result')).toBeVisible();
  await expectFits(page);
  expect(errors).toEqual([]);
});
