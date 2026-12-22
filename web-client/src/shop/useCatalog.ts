import { call } from '../api';
import { usePolling } from '../hooks';
import type { Bouquet } from '../types';

interface Catalog {
  bouquets: Bouquet[];
  ms: number;
  cache: string | null;
}

async function load(): Promise<Catalog> {
  const started = performance.now();
  const { data, headers } = await call<Bouquet[]>('/api/bouquets');
  return { bouquets: data, ms: Math.round(performance.now() - started), cache: headers.get('X-Cache') };
}

/** Live stock: asks every two seconds while the tab is visible. */
export const useCatalog = () => usePolling(load, 2000);
