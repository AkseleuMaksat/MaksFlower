#!/usr/bin/env bash
# Сверяет склад, заказы и платежи по трём базам. Ждёт, пока сага доработает, затем проверяет.
# Код возврата 1 — найдено расхождение.
set -euo pipefail
cd "$(dirname "$0")/.."
WAIT=${WAIT:-60}

q() { docker compose exec -T "$1" psql -U maksflower -At -F ' ' -c "$2"; }

echo "Жду, пока обработаются все сообщения (до $WAIT с)..."
for ((i = 0; ; i++)); do
  busy=$(($(q order-db "SELECT (SELECT count(*) FROM outbox) + (SELECT count(*) FROM orders WHERE status IN ('PENDING','PAID'))") \
    + $(q catalog-db "SELECT count(*) FROM outbox") + $(q payment-db "SELECT count(*) FROM outbox")))
  [ "$busy" = 0 ] && break
  if [ "$i" -ge "$WAIT" ]; then echo "✗ не успокоилось: в работе $busy"; exit 1; fi
  sleep 1
done
sleep 1 # последняя компенсация может быть ещё в Kafka

read -r negative unbalanced reserved sold < <(q catalog-db "SELECT count(*) FILTER (WHERE available < 0 OR reserved < 0),
  count(*) FILTER (WHERE available + reserved + sold <> supplied), sum(reserved), sum(sold) FROM stock")
read -r res_active res_sold < <(q catalog-db "SELECT coalesce(sum(quantity) FILTER (WHERE status='RESERVED'),0),
  coalesce(sum(quantity) FILTER (WHERE status='CONFIRMED'),0) FROM reservations")
read -r ord_active ord_sold ord_paid < <(q order-db "SELECT coalesce(sum(quantity) FILTER (WHERE status='RESERVED'),0),
  coalesce(sum(quantity) FILTER (WHERE status='CONFIRMED'),0), count(*) FILTER (WHERE status='CONFIRMED') FROM orders")
read -r captured charged < <(q payment-db "SELECT (SELECT count(*) FROM payments WHERE status='CAPTURED'),
  (SELECT count(*) FROM bank_ledger WHERE outcome='CAPTURED')")

fail=0
check() { if [ "$2" = "$3" ]; then echo "✓ $1: $2"; else echo "✗ $1: $2 ≠ $3"; fail=1; fi; }
check "букетов с отрицательным остатком" "$negative" 0
check "нарушен баланс поставлено = свободно + бронь + продано" "$unbalanced" 0
check "в брони: склад и журнал броней" "$reserved" "$res_active"
check "в брони: склад и заказы" "$reserved" "$ord_active"
check "продано: склад и журнал броней" "$sold" "$res_sold"
check "продано: склад и заказы" "$sold" "$ord_sold"
check "оплаченные заказы и платежи" "$ord_paid" "$captured"
check "платежи и списания банка" "$captured" "$charged"
exit $fail
