#!/usr/bin/env bash
# T11 (M1): POST /dispatch/manifests (2 parcels) answers in under 500 ms at the 95th percentile.
# Statistical test against the running system (Docker + LocalStack + tariff service).
set -u
BASE="${BASE:-http://localhost:8080}"
N="${N:-100}"          # measured requests
WARMUP="${WARMUP:-10}" # discarded: the JVM is still warming up
LIMIT_MS=500
RAW="testing/results/t11-latencies.txt"

uuid() {
  printf '%04x%04x-%04x-4%03x-%04x-%04x%04x%04x\n' $RANDOM $RANDOM $RANDOM $((RANDOM % 4096)) \
    $(( (RANDOM & 0x3fff) | 0x8000 )) $RANDOM $RANDOM $RANDOM
}

post() {   # prints "<http code> <seconds>"
  curl -s -o /dev/null -w '%{http_code} %{time_total}' -X POST "$BASE/dispatch/manifests" \
    -H "Content-Type: application/json" \
    -d "{\"manifestNo\":\"$(uuid)\",
         \"carrier\":{\"carrierId\":\"$CARRIER\",\"name\":\"Campus Couriers\",\"contactEmail\":\"ops@campus-couriers.example\"},
         \"dispatchDate\":\"2026-11-20\",
         \"parcels\":[{\"tariffCode\":\"TRF-1\",\"weightKg\":2.5},{\"tariffCode\":\"TRF-2\",\"weightKg\":0.8}]}"
}

echo "T11: waiting for $BASE/actuator/health ..."
for i in $(seq 1 120); do
  curl -s -m 2 "$BASE/actuator/health" | grep -q '"status":"UP"' && break
  sleep 1
done
CARRIER=$(uuid)

echo "T11: $WARMUP warm-up requests (not measured)"
for i in $(seq 1 "$WARMUP"); do post > /dev/null; done

echo "T11: $N measured requests"
: > "$RAW"
for i in $(seq 1 "$N"); do
  read -r CODE SECS <<< "$(post)"
  [ "$CODE" = "201" ] || { echo "T11 FAIL: request $i returned HTTP $CODE"; exit 1; }
  awk -v s="$SECS" 'BEGIN{printf "%.1f\n", s*1000}' >> "$RAW"
done

sort -n "$RAW" | awk -v limit="$LIMIT_MS" '
  { x[NR]=$1; sum+=$1; sq+=$1*$1 }
  END {
    n=NR; mean=sum/n; sd=sqrt((sq-n*mean*mean)/(n-1)); se=sd/sqrt(n)
    p50=x[int(0.50*n+0.5)]; i95=int(0.95*n); if (i95<0.95*n) i95++; p95=x[i95]
    printf "T11: n=%d  mean=%.1f ms  sd=%.1f ms  median=%.1f ms  p95=%.1f ms  max=%.1f ms\n", n, mean, sd, p50, p95, x[n]
    printf "T11: 95%% confidence interval for the mean: [%.1f, %.1f] ms\n", mean-1.96*se, mean+1.96*se
    if (p95 < limit) printf "T11 PASS: p95 %.1f ms < %d ms\n", p95, limit
    else             printf "T11 FAIL: p95 %.1f ms >= %d ms\n", p95, limit
  }'