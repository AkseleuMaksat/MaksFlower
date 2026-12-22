#!/usr/bin/env bash
# Полный прогон на поднятой системе: каталог с кэшем и без, «8 Марта», сверка остатков.
# Лимиты на время теста подняты (весь трафик идёт с одного адреса), но лимитер продолжает работать.
set -euo pipefail
cd "$(dirname "$0")/.."
DURATION=${DURATION:-30s}
mkdir -p load-tests/results
export RATE_LIMIT_CATALOG=100000 RATE_LIMIT_CATALOG_BURST=100000 RATE_LIMIT_AUTH=1000 RATE_LIMIT_AUTH_BURST=2000 TRACING_SAMPLING=0.01

k6() { # имя результата, сценарий, параметры
  local out=$1 script=$2; shift 2
  docker run --rm --network maksflower_default -v "$PWD/load-tests:/tests:ro" -v "$PWD/load-tests/results:/results" \
    -e OUT="$out" "$@" grafana/k6:1.8.3 run --quiet "/tests/$script"
}
CORE="api-gateway catalog-inventory-service order-service payment-service prometheus tempo grafana redis-exporter"
up() { docker compose up -d --wait "$@" >/dev/null 2>&1; }
restore() {
  unset RATE_LIMIT_CATALOG RATE_LIMIT_CATALOG_BURST RATE_LIMIT_AUTH RATE_LIMIT_AUTH_BURST TRACING_SAMPLING CATALOG_CACHE_ENABLED
  up; echo "Обычные настройки возвращены"
}
trap restore EXIT
# В тестах не участвуют, а память ноутбука занимают
docker compose stop ai-florist-service ai-db kafka-ui web-client >/dev/null 2>&1

if [[ ${ONLY:-catalog} == catalog ]]; then
  for cache in false true; do
    export CATALOG_CACHE_ENABLED=$cache
    up $CORE
    k6 warmup catalog.js -e DURATION=15s >/dev/null
    echo "== Каталог, кэш: $cache"
    k6 "catalog-cache-$cache" catalog.js -e DURATION="$DURATION"
    echo "== Каталог, кэш: $cache, ровно ${RPS:-2000} запросов/с"
    k6 "catalog-rps-cache-$cache" catalog.js -e DURATION="$DURATION" -e RPS="${RPS:-2000}"
  done
fi

if [[ ${ONLY:-peak} == peak ]]; then
  export CATALOG_CACHE_ENABLED=true
  up $CORE
  k6 warmup peak.js -e DURATION=15s -e RATE=150 -e STOCK=1000 >load-tests/results/warmup.log 2>&1 || { tail -40 load-tests/results/warmup.log; exit 1; }
  echo "== 8 Марта"
  since=$(docker compose exec -T order-db psql -U maksflower -At -c "SELECT now()")
  k6 peak peak.js -e DURATION="$DURATION" -e RATE="${RATE:-400}" -e STOCK="${STOCK:-3000}"
  ./scripts/check-invariants.sh
  docker compose exec -T order-db psql -U maksflower -c "
    WITH t AS (SELECT extract(epoch FROM h.at - o.created_at) s FROM orders o JOIN order_status_history h ON h.order_id = o.id
      WHERE o.created_at > '$since' AND h.status IN ('RESERVED','CANCELLED') AND (h.reason IS NULL OR h.reason = 'OUT_OF_STOCK'))
    SELECT count(*) AS решений, round(percentile_cont(0.5) WITHIN GROUP (ORDER BY s)::numeric, 3) AS p50_сек,
      round(percentile_cont(0.95) WITHIN GROUP (ORDER BY s)::numeric, 3) AS p95_сек, round(max(s)::numeric, 3) AS max_сек FROM t"
fi
rm -f load-tests/results/warmup.*
