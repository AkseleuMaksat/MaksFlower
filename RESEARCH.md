# RESEARCH — как строят магазины, которые переживают 8 Марта

Дата: 22.12.2026. Вопрос: какую архитектуру взять для MaksFlower, чтобы она не продавала лишнего, не списывала деньги дважды, выдерживала пик и при этом оставалась посильной для одного человека.

**Как исследовали.** Статьи и официальная документация — веб-поиск и чтение страниц. Код open-source проектов читали по исходникам через CDN jsDelivr: `github.com` с рабочей машины был недоступен. Поэтому звёзды и дату последнего коммита мы **не проверяли** и ничего о них не утверждаем. Проекты мы не запускали: выводы сделаны по чтению кода.

---

## 1. Что говорит практика

### 1.1. Главная проблема — одна горячая строка
Когда тысячи людей покупают один букет, все запросы упираются в одну строку БД с количеством.

| Источник | Что берём |
|---|---|
| [Shopify, «Scaling inventory reservations» (май 2026)](https://shopify.engineering/scaling-inventory-reservations) | Ушли с Redis **обратно в SQL**: резерв и учёт остатков должны жить в одной транзакции. Одна строка с количеством не выдержала их нагрузки, перешли на строку-на-единицу и `SKIP LOCKED`. Потолком назвали время удержания соединений |
| [PostgreSQL, Read Committed](https://www.postgresql.org/docs/current/transaction-iso.html) | Если строку уже изменила другая транзакция, `UPDATE` ждёт её и **заново проверяет `WHERE`** на новой версии строки. Поэтому `UPDATE … WHERE available >= ?` не может увести остаток в минус |
| [Kleppmann, «How to do distributed locking»](https://martin.kleppmann.com/2016/02/08/how-to-do-distributed-locking.html) | Redis-лок годится для экономии работы, но не для корректности: без fencing token просроченный владелец всё равно запишет данные. [Antirez возражает](https://www.antirez.com/news/101), но спор сам по себе — аргумент не строить на этом учёт товара |
| [Alibaba Cloud, flash sales на Redis](https://www.alibabacloud.com/help/en/redis/use-cases/use-apsaradb-for-redis-to-build-a-business-system-that-can-handle-flash-sales) | Redis + Lua быстро отсекает лишних. Заявленные 100 000+ QPS — цифра вендора. Цена: два источника правды, которые надо сверять |

### 1.2. Остальные кирпичи
- **Outbox.** Бизнес-данные и событие пишутся одной транзакцией, отдельный процесс публикует событие. Доставка «минимум один раз», значит получатель обязан переживать дубли. Опрос таблицы проще, CDC (Debezium) быстрее, но это ещё один сервис в эксплуатации. См. [Morling, «Revisiting the Outbox Pattern»](https://www.morling.dev/blog/revisiting-the-outbox-pattern/).
- **Идемпотентность.** Образец — [Stripe](https://docs.stripe.com/api/idempotent_requests): ответ на первый запрос сохраняется и повторяется; тот же ключ с другими параметрами — ошибка.
- **Resilience4j.** Порядок обёрток по умолчанию: `Retry(CircuitBreaker(RateLimiter(TimeLimiter(Bulkhead(вызов)))))` ([документация](https://resilience4j.readme.io/docs/getting-started-3)).

### 1.3. Версии
- [Spring Boot 3.5.16](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/) — последний открытый релиз ветки 3.x, бесплатная поддержка закончилась 30.06.2026.
- Spring Cloud 2025.0.x: стартер шлюза теперь называется `spring-cloud-starter-gateway-server-webflux`, настройки — под `spring.cloud.gateway.server.webflux.*` ([релиз](https://spring.io/blog/2025/05/29/spring-cloud-2025-0-0-is-abvailable)).

---

## 2. Разбор репозиториев

| Проект | Что хорошо | Что нашли в коде |
|---|---|---|
| [SaiUpadhyayula/spring-boot-3-microservices-course](https://github.com/SaiUpadhyayula/spring-boot-3-microservices-course) | Понятная учебная структура, Gateway, observability, k8s | `OrderService` синхронно спрашивает `isInStock` и сохраняет заказ, но **остаток нигде не списывает**. Событие уходит прямым `kafkaTemplate.send` (dual write). Склад упал — заказы встали |
| [piomin/sample-spring-kafka-microservices](https://github.com/piomin/sample-spring-kafka-microservices) | Сага через Kafka Streams, компактно | `productCount < availableItems` вместо `<=`: **последнюю единицу купить нельзя**. Чтение-изменение-запись без `@Version`. Повтор события спишет остаток второй раз |
| [StackThrower/SagaPatternPoC](https://github.com/StackThrower/SagaPatternPoC) | Наглядные команды и события, Java 25 | `@KafkaListener` вызывает `@Transactional`-метод **этого же класса** — прокси не срабатывает, транзакции нет. ID резерва случайный, поэтому дубль события = второй резерв. Оплата идёт раньше резерва. Тестов в репозитории нет |
| [uuhnaut69/saga-pattern-microservices](https://github.com/uuhnaut69/saga-pattern-microservices) | Outbox + Debezium, журнал обработанных сообщений, порты и адаптеры | `getStocks() - quantity` в памяти без `@Version`: при параллельной обработке возможно потерянное обновление. Тестов нет |
| [semotpan/saga-orchestration](https://github.com/semotpan/saga-orchestration) | Лучшая гигиена: outbox с `MANDATORY`, журнал событий, E2E на Testcontainers | Нужен Kafka Connect. Домен — бронь отеля, конкурентной нагрузки нет |
| [massimilianobocchieri/food-ordering-system](https://github.com/massimilianobocchieri/food-ordering-system) | Сага и outbox сделаны аккуратно, DDD, Debezium | 420 файлов: для небольшого домена слоёв больше, чем логики |
| [microservices-patterns/ftgo-application](https://github.com/microservices-patterns/ftgo-application) | Эталон из книги Ричардсона | Привязан к Eventuate Tram: паттерн спрятан внутри фреймворка |

Кроме них просмотрели списки файлов ещё четырёх проектов: eventuate-tram-sagas-examples, java-msa-kafka-saga, piggymetrics, [whiskels/outbox-example](https://github.com/whiskels/outbox-example).

**Общий пробел.** Следы нагрузочного тестирования есть только в двух проектах из 11: k6-скрипт в `whiskels/outbox-example` и файл с результатами в `food-ordering-system`. В прочитанном коде складов никто не защитил остаток от гонки, и теста «N потоков покупают последнюю штуку» мы не встретили (все тесты всех проектов не читали). Этим MaksFlower и должен отличаться.

---

## 3. Три концепции

| | A. Синхронные вызовы, общая БД | B. Kafka + Saga + Outbox, учёт остатков в PostgreSQL | C. B + Redis/Lua на входе + Debezium |
|---|---|---|---|
| Overselling | Решается, но сервисы связаны схемой | Исключён условием в `UPDATE` и `CHECK` в БД | Исключён, но Redis и БД надо сверять |
| Падение одного сервиса | Каскад | Заказ ждёт в очереди | Так же, но узлов отказа больше |
| Пик заказов | Держит запрос до конца цепочки | Быстрый приём, обработка в своём темпе | Самый высокий потолок |
| Сложность | Низкая | Средняя | Высокая |
| Ценность для резюме | Низкая: так делают в курсах | Высокая: каждый узел можно объяснить на собеседовании | Чуть выше, но легко получить «зоопарк» |
| Относительный объём работ | 1× | ~2× | ~3,5× (наша оценка) |

### Выбор: **B**
Она закрывает все требования и помещается в один ноутбук. Из C сознательно не берём второй источник правды об остатках: опыт Shopify показывает, что потом за него платят. Условия, при которых нужен C, записаны в `ARCHITECTURE.md`.

---

## 4. Что берём готовым, что пишем сами

**Готовое:** Spring Boot 3.5, Spring Cloud Gateway (лимитер на Redis), Spring Kafka (повторы и DLT), Resilience4j, Liquibase, springdoc, Micrometer + OpenTelemetry, Testcontainers, k6.

**Своё, потому что это и есть предмет проекта:**
- резерв остатков и его идемпотентность;
- outbox и публикатор (~100 строк, чтобы можно было объяснить каждую);
- оркестратор саги и состояния заказа;
- идемпотентность платежей и сверка «неизвестных» исходов;
- Cache-Aside с защитой от лавины промахов;
- эмулятор банка с управляемыми сбоями.

**Идеи из чужих проектов:** outbox только внутри существующей транзакции и E2E на Testcontainers (semotpan), отдельные типы команд и событий (StackThrower), идемпотентность по состоянию саги (food-ordering-system).

**Кода из этих репозиториев не копируем.**

---

## 5. Дополнение: AI-флорист

### 5.1. Версия Spring AI
| Вариант | Итог |
|---|---|
| Spring AI 2.1 — новейшая | Построена для Spring Boot 4. Не подходит к нашему Boot 3.5 и модулю `common` |
| **Spring AI 1.1.8** — последняя в ветке 1.1 | Берём. Есть всё нужное: Tool Calling, pgvector, JDBC-память, `RelevancyEvaluator`, `FactCheckingEvaluator` |

[Документация 1.1](https://docs.spring.io/spring-ai/reference/1.1/) прямо советует новым проектам 2.x: когда система перейдёт на Boot 4, модуль перейдёт вместе с ней.

### 5.2. Что берём из практики
- [Рекурсивный `ToolCallAdvisor`](https://docs.spring.io/spring-ai/reference/1.1/api/advisors-recursive.html): цикл инструментов идёт через цепочку advisor-ов, поэтому можно измерить **каждый** вызов модели, а не только итог.
- [Память диалога](https://docs.spring.io/spring-ai/reference/1.1/api/chat-memory.html) хранит только реплики, без ответов инструментов. Значит, найденные букеты и черновик заказа надо хранить отдельно.
- [pgvector + HNSW](https://docs.spring.io/spring-ai/reference/1.1/api/vectordbs/pgvector.html): индекс поддерживает до 2000 измерений. Берём 1024 для всех провайдеров.

### 5.3. Кому доверять
| Правило | Только промпт | **Промпт + код (выбрано)** |
|---|---|---|
| Не заказывать без согласия | Модель может ошибиться, и заказ настоящий | Сервер хранит черновик и ждёт согласия **следующей** репликой |
| Не выдумывать цену | Надежда | Суммы в ответе сверяются с данными инструментов |
| Не лезть в чужие заказы | Надежда | Инструменты ходят с токеном самого покупателя |

### 5.4. Модели
| Режим | Чат | Эмбеддинги | Зачем |
|---|---|---|---|
| `mock` (по умолчанию) | Детерминированные правила | Хэш слов | CI и запуск без ключей. **Качество настоящей модели не показывает** |
| `ollama` | `qwen3.5:4b` | `bge-m3` (многоязычная) | Бесплатно и локально |
| `openai` | `gpt-4o-mini` | `text-embedding-3-small` | Облако или любой совместимый API |
