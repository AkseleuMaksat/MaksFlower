import { Play, Repeat } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { errorText } from '../api';
import { SagaTimeline } from '../order/SagaTimeline';
import type { BankMode, Order } from '../types';
import { runSaga, runSeries, type Run, type Tone } from './scenarios';

const TONE: Record<Tone, string> = { info: 'text-ink', ok: 'text-ok', bad: 'text-danger' };

export function SagaDemo({ mode }: { mode?: BankMode }) {
  const [lines, setLines] = useState<{ ms: number; text: string; tone: Tone }[]>([]);
  const [order, setOrder] = useState<Order | null>(null);
  const [busy, setBusy] = useState(false);
  const box = useRef<HTMLOListElement>(null);

  useEffect(() => {
    box.current?.scrollTo(0, box.current.scrollHeight);
  }, [lines]);

  async function start(scenario: (out: Run) => Promise<void>) {
    const started = performance.now();
    const log = (text: string, tone: Tone = 'info') => setLines((list) => [...list, { ms: Math.round(performance.now() - started), text, tone }]);
    setLines([]);
    setOrder(null);
    setBusy(true);
    try {
      await scenario({ log, order: setOrder });
      log('Сценарий завершён');
    } catch (e) {
      log(errorText(e), 'bad');
    }
    setBusy(false);
  }

  return (
    <section className="panel" aria-labelledby="demo-title">
      <h3 id="demo-title" className="text-xl">
        Живая сага
      </h3>
      <p className="mt-1 text-sm text-muted">Настоящий заказ и платёж отдельного гостя. Переключите банк выше и посмотрите на компенсацию.</p>
      <div className="mt-4 flex flex-col gap-2 sm:flex-row">
        <button type="button" data-testid="saga-demo-run" disabled={busy} onClick={() => start(runSaga)} className="btn btn-primary">
          <Play aria-hidden="true" className="size-4" />
          Запустить заказ через сагу
        </button>
        {(mode === 'SLOW' || mode === 'DOWN') && (
          <button type="button" data-testid="saga-series-run" disabled={busy} onClick={() => start(runSeries)} className="btn btn-ghost">
            <Repeat aria-hidden="true" className="size-4" />
            Серия из 5 платежей
          </button>
        )}
      </div>
      <div className="mt-4 grid gap-4 md:grid-cols-[minmax(0,1.3fr)_minmax(0,1fr)]">
        <ol ref={box} data-testid="saga-demo-log" role="log" aria-label="Журнал саги" tabIndex={0} className="h-80 overflow-y-auto rounded-xl border border-line bg-paper p-3 font-mono text-xs leading-relaxed">
          {lines.length === 0 && <li className="text-muted">Журнал пуст. Запустите сценарий.</li>}
          {lines.map((l, i) => (
            <li key={i} className="flex gap-3">
              <span className="w-16 shrink-0 text-right text-muted tabular-nums">{l.ms} мс</span>
              <span className={`min-w-0 ${TONE[l.tone]}`}>{l.text}</span>
            </li>
          ))}
        </ol>
        <div>{order ? <SagaTimeline order={order} /> : <p className="text-sm text-muted">Здесь появятся шаги саги.</p>}</div>
      </div>
    </section>
  );
}
