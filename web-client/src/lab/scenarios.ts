import { api, ApiError, errorText, newGuest } from '../api';
import { money, sleep } from '../format';
import { describeAnswer, sendPayment } from '../order/sendPayment';
import type { Bank, Bouquet, Order } from '../types';
import { uuid } from '../uuid';

export type Tone = 'info' | 'ok' | 'bad';

export interface Run {
  log: (text: string, tone?: Tone) => void;
  order: (order: Order) => void;
}

/** Places a real order for the cheapest bouquet as a separate guest and waits for the reservation. */
async function reserve(out: Run) {
  const token = await newGuest();
  const bouquets = await api<Bouquet[]>('/api/bouquets');
  const bouquet = bouquets.filter((b) => b.available > 0).sort((a, b) => a.priceKzt - b.priceKzt)[0];
  if (!bouquet) throw new Error('empty');
  out.log(`POST /api/orders · ${bouquet.name} · ${money(bouquet.priceKzt)}`);
  const body = {
    bouquetId: bouquet.id,
    quantity: 1,
    recipientName: 'Демо саги',
    phone: '+77000000000',
    address: 'Лаборатория',
    deliveryDate: new Date(Date.now() + 2 * 86_400_000).toISOString().slice(0, 10),
  };
  let order = await api<Order>('/api/orders', { method: 'POST', token, body, idempotencyKey: uuid() });
  out.order(order);
  out.log(`202 ${order.status} · заказ ${order.id.slice(0, 8)}`, 'ok');
  order = await follow(out, token, order, (o) => o.status !== 'PENDING');
  return { token, order };
}

/** Polls the order until `done`, logging every status change. Gives up after about 15 s. */
async function follow(out: Run, token: string, from: Order, done: (o: Order) => boolean) {
  let order = from;
  for (let poll = 0; poll < 30 && !done(order); poll++) {
    await sleep(500);
    const next = await api<Order>(`/api/orders/${order.id}`, { token });
    if (next.status !== order.status) {
      out.log(`${order.status} → ${next.status}${next.cancelReason ? ` (${next.cancelReason})` : ''}`, next.status === 'CANCELLED' ? 'bad' : 'ok');
    }
    order = next;
    out.order(order);
  }
  return order;
}

async function pay(out: Run, token: string, orderId: string, label: string) {
  out.log(`${label} · POST /api/payments`);
  try {
    const { data } = await sendPayment(orderId, { key: uuid(), card: 'SUCCESS' }, token);
    out.log(describeAnswer(data), data.status === 'CAPTURED' ? 'ok' : 'bad');
    return true;
  } catch (e) {
    out.log(e instanceof ApiError ? `${e.status} ${e.code || 'error'} · ${errorText(e)}` : errorText(e), 'bad');
    return false;
  }
}

export async function runSaga(out: Run) {
  const { token, order } = await reserve(out);
  if (order.status !== 'RESERVED') return;
  const paid = await pay(out, token, order.id, 'Оплата');
  if (!paid) out.log('Заказ остаётся RESERVED: банк не ответил, бронь на месте', 'info');
  await follow(out, token, order, (o) => o.status === 'CONFIRMED' || o.status === 'CANCELLED' || !paid);
}

/** Several failing payments in a row: enough bank calls to open the circuit breaker. */
export async function runSeries(out: Run) {
  const { token, order } = await reserve(out);
  if (order.status !== 'RESERVED') return;
  for (let i = 1; i <= 5; i++) {
    const paid = await pay(out, token, order.id, `Платёж ${i} из 5`);
    const bank = await api<Bank>('/api/lab/bank', { token });
    out.log(`breaker ${bank.breaker} · отклонено без вызова: ${bank.notPermitted}`, bank.breaker === 'CLOSED' ? 'info' : 'bad');
    if (paid) break;
  }
  await follow(out, token, order, () => true);
}
