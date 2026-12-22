import { RotateCw } from 'lucide-react';
import { useEffect, useState } from 'react';
import { api, ApiError, errorText } from '../api';
import { money } from '../format';
import type { Card, Order, PaymentInfo } from '../types';
import { toast } from '../ui/toast';
import { uuid } from '../uuid';
import { describeAnswer, readAttempt, sendPayment, storeAttempt, type Attempt } from './sendPayment';

const CARDS: [Card, string, string][] = [
  ['SUCCESS', 'Успех', 'Банк списывает деньги, заказ оплачен.'],
  ['DECLINE', 'Отказ', 'Банк отклоняет: заказ отменится, букет вернётся в продажу.'],
  ['TIMEOUT', 'Банк завис', 'Деньги списаны, но ответ теряется. Чуть дольше, списание одно.'],
  ['FLAKY', 'Банк моргнул', 'Первый вызов — ошибка, второй успешен.'],
  ['DOWN', 'Банк недоступен', 'Всегда ошибка. Бронь на месте, можно выбрать другую карту.'],
];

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
    storeAttempt(orderId, next);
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
      const { data, headers } = await sendPayment(orderId, next);
      done = { ...next, result: describeAnswer(data), ok: data.status === 'CAPTURED', hasPayment: true };
      if (isReplay) {
        const replayed = headers.get('Idempotent-Replayed') === 'true';
        setReplay(
          replayed
            ? `Ответ повторён (Idempotent-Replayed: true) — нового списания нет. ${describeAnswer(data)}`
            : `Это новый ответ, не повтор. ${describeAnswer(data)}`,
        );
      } else {
        toast(data.status === 'CAPTURED' ? 'Оплата прошла' : 'Банк отклонил оплату', data.status !== 'CAPTURED');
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
          <h2 id="pay-title" className="text-3xl">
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
                    className="flex min-h-11 cursor-pointer gap-3 rounded-xl border border-line p-3.5 transition-colors has-checked:border-emerald has-checked:bg-sage has-focus-visible:outline-2 has-focus-visible:outline-rose"
                  >
                    <input type="radio" name="card" value={value} checked={card === value} onChange={() => setCard(value)} className="mt-0.5 size-4 shrink-0 accent-emerald" />
                    <span>
                      <span className="block text-sm font-bold">{name}</span>
                      <span className="block text-sm text-muted">{hint}</span>
                    </span>
                  </label>
                ))}
              </fieldset>
              <button type="button" data-testid="pay-button" disabled={busy} onClick={pay} className="btn btn-primary mt-4 min-h-13 w-full text-base">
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
        <section className="rounded-2xl border border-dashed border-[#8d857c] p-5 sm:p-6" aria-labelledby="sim-title">
          <p className="eyebrow">Панель симуляции</p>
          <h2 id="sim-title" className="mt-1 text-2xl">
            Повтор платежа не списывает деньги дважды
          </h2>
          <dl className="mt-4 space-y-3 text-sm">
            <div>
              <dt className="text-muted">Idempotency-Key</dt>
              <dd className="font-mono text-xs break-all">{attempt.key}</dd>
            </div>
            <div>
              <dt className="text-muted">Последний результат · карта {attempt.card}</dt>
              <dd className="font-mono text-xs">{attempt.result ?? 'Ответ не получен — отправьте тот же платёж ещё раз.'}</dd>
            </div>
            <div>
              <dt className="text-muted">Списаний в журнале банка</dt>
              <dd data-testid="bank-charges" className="font-mono text-3xl font-bold tabular-nums">
                {charges ?? '—'}
              </dd>
            </div>
          </dl>
          <button type="button" data-testid="replay-button" disabled={busy} onClick={() => void submit(attempt, true)} className="btn btn-ghost mt-4 w-full">
            <RotateCw aria-hidden="true" className="size-4" />
            Отправить тот же платёж ещё раз
          </button>
          <p data-testid="replay-result" aria-live="polite" className={replay ? 'mt-3 rounded-xl bg-sage p-3 text-sm font-semibold text-ok' : ''}>
            {replay}
          </p>
        </section>
      )}
    </>
  );
}
