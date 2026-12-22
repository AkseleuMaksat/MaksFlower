// «8 Марта»: толпа одновременно заказывает один букет, которого на всех не хватит.
//  crowd  — поток новых заказов с постоянной частотой, не ждёт сервер (открытая модель);
//  buyers — покупатели, которые проходят весь путь до оплаты.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';
import { BASE, json, summary, trend } from './lib.js';

const errors = new Rate('technical_errors');
const failures = new Counter('failures');
const accept = new Trend('order_accept', true);
const reserve = new Trend('order_to_decision', true);
const payTime = new Trend('payment', true);
const confirmed = new Counter('buyers_confirmed');
const soldOut = new Counter('buyers_sold_out');
const accepted = new Counter('orders_accepted');

const RATE = Number(__ENV.RATE || 400);
const DURATION = __ENV.DURATION || '30s';
const STOCK = Number(__ENV.STOCK || 3000);
const SLUG = __ENV.SLUG || 'spring-tulips';

export const options = {
  setupTimeout: '60s',
  summaryTrendStats: trend,
  scenarios: {
    crowd: {
      executor: 'constant-arrival-rate', exec: 'crowd',
      rate: RATE, timeUnit: '1s', duration: DURATION, preAllocatedVUs: 200, maxVUs: 1000,
    },
    buyers: { executor: 'constant-vus', exec: 'buyers', vus: 20, duration: DURATION, gracefulStop: '30s' },
  },
  thresholds: { technical_errors: ['rate<0.001'] },
};

export function setup() {
  const login = http.post(`${BASE}/api/auth/login`,
    JSON.stringify({ username: __ENV.FLORIST_USERNAME || 'florist', password: __ENV.FLORIST_PASSWORD || 'flowers2027' }), { headers: json });
  const id = http.get(`${BASE}/api/bouquets`).json().find((b) => b.slug === SLUG).id;
  const res = http.post(`${BASE}/api/admin/bouquets/${id}/restock`, JSON.stringify({ quantity: STOCK }),
    { headers: { ...json, Authorization: `Bearer ${login.json('accessToken')}` } });
  check(res, { restocked: (r) => r.status === 200 });
  // Много разных покупателей: лимит заказов действует на каждого отдельно
  const tokens = http.batch(Array.from({ length: 300 }, () => ['POST', `${BASE}/api/auth/guest`]))
    .map((r) => r.json('accessToken'));
  return { id, tokens };
}

/** Ошибка без причины бесполезна: пишем шаг, код и начало ответа, но не больше пары строк с одного VU. */
let shown = 0;
function track(step, res, expected) {
  const failed = res.status !== expected;
  errors.add(failed);
  if (failed) {
    failures.add(1, { step, status: String(res.status) });
    if (shown++ < 2) console.warn(`${step}: ${res.status} ${res.error || ''} ${String(res.body).slice(0, 160)}`);
  }
  return !failed;
}

const key = () => `${__VU}-${__ITER}-${Date.now()}-${Math.random().toString(36).slice(2)}`;

function placeOrder(id, token) {
  const res = http.post(`${BASE}/api/orders`, JSON.stringify({
    bouquetId: id, quantity: 1, recipientName: 'Нагрузка', phone: '+77001234567',
    address: 'Алматы', deliveryDate: new Date(Date.now() + 172800000).toISOString().slice(0, 10),
  }), { headers: { ...json, Authorization: `Bearer ${token}`, 'Idempotency-Key': key() }, tags: { name: 'order' } });
  if (!track('order', res, 202)) return null;
  accept.add(res.timings.duration);
  accepted.add(1);
  return res.json('id');
}

export function crowd({ id, tokens }) {
  placeOrder(id, tokens[Math.floor(Math.random() * tokens.length)]);
}

export function buyers({ id, tokens }) {
  sleep(0.5 + Math.random()); // Живой человек не оформляет десять заказов в секунду, а лимитер этого и не даст
  const token = tokens[Math.floor(Math.random() * tokens.length)];
  const auth = { Authorization: `Bearer ${token}` };
  const start = Date.now();
  const orderId = placeOrder(id, token);
  if (!orderId) return;
  const poll = (done) => {
    for (let i = 0; i < 150; i++) {
      const r = http.get(`${BASE}/api/orders/${orderId}`, { headers: auth, tags: { name: 'poll' } });
      if (track('poll', r, 200) && done(r.json('status'))) return r.json('status');
      sleep(0.2);
    }
    errors.add(true);
    console.warn(`timeout waiting for order ${orderId}`);
    return null;
  };
  const decision = poll((s) => s !== 'PENDING');
  reserve.add(Date.now() - start);
  if (decision !== 'RESERVED') { soldOut.add(1); return; }

  const headers = { ...json, ...auth, 'Idempotency-Key': key() };
  let res;
  for (let i = 0; i < 20; i++) {
    res = http.post(`${BASE}/api/payments`, JSON.stringify({ orderId, card: 'SUCCESS' }), { headers, tags: { name: 'pay' } });
    if (res.status !== 409) break;
    sleep(0.2);
  }
  track('pay', res, 200);
  payTime.add(res.timings.duration);
  if (poll((s) => s === 'CONFIRMED')) confirmed.add(1);
}

export const handleSummary = summary('peak', {
  orderAccept: 'order_accept', orderToDecision: 'order_to_decision', payment: 'payment',
  accepted: 'orders_accepted', confirmed: 'buyers_confirmed', soldOut: 'buyers_sold_out',
});
