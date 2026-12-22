import { ApiError, call } from '../api';
import { money, sleep } from '../format';
import type { Card, Payment } from '../types';

export interface Attempt {
  key: string;
  card: Card;
  result?: string;
  ok?: boolean;
  /** The server has a payment record, so its bank journal can be read. */
  hasPayment?: boolean;
}

const storageKey = (orderId: string) => `mf.pay.${orderId}`;

export const storeAttempt = (orderId: string, attempt: Attempt) => localStorage.setItem(storageKey(orderId), JSON.stringify(attempt));

export function readAttempt(orderId: string): Attempt | null {
  try {
    return JSON.parse(localStorage.getItem(storageKey(orderId)) ?? 'null');
  } catch {
    return null;
  }
}

export const describeAnswer = (p: Payment) =>
  p.status === 'CAPTURED'
    ? `CAPTURED: списано ${money(p.amountKzt)}, ${p.bankReference}`
    : `DECLINED: банк отклонил оплату${p.failureReason ? ` (${p.failureReason})` : ''}`;

/** Sends one payment, quietly repeating while the server is not ready for it. */
export async function sendPayment(orderId: string, { key, card }: Pick<Attempt, 'key' | 'card'>, token?: string) {
  for (let retry = 0; ; retry++) {
    try {
      return await call<Payment>('/api/payments', { method: 'POST', auth: token ? undefined : 'guest', token, body: { orderId, card }, idempotencyKey: key });
    } catch (e) {
      const wait = e instanceof ApiError && (e.code === 'payment-not-ready' || e.code === 'payment-in-progress');
      if (!wait || retry >= 10) throw e;
      await sleep(500);
    }
  }
}
