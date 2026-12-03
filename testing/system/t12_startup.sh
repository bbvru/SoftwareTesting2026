#!/usr/bin/env bash
# T12 (M4): the container reports UP on /actuator/health within 90 s of starting.
# Runs against the docker compose environment; restarts only the app container, 5 times.
set -u
BASE="${BASE:-http://localhost:8080}"
RUNS="${RUNS:-5}"
LIMIT_S=90
: > testing/results/t12-startup-times.txt

for r in $(seq 1 "$RUNS"); do
  docker compose stop app > /dev/null 2>&1
  START=$(date +%s%N)
  docker compose start app > /dev/null 2>&1
  until curl -s -m 1 "$BASE/actuator/health" | grep -q '"status":"UP"'; do
    sleep 0.2
    if [ $(( ($(date +%s%N) - START) / 1000000000 )) -ge $LIMIT_S ]; then
      echo "T12 FAIL: run $r not UP within ${LIMIT_S}s"; exit 1
    fi
  done
  MS=$(( ($(date +%s%N) - START) / 1000000 ))
  echo "T12: run $r -> UP after $MS ms"
  echo "$MS" >> testing/results/t12-startup-times.txt
done

sort -n testing/results/t12-startup-times.txt | awk -v limit="$LIMIT_S" '
  { x[NR]=$1; s+=$1 } END {
    printf "T12: runs=%d  min=%d ms  mean=%.0f ms  max=%d ms\n", NR, x[1], s/NR, x[NR]
    if (x[NR] < limit*1000) printf "T12 PASS: slowest start %d ms < %d s\n", x[NR], limit
    else                    printf "T12 FAIL: slowest start %d ms >= %d s\n", x[NR], limit
  }'