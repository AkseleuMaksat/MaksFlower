import { ArrowRight, BookOpen, ChevronDown, Wrench } from 'lucide-react';
import { useCheckout } from '../checkout/context';
import { day, money, usd } from '../format';
import { Link } from '../router';
import type { ChatDone, Draft, ToolCall } from '../types';
import { Photo } from '../ui/Photo';
import { StockBadge } from '../ui/StockBadge';
import type { Message } from './ask';

const SOURCES: Record<string, string> = {
  'delivery.md': 'Доставка',
  'care.md': 'Уход',
  'returns.md': 'Замена и возврат',
  'gift-guide.md': 'Выбор букета',
};

const STATUS: Record<string, string> = {
  OK: 'выполнено',
  CREATED: 'заказ создан',
  NOT_FOUND: 'не найдено',
  OUT_OF_STOCK: 'нет в наличии',
  MISSING_DATA: 'не хватает данных',
  NEEDS_CONFIRMATION: 'ждёт подтверждения',
  REJECTED: 'отклонено',
  UNAVAILABLE: 'сервис недоступен',
};

function ToolPlaque({ call }: { call: ToolCall }) {
  const good = call.status === 'OK' || call.status === 'CREATED';
  return (
    <details data-testid="ai-tool-call" className="group/tool rounded-xl border border-line bg-card text-xs">
      <summary className="flex min-h-10 list-none items-center gap-2 px-3 [&::-webkit-details-marker]:hidden">
        <Wrench aria-hidden="true" className="size-3.5 shrink-0 text-muted" />
        <span className="min-w-0 flex-1 truncate font-mono">{call.name}</span>
        <span className={`font-semibold ${good ? 'text-ok' : 'text-rose-ink'}`}>{STATUS[call.status] ?? call.status}</span>
        <ChevronDown aria-hidden="true" className="size-3.5 shrink-0 text-muted transition-transform group-open/tool:rotate-180" />
      </summary>
      <div className="space-y-1 border-t border-line px-3 py-2 font-mono">
        {Object.entries(call.args ?? {}).map(([key, value]) => (
          <p key={key} className="break-all">
            <span className="text-muted">{key}: </span>
            {typeof value === 'string' ? value : JSON.stringify(value)}
          </p>
        ))}
        <p className="text-muted">
          status: {call.status}
          {call.message && ` · ${call.message}`}
        </p>
      </div>
    </details>
  );
}

function DraftCard({ draft, onConfirm }: { draft: Draft; onConfirm?: () => void }) {
  return (
    <div data-testid="ai-draft" className="rounded-2xl border border-emerald bg-card p-4 shadow-soft">
      <p className="eyebrow">Проверьте заказ</p>
      <p className="mt-1 font-display text-2xl leading-tight font-semibold">
        {draft.bouquetName} × {draft.quantity}
      </p>
      <dl className="mt-3 grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
        <dt className="text-muted">Получатель</dt>
        <dd>{draft.recipientName}</dd>
        <dt className="text-muted">Телефон</dt>
        <dd>{draft.phone}</dd>
        <dt className="text-muted">Адрес</dt>
        <dd>{draft.address}</dd>
        <dt className="text-muted">Доставка</dt>
        <dd>{day(draft.deliveryDate)}</dd>
        <dt className="text-muted">Итого</dt>
        <dd className="font-extrabold tabular-nums">{money(draft.totalKzt)}</dd>
      </dl>
      {onConfirm && (
        <button type="button" data-testid="ai-confirm" onClick={onConfirm} className="btn btn-primary mt-4 w-full">
          Да, подтверждаю
        </button>
      )}
    </div>
  );
}

function Bouquets({ list }: { list: NonNullable<ChatDone['bouquets']> }) {
  const checkout = useCheckout();
  return (
    <ul className="space-y-2">
      {list.map((b) => (
        <li key={b.id} data-testid="ai-bouquet" data-slug={b.slug} className="flex items-center gap-3 rounded-2xl border border-line bg-card p-2 pr-3">
          <Photo slug={b.slug} className="h-20 w-16 shrink-0 rounded-xl" />
          <div className="min-w-0 flex-1">
            <p className="font-display text-lg leading-tight font-semibold">{b.name}</p>
            <p className="text-sm font-extrabold tabular-nums">{money(b.priceKzt)}</p>
            <StockBadge available={b.available} />
          </div>
          <button type="button" disabled={b.available === 0} onClick={() => checkout(b)} aria-label={`Оформить: ${b.name}`} className="btn btn-ghost !px-4">
            Оформить
          </button>
        </li>
      ))}
    </ul>
  );
}

/** One florist reply with everything the agent did to produce it. */
export function Answer({ message, onConfirm, onOpenOrder }: { message: Message; onConfirm?: () => void; onOpenOrder?: () => void }) {
  const done = message.done;
  const sources = [...new Set(done?.sources ?? [])];
  return (
    <div data-testid="ai-message-assistant" className="space-y-2">
      {done?.toolCalls?.map((call, i) => <ToolPlaque key={i} call={call} />)}
      <p className="w-fit max-w-[94%] rounded-2xl rounded-bl-sm border border-line bg-card px-4 py-2.5 leading-relaxed whitespace-pre-wrap">
        {message.text}
      </p>
      {sources.length > 0 && (
        <ul aria-label="Источники" className="flex flex-wrap gap-1.5">
          {sources.map((s) => (
            <li key={s} data-testid="ai-source" className="inline-flex items-center gap-1.5 rounded-full bg-sage px-3 py-1 text-xs font-semibold text-emerald">
              <BookOpen aria-hidden="true" className="size-3" />
              {SOURCES[s] ?? s}
            </li>
          ))}
        </ul>
      )}
      {!!done?.bouquets?.length && <Bouquets list={done.bouquets} />}
      {done?.awaitingConfirmation && done.draft && <DraftCard draft={done.draft} onConfirm={onConfirm} />}
      {done?.awaitingConfirmation && !done.draft && onConfirm && (
        <button type="button" data-testid="ai-confirm" onClick={onConfirm} className="btn btn-primary">
          Да, подтверждаю
        </button>
      )}
      {done?.orderId && (
        <Link to={`/orders/${done.orderId}`} data-testid="ai-order-link" onClickCapture={onOpenOrder} className="btn btn-primary">
          Открыть заказ и оплатить
          <ArrowRight aria-hidden="true" className="size-4" />
        </Link>
      )}
      {done?.usage && (
        <p className="font-mono text-[0.65rem] text-muted">
          {done.usage.promptTokens + done.usage.completionTokens} токенов · {usd(done.usage.estimatedCostUsd)}
        </p>
      )}
    </div>
  );
}
