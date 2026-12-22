# API MaksFlower (через шлюз, `http://localhost:8080`)

Деньги — целые тенге. Время — ISO-8601 UTC. Ошибки — `application/problem+json`:
`{"type","title","status","detail","code","errors":{"поле":"сообщение"}?}`; `code` — машинное имя ошибки.
Авторизация — `Authorization: Bearer <accessToken>`.

## Токены
| Метод | Тело | Ответ |
|---|---|---|
| `POST /api/auth/guest` | — | `200 {"accessToken","expiresIn":86400,"role":"CUSTOMER","subject":"<uuid>"}` |
| `POST /api/auth/login` | `{"username","password"}` | то же с `"role":"FLORIST"`; `401` |

## Каталог (без токена)
`GET /api/bouquets?category=ROSES` → массив; `GET /api/bouquets/{id}` → объект:
```json
{"id":"uuid","slug":"pink-peonies","name":"Розовые пионы","description":"…","category":"PEONIES","priceKzt":24900,"available":15,
 "composition":"15 пионов «Сара Бернар», эвкалипт","occasions":["ROMANCE","BIRTHDAY"]}
```
Категории: `ROSES, PEONIES, TULIPS, MIXED, EXOTIC`. Поводы: `BIRTHDAY, ROMANCE, MARCH_8, JUST_BECAUSE`. Кэш до 1 секунды.
Заголовок ответа `X-Cache`: `HIT` (из Redis), `MISS` (из БД, записано в Redis), `BYPASS` (кэш выключен или Redis недоступен).

## Флорист (роль `FLORIST`)
| Метод | Тело | Ответ |
|---|---|---|
| `GET /api/admin/stock` | — | `[{"bouquetId","slug","name","priceKzt","version","available","reserved","sold","supplied"}]` |
| `POST /api/admin/bouquets/{id}/restock` | `{"quantity":1..10000}` | строка из списка выше |
| `PATCH /api/admin/bouquets/{id}` | `{"priceKzt","version","description"?}` | строка; `409 code=stale-version` |

## Заказы (роль `CUSTOMER`)
`POST /api/orders`, обязателен заголовок `Idempotency-Key`:
```json
{"bouquetId":"uuid","quantity":1,"recipientName":"Анна","phone":"+77001234567","address":"Алматы, Абая 1","deliveryDate":"2027-03-08","cardMessage":"необязательно"}
```
`quantity` 1..10, `phone` — `^\+?[0-9]{10,15}$`, `deliveryDate` — сегодня или позже. → `202` и заказ:
```json
{"id":"uuid","bouquetId":"uuid","bouquetName":null,"quantity":1,"unitPriceKzt":null,"totalKzt":null,
 "status":"PENDING","cancelRequested":false,"cancelReason":null,"reservedUntil":null,
 "recipientName":"Анна","phone":"…","address":"…","deliveryDate":"2027-03-08","cardMessage":null,
 "createdAt":"…","history":[{"status":"PENDING","at":"…","reason":null}]}
```
- `bouquetName`, цены и `reservedUntil` появляются начиная с `RESERVED`.
- `status`: `PENDING → RESERVED → PAID → CONFIRMED` или `CANCELLED`.
- `cancelReason`: `OUT_OF_STOCK, UNKNOWN_BOUQUET, PAYMENT_DECLINED, EXPIRED, CUSTOMER`.
- `cancelRequested=true` при `RESERVED` — отмена выполняется.

| Метод | Ответ |
|---|---|
| `GET /api/orders` | последние 20 своих заказов, новые сверху, `history` пустой |
| `GET /api/orders/{id}` | заказ; чужой — `404` |
| `POST /api/orders/{id}/cancel` | `202` и заказ; `409 code=not-cancellable`, если статус не `RESERVED` |

## Оплата (роль `CUSTOMER`)
`POST /api/payments`, обязателен `Idempotency-Key`, тело `{"orderId":"uuid","card":"SUCCESS"}`.
`card`: `SUCCESS, DECLINE, TIMEOUT, FLAKY, DOWN`.
→ `200`:
```json
{"paymentId":"uuid","orderId":"uuid","amountKzt":24900,"status":"CAPTURED","bankReference":"BNK-…","failureReason":null}
```
`status`: `CAPTURED` или `DECLINED`. Повтор с тем же ключом — тот же ответ и заголовок `Idempotent-Replayed: true`.

| Ошибка | Когда | Что делать клиенту |
|---|---|---|
| `409 payment-not-ready` | Платёж ещё не создан (доли секунды после `RESERVED`) | Повторить через 0,5 с с тем же ключом |
| `409 payment-in-progress` | Оплата уже идёт | Подождать, повторить с тем же ключом |
| `409 already-paid`, `409 payment-closed` | Оплачен или закрыт | Обновить заказ |
| `422 idempotency-key-reused` | Тот же ключ, другое тело | Новый ключ |
| `503 bank-unavailable` | Банк не ответил после повторов | Повторить; сменил карту — новый ключ |

`GET /api/payments/{orderId}` → `{"paymentId","orderId","amountKzt","status","bankCharges":1}`; `status` ещё бывает `AWAITING, PROCESSING, CANCELLED`; `bankCharges` — число списаний в журнале банка.

## AI-флорист (роль `CUSTOMER`)
`POST /api/v1/ai/chat`, тело `{"sessionId":"uuid","message":"до 1000 символов"}` → `text/event-stream`:
```
event: tool
data: {"name":"checkStockAvailability","label":"Проверяю наличие на складе…"}

event: done
data: {"answer":"…","tools":["checkStockAvailability"],"orderId":null,"awaitingConfirmation":false,
       "usage":{"requestId":"uuid","model":"…","llmCalls":2,"promptTokens":900,"completionTokens":80,"estimatedCostUsd":0.000183,"latencyMs":1200},
       "sources":["delivery.md"],
       "toolCalls":[{"name":"checkStockAvailability","args":{"bouquetId":"…"},"status":"OK","message":null}],
       "bouquets":[{"id":"uuid","slug":"yellow-tulips","name":"…","priceKzt":13900,"available":60}],
       "draft":{"bouquetId":"uuid","bouquetName":"…","quantity":2,"unitPriceKzt":13900,"totalKzt":27800,
                "recipientName":"…","phone":"…","address":"…","deliveryDate":"2027-03-08","idempotencyKey":"uuid"}}
```
- `toolCalls` — что вызвано, с какими параметрами и чем кончилось. `status`: `OK, NOT_FOUND, OUT_OF_STOCK, MISSING_DATA, NEEDS_CONFIRMATION, CREATED, REJECTED, UNAVAILABLE`.
- `bouquets` — букеты, о которых шла речь в этой реплике (до 5), в порядке показа; может быть пустым.
- `draft` — карточка подтверждения, только при `awaitingConfirmation=true`, иначе `null`.
- `sessionId` придумывает клиент, один на разговор.
- `event: tool` приходит в момент вызова. Инструменты: `searchBouquets, checkStockAvailability, createOrder, getOrderStatus`.
- `awaitingConfirmation=true` — составлен черновик заказа, ждём согласия. Интерфейс может показать кнопку, отправляющую «Да, подтверждаю».
- `orderId` заполнен, если в этой реплике создан заказ: ссылка `/orders/{orderId}`.
- Ошибка модели — `event: error`, `data: {"code":"ai-unavailable","detail":"…"}`. До начала потока — обычный problem+json (`400`, `401`, `429`, `503`).

`GET /api/v1/ai/chat/{sessionId}` → `[{"role":"user|assistant","text":"…"}]` — своя история.

`GET /api/v1/ai/metrics/summary` (любой токен) →
```json
{"provider":"ollama","model":"…","tariff":"gpt-4o-mini","llmCalls":120,"promptTokens":1,"completionTokens":1,"totalTokens":2,
 "estimatedCostUsd":0.01,"errors":0,"avgLatencyMs":900,"p95LatencyMs":2100,
 "requests":45,
 "evals":[{"provider":"ollama","model":"…","date":"2026-12-22","cases":21,"passed":19,"passRate":0.905,"toolAccuracy":0.96}],
 "topTools":[{"name":"searchBouquets","calls":40}],
 "recent":[{"requestId":"uuid","createdAt":"…","model":"…","promptTokens":1,"completionTokens":1,"estimatedCostUsd":0.0,
            "latencyMs":1,"toolsCalled":["searchBouquets"],"ragChunksUsed":3,"status":"OK"}]}
```
`llmCalls` — обращения к модели, `requests` — реплики покупателей. `evals` — последние прогоны, настоящие модели первыми, список может быть пустым.
`recent` — последние 30 обращений к модели. `status`: `OK, ERROR`. Тариф — по каким ценам посчитана стоимость; Ollama и `mock` на деле бесплатны.

## Лаборатория (любой токен; выключается `LAB_ENABLED=false` → `404`)
| Метод | Тело | Ответ |
|---|---|---|
| `GET /api/lab/bank` | — | `{"mode":"NORMAL","secondsLeft":0,"breaker":"CLOSED","failureRate":-1.0,"notPermitted":0}` |
| `PUT /api/lab/bank` | `{"mode":"SLOW"}` | то же |
| `POST /api/lab/race` | `{"bouquetId":"uuid"}` | `201 {"bouquetId":"uuid","name":"…","available":1}` |
| `GET /api/lab/race/{bouquetId}` | — | `{"bouquetId","available","reserved","sold","supplied","rejected"}` |

- `mode`: `NORMAL`; `SLOW` — банк списывает, но ответ не успевает прийти; `DECLINE` — отклоняет любую карту; `DOWN` — отвечает 503. Режим действует на всех и сам возвращается в `NORMAL` через 2 минуты.
- `breaker`: `CLOSED, OPEN, HALF_OPEN`. `failureRate=-1` — мало вызовов для оценки.
- `POST /api/lab/race` создаёт **копию** букета с остатком 1. В каталоге её не видно, но заказы на неё идут настоящим путём. Настоящий товар не трогаем.
- Заказы гонки делайте от отдельного гостя (`POST /api/auth/guest`): так они не попадут в «Мои заказы», а лимит заказов будет свежим.

## Общие ошибки шлюза
`401`, `403`, `429 code=rate-limited`, `503 code=service-unavailable`.
