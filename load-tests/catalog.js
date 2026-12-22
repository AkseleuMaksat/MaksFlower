// Чтение каталога: 80 % — весь список, 20 % — карточка.
// Без RPS пользователи не делают пауз: ищем предел. С RPS поток постоянный: измеряем задержку.
import http from 'k6/http';
import { Rate } from 'k6/metrics';
import { BASE, summary, trend } from './lib.js';

const errors = new Rate('technical_errors');

export const options = {
  scenarios: {
    read: __ENV.RPS
      ? { executor: 'constant-arrival-rate', rate: Number(__ENV.RPS), duration: __ENV.DURATION || '30s', preAllocatedVUs: 500, maxVUs: 500 }
      : { executor: 'constant-vus', vus: Number(__ENV.VUS || 100), duration: __ENV.DURATION || '30s' },
  },
  summaryTrendStats: trend,
  thresholds: { technical_errors: ['rate<0.001'] },
};

export function setup() {
  return http.get(`${BASE}/api/bouquets`).json().map((b) => b.id);
}

export default function (ids) {
  const one = Math.random() < 0.2;
  const res = http.get(`${BASE}/api/bouquets${one ? '/' + ids[Math.floor(Math.random() * ids.length)] : ''}`, {
    tags: { name: one ? 'one' : 'list' },
  });
  errors.add(res.status !== 200);
  if (res.status !== 200 && Math.random() < 0.02) console.warn(`${res.status} ${res.error || res.body}`);
}

export const handleSummary = summary('catalog', { latency: 'http_req_duration' });
