import { useEffect, useState, type FormEvent } from 'react';
import { api, ApiError, errorText, florist } from './api';
import { usePolling } from './hooks';
import type { StockRow } from './types';

export function Florist() {
  const [signedIn, setSignedIn] = useState(() => !!florist.token());
  const [notice, setNotice] = useState('');

  return signedIn ? (
    <Stock
      onExit={(reason) => {
        florist.logout();
        setNotice(reason);
        setSignedIn(false);
      }}
    />
  ) : (
    <Login notice={notice} onDone={() => setSignedIn(true)} />
  );
}

function Login({ notice, onDone }: { notice: string; onDone: () => void }) {
  const [error, setError] = useState(notice);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fields = new FormData(e.currentTarget);
    setBusy(true);
    setError('');
    try {
      await florist.login(String(fields.get('username')), String(fields.get('password')));
      onDone();
    } catch (err) {
      setError(err instanceof ApiError && err.status === 401 ? 'Неверный логин или пароль.' : errorText(err));
      setBusy(false);
    }
  }

  return (
    <form onSubmit={submit} className="panel mx-auto my-12 w-[calc(100%-2.5rem)] max-w-sm space-y-4">
      <h1 className="text-4xl text-emerald">Вход флориста</h1>
      <label className="block text-sm font-bold">
        Логин
        <input name="username" data-testid="florist-username" autoComplete="username" required className="input mt-1" />
      </label>
      <label className="block text-sm font-bold">
        Пароль
        <input name="password" type="password" data-testid="florist-password" autoComplete="current-password" required className="input mt-1" />
      </label>
      {error && (
        <p role="alert" className="alert">
          {error}
        </p>
      )}
      <button type="submit" data-testid="florist-login" disabled={busy} className="btn btn-primary w-full">
        {busy ? 'Входим…' : 'Войти'}
      </button>
    </form>
  );
}

const loadStock = () => api<StockRow[]>('/api/admin/stock', { auth: 'florist' });
const expired = (e: unknown) => e instanceof ApiError && (e.status === 401 || e.status === 403);

function Stock({ onExit }: { onExit: (reason: string) => void }) {
  const { data, error, refresh } = usePolling(loadStock, 2000);
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null);
  const sessionLost = expired(error?.cause);
  useEffect(() => {
    if (sessionLost) onExit('Сессия истекла, войдите снова.');
  }, [sessionLost]);

  async function change(path: string, method: string, body: unknown, success: string) {
    setMessage(null);
    try {
      await api(path, { method, body, auth: 'florist' });
      setMessage({ ok: true, text: success });
      return true;
    } catch (e) {
      if (expired(e)) onExit('Сессия истекла, войдите снова.');
      const stale = e instanceof ApiError && e.code === 'stale-version';
      setMessage({
        ok: false,
        text: stale ? 'Цену уже изменили, пока вы редактировали. Мы обновили таблицу — проверьте цену и повторите.' : errorText(e),
      });
      return stale;
    } finally {
      refresh();
    }
  }

  return (
    <div className="shell py-10">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h1 className="text-4xl text-emerald sm:text-5xl">Склад</h1>
        <button type="button" onClick={() => onExit('')} className="btn btn-ghost">
          Выйти
        </button>
      </div>
      <div aria-live="polite" className="sticky top-2 z-10">
        {message && (
          <p className={message.ok ? 'mt-4 rounded-2xl border border-ok/30 bg-sage px-4 py-3 text-sm font-semibold text-ok' : 'alert mt-4'}>
            {message.text}
          </p>
        )}
        {error && !sessionLost && <p className="alert mt-4">{error.text}</p>}
      </div>
      {!data && !error && <p className="mt-6 text-muted">Загружаем остатки…</p>}
      {data && (
        <table className="mt-6 block w-full lg:table lg:border-separate lg:border-spacing-0 lg:overflow-hidden lg:rounded-3xl lg:border lg:border-line lg:bg-card">
          <thead className="hidden text-left text-sm text-muted lg:table-header-group">
            <tr>
              {['Букет', 'Свободно', 'В брони', 'Продано', 'Пополнить', 'Цена, ₸'].map((h) => (
                <th key={h} scope="col" className="border-b border-line p-3 font-bold">
                  {h}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="grid gap-3 md:grid-cols-2 lg:table-row-group">
            {data.map((row) => (
              <Row key={row.bouquetId} row={row} change={change} />
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}

interface RowProps {
  row: StockRow;
  change: (path: string, method: string, body: unknown, success: string) => Promise<boolean>;
}

function Row({ row, change }: RowProps) {
  const [amount, setAmount] = useState('');
  // The version is captured when editing starts, so polling cannot hide a concurrent change.
  const [draft, setDraft] = useState<{ price: string; version: number } | null>(null);
  const [busy, setBusy] = useState(false);
  const path = `/api/admin/bouquets/${row.bouquetId}`;
  const price = draft?.price ?? String(row.priceKzt);
  const quantity = Number(amount);

  async function restock(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    if (await change(`${path}/restock`, 'POST', { quantity }, `${row.name}: пополнено на ${quantity}.`)) setAmount('');
    setBusy(false);
  }

  async function reprice(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    const body = { priceKzt: Number(price), version: draft?.version ?? row.version };
    if (await change(path, 'PATCH', body, `${row.name}: цена сохранена.`)) setDraft(null);
    setBusy(false);
  }

  const count = (label: string, value: number) => (
    <td className="block p-0 text-center lg:table-cell lg:border-b lg:border-line lg:p-3 lg:text-left">
      <span className="block text-xs font-bold text-muted lg:hidden">{label}</span>
      <span className="text-xl font-extrabold tabular-nums">{value}</span>
    </td>
  );

  return (
    <tr data-testid="stock-row" data-slug={row.slug} className="grid grid-cols-3 gap-3 rounded-3xl border border-line bg-card p-4 lg:table-row lg:p-0">
      <th scope="row" className="col-span-3 block text-left font-display text-lg lg:table-cell lg:border-b lg:border-line lg:p-3 lg:font-sans lg:text-base">
        {row.name}
      </th>
      {count('Свободно', row.available)}
      {count('В брони', row.reserved)}
      {count('Продано', row.sold)}
      <td className="col-span-3 block lg:table-cell lg:border-b lg:border-line lg:p-3">
        <form onSubmit={restock} className="flex gap-2">
          <input
            type="number"
            min={1}
            max={10000}
            required
            inputMode="numeric"
            data-testid="restock-input"
            aria-label={`Сколько добавить: ${row.name}`}
            placeholder="Кол-во"
            value={amount}
            onChange={(e) => setAmount(e.target.value)}
            className="input lg:w-24"
          />
          <button type="submit" data-testid="restock-button" disabled={busy} className="btn btn-ghost shrink-0 !px-4">
            Добавить
          </button>
        </form>
      </td>
      <td className="col-span-3 block lg:table-cell lg:border-b lg:border-line lg:p-3">
        <form onSubmit={reprice} className="flex flex-wrap gap-2">
          <span aria-hidden="true" className="w-full text-xs font-bold text-muted lg:hidden">Цена, ₸</span>
          <input
            type="number"
            min={1}
            required
            inputMode="numeric"
            data-testid="price-input"
            aria-label={`Цена в тенге: ${row.name}`}
            value={price}
            onChange={(e) => setDraft({ price: e.target.value, version: draft?.version ?? row.version })}
            className="input flex-1 lg:w-28 lg:flex-none"
          />
          <button type="submit" data-testid="price-button" disabled={busy} className="btn btn-ghost shrink-0 !px-4">
            Сохранить
          </button>
        </form>
      </td>
    </tr>
  );
}
