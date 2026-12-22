import { useState } from 'react';
import { api, errorText } from '../api';
import type { Bank, BankMode } from '../types';
import { toast } from '../ui/toast';

const MODES: [BankMode, string, string][] = [
  ['NORMAL', 'Норма', 'Банк отвечает и списывает.'],
  ['SLOW', 'Задержка', 'Банк списывает, но ответ не успевает прийти.'],
  ['DECLINE', 'Отказ карты', 'Любая карта отклоняется: сага откатывает бронь.'],
  ['DOWN', 'Недоступен', 'Банк отвечает 503: сработает предохранитель.'],
];

const BREAKER: Record<Bank['breaker'], [string, string]> = {
  CLOSED: ['text-ok', 'замкнут, вызовы идут'],
  OPEN: ['text-danger', 'разомкнут, банк не беспокоим'],
  HALF_OPEN: ['text-rose-ink', 'пробные вызовы'],
};

export function BankPanel({ bank, onChange }: { bank: Bank; onChange: () => void }) {
  const [busy, setBusy] = useState(false);

  async function choose(mode: BankMode) {
    setBusy(true);
    try {
      await api('/api/lab/bank', { method: 'PUT', auth: 'guest', body: { mode } });
      onChange();
    } catch (e) {
      toast(errorText(e), true);
    }
    setBusy(false);
  }

  const [tone, hint] = BREAKER[bank.breaker];
  return (
    <section className="panel" aria-labelledby="bank-title">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 id="bank-title" className="text-xl">
          Режим банка в payment-service
        </h3>
        {bank.mode !== 'NORMAL' && <p className="font-mono text-xs text-rose-ink tabular-nums">вернётся в норму через {bank.secondsLeft} с</p>}
      </div>
      <div role="group" aria-label="Режим банка" className="mt-4 grid grid-cols-2 gap-1 rounded-xl border border-line bg-paper p-1 lg:grid-cols-4">
        {MODES.map(([mode, label]) => (
          <button
            key={mode}
            type="button"
            data-testid={`bank-mode-${mode}`}
            aria-pressed={bank.mode === mode}
            disabled={busy}
            onClick={() => choose(mode)}
            className="min-h-11 rounded-lg px-3 text-sm font-bold text-muted transition-colors hover:text-ink aria-pressed:bg-emerald aria-pressed:text-on-emerald"
          >
            {label}
          </button>
        ))}
      </div>
      <p className="mt-2 text-sm text-muted">{MODES.find(([m]) => m === bank.mode)?.[2]} Режим действует на всех.</p>
      <dl className="mt-4 grid grid-cols-1 gap-2 sm:grid-cols-3">
        <div className="rounded-xl border border-line p-3">
          <dt className="text-xs text-muted">Circuit Breaker</dt>
          <dd data-testid="breaker-state" className={`font-mono text-2xl font-bold ${tone}`}>
            {bank.breaker}
          </dd>
          <dd className="text-xs text-muted">{hint}</dd>
        </div>
        <div className="rounded-xl border border-line p-3">
          <dt className="text-xs text-muted">Доля сбоев</dt>
          <dd className="font-mono text-2xl font-bold tabular-nums">{bank.failureRate < 0 ? '—' : `${Math.round(bank.failureRate)}%`}</dd>
          <dd className="text-xs text-muted">{bank.failureRate < 0 ? 'мало вызовов для оценки' : 'по последним вызовам'}</dd>
        </div>
        <div className="rounded-xl border border-line p-3">
          <dt className="text-xs text-muted">Отклонено без вызова</dt>
          <dd className="font-mono text-2xl font-bold tabular-nums">{bank.notPermitted}</dd>
          <dd className="text-xs text-muted">пока предохранитель разомкнут</dd>
        </div>
      </dl>
    </section>
  );
}
