import { motion } from 'framer-motion';
import { money } from '../format';
import type { Bouquet } from '../types';
import { Photo } from '../ui/Photo';
import { StockBadge } from '../ui/StockBadge';

export function BouquetCard({ bouquet: b, onOpen, onOrder }: { bouquet: Bouquet; onOpen: () => void; onOrder: () => void }) {
  return (
    <motion.li
      layout="position"
      initial={{ opacity: 0, y: 16 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.35 }}
      data-testid="bouquet-card"
      data-slug={b.slug}
      className="flex flex-col"
    >
      <button type="button" onClick={onOpen} tabIndex={-1} aria-hidden="true" className="group block overflow-hidden rounded-2xl shadow-soft transition-shadow duration-300 hover:shadow-lift">
        <Photo slug={b.slug} category={b.category} className={`aspect-[4/5] w-full ${b.available === 0 ? 'grayscale' : ''}`} />
      </button>
      <div className="flex flex-1 flex-col pt-4">
        <StockBadge available={b.available} />
        <h3 className="mt-1.5 text-[1.35rem] leading-tight sm:text-2xl">
          <button type="button" onClick={onOpen} className="text-left hover:underline">
            {b.name}
          </button>
        </h3>
        <p className="mt-1.5 line-clamp-2 text-sm leading-relaxed text-muted">{b.composition ?? b.description}</p>
        <div className="mt-auto flex flex-wrap items-center justify-between gap-x-3 gap-y-2 pt-4">
          <span data-testid="bouquet-price" className="text-lg font-extrabold whitespace-nowrap tabular-nums">
            {money(b.priceKzt)}
          </span>
          <button
            type="button"
            data-testid="order-now"
            disabled={b.available === 0}
            onClick={onOrder}
            aria-label={`Заказать: ${b.name}`}
            className="btn btn-ghost !min-h-10 !px-5 enabled:hover:bg-emerald enabled:hover:text-on-emerald"
          >
            Заказать
          </button>
        </div>
      </div>
    </motion.li>
  );
}
