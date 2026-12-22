// Чтение каталога: 80 % — весь список, 20 % — карточка. Пользователи не делают пауз: ищем предел.
import http from 'k6/http';
import { Rate } from 'k6/metrics';
import { BASE, summary, trend } from './lib.js';

const errors = new Rate('technical_errors');

export const options = {
  vus: Number(__ENV.VUS || 100),
  duration: __ENV.DURATION || '30s',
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
}

export const handleSummary = summary('catalog', { latency: 'http_req_duration' });
