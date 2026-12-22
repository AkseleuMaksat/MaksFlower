// Shapes from docs/API.md.
export type Category = 'ROSES' | 'PEONIES' | 'TULIPS' | 'MIXED' | 'EXOTIC';

export interface Bouquet {
  id: string;
  slug: string;
  name: string;
  description: string;
  category: Category;
  priceKzt: number;
  available: number;
  composition?: string;
  occasions?: Occasion[];
}

export type Occasion = 'BIRTHDAY' | 'ROMANCE' | 'MARCH_8' | 'JUST_BECAUSE';

/** What checkout needs to know about a bouquet; the chat sends exactly this much. */
export type CheckoutItem = Pick<Bouquet, 'id' | 'slug' | 'name' | 'priceKzt' | 'available'>;

export type OrderStatus = 'PENDING' | 'RESERVED' | 'PAID' | 'CONFIRMED' | 'CANCELLED';
export type CancelReason = 'OUT_OF_STOCK' | 'UNKNOWN_BOUQUET' | 'PAYMENT_DECLINED' | 'EXPIRED' | 'CUSTOMER';

export interface Order {
  id: string;
  bouquetId: string;
  bouquetName: string | null;
  quantity: number;
  unitPriceKzt: number | null;
  totalKzt: number | null;
  status: OrderStatus;
  cancelRequested: boolean;
  cancelReason: CancelReason | null;
  reservedUntil: string | null;
  recipientName: string;
  phone: string;
  address: string;
  deliveryDate: string;
  cardMessage: string | null;
  createdAt: string;
  history: { status: OrderStatus; at: string; reason: string | null }[];
}

export interface NewOrder {
  bouquetId: string;
  quantity: number;
  recipientName: string;
  phone: string;
  address: string;
  deliveryDate: string;
  cardMessage?: string;
}

export type Card = 'SUCCESS' | 'DECLINE' | 'TIMEOUT' | 'FLAKY' | 'DOWN';

export interface Payment {
  paymentId: string;
  orderId: string;
  amountKzt: number;
  status: 'CAPTURED' | 'DECLINED';
  bankReference: string | null;
  failureReason: string | null;
}

export interface PaymentInfo {
  paymentId: string;
  orderId: string;
  amountKzt: number;
  status: string;
  bankCharges: number;
}

export interface StockRow {
  bouquetId: string;
  slug: string;
  name: string;
  priceKzt: number;
  version: number;
  available: number;
  reserved: number;
  sold: number;
  supplied: number;
}

export interface ToolCall {
  name: string;
  args: Record<string, unknown>;
  status: string;
  message: string | null;
}

export interface Draft {
  bouquetId: string;
  bouquetName: string;
  quantity: number;
  unitPriceKzt: number;
  totalKzt: number;
  recipientName: string;
  phone: string;
  address: string;
  deliveryDate: string;
}

export interface ChatDone {
  answer: string;
  tools: string[];
  orderId: string | null;
  awaitingConfirmation: boolean;
  usage: { promptTokens: number; completionTokens: number; estimatedCostUsd: number } | null;
  sources?: string[] | null;
  toolCalls?: ToolCall[] | null;
  bouquets?: CheckoutItem[] | null;
  draft?: Draft | null;
}

export type BankMode = 'NORMAL' | 'SLOW' | 'DECLINE' | 'DOWN';

export interface Bank {
  mode: BankMode;
  secondsLeft: number;
  breaker: 'CLOSED' | 'OPEN' | 'HALF_OPEN';
  failureRate: number;
  notPermitted: number;
}

export interface RaceStock {
  bouquetId: string;
  available: number;
  reserved: number;
  sold: number;
  supplied: number;
  rejected: number;
}

export interface AiSummary {
  provider: string;
  model: string;
  tariff: string;
  llmCalls: number;
  promptTokens: number;
  completionTokens: number;
  totalTokens: number;
  estimatedCostUsd: number;
  errors: number;
  avgLatencyMs: number;
  p95LatencyMs: number;
  requests: number;
  evals: { provider: string; model: string; date: string; cases: number; passed: number; passRate: number; toolAccuracy: number }[];
  topTools: { name: string; calls: number }[];
  recent: {
    requestId: string;
    createdAt: string;
    model: string;
    promptTokens: number;
    completionTokens: number;
    estimatedCostUsd: number;
    latencyMs: number;
    toolsCalled: string[];
    ragChunksUsed: number;
    status: 'OK' | 'ERROR';
  }[];
}
