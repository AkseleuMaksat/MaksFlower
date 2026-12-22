import { useState } from 'react';
import { api } from '../api';
import { BouquetArt } from '../BouquetArt';
import { money } from '../format';
import { usePolling } from '../hooks';
import type { Bouquet, Category } from '../types';
import { OrderForm } from './OrderForm';

const CATEGORIES: [Category | null, string][] = [
  [null, 'Все'],
  ['ROSES', 'Розы'],
  ['PEONIES', 'Пионы'],
  ['TULIPS', 'Тюльпаны'],
  ['MIXED', 'Миксы'],
  ['EXOTIC', 'Экзотика'],
];

const loadCatalog = () => api<Bouquet[]>('/api/bouquets');

export function Shop() {
  const { data, error } = usePolling(loadCatalog, 2000);
  const [category, setCategory] = useState<Category | null>(null);
  const [buying, setBuying] = useState<Bouquet | null>(null);
  const shown = data?.filter((b) => !category || b.category === category);

  return (
    <>
      <h1 className="max-w-2xl text-3xl leading-tight font-bold text-plum sm:text-5xl">Букеты, которые правда есть в наличии</h1>
      <p className="mt-3 max-w-xl text-muted">Остатки обновляются на глазах. Забронированный букет ждёт оплату 10 минут.</p>

      <div role="group" aria-label="Категория" className="mt-6 flex flex-wrap gap-2">
        {CATEGORIES.map(([value, label]) => (
          <button
            key={label}
            type="button"
            aria-pressed={category === value}
            onClick={() => setCategory(value)}
            className="btn btn-ghost aria-pressed:border-plum aria-pressed:bg-plum aria-pressed:text-white"
          >
            {label}
          </button>
        ))}
      </div>

      {error && (
        <p role="alert" className="alert mt-4">
          {error.text}
          {data && ' Показываем последние известные остатки.'}
        </p>
      )}
      {!data && !error && <p className="mt-8 text-muted">Собираем витрину…</p>}
      {shown?.length === 0 && <p className="mt-8 text-muted">В этой категории пока нет букетов.</p>}

      <ul className="mt-6 grid gap-4 min-[30rem]:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
        {shown?.map((b) => (
          <li key={b.id} data-testid="bouquet-card" data-slug={b.slug} className="flex flex-col overflow-hidden rounded-3xl border border-line bg-white">
            <BouquetArt slug={b.slug} category={b.category} className={`aspect-[16/13] w-full ${b.available === 0 ? 'grayscale-75' : ''}`} />
            <div className="flex flex-1 flex-col p-4">
              <h2 className="text-xl font-bold">{b.name}</h2>
              <p className="mt-1 line-clamp-3 text-sm text-muted">{b.description}</p>
              <div className="mt-auto pt-4">
                <div className="flex flex-wrap items-baseline justify-between gap-x-2">
                  <span data-testid="bouquet-price" className="text-xl font-extrabold whitespace-nowrap tabular-nums">
                    {money(b.priceKzt)}
                  </span>
                  <span
                    data-testid="bouquet-stock"
                    className={`text-sm font-bold ${b.available > 1 ? 'text-leaf' : b.available === 1 ? 'text-berry' : 'text-muted'}`}
                  >
                    {b.available > 1 ? `Осталось ${b.available}` : b.available === 1 ? 'Последний!' : 'Раскупили'}
                  </span>
                </div>
                <button
                  type="button"
                  data-testid="buy-button"
                  disabled={b.available === 0}
                  onClick={() => setBuying(b)}
                  aria-label={`Купить: ${b.name}`}
                  className="btn btn-primary mt-3 w-full"
                >
                  Купить
                </button>
              </div>
            </div>
          </li>
        ))}
      </ul>

      {buying && <OrderForm bouquet={data?.find((b) => b.id === buying.id) ?? buying} onClose={() => setBuying(null)} />}
    </>
  );
}
