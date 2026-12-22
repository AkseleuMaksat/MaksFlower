import { FlaskConical, Flower2, Package, Sparkles, type LucideIcon } from 'lucide-react';
import { lazy, Suspense, useState } from 'react';
import { AiPage } from './ai/AiPage';
import { ChatWidget } from './ai/ChatWidget';
import { useConversation } from './ai/useConversation';
import { CheckoutDrawer } from './checkout/CheckoutDrawer';
import { CheckoutContext } from './checkout/context';
import { Florist } from './Florist';
import { OrderPage } from './order/OrderPage';
import { Orders } from './order/Orders';
import { Link, usePath } from './router';
import { Shop } from './shop/Shop';
import type { CheckoutItem } from './types';
import { Toasts } from './ui/toast';

// The lab carries the chart library: customers never download it.
const Lab = lazy(() => import('./lab/Lab'));

const NAV: [to: string, label: string, short: string, icon: LucideIcon][] = [
  ['/', 'Каталог', 'Каталог', Flower2],
  ['/orders', 'Мои заказы', 'Заказы', Package],
  ['/ai', 'AI-флорист', 'AI-флорист', Sparkles],
  ['/lab', 'System & AI Lab', 'AI Lab', FlaskConical],
];

export function App() {
  const path = usePath();
  const chat = useConversation();
  const [buying, setBuying] = useState<CheckoutItem | null>(null);

  const orderId = /^\/orders\/([^/]+)\/?$/.exec(path)?.[1];
  const section = '/' + (path.split('/')[1] ?? '');
  const lab = section === '/lab';

  let page;
  if (orderId) page = <OrderPage key={orderId} id={orderId} />;
  else if (section === '/orders') page = <Orders />;
  else if (section === '/florist') page = <Florist />;
  else if (section === '/ai') page = <AiPage chat={chat} />;
  else if (lab)
    page = (
      <Suspense fallback={<div className="shell py-12"><div aria-label="Загружаем лабораторию" className="skeleton h-72" /></div>}>
        <Lab />
      </Suspense>
    );
  else page = <Shop />;

  return (
    <CheckoutContext.Provider value={setBuying}>
      <div className={`flex min-h-dvh flex-col bg-paper text-ink ${lab ? 'lab' : ''}`}>
        <header className="border-b border-line">
          <div className="shell flex min-h-18 items-center justify-between gap-4">
            <Link to="/" className="flex min-h-11 items-center gap-2 font-display text-[1.7rem] font-semibold tracking-tight text-emerald">
              <Flower2 aria-hidden="true" strokeWidth={1.4} className="size-7 text-rose" />
              MaksFlower
            </Link>
            {/* One menu: inline from tablets up, a bottom tab bar on phones. */}
            <nav
              aria-label="Основное меню"
              className="fixed inset-x-0 bottom-0 z-40 grid grid-cols-4 border-t border-line bg-card pb-[env(safe-area-inset-bottom)] md:static md:flex md:gap-1 md:border-0 md:bg-transparent md:pb-0"
            >
              {NAV.map(([to, label, short, Icon]) => (
                <Link
                  key={to}
                  to={to}
                  aria-label={label}
                  aria-current={section === to ? 'page' : undefined}
                  className="flex min-h-16 flex-col items-center justify-center gap-1 text-[0.7rem] font-semibold text-muted hover:text-ink aria-[current=page]:text-emerald md:min-h-11 md:flex-row md:rounded-full md:px-4 md:text-sm md:aria-[current=page]:bg-sage"
                >
                  <Icon aria-hidden="true" className="size-5 md:hidden" />
                  <span className="md:hidden">{short}</span>
                  <span className="max-md:hidden">{label}</span>
                </Link>
              ))}
            </nav>
          </div>
        </header>
        <main className="flex-1">{page}</main>
        {section !== '/ai' && (
          <footer className="mt-16 border-t border-line pb-36 text-sm text-muted md:pb-24">
            <div className="shell flex flex-wrap items-center justify-between gap-3 pt-8">
              <p>
                <span className="font-display text-xl font-semibold text-emerald">MaksFlower</span> · Учебный магазин: деньги и доставка ненастоящие.
              </p>
              <Link to="/florist" className="inline-flex min-h-11 items-center font-semibold underline-offset-4 hover:text-ink hover:underline">
                Вход для флориста
              </Link>
            </div>
          </footer>
        )}
        {section !== '/ai' && section !== '/florist' && !lab && <ChatWidget chat={chat} />}
        {buying && <CheckoutDrawer key={buying.id} item={buying} onClose={() => setBuying(null)} />}
        <Toasts />
      </div>
    </CheckoutContext.Provider>
  );
}
