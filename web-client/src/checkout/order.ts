import type { NewOrder } from '../types';

export type Errors = Record<string, string>;

export const localDate = (offsetDays = 0) => {
  const d = new Date();
  d.setDate(d.getDate() + offsetDays);
  return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 10);
};

export function readOrder(bouquetId: string, form: FormData): NewOrder {
  const text = (name: string) => String(form.get(name) ?? '').trim();
  return {
    bouquetId,
    quantity: Number(text('quantity')),
    recipientName: text('recipientName'),
    phone: text('phone').replace(/[\s()-]/g, ''),
    address: text('address'),
    deliveryDate: text('deliveryDate'),
    cardMessage: text('cardMessage') || undefined,
  };
}

export function validate(o: NewOrder): Errors {
  const errors: Errors = {};
  if (!Number.isInteger(o.quantity) || o.quantity < 1 || o.quantity > 10) errors.quantity = 'От 1 до 10';
  if (!o.recipientName) errors.recipientName = 'Укажите, кому доставить';
  if (!/^\+?[0-9]{10,15}$/.test(o.phone)) errors.phone = 'От 10 до 15 цифр, можно с «+»';
  if (!o.address) errors.address = 'Укажите адрес';
  if (!o.deliveryDate || o.deliveryDate < localDate()) errors.deliveryDate = 'Сегодня или позже';
  return errors;
}
