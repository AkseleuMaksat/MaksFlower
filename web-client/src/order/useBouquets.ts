import { useEffect, useState } from 'react';
import { api } from '../api';
import type { Bouquet } from '../types';

/** Only for pictures and names next to orders; the pages work without it. */
export function useBouquets() {
  const [list, setList] = useState<Bouquet[]>([]);
  useEffect(() => {
    api<Bouquet[]>('/api/bouquets').then(setList, () => {});
  }, []);
  return list;
}
