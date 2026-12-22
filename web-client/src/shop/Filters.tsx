import { Search, X } from 'lucide-react';
import { money } from '../format';
import { NO_FILTER, OCCASIONS, type Filter } from './catalogFilter';

export function Filters({ value, onChange, prices }: { value: Filter; onChange: (f: Filter) => void; prices: [number, number] }) {
  const [min, max] = prices;
  const changed = value !== NO_FILTER;
  const set = (part: Partial<Filter>) => onChange({ ...value, ...part });

  return (
    <div className="space-y-4 border-y border-line py-5">
      <div className="grid gap-4 md:grid-cols-[minmax(0,1.3fr)_minmax(0,1fr)_auto] md:items-center md:gap-8">
        <label className="relative block">
          <span className="sr-only">Поиск по названию и составу</span>
          <Search aria-hidden="true" className="pointer-events-none absolute top-1/2 left-4 size-4 -translate-y-1/2 text-muted" />
          <input
            type="search"
            data-testid="search"
            placeholder="Пионы, эвкалипт, ранункулюсы…"
            value={value.query}
            onChange={(e) => set({ query: e.target.value })}
            className="input !rounded-full !pl-11"
          />
        </label>
        <label className="block text-sm">
          <span className="flex justify-between gap-3">
            <span className="text-muted">Цена</span>
            <span className="font-bold tabular-nums">до {money(value.maxPrice ?? max)}</span>
          </span>
          <input
            type="range"
            data-testid="price-range"
            min={min}
            max={max}
            step={1000}
            value={value.maxPrice ?? max}
            onChange={(e) => set({ maxPrice: Number(e.target.value) >= max ? null : Number(e.target.value) })}
            className="block h-11 w-full accent-emerald md:h-8"
          />
        </label>
        <label className="flex min-h-11 cursor-pointer items-center gap-3 text-sm font-semibold">
          <input type="checkbox" role="switch" data-testid="in-stock-only" checked={value.inStock} onChange={(e) => set({ inStock: e.target.checked })} className="peer sr-only" />
          <span
            aria-hidden="true"
            className="relative h-6 w-10 shrink-0 rounded-full bg-[#8d857c] transition-colors peer-checked:bg-emerald peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-rose after:absolute after:top-0.5 after:left-0.5 after:size-5 after:rounded-full after:bg-white after:transition-transform peer-checked:after:translate-x-4"
          />
          Только в наличии
        </label>
      </div>
      <div role="group" aria-label="Повод" className="flex flex-wrap items-center gap-2">
        {OCCASIONS.map(([id, label]) => (
          <button
            key={id}
            type="button"
            data-testid={`occasion-${id}`}
            aria-pressed={value.occasion === id}
            onClick={() => set({ occasion: value.occasion === id ? null : id })}
            className="chip"
          >
            {label}
          </button>
        ))}
        {changed && (
          <button type="button" onClick={() => onChange(NO_FILTER)} className="inline-flex min-h-10 items-center gap-1 px-3 text-sm font-semibold text-rose-ink hover:underline">
            <X aria-hidden="true" className="size-4" />
            Сбросить
          </button>
        )}
      </div>
    </div>
  );
}
