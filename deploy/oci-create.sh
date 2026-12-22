#!/usr/bin/env bash
# Создаёт в Oracle Cloud сеть и сервер в пределах Always Free: ARM, 2 ядра, 12 ГБ, диск 100 ГБ.
# Повторный запуск находит уже созданное по имени. Перед запуском: oci session authenticate
set -euo pipefail
cd "$(dirname "$0")"
PROFILE=${OCI_PROFILE:-maksflower} NAME=maksflower KEY=${SSH_KEY:-$HOME/.ssh/maksflower_oci}
o() { oci --profile "$PROFILE" --auth security_token "$@"; }
C=$(python3 -c "import configparser,os; c=configparser.ConfigParser(); c.read(os.path.expanduser('~/.oci/config')); print(c['$PROFILE']['tenancy'])")
[ -f "$KEY" ] || ssh-keygen -q -t ed25519 -N '' -C maksflower -f "$KEY"

find_id() { o "${@:1}" --compartment-id "$C" --display-name "$NAME" --query 'data[0].id' --raw-output 2>/dev/null | grep '^ocid1' || true; }

VCN=$(find_id network vcn list)
if [ -z "$VCN" ]; then
  VCN=$(o network vcn create -c "$C" --display-name $NAME --cidr-block 10.0.0.0/16 --wait-for-state AVAILABLE --query data.id --raw-output)
fi
IGW=$(find_id network internet-gateway list --vcn-id "$VCN")
if [ -z "$IGW" ]; then
  IGW=$(o network internet-gateway create -c "$C" --vcn-id "$VCN" --display-name $NAME --is-enabled true --wait-for-state AVAILABLE --query data.id --raw-output)
fi
RT=$(o network vcn get --vcn-id "$VCN" --query 'data."default-route-table-id"' --raw-output)
SL=$(o network vcn get --vcn-id "$VCN" --query 'data."default-security-list-id"' --raw-output)
o network route-table update --rt-id "$RT" --force --route-rules "[{\"destination\":\"0.0.0.0/0\",\"networkEntityId\":\"$IGW\"}]" >/dev/null
rule() { echo "{\"protocol\":\"6\",\"source\":\"0.0.0.0/0\",\"tcpOptions\":{\"destinationPortRange\":{\"min\":$1,\"max\":$1}}}"; }
o network security-list update --security-list-id "$SL" --force --ingress-security-rules "[$(rule 22),$(rule 80),$(rule 443)]" >/dev/null
SUBNET=$(find_id network subnet list --vcn-id "$VCN")
if [ -z "$SUBNET" ]; then
  SUBNET=$(o network subnet create -c "$C" --vcn-id "$VCN" --display-name $NAME --cidr-block 10.0.0.0/24 --wait-for-state AVAILABLE --query data.id --raw-output)
fi
IMAGE=$(o compute image list -c "$C" --operating-system "Canonical Ubuntu" --operating-system-version 24.04 --shape VM.Standard.A1.Flex \
  --sort-by TIMECREATED --query 'data[0].id' --raw-output)

VM=$(o compute instance list -c "$C" --display-name $NAME --query "data[?\"lifecycle-state\"!='TERMINATED' && \"lifecycle-state\"!='TERMINATING'] | [0].id" --raw-output | grep '^ocid1' || true)
if [ -z "$VM" ]; then
  for AD in $(o iam availability-domain list -c "$C" --query 'data[].name | join(`" "`, @)' --raw-output | tr -d '"'); do
    echo "Пробую $AD"
    if OUT=$(o compute instance launch -c "$C" --availability-domain "$AD" --display-name $NAME --shape VM.Standard.A1.Flex \
      --shape-config '{"ocpus":2,"memoryInGBs":12}' --image-id "$IMAGE" --boot-volume-size-in-gbs 100 --subnet-id "$SUBNET" \
      --assign-public-ip true --ssh-authorized-keys-file "$KEY.pub" --user-data-file cloud-init.yaml \
      --wait-for-state RUNNING --query data.id --raw-output 2>&1); then
      VM=$(echo "$OUT" | grep -o 'ocid1\.instance[^" ]*' | tail -1); break
    fi
    echo "$OUT" | grep -E '"(code|message)"' || echo "$OUT" | tail -3
  done
fi
[ -n "$VM" ] || { echo "Сервер не создан"; exit 1; }
o compute instance list-vnics --instance-id "$VM" --query 'data[0]."public-ip"' --raw-output
