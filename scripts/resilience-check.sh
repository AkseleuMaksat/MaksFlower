#!/usr/bin/env bash
# Ломает систему и проверяет, что она ведёт себя как обещано в VISION.md
set -euo pipefail
cd "$(dirname "$0")/.."
API=${API:-http://localhost:8080}
BOUQUET=0b000000-0000-4000-8000-000000000001
DAY=$(date -u -v+2d +%F 2>/dev/null || date -u -d '+2 days' +%F)

field() { python3 -c "import json,sys; print(json.load(sys.stdin).get('$1'))"; }
TOKEN=$(curl -sf -X POST $API/api/auth/guest | field accessToken)
order() {
  curl -s -m 10 -X POST $API/api/orders -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" -H 'Content-Type: application/json' \
    -d "{\"bouquetId\":\"$BOUQUET\",\"quantity\":1,\"recipientName\":\"Тест\",\"phone\":\"+77001234567\",\"address\":\"Алматы\",\"deliveryDate\":\"$DAY\"}"
}
status() { curl -s -m 10 $API/api/orders/$1 -H "Authorization: Bearer $TOKEN" | field status; }
wait_status() { for _ in $(seq 1 60); do [ "$(status $1)" = "$2" ] && return 0; sleep 1; done; echo "✗ заказ $1: $(status $1), ждали $2"; exit 1; }
code() { curl -s -m 10 -o /dev/null -w '%{http_code}' "$@"; }
expect() { if [ "$2" = "$3" ]; then echo "✓ $1"; else echo "✗ $1: получили $2, ждали $3"; exit 1; fi; }
trap 'docker compose up -d --wait >/dev/null 2>&1' EXIT

echo "— Склад остановлен"
docker compose stop -t 5 catalog-inventory-service >/dev/null 2>&1
ID=$(order | field id)
sleep 2
expect "заказ принят и ждёт" "$(status $ID)" PENDING
expect "каталог отвечает 503, а не зависает" "$(code $API/api/bouquets)" 503
docker compose start catalog-inventory-service >/dev/null 2>&1
wait_status $ID RESERVED; echo "✓ склад вернулся — заказ забронирован сам"

echo "— Redis остановлен"
docker compose stop -t 2 redis >/dev/null 2>&1
expect "каталог работает из БД" "$(code $API/api/bouquets)" 200
ID=$(order | field id); wait_status $ID RESERVED; echo "✓ заказ проходит"
docker compose start redis >/dev/null 2>&1

echo "— Kafka остановлена"
docker compose stop -t 10 kafka >/dev/null 2>&1
ID=$(order | field id)
expect "заказ принят, команда ждёт в outbox" "$(status $ID)" PENDING
docker compose start kafka >/dev/null 2>&1
wait_status $ID RESERVED; echo "✓ Kafka вернулась — заказ забронирован"

echo "— AI-флорист остановлен"
docker compose stop -t 5 ai-florist-service >/dev/null 2>&1
expect "чат честно отвечает 503" "$(code -X POST $API/api/v1/ai/chat -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"sessionId\":\"$(uuidgen)\",\"message\":\"Здравствуйте\"}")" 503
expect "каталог работает" "$(code $API/api/bouquets)" 200
ID=$(order | field id); wait_status $ID RESERVED; echo "✓ заказ проходит без AI"
docker compose start ai-florist-service >/dev/null 2>&1

echo "— Перезапуск всех контейнеров"
snapshot() {
  docker compose exec -T catalog-db psql -U maksflower -At -c "SELECT sum(available), sum(reserved), sum(sold) FROM stock"
  docker compose exec -T order-db psql -U maksflower -At -c "SELECT status, count(*) FROM orders GROUP BY 1 ORDER BY 1"
}
before=$(snapshot)
docker compose restart >/dev/null 2>&1
docker compose up -d --wait >/dev/null 2>&1
expect "заказы и остатки на месте" "$(snapshot)" "$before"
expect "старый заказ открывается" "$(status $ID)" RESERVED
./scripts/check-invariants.sh
