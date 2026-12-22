import { Check, LoaderCircle, Minus, TriangleAlert, Zap } from 'lucide-react';
import { useEffect, useState } from 'react';
import { api, errorText } from '../api';
import type { Bouquet } from '../types';
import { BUYERS, runRace, type Cell, type RaceResult } from './runRace';

const CELL: Record<Cell, [string, string]> = {
  sending: ['border-line text-muted', 'отправляется'],
  pending: ['border-rose text-rose-ink', 'ждёт склад'],
  passed: ['border-ok bg-ok text-paper', 'прошёл'],
  rejected: ['border-line bg-sage text-muted', 'корректный отказ'],
  error: ['border-danger bg-danger-soft text-danger', 'ошибка'],
};

function CellIcon({ cell }: { cell: Cell }) {
  if (cell === 'passed') return <Check className="size-4" />;
  if (cell === 'rejected') return <Minus className="size-4" />;
  if (cell === 'error') return <TriangleAlert className="size-4" />;
  return <LoaderCircle className="size-4 animate-spin" />;
}

function Figure({ label, value, testid, tone = '' }: { label: string; value: number; testid: string; tone?: string }) {
  return (
    <div className="rounded-xl border border-line p-3">
      <dt className="text-xs text-muted">{label}</dt>
      <dd data-testid={testid} className={`font-mono text-3xl font-bold tabular-nums ${tone}`}>
        {value}
      </dd>
    </div>
  );
}

export function Race() {
  const [bouquets, setBouquets] = useState<Bouquet[]>([]);
  const [chosen, setChosen] = useState('');
  const [cells, setCells] = useState<Cell[]>([]);
  const [result, setResult] = useState<RaceResult | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api<Bouquet[]>('/api/bouquets').then(setBouquets, (e) => setError(errorText(e)));
  }, []);
  const bouquetId = chosen || bouquets[0]?.id;

  async function run() {
    setBusy(true);
    setResult(null);
    setError('');
    try {
      setResult(await runRace(bouquetId, setCells));
    } catch (e) {
      setError(errorText(e));
    }
    setBusy(false);
  }

  return (
    <section className="panel" aria-labelledby="race-title">
      <h3 id="race-title" className="text-xl">
        Тест 8 Марта (Race Condition)
      </h3>
      <p className="mt-1 text-sm text-muted">{BUYERS} покупателей одновременно берут последний букет. Для теста создаётся копия с остатком 1 — витрина не страдает.</p>
      <div className="mt-4 flex flex-col gap-3 sm:flex-row">
        <label className="min-w-0 flex-1">
          <span className="sr-only">Букет для гонки</span>
          <select value={bouquetId ?? ''} onChange={(e) => setChosen(e.target.value)} disabled={busy} className="input">
            {bouquets.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name}
              </option>
            ))}
          </select>
        </label>
        <button type="button" data-testid="race-run" onClick={run} disabled={busy || !bouquetId} className="btn btn-primary">
          <Zap aria-hidden="true" className="size-4" />
          {busy ? 'Гонка идёт…' : `Запустить ${BUYERS} заказов`}
        </button>
      </div>
      {error && (
        <p role="alert" className="alert mt-4">
          {error}
        </p>
      )}

      <ul aria-label="Покупатели" className="mt-4 grid grid-cols-5 gap-2 sm:grid-cols-10">
        {Array.from({ length: BUYERS }, (_, i) => {
          const cell = cells[i];
          const [tone, label] = cell ? CELL[cell] : ['border-dashed border-line text-muted', 'ещё не отправлен'];
          return (
            <li key={i} title={`Покупатель ${i + 1}: ${label}`} data-state={cell ?? 'idle'} className={`grid aspect-square place-items-center rounded-lg border font-mono text-xs transition-colors duration-300 ${tone}`}>
              <span className="sr-only">
                Покупатель {i + 1}: {label}
              </span>
              <span aria-hidden="true">{cell ? <CellIcon cell={cell} /> : i + 1}</span>
            </li>
          );
        })}
      </ul>

      <div aria-live="polite">
        {result && (
          <div data-testid="race-result" className="mt-5">
            <dl className="grid grid-cols-2 gap-2 sm:grid-cols-5">
              <Figure label="Прошло" value={result.passed} testid="race-passed" tone="text-ok" />
              <Figure label="Корректный отказ" value={result.rejected} testid="race-rejected" />
              <Figure label="Ошибок" value={result.errors} testid="race-errors" tone={result.errors ? 'text-danger' : ''} />
              <Figure label={`Остаток из ${result.supplied}`} value={result.available} testid="race-stock" />
              <Figure label="Overselling" value={result.oversold} testid="race-oversold" tone={result.oversold ? 'text-danger' : 'text-ok'} />
            </dl>
            <p className={`mt-3 text-sm font-semibold ${result.oversold || result.errors ? 'text-danger' : 'text-ok'}`}>
              {result.name}: {result.oversold ? 'продано больше, чем было!' : result.errors ? 'часть запросов не получила ответ — см. ошибки.' : 'лишнего не продано.'}{' '}
              <span className="font-mono text-xs text-muted">{result.ms} мс</span>
            </p>
          </div>
        )}
      </div>
      <p className="mt-4 text-xs text-muted">
        По HTTPS все 20 запросов уходят сразу, на localhost браузер держит не больше 6 одновременно. Проверка с 50 параллельными потоками — в Java-тестах.
      </p>
    </section>
  );
}
