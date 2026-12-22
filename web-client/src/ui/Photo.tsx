import { useState } from 'react';
import type { Category } from '../types';
import { BouquetArt } from './BouquetArt';

/** A local photo with a skeleton while loading and the drawn bouquet if it cannot be shown. */
export function Photo({ slug, category, alt = '', className = '', eager }: { slug?: string; category?: Category; alt?: string; className?: string; eager?: boolean }) {
  const [state, setState] = useState<'loading' | 'ready' | 'broken'>('loading');

  if (!slug || state === 'broken') return <BouquetArt slug={slug} category={category} className={className} />;
  return (
    <span className={`relative block overflow-hidden bg-blush ${className}`}>
      {state === 'loading' && <span aria-hidden="true" className="skeleton absolute inset-0 rounded-none" />}
      <img
        src={`/bouquets/${slug}.webp`}
        alt={alt}
        width={900}
        height={1125}
        loading={eager ? 'eager' : 'lazy'}
        onLoad={() => setState('ready')}
        onError={() => setState('broken')}
        className={`size-full object-cover transition-[opacity,transform] duration-700 ease-out group-hover:scale-[1.04] ${state === 'ready' ? 'opacity-100' : 'opacity-0'}`}
      />
    </span>
  );
}
