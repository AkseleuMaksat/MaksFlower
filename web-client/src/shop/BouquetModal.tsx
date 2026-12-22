import { money } from '../format';
import type { Bouquet } from '../types';
import { CloseButton, Dialog } from '../ui/Dialog';
import { Photo } from '../ui/Photo';
import { StockBadge } from '../ui/StockBadge';
import { CARE } from './care';
import { OCCASIONS } from './catalogFilter';

export function BouquetModal({ bouquet: b, onClose, onOrder }: { bouquet: Bouquet; onClose: () => void; onOrder: () => void }) {
  const occasions = OCCASIONS.filter(([id]) => b.occasions?.includes(id)).map(([, label]) => label);
  return (
    <Dialog variant="modal" testid="bouquet-modal" labelledBy="bouquet-title" onClose={onClose}>
      <div className="relative grid md:grid-cols-2">
        <CloseButton onClick={onClose} className="absolute top-3 right-3 z-10" />
        <Photo slug={b.slug} category={b.category} alt={b.name} eager className="aspect-square w-full md:aspect-auto md:h-full md:min-h-[34rem]" />
        <div className="space-y-5 p-6 sm:p-9">
          <div>
            <StockBadge available={b.available} />
            <h2 id="bouquet-title" className="mt-2 pr-8 text-4xl leading-none text-emerald">
              {b.name}
            </h2>
            <p className="mt-3 leading-relaxed text-muted">{b.description}</p>
          </div>
          {b.composition && (
            <div>
              <h3 className="text-xl">Состав</h3>
              <p className="mt-1 text-sm leading-relaxed">{b.composition}</p>
            </div>
          )}
          <div>
            <h3 className="text-xl">Как ухаживать</h3>
            <ul className="mt-2 space-y-1.5 text-sm leading-relaxed text-muted">
              {CARE[b.category].map((line) => (
                <li key={line} className="border-l-2 border-line pl-3">
                  {line}
                </li>
              ))}
            </ul>
          </div>
          {occasions.length > 0 && <p className="text-sm text-muted">Подойдёт: {occasions.join(' · ').toLowerCase()}</p>}
          <div className="flex flex-wrap items-center justify-between gap-4 border-t border-line pt-5">
            <span className="text-2xl font-extrabold tabular-nums">{money(b.priceKzt)}</span>
            <button type="button" data-testid="order-now" disabled={b.available === 0} onClick={onOrder} className="btn btn-primary !px-9">
              {b.available === 0 ? 'Распродано' : 'Заказать'}
            </button>
          </div>
        </div>
      </div>
    </Dialog>
  );
}
