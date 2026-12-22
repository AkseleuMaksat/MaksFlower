import { api, ApiError, newGuest } from '../api';
import { sleep } from '../format';
import type { Order, RaceStock } from '../types';
import { uuid } from '../uuid';

export const BUYERS = 20;

export type Cell = 'sending' | 'pending' | 'passed' | 'rejected' | 'error';

export interface RaceResult {
  name: string;
  passed: number;
  rejected: number;
  errors: number;
  available: number;
  supplied: number;
  oversold: number;
  ms: number;
}

/** A 429 is the gateway asking to slow down, not a failure: wait and repeat. */
async function patiently<T>(request: () => Promise<T>): Promise<T> {
  for (let attempt = 0; ; attempt++) {
    try {
      return await request();
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 429) || attempt >= 8) throw e;
      await sleep(1000);
    }
  }
}

const cellOf = (o: Order): Cell => {
  if (o.status === 'PENDING') return 'pending';
  if (o.status !== 'CANCELLED') return 'passed';
  return o.cancelReason === 'OUT_OF_STOCK' ? 'rejected' : 'error';
};

/** Twenty buyers, one bouquet. Every number in the result comes from a server response. */
export async function runRace(bouquetId: string, onCells: (cells: Cell[]) => void): Promise<RaceResult> {
  const cells: Cell[] = Array(BUYERS).fill('sending');
  const show = () => onCells([...cells]);
  show();

  const copy = await patiently(() => api<{ bouquetId: string; name: string }>('/api/lab/race', { method: 'POST', auth: 'guest', body: { bouquetId } }));
  const token = await newGuest();
  const body = {
    bouquetId: copy.bouquetId,
    quantity: 1,
    recipientName: 'Тест 8 Марта',
    phone: '+77000000000',
    address: 'Лаборатория, стенд гонки',
    deliveryDate: new Date(Date.now() + 2 * 86_400_000).toISOString().slice(0, 10),
  };

  const started = performance.now();
  const ids = await Promise.all(
    cells.map(async (_, i) => {
      const key = uuid();
      try {
        const order = await patiently(() => api<Order>('/api/orders', { method: 'POST', token, body, idempotencyKey: key }));
        cells[i] = 'pending';
        show();
        return order.id;
      } catch {
        cells[i] = 'error';
        show();
        return null;
      }
    }),
  );

  for (let poll = 0; poll < 60 && cells.includes('pending'); poll++) {
    await sleep(600);
    const orders = await patiently(() => api<Order[]>('/api/orders', { token }));
    const byId = new Map(orders.map((o) => [o.id, o]));
    ids.forEach((id, i) => {
      const order = id && byId.get(id);
      if (order) cells[i] = cellOf(order);
    });
    show();
  }
  const ms = Math.round(performance.now() - started);

  const stock = await patiently(() => api<RaceStock>(`/api/lab/race/${copy.bouquetId}`, { auth: 'guest' }));
  const of = (kind: Cell) => cells.filter((c) => c === kind).length;
  const passed = of('passed');
  return {
    name: copy.name,
    passed,
    rejected: of('rejected'),
    errors: BUYERS - passed - of('rejected'),
    available: stock.available,
    supplied: stock.supplied,
    oversold: Math.max(0, passed - stock.supplied, stock.reserved + stock.sold - stock.supplied),
    ms,
  };
}
