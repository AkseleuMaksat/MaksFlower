import { useEffect, useRef, useState, type FormEvent, type InputHTMLAttributes } from 'react';
import { api, ApiError, errorText } from '../api';
import { BouquetArt } from '../BouquetArt';
import { money } from '../format';
import { navigate } from '../router';
import type { Bouquet, NewOrder, Order } from '../types';
import { uuid } from '../uuid';

type Errors = Record<string, string>;

const localDate = (offsetDays = 0) => {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 10);
};

function validate(o: NewOrder): Errors {
  const errors: Errors = {};
  if (!Number.isInteger(o.quantity) || o.quantity < 1 || o.quantity > 10) errors.quantity = 'От 1 до 10';
  if (!o.recipientName) errors.recipientName = 'Укажите, кому доставить';
  if (!/^\+?[0-9]{10,15}$/.test(o.phone)) errors.phone = 'От 10 до 15 цифр, можно с «+»';
  if (!o.address) errors.address = 'Укажите адрес';
  if (!o.deliveryDate || o.deliveryDate < localDate()) errors.deliveryDate = 'Сегодня или позже';
  return errors;
}

export function OrderForm({ bouquet, onClose }: { bouquet: Bouquet; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  // Created when the form opens and reused on resend, so a retry cannot create a second order.
  const [key, setKey] = useState(uuid);
  const [quantity, setQuantity] = useState('1');
  const [errors, setErrors] = useState<Errors>({});
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!dialog.current?.open) dialog.current?.showModal();
  }, []);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const fields = new FormData(form);
    const text = (name: string) => String(fields.get(name) ?? '').trim();
    const order: NewOrder = {
      bouquetId: bouquet.id,
      quantity: Number(quantity),
      recipientName: text('recipientName'),
      phone: text('phone').replace(/[\s()-]/g, ''),
      address: text('address'),
      deliveryDate: text('deliveryDate'),
      cardMessage: text('cardMessage') || undefined,
    };
    const invalid = validate(order);
    setErrors(invalid);
    setMessage('');
    const first = Object.keys(invalid)[0];
    if (first) {
      (form.elements.namedItem(first) as HTMLElement | null)?.focus();
      return;
    }
    setBusy(true);
    try {
      const created = await api<Order>('/api/orders', { method: 'POST', auth: 'guest', body: order, idempotencyKey: key });
      navigate(`/orders/${created.id}`);
    } catch (err) {
      setBusy(false);
      if (err instanceof ApiError && err.code === 'idempotency-key-reused') {
        setKey(uuid());
        setMessage('Прошлая отправка уже могла дойти — проверьте «Мои заказы». Чтобы оформить ещё один заказ, нажмите кнопку снова.');
        return;
      }
      if (err instanceof ApiError) setErrors(err.errors);
      setMessage(errorText(err));
    }
  }

  const field = (name: string, label: string, props: InputHTMLAttributes<HTMLInputElement>) => (
    <div>
      <label htmlFor={name} className="mb-1 block text-sm font-bold">
        {label}
      </label>
      <input
        id={name}
        name={name}
        data-testid={`field-${name}`}
        aria-invalid={!!errors[name]}
        aria-describedby={errors[name] ? `${name}-error` : undefined}
        className="input"
        {...props}
      />
      {errors[name] && (
        <p id={`${name}-error`} className="mt-1 text-sm font-semibold text-berry">
          {errors[name]}
        </p>
      )}
    </div>
  );

  return (
    <dialog
      ref={dialog}
      onClose={onClose}
      aria-labelledby="order-title"
      className="m-auto max-h-[calc(100dvh-1rem)] w-[min(34rem,calc(100%-1rem))] rounded-3xl bg-paper p-0 text-ink"
    >
      <form data-testid="order-form" onSubmit={submit} noValidate className="space-y-4 p-4 sm:p-6">
        <div className="flex items-start gap-3">
          <BouquetArt slug={bouquet.slug} category={bouquet.category} className="size-16 shrink-0 rounded-2xl" />
          <div className="min-w-0 flex-1">
            <h2 id="order-title" className="text-xl font-bold">
              {bouquet.name}
            </h2>
            <p className="text-sm text-muted">
              {money(bouquet.priceKzt)} за букет · в наличии {bouquet.available}
            </p>
          </div>
          <button type="button" onClick={() => dialog.current?.close()} aria-label="Закрыть" className="btn btn-ghost size-11 shrink-0 !p-0 text-xl">
            ×
          </button>
        </div>

        <div className="grid gap-4 min-[30rem]:grid-cols-2">
          {field('quantity', 'Количество', {
            type: 'number',
            min: 1,
            max: 10,
            inputMode: 'numeric',
            value: quantity,
            onChange: (e) => setQuantity(e.target.value),
          })}
          {field('deliveryDate', 'Дата доставки', { type: 'date', min: localDate(), defaultValue: localDate(1) })}
          {field('recipientName', 'Получатель', { autoComplete: 'name', placeholder: 'Анна' })}
          {field('phone', 'Телефон', { type: 'tel', autoComplete: 'tel', placeholder: '+7 700 123 45 67' })}
        </div>
        {field('address', 'Адрес', { autoComplete: 'street-address', placeholder: 'Алматы, Абая 1' })}
        <div>
          <label htmlFor="cardMessage" className="mb-1 block text-sm font-bold">
            Открытка <span className="font-normal text-muted">(необязательно)</span>
          </label>
          <textarea id="cardMessage" name="cardMessage" data-testid="field-cardMessage" rows={2} className="input resize-y" />
          {errors.cardMessage && <p className="mt-1 text-sm font-semibold text-berry">{errors.cardMessage}</p>}
        </div>

        {message && (
          <p role="alert" className="alert">
            {message}
          </p>
        )}
        <button type="submit" data-testid="submit-order" disabled={busy} className="btn btn-primary w-full text-base">
          {busy ? 'Отправляем…' : `Забронировать · ${money(bouquet.priceKzt * (Number(quantity) || 0))}`}
        </button>
      </form>
    </dialog>
  );
}
