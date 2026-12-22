import { useEffect, useState } from 'react';
import { api } from '../api';
import { BouquetArt } from '../BouquetArt';
import { day, money, STATUS_LABEL } from '../format';
import { usePolling } from '../hooks';
import { Link } from '../router';
import type { Bouquet, Order } from '../types';
import { STATUS_COLOR } from './OrderPage';

const loadOrders = () => api<Order[]>('/api/orders', { auth: 'guest' });

export function Orders() {
  const { data, error } = usePolling(loadOrders, 3000);
  const [catalog, setCatalog] = useState<Bouquet[]>([]);
  useEffect(() => {
    api<Bouquet[]>('/api/bouquets').then(setCatalog, () => {});
  }, []);

  return (
    <>
      <h1 className="text-3xl font-bold text-plum sm:text-4xl">Мои заказы</h1>
      <p className="mt-2 text-muted">Последние 20 заказов этого браузера.</p>
      {error && (
        <p role="alert" className="alert mt-4">
          {error.text}
        </p>
      )}
      {!data && !error && <p className="mt-6 text-muted">Загружаем…</p>}
      {data?.length === 0 && (
        <div className="panel mt-6">
          <p>Заказов пока нет.</p>
          <Link to="/" className="btn btn-primary mt-4">
            Выбрать букет
          </Link>
        </div>
      )}
      <ul className="mt-6 max-w-3xl space-y-3">
        {data?.map((o) => {
          const bouquet = catalog.find((b) => b.id === o.bouquetId);
          return (
            <li key={o.id}>
              <Link to={`/orders/${o.id}`} className="flex items-center gap-4 rounded-3xl border border-line bg-white p-3 hover:border-berry">
                <BouquetArt slug={bouquet?.slug} category={bouquet?.category} className="size-20 shrink-0 rounded-2xl" />
                <span className="flex min-w-0 flex-1 flex-wrap items-center justify-between gap-x-4 gap-y-1">
                  <span>
                    <span className="block font-bold">{o.bouquetName ?? bouquet?.name ?? 'Букет'}</span>
                    <span className="block text-sm text-muted">
                      {o.quantity} шт. · доставка {day(o.deliveryDate)}
                    </span>
                  </span>
                  <span className="sm:text-right">
                    <span className={`block font-bold ${STATUS_COLOR[o.status]}`}>{STATUS_LABEL[o.status]}</span>
                    {o.totalKzt != null && <span className="block text-sm tabular-nums">{money(o.totalKzt)}</span>}
                  </span>
                </span>
              </Link>
            </li>
          );
        })}
      </ul>
    </>
  );
}
