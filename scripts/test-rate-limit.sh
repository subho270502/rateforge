#!/bin/bash
# ─────────────────────────────────────────────────────────────────────────────
# test-rate-limit.sh
# Fires HTTP requests against the gateway to verify rate limiting behaviour.
# Usage:  chmod +x scripts/test-rate-limit.sh && ./scripts/test-rate-limit.sh
# ─────────────────────────────────────────────────────────────────────────────

GATEWAY="http://localhost:8080"
API_KEY="test-client-$(date +%s)"   # unique key per run avoids window collisions
PASSES=0
REJECTS=0

echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "  API Gateway — Rate Limit Test"
echo "  Target : $GATEWAY"
echo "  API Key: $API_KEY"
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"

# ── Test 1: Sliding window on /users (limit = 60/min) ────────────────────────
echo ""
echo "TEST 1 — Sliding Window  /users  (limit=60/min)"
echo "  Sending 70 requests rapidly..."

for i in $(seq 1 70); do
  CODE=$(curl -s -o /dev/null -w "%{http_code}" \
    -H "X-API-Key: $API_KEY" \
    "$GATEWAY/users/get")

  if [ "$CODE" = "200" ] || [ "$CODE" = "502" ] || [ "$CODE" = "503" ]; then
    PASSES=$((PASSES + 1))
    printf "."
  elif [ "$CODE" = "429" ]; then
    REJECTS=$((REJECTS + 1))
    printf "X"
  else
    printf "?"
  fi
done
echo ""
echo "  ✅ Allowed : $PASSES  ❌ Rejected : $REJECTS"

# ── Test 2: Token bucket on /orders (limit = 30/min) ─────────────────────────
PASSES=0; REJECTS=0
echo ""
echo "TEST 2 — Token Bucket    /orders  (limit=30/min)"
echo "  Sending 40 requests rapidly..."

for i in $(seq 1 40); do
  CODE=$(curl -s -o /dev/null -w "%{http_code}" \
    -H "X-API-Key: $API_KEY" \
    "$GATEWAY/orders/get")

  if [ "$CODE" = "200" ] || [ "$CODE" = "502" ] || [ "$CODE" = "503" ]; then
    PASSES=$((PASSES + 1)); printf "."
  elif [ "$CODE" = "429" ]; then
    REJECTS=$((REJECTS + 1)); printf "X"
  else printf "?"
  fi
done
echo ""
echo "  ✅ Allowed : $PASSES  ❌ Rejected : $REJECTS"

# ── Test 3: Response headers inspection ──────────────────────────────────────
echo ""
echo "TEST 3 — Response Headers"
HEADERS=$(curl -sI -H "X-API-Key: $API_KEY-fresh" "$GATEWAY/products/get")
echo "$HEADERS" | grep -i "X-RateLimit\|Retry-After\|X-Gateway"

# ── Test 4: Prometheus metrics ────────────────────────────────────────────────
echo ""
echo "TEST 4 — Prometheus Metrics"
METRICS=$(curl -s "$GATEWAY/actuator/prometheus")
echo "  gateway_ratelimit_rejected_total :"
echo "$METRICS" | grep "gateway_ratelimit_rejected_total" | head -5
echo "  gateway_ratelimit_overhead_ms    :"
echo "$METRICS" | grep "gateway_ratelimit_overhead_ms_bucket" | head -3

# ── Test 5: Redis key inspection ──────────────────────────────────────────────
echo ""
echo "TEST 5 — Redis Keys (requires redis-cli)"
if command -v redis-cli &> /dev/null; then
  echo "  Keys matching ratelimit:sw:*"
  redis-cli --scan --pattern "ratelimit:sw:*" | head -5
  echo "  ZCARD for test key:"
  redis-cli ZCARD "ratelimit:sw:key:${API_KEY}:users" 2>/dev/null || echo "  (key not found — connect to Docker Redis)"
else
  echo "  redis-cli not found locally. Run inside Docker:"
  echo "  docker exec -it gateway-redis redis-cli KEYS 'ratelimit:*'"
fi

echo ""
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
echo "  Test complete. Open Grafana: http://localhost:3000"
echo "  admin / admin → API Gateway dashboard"
echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
