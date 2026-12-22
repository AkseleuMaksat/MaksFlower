import { ArrowRight, CircleCheck, Minus, Plus, RotateCw } from 'lucide-react';
import { useRef, useState, type FormEvent } from 'react';
import { api, ApiError, errorText } from '../api';
import { money } from '../format';
import { navigate } from '../router';
import type { CheckoutItem, NewOrder, Order } from '../types';
import { CloseButton, Dialog } from '../ui/Dialog';
import { Photo } from '../ui/Photo';
import { toast } from '../ui/toast';
import { uuid } from '../uuid';
import { Field } from './Field';
import { localDate, readOrder, validate, type Errors } from './order';

const post = (body: NewOrder, key: string) => api<Order>('/api/orders', { method: 'POST', auth: 'guest', body, idempotencyKey: key });

export function CheckoutDrawer({ item, onClose }: { item: CheckoutItem; onClose: () => void }) {
  // The same data keeps its key, so a retry cannot create a second order; changed data gets a new one.
  const [key, setKey] = useState(uuid);
  const sentBody = useRef<string | null>(null);
  const [quantity, setQuantity] = useState(1);
  const [errors, setErrors] = useState<Errors>({});
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState<{ id: string; body: NewOrder } | null>(null);
  const [resent, setResent] = useState('');

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const order = readOrder(item.id, new FormData(form));
    const invalid = validate(order);
    setErrors(invalid);
    setMessage('');
    const first = Object.keys(invalid)[0];
    if (first) {
      (form.elements.namedItem(first) as HTMLElement | null)?.focus();
      return;
    }
    const body = JSON.stringify(order);
    const orderKey = sentBody.current !== null && sentBody.current !== body ? uuid() : key;
    sentBody.current = body;
    setKey(orderKey);
    setBusy(true);
    try {
      const created = await post(order, orderKey);
      setDone({ id: created.id, body: order });
      toast('Заказ принят, склад проверяет остаток');
    } catch (err) {
      if (err instanceof ApiError && err.code === 'idempotency-key-reused') {
        setKey(uuid());
        sentBody.current = null;
        setMessage('Прошлая отправка уже могла дойти — проверьте «Мои заказы». Чтобы оформить ещё один заказ, нажмите кнопку снова.');
      } else {
        if (err instanceof ApiError) setErrors(err.errors);
        setMessage(errorText(err));
      }
    }
    setBusy(false);
  }

  async function resend() {
    if (!done) return;
    setBusy(true);
    setResent('');
    try {
      const { id } = await post(done.body, key);
      setResent(id === done.id ? `Вернулся тот же заказ ${id} — дубль не создан.` : `Внимание: создан другой заказ ${id}.`);
    } catch (err) {
      setResent(errorText(err));
    }
    setBusy(false);
  }

  const details = (
    <details data-testid="idempotency-details" className="rounded-xl border border-line bg-card px-4 text-sm">
      <summary className="min-h-11 content-center font-semibold">Технические детали</summary>
      <div className="space-y-3 pb-4">
        <p className="text-muted">Idempotency-Key этого заказа. Сервер по нему узнаёт повтор и не создаёт второй заказ.</p>
        <p data-testid="idempotency-key" className="rounded-lg bg-sage px-3 py-2 font-mono text-xs break-all">
          {key}
        </p>
        <button type="button" data-testid="resend-same-key" disabled={!done || busy} onClick={resend} className="btn btn-ghost w-full">
          <RotateCw aria-hidden="true" className="size-4" />
          Отправить повторно с тем же ключом
        </button>
        {!done && <p className="text-xs text-muted">Кнопка заработает после первой успешной отправки.</p>}
        <p data-testid="resend-result" aria-live="polite" className={resent ? 'rounded-lg bg-sage px-3 py-2 font-mono text-xs break-all text-ok' : ''}>
          {resent}
        </p>
      </div>
    </details>
  );

  return (
    <Dialog variant="drawer" testid="checkout-drawer" labelledBy="checkout-title" onClose={onClose}>
      <div className="p-5 sm:p-7">
        <div className="flex items-start justify-between gap-4">
          <h2 id="checkout-title" className="text-4xl leading-none text-emerald">
            {done ? 'Заказ принят' : 'Оформление'}
          </h2>
          <CloseButton onClick={onClose} />
        </div>
        <div className="mt-5 flex items-center gap-4 border-b border-line pb-5">
          <Photo slug={item.slug} eager className="h-24 w-20 shrink-0 rounded-xl" />
          <div className="min-w-0">
            <p className="font-display text-2xl leading-tight font-semibold">{item.name}</p>
            <p className="mt-1 text-sm text-muted tabular-nums">{money(item.priceKzt)} за букет</p>
          </div>
        </div>

        {done ? (
          <div className="mt-6 space-y-4">
            <p className="flex items-start gap-3">
              <CircleCheck aria-hidden="true" className="mt-0.5 size-6 shrink-0 text-ok" />
              <span>Мы приняли заказ. Откройте его, чтобы увидеть бронь и оплатить.</span>
            </p>
            <p className="font-mono text-xs break-all text-muted">№ {done.id}</p>
            <button
              type="button"
              data-testid="open-order"
              onClick={() => {
                onClose();
                navigate(`/orders/${done.id}`);
              }}
              className="btn btn-primary min-h-13 w-full"
            >
              Открыть заказ и оплатить
              <ArrowRight aria-hidden="true" className="size-4" />
            </button>
            {details}
          </div>
        ) : (
          <form
            data-testid="order-form"
            onSubmit={submit}
            // A field stops complaining as soon as the customer edits it.
            onInput={(e) => setErrors(({ [(e.target as HTMLInputElement).name]: _, ...rest }) => rest)} noValidate className="mt-5 space-y-4">
            <div className="flex items-center justify-between gap-4">
              <span id="quantity-label" className="text-sm font-bold">
                Количество
              </span>
              <div className="flex items-center gap-1">
                <button type="button" aria-label="Меньше" disabled={quantity <= 1} onClick={() => setQuantity(quantity - 1)} className="btn btn-ghost btn-icon">
                  <Minus aria-hidden="true" className="size-4" />
                </button>
                <input name="quantity" data-testid="field-quantity" aria-labelledby="quantity-label" inputMode="numeric" value={quantity || ''} onChange={(e) => setQuantity(Number(e.target.value.replace(/\D/g, '')))} className="input !w-16 text-center tabular-nums" />
                <button type="button" aria-label="Больше" disabled={quantity >= 10} onClick={() => setQuantity(quantity + 1)} className="btn btn-ghost btn-icon">
                  <Plus aria-hidden="true" className="size-4" />
                </button>
              </div>
            </div>
            {errors.quantity && <p className="text-sm font-semibold text-danger">{errors.quantity}</p>}
            <Field name="recipientName" label="Получатель" autoComplete="name" placeholder="Анна" error={errors.recipientName} />
            <Field name="phone" label="Телефон" type="tel" autoComplete="tel" placeholder="+7 700 123 45 67" error={errors.phone} />
            <Field name="address" label="Адрес" autoComplete="street-address" placeholder="Алматы, Абая 1" error={errors.address} />
            <Field name="deliveryDate" label="Дата доставки" type="date" min={localDate()} defaultValue={localDate(1)} error={errors.deliveryDate} />
            <Field name="cardMessage" label="Текст открытки (необязательно)" multiline rows={2} error={errors.cardMessage} />
            {message && (
              <p role="alert" className="alert">
                {message}
              </p>
            )}
            {details}
            <button type="submit" data-testid="submit-order" disabled={busy} className="btn btn-primary min-h-13 w-full text-base">
              {busy ? 'Отправляем…' : `Забронировать · ${money(item.priceKzt * quantity)}`}
            </button>
          </form>
        )}
      </div>
    </Dialog>
  );
}
