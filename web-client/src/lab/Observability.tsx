import { api } from '../api';
import { count, seconds, time, usd } from '../format';
import { usePolling } from '../hooks';
import type { AiSummary } from '../types';
import { TokensChart, ToolsChart } from './Charts';

const loadSummary = () => api<AiSummary>('/api/v1/ai/metrics/summary', { auth: 'guest' });

function Kpi({ label, value, note, testid }: { label: string; value: string; note?: string; testid: string }) {
  return (
    <div data-testid={testid} className="rounded-2xl border border-line bg-card p-4">
      <dt className="text-xs font-semibold text-muted">{label}</dt>
      <dd className="mt-1 font-mono text-xl font-bold tabular-nums">{value}</dd>
      {note && <dd className="mt-1 text-xs text-muted">{note}</dd>}
    </div>
  );
}

function Recent({ rows }: { rows: AiSummary['recent'] }) {
  return (
    <div tabIndex={0} role="region" aria-label="Последние обращения к модели" className="mt-3 max-h-96 overflow-auto">
      <table className="w-full text-left text-sm whitespace-nowrap tabular-nums">
        <thead className="sticky top-0 bg-card text-xs text-muted">
          <tr>
            {['Время', 'Модель', 'Prompt', 'Compl.', 'Стоимость', 'Задержка', 'Инструменты', 'RAG', 'Статус'].map((h) => (
              <th key={h} scope="col" className="border-b border-line py-2 pr-4 font-semibold">
                {h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="font-mono text-xs">
          {rows.map((r, i) => (
            // One request may call the model several times.
            <tr key={`${r.requestId}-${i}`} className="border-b border-line last:border-0 [&>td]:py-2 [&>td]:pr-4">
              <td>{time(r.createdAt)}</td>
              <td>{r.model}</td>
              <td>{count(r.promptTokens)}</td>
              <td>{count(r.completionTokens)}</td>
              <td>{usd(r.estimatedCostUsd)}</td>
              <td>{seconds(r.latencyMs)}</td>
              <td>{r.toolsCalled.join(', ') || '—'}</td>
              <td>{r.ragChunksUsed}</td>
              <td className={`font-bold ${r.status === 'OK' ? 'text-ok' : 'text-danger'}`}>{r.status}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export function Observability() {
  const { data, error } = usePolling(loadSummary, 3000);
  const evals = data?.evals?.[0];

  return (
    <>
      {error && (
        <p role="alert" className="alert mb-4">
          {error.text}
          {data && ' Показываем последние известные цифры.'}
        </p>
      )}
      {!data && !error && <div aria-label="Считаем токены" className="skeleton h-40" />}
      {data && (
        <div className="space-y-4">
          <dl className="grid grid-cols-1 gap-3 min-[26rem]:grid-cols-2 lg:grid-cols-5">
            <Kpi testid="ai-stats-requests" label="AI-запросов" value={count(data.requests ?? 0)} note={`обращений к модели ${count(data.llmCalls)} · ошибок ${count(data.errors)}`} />
            <Kpi testid="ai-stats-tokens" label="Токены prompt / completion" value={`${count(data.promptTokens)} / ${count(data.completionTokens)}`} note={`всего ${count(data.totalTokens)}`} />
            <Kpi testid="ai-stats-cost" label="Стоимость" value={usd(data.estimatedCostUsd)} note={`тариф ${data.tariff}`} />
            <Kpi testid="ai-latency" label="Средняя latency" value={seconds(data.avgLatencyMs ?? 0)} note={`p95 ${seconds(data.p95LatencyMs)}`} />
            <Kpi
              testid="ai-evals"
              label="Evals, последний прогон"
              value={evals ? `${Math.round(evals.passRate * 100)}%` : '—'}
              note={evals ? `${evals.passed}/${evals.cases} · ${evals.provider} · ${evals.date}` : 'прогонов ещё не было'}
            />
          </dl>
          <p className="text-xs text-muted">
            Стоимость рассчитана по тарифу {data.tariff}. Режимы ollama и mock на деле бесплатны. Модель {data.model}, провайдер {data.provider}.
          </p>
          {data.llmCalls === 0 && <p className="panel">Обращений к модели ещё не было. Задайте вопрос AI-флористу — цифры появятся здесь.</p>}
          <div className="grid gap-4 lg:grid-cols-[minmax(0,1.6fr)_minmax(0,1fr)]">
            <section data-testid="ai-chart-tokens" className="panel">
              <h3 className="mb-3 text-lg">Токены по обращениям</h3>
              {data.recent.length ? <TokensChart recent={data.recent} /> : <p className="text-sm text-muted">Пока пусто.</p>}
            </section>
            <section data-testid="ai-chart-tools" className="panel">
              <h3 className="mb-3 text-lg">Вызовы инструментов</h3>
              {data.topTools.length ? <ToolsChart tools={data.topTools} /> : <p className="text-sm text-muted">Инструменты ещё не вызывались.</p>}
            </section>
          </div>
          <section data-testid="ai-recent" className="panel">
            <h3 className="text-lg">Последние обращения</h3>
            {data.recent.length ? <Recent rows={data.recent} /> : <p className="mt-2 text-sm text-muted">Пока пусто.</p>}
          </section>
        </div>
      )}
    </>
  );
}
