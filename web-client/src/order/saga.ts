import type { Order } from '../types';

export interface Step {
  id: string;
  label: string;
  note: string;
  state: 'done' | 'active' | 'idle' | 'failed';
  at?: string;
}

const HAPPY: [id: string, label: string, note: string][] = [
  ['PENDING', 'Принят', 'Заказы'],
  ['RESERVED', 'Забронирован', 'Склад'],
  ['PAID', 'Оплачен', 'Оплата'],
  ['CONFIRMED', 'Подтверждён', 'Склад списал букет'],
];

/** Turns the order history into saga steps. Nothing is claimed that the order does not prove. */
export function sagaSteps(order: Order): Step[] {
  const at = (status: string) => order.history.find((h) => h.status === status)?.at;

  if (order.status !== 'CANCELLED') {
    const reached = HAPPY.findIndex(([id]) => id === order.status);
    return HAPPY.map(([id, label, note], i) => ({
      id,
      label,
      note,
      at: at(id),
      state: i <= reached ? 'done' : i === reached + 1 ? 'active' : 'idle',
    }));
  }

  const reserved = !!at('RESERVED');
  const done = (id: string, label: string, note: string, when?: string): Step => ({ id, label, note, at: when, state: 'done' });
  const failed = (id: string, label: string, note: string): Step => ({ id, label, note, state: 'failed' });
  const steps = [done('PENDING', 'Принят', 'Заказы', at('PENDING'))];
  if (reserved) steps.push(done('RESERVED', 'Забронирован', 'Склад', at('RESERVED')));

  switch (order.cancelReason) {
    case 'PAYMENT_DECLINED':
      steps.push(failed('PAYMENT_FAILED', 'Оплата отклонена', 'Банк отказал'));
      break;
    case 'EXPIRED':
      steps.push(failed('EXPIRED', 'Бронь истекла', 'Не оплачен вовремя'));
      break;
    case 'CUSTOMER':
      steps.push(failed('CUSTOMER_CANCEL', 'Отмена покупателем', 'По вашей просьбе'));
      break;
    case 'OUT_OF_STOCK':
      steps.push(failed('RESERVATION_FAILED', 'Нет в наличии', 'Склад не смог забронировать'));
      break;
    case 'UNKNOWN_BOUQUET':
      steps.push(failed('RESERVATION_FAILED', 'Букет не найден', 'Склад не смог забронировать'));
      break;
  }
  if (reserved) steps.push(done('STOCK_RELEASED', 'Букет вернулся в продажу', 'Компенсация'));
  steps.push({ ...failed('CANCELLED', 'Отменён', 'Заказ закрыт'), at: at('CANCELLED') });
  return steps;
}
