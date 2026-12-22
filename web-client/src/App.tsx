import { Chat } from './Chat';
import { AiStats } from './pages/AiStats';
import { Florist } from './pages/Florist';
import { OrderPage } from './pages/OrderPage';
import { Orders } from './pages/Orders';
import { Shop } from './pages/Shop';
import { Link, usePath } from './router';

const NAV = [
  ['/', 'Витрина'],
  ['/orders', 'Мои заказы'],
  ['/florist', 'Флористу'],
  ['/ai', 'AI & Tokens'],
];

export function App() {
  const path = usePath();
  const orderId = /^\/orders\/([^/]+)\/?$/.exec(path)?.[1];

  let page;
  if (orderId) page = <OrderPage key={orderId} id={orderId} />;
  else if (path.startsWith('/orders')) page = <Orders />;
  else if (path.startsWith('/florist')) page = <Florist />;
  else if (path === '/ai' || path === '/ai/') page = <AiStats />;
  else page = <Shop />;

  const customer = !path.startsWith('/florist');

  return (
    <div className="flex min-h-dvh flex-col">
      <header className="border-b border-line bg-paper">
        <div className="mx-auto flex w-full max-w-6xl flex-wrap items-center justify-between gap-x-4 px-4 py-2 sm:px-6 sm:py-3">
          <Link to="/" className="flex min-h-11 items-center gap-2 font-display text-2xl font-bold text-plum">
            <img src="/favicon.svg" alt="" width="30" height="30" />
            MaksFlower
          </Link>
          <nav aria-label="Основное меню" className="-mx-2 flex flex-wrap">
            {NAV.map(([to, label]) => {
              const active = to === '/' ? path === '/' : path.startsWith(to);
              return (
                <Link
                  key={to}
                  to={to}
                  aria-current={active ? 'page' : undefined}
                  className="flex min-h-11 items-center px-3 text-sm font-bold text-muted underline-offset-8 hover:text-plum aria-[current=page]:text-plum aria-[current=page]:underline aria-[current=page]:decoration-2"
                >
                  {label}
                </Link>
              );
            })}
          </nav>
        </div>
      </header>
      <main className="mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:px-6 sm:py-10">{page}</main>
      {/* Extra bottom room: the last button on a page can be scrolled out from under the chat button. */}
      <footer className={`border-t border-line px-4 pt-5 text-center text-sm text-muted ${customer ? 'pb-24' : 'pb-5'}`}>
        Учебный магазин: деньги и доставка ненастоящие.
      </footer>
      {customer && <Chat />}
    </div>
  );
}
