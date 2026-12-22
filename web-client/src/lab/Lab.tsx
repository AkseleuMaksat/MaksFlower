import { ArrowUpRight } from 'lucide-react';
import { api, ApiError } from '../api';
import { usePolling } from '../hooks';
import type { Bank } from '../types';
import { BankPanel } from './BankPanel';
import { Observability } from './Observability';
import { Race } from './Race';
import { SagaDemo } from './SagaDemo';

const loadBank = () => api<Bank>('/api/lab/bank', { auth: 'guest' });

// On a laptop every dashboard has its own port. A public server exposes only Grafana.
const local = ['localhost', '127.0.0.1'].includes(location.hostname);
const link = (port: number, path = '') => `http://localhost:${port}${path}`;
const grafana = import.meta.env.VITE_GRAFANA_URL;
const LINKS: [string, string][] = local
  ? [
      ['Grafana', link(3001)],
      ['Kafka UI', link(8090)],
      ...['catalog', 'orders', 'payments', 'ai'].map((name, i): [string, string] => [`Swagger · ${name}`, link(8081 + i, '/swagger-ui.html')]),
    ]
  : [
      ...(grafana ? [['Grafana', grafana] as [string, string]] : []),
      ['API', 'https://github.com/AkseleuMaksat/MaksFlower/blob/main/docs/API.md'],
      ['GitHub', 'https://github.com/AkseleuMaksat/MaksFlower'],
    ];

export default function Lab() {
  const { data: bank, error, refresh } = usePolling(loadBank, 1000);
  const disabled = error?.cause instanceof ApiError && error.cause.status === 404;

  return (
    <div className="shell py-8 sm:py-12">
      <p className="eyebrow">Инженерная панель</p>
      <h1 className="mt-2 text-3xl sm:text-4xl">System &amp; AI Lab</h1>
      <p className="mt-2 max-w-2xl text-sm text-muted">Сломайте банк, устройте гонку за последним букетом и посмотрите, сколько стоит AI-флорист. Все цифры — из ответов сервисов.</p>
      <ul aria-label="Внешние дашборды" className="mt-4 flex flex-wrap gap-2">
        {LINKS.map(([name, href]) => (
          <li key={name}>
            <a href={href} target="_blank" rel="noreferrer" className="chip gap-1.5 font-mono !text-xs">
              {name}
              <ArrowUpRight aria-hidden="true" className="size-3.5" />
            </a>
          </li>
        ))}
      </ul>

      <h2 className="mt-10 mb-4 text-2xl">Highload &amp; Chaos</h2>
      {disabled ? (
        <p className="panel">Лаборатория выключена на сервере (LAB_ENABLED=false).</p>
      ) : (
        <div className="space-y-4">
          {error && (
            <p role="alert" className="alert">
              {error.text}
            </p>
          )}
          {bank ? <BankPanel bank={bank} onChange={refresh} /> : !error && <div className="skeleton h-56" />}
          <div className="grid items-start gap-4 xl:grid-cols-2">
            <SagaDemo mode={bank?.mode} />
            <Race />
          </div>
        </div>
      )}

      <h2 className="mt-12 mb-4 text-2xl">AI Observability &amp; Tokens</h2>
      <Observability />
    </div>
  );
}
