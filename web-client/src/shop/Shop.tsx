import { useState } from 'react';
import { useCheckout } from '../checkout/context';
import { BouquetCard } from './BouquetCard';
import { BouquetModal } from './BouquetModal';
import { Filters } from './Filters';
import { apply, NO_FILTER } from './catalogFilter';
import { Hero } from './Hero';
import { useCatalog } from './useCatalog';

const GRID = 'grid grid-cols-1 gap-x-5 gap-y-10 min-[26rem]:grid-cols-2 lg:grid-cols-3 lg:gap-x-8 xl:grid-cols-4';

export function Shop() {
  const { data, error } = useCatalog();
  const [filter, setFilter] = useState(NO_FILTER);
  const [openId, setOpenId] = useState<string | null>(null);
  const checkout = useCheckout();

  const all = data?.bouquets ?? [];
  const shown = apply(all, filter);
  const open = all.find((b) => b.id === openId);
  const prices: [number, number] = all.length
    ? [Math.floor(Math.min(...all.map((b) => b.priceKzt)) / 1000) * 1000, Math.ceil(Math.max(...all.map((b) => b.priceKzt)) / 1000) * 1000]
    : [0, 100_000];

  return (
    <>
      <Hero />
      <section id="catalog" className="shell scroll-mt-4" aria-labelledby="catalog-title">
        <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
          <h2 id="catalog-title" className="text-4xl text-emerald sm:text-5xl">
            Букеты этой недели
          </h2>
          {data && (
            <p data-testid="cache-badge" title="Время ответа каталога и заголовок X-Cache" className="rounded-full border border-line px-3 py-1 font-mono text-[0.7rem] text-muted tabular-nums">
              API {data.ms} мс{data.cache && ` · CACHE ${data.cache}`}
            </p>
          )}
        </div>
        <Filters value={filter} onChange={setFilter} prices={prices} />

        {error && (
          <p role="alert" className="alert mt-5">
            {error.text}
            {data && ' Показываем последние известные остатки.'}
          </p>
        )}
        <div className="mt-8">
          {!data && !error && (
            <ul aria-label="Загружаем букеты" className={GRID}>
              {Array.from({ length: 8 }, (_, i) => (
                <li key={i} className="space-y-3">
                  <div className="skeleton aspect-[4/5] rounded-2xl" />
                  <div className="skeleton h-6 w-3/4" />
                  <div className="skeleton h-4 w-1/2" />
                </li>
              ))}
            </ul>
          )}
          {data && shown.length === 0 && (
            <div className="py-16 text-center">
              <p className="font-display text-3xl">Такого букета пока нет</p>
              <p className="mt-2 text-muted">Попробуйте другой повод или поднимите цену.</p>
              <button type="button" onClick={() => setFilter(NO_FILTER)} className="btn btn-primary mt-6">
                Сбросить фильтры
              </button>
            </div>
          )}
          <ul className={GRID}>
            {shown.map((b) => (
              <BouquetCard key={b.id} bouquet={b} onOpen={() => setOpenId(b.id)} onOrder={() => checkout(b)} />
            ))}
          </ul>
        </div>
      </section>
      {open && (
        <BouquetModal
          bouquet={open}
          onClose={() => setOpenId(null)}
          onOrder={() => {
            setOpenId(null);
            checkout(open);
          }}
        />
      )}
    </>
  );
}
