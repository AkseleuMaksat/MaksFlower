export function StockBadge({ available, className = '' }: { available: number; className?: string }) {
  const [tone, dot, text] =
    available > 5
      ? ['text-ok', 'bg-ok', `В наличии: ${available}`]
      : available > 0
        ? ['text-rose-ink', 'bg-rose', `Осталось ${available} шт.`]
        : ['text-muted', 'bg-muted', 'Распродано'];
  return (
    <span data-testid="stock-badge" className={`inline-flex items-center gap-1.5 text-xs font-bold whitespace-nowrap ${tone} ${className}`}>
      <span aria-hidden="true" className={`size-1.5 rounded-full ${dot}`} />
      {text}
    </span>
  );
}
