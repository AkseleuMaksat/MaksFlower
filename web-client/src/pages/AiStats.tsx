import { api } from '../api';
import { time, usd } from '../format';
import { usePolling } from '../hooks';
import type { AiSummary } from '../types';

const loadSummary = () => api<AiSummary>('/api/v1/ai/metrics/summary', { auth: 'guest' });

const count = (n: number) => n.toLocaleString('ru-RU');
const seconds = (ms: number) => `${(ms / 1000).toLocaleString('ru-RU', { maximumFractionDigits: 1 })} с`;

function Tile({ label, value, note, testid }: { label: string; value: string; note?: string; testid?: string }) {
  return (
    <div data-testid={testid} className="rounded-3xl border border-line bg-white p-4">
      <dt className="text-sm font-bold text-muted">{label}</dt>
      <dd className="mt-1 text-2xl font-extrabold text-plum tabular-nums sm:text-3xl">{value}</dd>
      {note && <dd className="mt-1 text-xs text-muted">{note}</dd>}
    </div>
  );
}

export function AiStats() {
  const { data, error } = usePolling(loadSummary, 3000);
  const max = Math.max(1, ...(data?.topTools.map((t) => t.calls) ?? []));

  return (
    <>
      <h1 className="text-3xl font-bold text-plum sm:text-4xl">AI & Tokens</h1>
      {data && (
        <p className="mt-2 text-muted">
          Модель {data.model} · провайдер {data.provider}
        </p>
      )}
      {error && (
        <p role="alert" className="alert mt-4">
          {error.text}
          {data && ' Показываем последние известные цифры.'}
        </p>
      )}
      {!data && !error && <p className="mt-6 text-muted">Считаем токены…</p>}

      {data && (
        <>
          {data.llmCalls === 0 && <p className="panel mt-6">Обращений к модели ещё не было. Задайте вопрос AI-флористу — цифры появятся здесь.</p>}
          <dl className="mt-6 grid grid-cols-2 gap-3 lg:grid-cols-5">
            <Tile
              testid="ai-stats-tokens"
              label="Всего токенов"
              value={count(data.totalTokens)}
              note={`prompt ${count(data.promptTokens)} · completion ${count(data.completionTokens)}`}
            />
            <Tile testid="ai-stats-cost" label="Стоимость" value={usd(data.estimatedCostUsd)} />
            <Tile label="Обращений к модели" value={count(data.llmCalls)} />
            <Tile label="p95 ответа" value={seconds(data.p95LatencyMs)} />
            <Tile label="Ошибки" value={count(data.errors)} />
          </dl>
          <p className="mt-3 text-sm text-muted">Стоимость рассчитана по тарифу {data.tariff}. Режимы ollama и mock на деле бесплатны.</p>

          <section data-testid="ai-top-tools" className="panel mt-6">
            <h2 className="text-xl font-bold">Инструменты</h2>
            {data.topTools.length === 0 && <p className="mt-2 text-muted">Инструменты ещё не вызывались.</p>}
            <ul className="mt-3 space-y-3">
              {data.topTools.map((t) => (
                <li key={t.name}>
                  <div className="flex justify-between gap-3 text-sm font-bold">
                    <span className="min-w-0">{t.name}</span>
                    <span className="tabular-nums">{count(t.calls)}</span>
                  </div>
                  <div aria-hidden="true" className="mt-1 h-2 rounded-full bg-petal">
                    <div className="h-2 rounded-full bg-berry" style={{ width: `${(t.calls / max) * 100}%` }} />
                  </div>
                </li>
              ))}
            </ul>
          </section>

          <section data-testid="ai-recent" className="panel mt-4">
            <h2 className="text-xl font-bold">Последние обращения</h2>
            {data.recent.length === 0 ? (
              <p className="mt-2 text-muted">Пока пусто.</p>
            ) : (
              <div tabIndex={0} role="region" aria-label="Таблица последних обращений" className="mt-3 overflow-x-auto">
                <table className="w-full text-left text-sm whitespace-nowrap tabular-nums">
                  <thead className="text-muted">
                    <tr>
                      {['Время', 'Модель', 'Prompt', 'Completion', 'Стоимость', 'Задержка', 'Инструменты', 'RAG', 'Статус'].map((h) => (
                        <th key={h} scope="col" className="border-b border-line py-2 pr-4 font-bold last:pr-0">
                          {h}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {data.recent.map((r, i) => (
                      // One request may call the model several times.
                      <tr key={`${r.requestId}-${i}`} className="border-b border-line last:border-0 [&>td]:py-2 [&>td]:pr-4 [&>td:last-child]:pr-0">
                        <td>{time(r.createdAt)}</td>
                        <td>{r.model}</td>
                        <td>{count(r.promptTokens)}</td>
                        <td>{count(r.completionTokens)}</td>
                        <td>{usd(r.estimatedCostUsd)}</td>
                        <td>{seconds(r.latencyMs)}</td>
                        <td>{r.toolsCalled.join(', ') || '—'}</td>
                        <td>{r.ragChunksUsed}</td>
                        <td className={`font-bold ${r.status === 'OK' ? 'text-leaf' : 'text-berry'}`}>{r.status}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
    </>
  );
}
