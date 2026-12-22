import { useEffect, useState } from 'react';
import { api, ApiError, call, errorText } from '../api';
import { money } from '../format';
import type { Card, Order, Payment as PaymentResponse, PaymentInfo } from '../types';
import { uuid } from '../uuid';

const CARDS: [Card, string, string][] = [
  ['SUCCESS', 'Успех', 'Банк списывает деньги, заказ оплачен.'],
  ['DECLINE', 'Отказ', 'Банк отклоняет: заказ отменится, букет вернётся в продажу.'],
  ['TIMEOUT', 'Банк завис', 'Деньги списаны, но ответ теряется. Чуть дольше, списание одно.'],
  ['FLAKY', 'Банк моргнул', 'Первый вызов — ошибка, второй успешен.'],
  ['DOWN', 'Банк недоступен', 'Всегда ошибка. Бронь на месте, можно выбрать другую карту.'],
];

interface Attempt {
  key: string;
  card: Card;
  result?: string;
  ok?: boolean;
  /** The server has a payment record, so its bank journal can be read. */
  hasPayment?: boolean;
}

const storageKey = (orderId: string) => `mf.pay.${orderId}`;

function readAttempt(orderId: string): Attempt | null {
  try {
    return JSON.parse(localStorage.getItem(storageKey(orderId)) ?? 'null');
  } catch {
    return null;
  }
}

const describeAnswer = (p: PaymentResponse) =>
  p.status === 'CAPTURED'
    ? `CAPTURED: списано ${money(p.amountKzt)}, ${p.bankReference}`
    : `DECLINED: банк отклонил оплату${p.failureReason ? ` (${p.failureReason})` : ''}`;

/** Sends one payment, quietly repeating while the server is not ready for it. */
async function send(orderId: string, { key, card }: Attempt) {
  for (let retry = 0; ; retry++) {
    try {
      return await call<PaymentResponse>('/api/payments', { method: 'POST', auth: 'guest', body: { orderId, card }, idempotencyKey: key });
    } catch (e) {
      const wait = e instanceof ApiError && (e.code === 'payment-not-ready' || e.code === 'payment-in-progress');
      if (!wait || retry >= 10) throw e;
      await new Promise((resolve) => setTimeout(resolve, 500));
    }
  }
}

export function Payment({ order, onChange }: { order: Order; onChange: () => void }) {
  const orderId = order.id;
  const [attempt, setAttempt] = useState(() => readAttempt(orderId));
  const [card, setCard] = useState<Card>(attempt?.card ?? 'SUCCESS');
  const [busy, setBusy] = useState(false);
  const [replay, setReplay] = useState('');
  const [charges, setCharges] = useState<number | null>(null);
  const [cancelError, setCancelError] = useState('');

  const save = (next: Attempt) => {
    setAttempt(next);
    localStorage.setItem(storageKey(orderId), JSON.stringify(next));
  };

  const loadCharges = async () => {
    try {
      setCharges((await api<PaymentInfo>(`/api/payments/${orderId}`, { auth: 'guest' })).bankCharges);
    } catch {
      setCharges(null);
    }
  };

  const hasPayment = attempt?.hasPayment;
  useEffect(() => {
    if (hasPayment) void loadCharges();
  }, [hasPayment, order.status]);

  async function submit(next: Attempt, isReplay: boolean) {
    setBusy(true);
    setReplay('');
    // Stored before sending: a reload in the middle must not lose the key.
    save(next);
    let done: Attempt;
    try {
      const { data, headers } = await send(orderId, next);
      done = { ...next, result: describeAnswer(data), ok: data.status === 'CAPTURED', hasPayment: true };
      if (isReplay) {
        const replayed = headers.get('Idempotent-Replayed') === 'true';
        setReplay(
          replayed
            ? `Ответ повторён (Idempotent-Replayed: true) — нового списания нет. ${describeAnswer(data)}`
            : `Это новый ответ, не повтор. ${describeAnswer(data)}`,
        );
      }
    } catch (e) {
      const unavailable = e instanceof ApiError && e.code === 'bank-unavailable';
      done = { ...next, result: errorText(e), ok: false, hasPayment: next.hasPayment || unavailable };
      // The key is spent on a different body: the next try needs a new one.
      if (e instanceof ApiError && e.code === 'idempotency-key-reused') done.key = uuid();
      if (isReplay) setReplay(errorText(e));
    }
    save(done);
    if (done.hasPayment) await loadCharges();
    setBusy(false);
    onChange();
  }

  const pay = () => {
    // Same card — same key (retry after 503); another card — a new attempt.
    const key = attempt?.card === card ? attempt.key : uuid();
    void submit({ key, card, hasPayment: attempt?.hasPayment }, false);
  };

  async function cancel() {
    setBusy(true);
    setCancelError('');
    try {
      await api(`/api/orders/${orderId}/cancel`, { method: 'POST', auth: 'guest' });
    } catch (e) {
      setCancelError(errorText(e));
    }
    setBusy(false);
    onChange();
  }

  return (
    <>
      {order.status === 'RESERVED' && (
        <section className="panel" aria-labelledby="pay-title">
          <h2 id="pay-title" className="text-2xl font-bold">
            Оплата тестовой картой
          </h2>
          {order.cancelRequested ? (
            <p className="mt-3 text-muted">Отменяем заказ…</p>
          ) : (
            <>
              <fieldset className="mt-4 space-y-2">
                <legend className="sr-only">Тестовая карта</legend>
                {CARDS.map(([value, name, hint]) => (
                  <label
                    key={value}
                    data-testid={`card-${value}`}
                    className="flex min-h-11 cursor-pointer gap-3 rounded-2xl border border-line p-3 has-checked:border-berry has-checked:bg-petal has-focus-visible:outline-3 has-focus-visible:outline-berry"
                  >
                    <input type="radio" name="card" value={value} checked={card === value} onChange={() => setCard(value)} className="mt-1 size-4 shrink-0 accent-berry" />
                    <span>
                      <span className="block font-bold">{name}</span>
                      <span className="block text-sm text-muted">{hint}</span>
                    </span>
                  </label>
                ))}
              </fieldset>
              <button type="button" data-testid="pay-button" disabled={busy} onClick={pay} className="btn btn-primary mt-4 w-full text-base">
                {busy ? 'Ждём банк…' : `Оплатить ${money(order.totalKzt ?? 0)}`}
              </button>
              <button type="button" data-testid="cancel-button" disabled={busy} onClick={cancel} className="btn btn-ghost mt-2 w-full">
                Отменить заказ
              </button>
            </>
          )}
          {attempt?.result && !attempt.ok && (
            <p role="alert" className="alert mt-3">
              {attempt.result}
            </p>
          )}
          {cancelError && (
            <p role="alert" className="alert mt-3">
              {cancelError}
            </p>
          )}
        </section>
      )}

      {attempt && (attempt.result || !busy) && (
        <section className="panel border-dashed !border-plum/40" aria-labelledby="sim-title">
          <h2 id="sim-title" className="text-xl font-bold">
            Панель симуляции
          </h2>
          <p className="mt-1 text-sm text-muted">Проверьте, что повтор того же платежа не списывает деньги дважды.</p>
          <dl className="mt-4 space-y-3 text-sm">
            <div>
              <dt className="font-bold">Idempotency-Key</dt>
              <dd className="font-mono break-all">{attempt.key}</dd>
            </div>
            <div>
              <dt className="font-bold">Последний результат · карта {attempt.card}</dt>
              <dd>{attempt.result ?? 'Ответ не получен — отправьте тот же платёж ещё раз.'}</dd>
            </div>
            <div>
              <dt className="font-bold">Списаний в журнале банка</dt>
              <dd data-testid="bank-charges" className="text-3xl font-extrabold tabular-nums">
                {charges ?? '—'}
              </dd>
            </div>
          </dl>
          <button type="button" data-testid="replay-button" disabled={busy} onClick={() => void submit(attempt, true)} className="btn btn-ghost mt-4 w-full">
            Отправить тот же платёж ещё раз
          </button>
          <p data-testid="replay-result" aria-live="polite" className={replay ? 'mt-3 rounded-2xl bg-[#e6efe7] p-3 text-sm font-semibold text-leaf' : ''}>
            {replay}
          </p>
        </section>
      )}
    </>
  );
}
