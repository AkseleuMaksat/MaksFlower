import type { Bouquet, Occasion } from '../types';

export const OCCASIONS: [Occasion, string][] = [
  ['BIRTHDAY', 'День рождения'],
  ['ROMANCE', 'Романтика'],
  ['MARCH_8', '8 Марта'],
  ['JUST_BECAUSE', 'Без повода'],
];

export interface Filter {
  query: string;
  occasion: Occasion | null;
  /** null — no upper limit yet. */
  maxPrice: number | null;
  inStock: boolean;
}

export const NO_FILTER: Filter = { query: '', occasion: null, maxPrice: null, inStock: false };

const plain = (s: string) => s.toLowerCase().replaceAll('ё', 'е');

export function apply(list: Bouquet[], f: Filter): Bouquet[] {
  const query = plain(f.query.trim());
  return list.filter(
    (b) =>
      (!query || plain(`${b.name} ${b.composition ?? ''}`).includes(query)) &&
      (!f.occasion || b.occasions?.includes(f.occasion)) &&
      (f.maxPrice === null || b.priceKzt <= f.maxPrice) &&
      (!f.inStock || b.available > 0),
  );
}
