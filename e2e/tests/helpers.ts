import { expect, type Page, type TestInfo } from '@playwright/test';

export const FLORIST = {
  username: process.env.FLORIST_USERNAME ?? 'florist',
  password: process.env.FLORIST_PASSWORD ?? 'flowers2027',
};

/** Собирает ошибки консоли, страницы и ответы 5xx. Вернуть нужно пустой список. */
export function watchConsole(page: Page): string[] {
  const errors: string[] = [];
  page.on('console', (m) => m.type() === 'error' && errors.push(m.text()));
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('response', (r) => r.status() >= 500 && errors.push(`${r.status()} ${r.url()}`));
  return errors;
}

export async function stock(page: Page, slug: string): Promise<number> {
  const all = await (await page.request.get('/api/bouquets')).json();
  return all.find((b: { slug: string }) => b.slug === slug).available;
}

export async function restock(page: Page, slug: string, quantity: number) {
  const { accessToken } = await (await page.request.post('/api/auth/login', { data: FLORIST })).json();
  const all = await (await page.request.get('/api/bouquets')).json();
  const { id } = all.find((b: { slug: string }) => b.slug === slug);
  const response = await page.request.post(`/api/admin/bouquets/${id}/restock`, {
    data: { quantity },
    headers: { Authorization: `Bearer ${accessToken}` },
  });
  expect(response.ok()).toBeTruthy();
}

export const card = (page: Page, slug: string) => page.locator(`[data-testid=bouquet-card][data-slug=${slug}]`);

export async function fillOrder(page: Page, quantity: number) {
  const date = new Date(Date.now() + 2 * 86_400_000).toISOString().slice(0, 10);
  await page.getByTestId('field-quantity').fill(String(quantity));
  await page.getByTestId('field-recipientName').fill('Анна Тестова');
  await page.getByTestId('field-phone').fill('+77001234567');
  await page.getByTestId('field-address').fill('Алматы, проспект Абая 1, кв. 12');
  await page.getByTestId('field-deliveryDate').fill(date);
}

export async function order(page: Page, slug: string, quantity = 1) {
  await page.goto('/');
  await card(page, slug).getByTestId('order-now').click();
  await fillOrder(page, quantity);
  await page.getByTestId('submit-order').click();
  await page.getByTestId('open-order').click();
  await page.waitForURL(/\/orders\/[0-9a-f-]{36}/);
}

export const expectStatus = (page: Page, status: string) =>
  expect(page.getByTestId('order-status')).toHaveAttribute('data-status', status);

export async function pay(page: Page, kind: string) {
  await page.getByTestId(`card-${kind}`).click();
  await page.getByTestId('pay-button').click();
}

export async function expectFits(page: Page) {
  const overflow = await page.evaluate(() => {
    const width = document.documentElement.clientWidth;
    const clipped = [...document.querySelectorAll('button, a, h1, h2, h3, p, label, span')]
      .filter((e) => {
        const r = e.getBoundingClientRect();
        return r.width > 0 && (r.right > width + 1 || r.left < -1);
      })
      .map((e) => e.textContent?.trim().slice(0, 40));
    return { page: document.documentElement.scrollWidth - width, clipped };
  });
  expect(overflow).toEqual({ page: 0, clipped: [] });
}

/** Снимок для проверки глазами; с SCREENSHOTS=1 десктопный попадает и в docs/screenshots для README. */
export async function shot(page: Page, info: TestInfo, name: string, fullPage = false) {
  await page.evaluate(() => scrollTo({ top: 0, behavior: 'instant' }));
  await page.screenshot({ path: `shots/${name}-${info.project.name}.png`, fullPage });
  if (process.env.SCREENSHOTS && info.project.name === 'desktop') {
    await page.screenshot({ path: `../docs/screenshots/${name}.png`, fullPage });
  }
}

/** Все картинки загружены, страница не шире экрана, кнопки не перекрыты и не обрезаны. */
export async function audit(page: Page) {
  await page.evaluate(async () => {
    for (let y = 0; y < document.body.scrollHeight; y += innerHeight / 2) {
      scrollTo(0, y); // ленивые картинки грузятся только на экране
      await new Promise((r) => setTimeout(r, 60));
    }
    scrollTo(0, 0);
  });
  await expect
    .poll(() => page.evaluate(() => [...document.images].filter((i) => !i.complete || i.naturalWidth === 0).map((i) => i.src)))
    .toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
  for (const button of await page.locator('button:visible:enabled').all()) {
    await button.click({ trial: true, timeout: 5000 });
  }
}
