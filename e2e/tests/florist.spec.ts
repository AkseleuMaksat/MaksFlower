import { expect, test } from '@playwright/test';
import { expectFits, FLORIST, stock, watchConsole } from './helpers';

test('флорист пополняет остаток, покупатель сразу его видит', async ({ page }, info) => {
  const errors = watchConsole(page);
  await page.goto('/florist');
  await page.getByTestId('florist-username').fill(FLORIST.username);
  await page.getByTestId('florist-password').fill(FLORIST.password);
  await page.getByTestId('florist-login').click();

  const row = page.locator('[data-testid=stock-row][data-slug=meadow-mix]');
  await expect(row).toBeVisible();
  await expectFits(page);
  await page.screenshot({ path: `shots/florist-${info.project.name}.png`, fullPage: true });

  const before = await stock(page, 'meadow-mix');
  await row.getByTestId('restock-input').fill('3');
  await row.getByTestId('restock-button').click();
  await expect.poll(() => stock(page, 'meadow-mix')).toBe(before + 3);
  expect(errors).toEqual([]);
});
