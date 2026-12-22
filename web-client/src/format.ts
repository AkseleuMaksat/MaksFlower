import type { CancelReason, OrderStatus } from './types';

export const money = (kzt: number) => `${String(kzt).replace(/\B(?=(\d{3})+(?!\d))/g, '\u00a0')}\u00a0₸`;

export const time = (iso: string) =>
  new Date(iso).toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit', second: '2-digit' });

export const day = (iso: string) => new Date(iso).toLocaleDateString('ru-RU', { day: 'numeric', month: 'long' });

export const STATUS_LABEL: Record<OrderStatus, string> = {
  PENDING: 'Принят',
  RESERVED: 'Забронирован',
  PAID: 'Оплачен',
  CONFIRMED: 'Подтверждён',
  CANCELLED: 'Отменён',
};

export const STATUS_HINT: Record<OrderStatus, string> = {
  PENDING: 'Проверяем остаток на складе. Обычно это доли секунды.',
  RESERVED: 'Букет отложен для вас. Оплатите, пока действует бронь.',
  PAID: 'Деньги получены. Склад списывает букет.',
  CONFIRMED: 'Всё готово: букет ваш и ждёт доставки.',
  CANCELLED: 'Заказ отменён.',
};

export const REASON_LABEL: Record<CancelReason, string> = {
  OUT_OF_STOCK: 'Букеты закончились: нет в наличии.',
  UNKNOWN_BOUQUET: 'Такого букета нет в каталоге.',
  PAYMENT_DECLINED: 'Банк отклонил оплату. Букет вернулся в продажу.',
  EXPIRED: 'Срок брони истёк. Букет вернулся в продажу.',
  CUSTOMER: 'Вы отменили заказ. Букет вернулся в продажу.',
};

export const STATUS_COLOR: Record<OrderStatus, string> = {
  PENDING: 'text-muted',
  RESERVED: 'text-rose-ink',
  PAID: 'text-emerald',
  CONFIRMED: 'text-ok',
  CANCELLED: 'text-danger',
};

export const isFinal = (status: OrderStatus) => status === 'CONFIRMED' || status === 'CANCELLED';

export const usd = (v: number) => (v > 0 && v < 0.0001 ? '<$0.0001' : `$${v.toFixed(4)}`);

export const count = (n: number) => n.toLocaleString('ru-RU');

export const seconds = (ms: number) => `${(ms / 1000).toLocaleString('ru-RU', { maximumFractionDigits: 1 })} с`;

export const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

export const isPhone = () => matchMedia('(width < 48rem)').matches;
