#!/usr/bin/env bash
# T3 (R9): GET /carriers/{carrierId}/shipments returns shipments oldest dispatchDate first,
# verified against real DynamoDB (LocalStack) through the running Docker image.
set -u
BASE="${BASE:-http://localhost:8080}"

uuid() {
  printf '%04x%04x-%04x-4%03x-%04x-%04x%04x%04x\n' $RANDOM $RANDOM $RANDOM $((RANDOM % 4096)) \
    $(( (RANDOM & 0x3fff) | 0x8000 )) $RANDOM $RANDOM $RANDOM
}

echo "T3: waiting for $BASE/actuator/health ..."
for i in $(seq 1 120); do
  curl -s -m 2 "$BASE/actuator/health" | grep -q '"status":"UP"' && break
  sleep 1
done

CARRIER=$(uuid)   # fresh carrier each run, so old data cannot interfere
echo "T3: carrier $CARRIER"

# Register three shipments, deliberately NOT in date order
for DATE in 2026-11-22 2026-11-20 2026-11-21; do
  CODE=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/dispatch/manifests" \
    -H "Content-Type: application/json" \
    -d "{\"manifestNo\":\"$(uuid)\",
         \"carrier\":{\"carrierId\":\"$CARRIER\",\"name\":\"Campus Couriers\",\"contactEmail\":\"ops@campus-couriers.example\"},
         \"dispatchDate\":\"$DATE\",
         \"parcels\":[{\"tariffCode\":\"TRF-1\",\"weightKg\":1.0}]}")
  echo "T3: registered dispatchDate $DATE -> HTTP $CODE"
  [ "$CODE" = "201" ] || { echo "T3 FAIL: registration returned $CODE"; exit 1; }
done

BODY=$(curl -s "$BASE/carriers/$CARRIER/shipments")
ACTUAL=$(echo "$BODY" | grep -o '"dispatchDate":"[0-9-]*"' | cut -d'"' -f4 | tr '\n' ' ' | sed 's/ $//')
EXPECTED="2026-11-20 2026-11-21 2026-11-22"

echo "T3: expected order: $EXPECTED"
echo "T3: actual order:   $ACTUAL"
if [ "$ACTUAL" = "$EXPECTED" ]; then
  echo "T3 PASS: shipments returned oldest dispatchDate first (real DynamoDB index)"
else
  echo "T3 FAIL: wrong order"; echo "$BODY"; exit 1
fi