import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { BouquetArt } from '../BouquetArt';
import { day, isFinal, money, REASON_LABEL, STATUS_HINT, STATUS_LABEL, time } from '../format';
import { usePolling } from '../hooks';
import { Link } from '../router';
import type { Bouquet, Order, OrderStatus } from '../types';
import { Payment } from './Payment';

export const STATUS_COLOR: Record<OrderStatus, string> = {
  PENDING: 'text-muted',
  RESERVED: 'text-berry',
  PAID: 'text-plum',
  CONFIRMED: 'text-leaf',
  CANCELLED: 'text-muted',
};

function Countdown({ until }: { until: string }) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const left = Math.max(0, Math.ceil((Date.parse(until) - now) / 1000));
  return (
    <div className="mt-4 rounded-2xl bg-petal px-4 py-3">
      <p className="text-sm font-bold text-plum">{left ? 'Бронь действует ещё' : 'Бронь истекает…'}</p>
      <p role="timer" className="text-3xl font-extrabold text-plum tabular-nums">
        {Math.floor(left / 60)}:{String(left % 60).padStart(2, '0')}
      </p>
    </div>
  );
}

export function OrderPage({ id }: { id: string }) {
  const { data: order, error, refresh } = usePolling(
    () => api<Order>(`/api/orders/${id}`, { auth: 'guest' }),
    1000,
    (o) => isFinal(o.status),
  );
  const [catalog, setCatalog] = useState<Bouquet[]>([]);
  useEffect(() => {
    // Only for the picture and the name before reservation; the page works without it.
    api<Bouquet[]>('/api/bouquets').then(setCatalog, () => {});
  }, []);

  if (!order) {
    const missing = error?.cause instanceof ApiError && error.cause.status === 404;
    return (
      <>
        <h1 className="text-3xl font-bold text-plum">{missing ? 'Заказ не найден' : 'Заказ'}</h1>
        <p role={error ? 'alert' : undefined} className={error ? 'alert mt-4' : 'mt-4 text-muted'}>
          {missing ? 'Возможно, он оформлен в другом браузере.' : (error?.text ?? 'Загружаем заказ…')}
        </p>
        <Link to="/orders" className="btn btn-ghost mt-4">
          Мои заказы
        </Link>
      </>
    );
  }

  const bouquet = catalog.find((b) => b.id === order.bouquetId);
  const name = order.bouquetName ?? bouquet?.name ?? 'Букет';

  return (
    <>
      <p className="text-sm text-muted">Заказ № {order.id.slice(0, 8)}</p>
      <h1 className="text-3xl font-bold text-plum">{name}</h1>
      {error && (
        <p role="alert" className="alert mt-3">
          {error.text}
        </p>
      )}

      <div className="mt-6 grid items-start gap-4 lg:grid-cols-2">
        <div className="space-y-4">
          <section className="panel" aria-live="polite">
            <p data-testid="order-status" data-status={order.status} className={`font-display text-4xl font-bold sm:text-5xl ${STATUS_COLOR[order.status]}`}>
              {STATUS_LABEL[order.status]}
            </p>
            <p className="mt-2">
              {order.status === 'CANCELLED' && order.cancelReason ? REASON_LABEL[order.cancelReason] : STATUS_HINT[order.status]}
            </p>
            {order.status === 'RESERVED' && order.reservedUntil && <Countdown until={order.reservedUntil} />}
            <div className="mt-4 flex flex-wrap items-baseline justify-between gap-2 border-t border-line pt-4">
              <span className="text-muted">Сумма · {order.quantity} шт.</span>
              <span data-testid="order-total" className="text-2xl font-extrabold tabular-nums">
                {order.totalKzt == null ? '—' : money(order.totalKzt)}
              </span>
            </div>
          </section>

          <section className="panel">
            <h2 className="text-xl font-bold">Лента статусов</h2>
            <ol data-testid="order-history" className="mt-4">
              {order.history.map((h, i) => (
                <li key={`${h.status}-${h.at}`} className="relative flex gap-3 pb-4 last:pb-0">
                  <span aria-hidden="true" className={`mt-1.5 size-3 shrink-0 rounded-full ${i === order.history.length - 1 ? 'bg-berry' : 'bg-leaf'}`} />
                  {i < order.history.length - 1 && <span aria-hidden="true" className="absolute top-5 bottom-0 left-[5px] w-0.5 bg-line" />}
                  <span className="flex flex-1 flex-wrap justify-between gap-x-3">
                    <span className="font-bold">{STATUS_LABEL[h.status]}</span>
                    <time dateTime={h.at} className="text-sm text-muted tabular-nums">
                      {time(h.at)}
                    </time>
                  </span>
                </li>
              ))}
            </ol>
          </section>
        </div>

        <div className="space-y-4">
          <Payment order={order} onChange={refresh} />
          <section className="panel flex flex-wrap items-center gap-4">
            <BouquetArt slug={bouquet?.slug} category={bouquet?.category} className="size-24 rounded-2xl" />
            <div className="min-w-48 flex-1 text-sm">
              <p className="font-bold">
                {order.recipientName} · {order.phone}
              </p>
              <p>{order.address}</p>
              <p className="text-muted">Доставка {day(order.deliveryDate)}</p>
              {order.cardMessage && <p className="mt-1 italic">«{order.cardMessage}»</p>}
            </div>
          </section>
          <Link to="/" className="btn btn-ghost">
            Вернуться на витрину
          </Link>
        </div>
      </div>
    </>
  );
}
