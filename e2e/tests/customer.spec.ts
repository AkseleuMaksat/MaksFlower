import { expect, test } from '@playwright/test';
import { card, expectFits, expectStatus, order, pay, restock, stock, watchConsole } from './helpers';

test('новый покупатель: от витрины до подтверждённого заказа и повтора платежа', async ({ page }, info) => {
  await restock(page, 'garden-mix', 2);
  const errors = watchConsole(page);
  await page.goto('/');
  await expect(page.getByTestId('bouquet-card')).toHaveCount(12);
  await expect(card(page, 'garden-mix').getByTestId('bouquet-price')).toContainText('₸');
  await expectFits(page);
  await page.screenshot({ path: `shots/shop-${info.project.name}.png`, fullPage: true });
  const before = await stock(page, 'garden-mix');

  await order(page, 'garden-mix', 2);
  await expectStatus(page, 'RESERVED');
  await expect(page.getByTestId('order-total')).toContainText('45 800'.replace(' ', '\u00a0'));
  await expectFits(page);
  await expect.poll(() => stock(page, 'garden-mix')).toBe(before - 2);
  await page.screenshot({ path: `shots/reserved-${info.project.name}.png`, fullPage: true });

  await pay(page, 'SUCCESS');
  await expectStatus(page, 'CONFIRMED');
  await expect(page.getByTestId('bank-charges')).toHaveText('1');

  await page.getByTestId('replay-button').click();
  await expect(page.getByTestId('replay-result')).toContainText('Idempotent-Replayed: true');
  await expect(page.getByTestId('bank-charges')).toHaveText('1');
  expect(await stock(page, 'garden-mix')).toBe(before - 2);
  await expectFits(page);
  await page.screenshot({ path: `shots/confirmed-${info.project.name}.png`, fullPage: true });

  await page.reload();
  await expectStatus(page, 'CONFIRMED');
  await page.goto('/orders');
  await expect(page.getByText('Садовый микс')).toBeVisible();
  expect(errors).toEqual([]);
});

test('отказ карты возвращает букет в продажу', async ({ page }) => {
  await restock(page, 'white-roses', 1);
  const errors = watchConsole(page);
  const before = await stock(page, 'white-roses');
  await order(page, 'white-roses');
  await expectStatus(page, 'RESERVED');
  await pay(page, 'DECLINE');
  await expectStatus(page, 'CANCELLED');
  await expect.poll(() => stock(page, 'white-roses')).toBe(before);
  expect(errors).toEqual([]);
});

test('покупатель отменяет бронь', async ({ page }) => {
  await restock(page, 'white-roses', 1);
  const before = await stock(page, 'white-roses');
  await order(page, 'white-roses');
  await expectStatus(page, 'RESERVED');
  await page.getByTestId('cancel-button').click();
  await expectStatus(page, 'CANCELLED');
  await expect.poll(() => stock(page, 'white-roses')).toBe(before);
});

test('банк завис: деньги списаны один раз', async ({ page }) => {
  await restock(page, 'white-roses', 1);
  const errors = watchConsole(page);
  await order(page, 'white-roses');
  await expectStatus(page, 'RESERVED');
  await pay(page, 'TIMEOUT');
  await expectStatus(page, 'CONFIRMED');
  await expect(page.getByTestId('bank-charges')).toHaveText('1');
  expect(errors).toEqual([]);
});

test('банк недоступен: бронь на месте, другой картой оплата проходит', async ({ page }) => {
  await restock(page, 'white-roses', 1);
  await order(page, 'white-roses');
  await expectStatus(page, 'RESERVED');
  await pay(page, 'DOWN');
  await expect(page.getByText(/Банк сейчас не отвечает/).first()).toBeVisible();
  await expectStatus(page, 'RESERVED');
  // Серия сбоев могла разомкнуть предохранитель: до 10 с банк отвечает «недоступен» и хорошей карте.
  // Покупатель просто нажимает «Оплатить» ещё раз
  await expect(async () => {
    await pay(page, 'SUCCESS');
    await expect(page.getByTestId('order-status')).toHaveAttribute('data-status', 'CONFIRMED', { timeout: 3000 });
  }).toPass({ timeout: 25_000 });
  await expect(page.getByTestId('bank-charges')).toHaveText('1');
});
