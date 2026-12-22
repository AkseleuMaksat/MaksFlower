import { RotateCcw } from 'lucide-react';
import { Photo } from '../ui/Photo';
import { ChatView } from './ChatView';
import type { Conversation } from './useConversation';

const SKILLS = [
  ['Ищет и проверяет', 'Подбирает букеты под бюджет и смотрит настоящий остаток на складе.'],
  ['Отвечает по правилам магазина', 'Доставка, уход и замена берутся из базы знаний, с указанием источника.'],
  ['Оформляет только с согласия', 'Сначала карточка заказа, потом ваше «да». Платите вы сами на странице заказа.'],
];

export function AiPage({ chat }: { chat: Conversation }) {
  return (
    <div className="shell grid gap-10 py-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.5fr)] lg:py-10">
      <aside className="max-lg:hidden">
        <p className="eyebrow">Консультант бутика</p>
        <h1 className="mt-3 text-6xl leading-[0.95] text-emerald">Флорист, который не выдумывает</h1>
        <dl className="mt-8 space-y-5">
          {SKILLS.map(([title, text]) => (
            <div key={title} className="border-l border-rose pl-4">
              <dt className="font-display text-xl font-semibold">{title}</dt>
              <dd className="mt-1 text-sm leading-relaxed text-muted">{text}</dd>
            </div>
          ))}
        </dl>
        <Photo slug="garden-mix" className="mt-8 aspect-[16/10] rounded-2xl" />
      </aside>
      <section aria-labelledby="ai-page-title" className="flex h-[calc(100dvh-12.5rem)] min-h-[28rem] flex-col overflow-hidden rounded-3xl border border-line bg-paper shadow-soft lg:h-[calc(100dvh-10rem)]">
        <header className="flex items-center justify-between gap-3 border-b border-line bg-card px-4 py-2 sm:px-5">
          <h2 id="ai-page-title" className="text-2xl text-emerald">
            AI-флорист
          </h2>
          <button type="button" onClick={chat.reset} disabled={chat.messages.length === 0} className="btn btn-ghost !px-4">
            <RotateCcw aria-hidden="true" className="size-4" />
            Новый разговор
          </button>
        </header>
        <ChatView chat={chat} />
      </section>
    </div>
  );
}
