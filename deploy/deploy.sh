#!/usr/bin/env bash
# Ставит или обновляет MaksFlower на сервере: ./deploy/deploy.sh <ip> [адрес сайта]
# Без своего домена берётся <ip>.sslip.io: он указывает на этот ip, и Caddy получает для него сертификат.
set -euo pipefail
IP=$1 SITE=${2:-$1.sslip.io} KEY=${SSH_KEY:-$HOME/.ssh/maksflower_oci}
ssh -i "$KEY" -o StrictHostKeyChecking=accept-new "ubuntu@$IP" SITE="$SITE" bash -s <<'REMOTE'
set -euo pipefail
until [ -f /var/lib/cloud/maksflower-ready ]; do echo "Жду настройки сервера"; sleep 10; done
[ -d maksflower ] || git clone -q https://github.com/AkseleuMaksat/MaksFlower.git maksflower
cd maksflower && git pull -q --ff-only
if [ ! -f .env ]; then
  umask 077
  secret() { openssl rand -hex "$1"; }
  printf '%s\n' "SITE=$SITE" "JWT_SECRET=$(secret 32)" "DB_PASSWORD=$(secret 16)" "GRAFANA_PASSWORD=$(secret 12)" \
    "FLORIST_PASSWORD=$(secret 8)" "TRACING_SAMPLING=0.1" "COMPOSE_FILE=docker-compose.yml:deploy/compose.prod.yml" > .env
fi
sudo docker compose up -d --build --wait
sudo docker image prune -f >/dev/null
sudo docker compose ps --format '{{.Name}} {{.Status}}'
REMOTE
echo "https://$SITE"
