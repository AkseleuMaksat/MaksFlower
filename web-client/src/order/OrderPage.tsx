import { ArrowLeft } from 'lucide-react';
import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { day, isFinal, money, REASON_LABEL, STATUS_COLOR, STATUS_HINT, STATUS_LABEL } from '../format';
import { usePolling } from '../hooks';
import { Link } from '../router';
import type { Order } from '../types';
import { Photo } from '../ui/Photo';
import { Payment } from './Payment';
import { SagaTimeline } from './SagaTimeline';
import { useBouquets } from './useBouquets';

function Countdown({ until }: { until: string }) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  const left = Math.max(0, Math.ceil((Date.parse(until) - now) / 1000));
  return (
    <div className="mt-5 flex flex-wrap items-baseline justify-between gap-2 rounded-xl bg-blush px-4 py-3">
      <p className="text-sm font-bold text-rose-ink">{left ? 'Бронь действует ещё' : 'Бронь истекает…'}</p>
      <p role="timer" className="font-mono text-3xl font-bold text-rose-ink tabular-nums">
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
  const catalog = useBouquets();

  if (!order) {
    const missing = error?.cause instanceof ApiError && error.cause.status === 404;
    return (
      <div className="shell py-12">
        <h1 className="text-4xl text-emerald">{missing ? 'Заказ не найден' : 'Заказ'}</h1>
        <p role={error ? 'alert' : undefined} className={error ? 'alert mt-4' : 'mt-4 text-muted'}>
          {missing ? 'Возможно, он оформлен в другом браузере.' : (error?.text ?? 'Загружаем заказ…')}
        </p>
        <Link to="/orders" className="btn btn-ghost mt-4">
          Мои заказы
        </Link>
      </div>
    );
  }

  const bouquet = catalog.find((b) => b.id === order.bouquetId);
  const name = order.bouquetName ?? bouquet?.name ?? 'Букет';

  return (
    <div className="shell py-8 sm:py-12">
      <Link to="/orders" className="inline-flex min-h-11 items-center gap-2 text-sm font-semibold text-muted hover:text-ink">
        <ArrowLeft aria-hidden="true" className="size-4" />
        Мои заказы
      </Link>
      <p className="eyebrow mt-4">Заказ № {order.id.slice(0, 8)}</p>
      <h1 className="mt-2 text-4xl leading-none text-emerald sm:text-6xl">{name}</h1>
      {error && (
        <p role="alert" className="alert mt-3">
          {error.text}
        </p>
      )}

      <div className="mt-8 grid items-start gap-5 lg:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)]">
        <div className="space-y-5">
          <section className="panel" aria-live="polite">
            <p data-testid="order-status" data-status={order.status} className={`font-display text-5xl font-semibold ${STATUS_COLOR[order.status]}`}>
              {STATUS_LABEL[order.status]}
            </p>
            <p className="mt-2 text-muted">
              {order.status === 'CANCELLED' && order.cancelReason ? REASON_LABEL[order.cancelReason] : STATUS_HINT[order.status]}
            </p>
            {order.status === 'RESERVED' && order.reservedUntil && <Countdown until={order.reservedUntil} />}
            <div className="mt-5 flex flex-wrap items-baseline justify-between gap-2 border-t border-line pt-4">
              <span className="text-muted">Сумма · {order.quantity} шт.</span>
              <span data-testid="order-total" className="text-2xl font-extrabold tabular-nums">
                {order.totalKzt == null ? '—' : money(order.totalKzt)}
              </span>
            </div>
          </section>

          <section className="panel">
            <h2 className="mb-5 text-2xl">Как движется заказ</h2>
            <SagaTimeline order={order} />
          </section>
        </div>

        <div className="space-y-5">
          <Payment order={order} onChange={refresh} />
          <section className="panel flex flex-wrap items-center gap-5">
            <Photo slug={bouquet?.slug} category={bouquet?.category} className="h-28 w-24 rounded-xl" />
            <div className="min-w-44 flex-1 text-sm leading-relaxed">
              <p className="font-bold">
                {order.recipientName} · {order.phone}
              </p>
              <p>{order.address}</p>
              <p className="text-muted">Доставка {day(order.deliveryDate)}</p>
              {order.cardMessage && <p className="mt-1 font-display text-lg italic">«{order.cardMessage}»</p>}
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
