import { ChevronRight } from 'lucide-react';
import { api } from '../api';
import { day, money, STATUS_COLOR, STATUS_LABEL } from '../format';
import { usePolling } from '../hooks';
import { Link } from '../router';
import type { Order } from '../types';
import { Photo } from '../ui/Photo';
import { useBouquets } from './useBouquets';

const loadOrders = () => api<Order[]>('/api/orders', { auth: 'guest' });

export function Orders() {
  const { data, error } = usePolling(loadOrders, 3000);
  const catalog = useBouquets();

  return (
    <div className="shell max-w-3xl py-10 sm:py-14">
      <h1 className="text-5xl text-emerald">Мои заказы</h1>
      <p className="mt-2 text-muted">Последние 20 заказов этого браузера.</p>
      {error && (
        <p role="alert" className="alert mt-4">
          {error.text}
        </p>
      )}
      {!data && !error && (
        <div aria-label="Загружаем заказы" className="mt-8 space-y-3">
          <div className="skeleton h-28 rounded-2xl" />
          <div className="skeleton h-28 rounded-2xl" />
        </div>
      )}
      {data?.length === 0 && (
        <div className="panel mt-8 py-12 text-center">
          <p className="font-display text-3xl">Заказов пока нет</p>
          <Link to="/" className="btn btn-primary mt-5">
            Выбрать букет
          </Link>
        </div>
      )}
      <ul className="mt-8 space-y-3">
        {data?.map((o) => {
          const bouquet = catalog.find((b) => b.id === o.bouquetId);
          return (
            <li key={o.id}>
              <Link to={`/orders/${o.id}`} className="group flex items-center gap-4 rounded-2xl border border-line bg-card p-3 shadow-soft transition-colors hover:border-emerald">
                <Photo slug={bouquet?.slug} category={bouquet?.category} className="h-24 w-20 shrink-0 rounded-xl" />
                <span className="flex min-w-0 flex-1 flex-wrap items-center justify-between gap-x-4 gap-y-1">
                  <span>
                    <span className="block font-display text-2xl leading-tight font-semibold">{o.bouquetName ?? bouquet?.name ?? 'Букет'}</span>
                    <span className="block text-sm text-muted">
                      {o.quantity} шт. · доставка {day(o.deliveryDate)}
                    </span>
                    <span className="block font-mono text-xs text-muted">№ {o.id.slice(0, 8)}</span>
                  </span>
                  <span className="sm:text-right">
                    <span className={`block text-sm font-bold ${STATUS_COLOR[o.status]}`}>{STATUS_LABEL[o.status]}</span>
                    {o.totalKzt != null && <span className="block text-sm tabular-nums">{money(o.totalKzt)}</span>}
                  </span>
                </span>
                <ChevronRight aria-hidden="true" className="size-5 shrink-0 text-muted" />
              </Link>
            </li>
          );
        })}
      </ul>
    </div>
  );
}
