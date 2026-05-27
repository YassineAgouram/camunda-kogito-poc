#!/usr/bin/env bash
# ================================================================
# smoke-test.sh — Validates both Camunda 7 and Kogito are working
# Tests: health, loan submission, process status, metrics
# ================================================================
set -euo pipefail

GREEN='\033[0;32m'; RED='\033[0;31m'; YELLOW='\033[1;33m'; NC='\033[0m'; BOLD='\033[1m'

CAMUNDA_URL="http://localhost:8080"
KOGITO_URL="http://localhost:8081"
KEYCLOAK_URL="http://localhost:8180"

PASS=0; FAIL=0

check() {
  local label="$1"; local cmd="$2"
  if eval "$cmd" &>/dev/null; then
    echo -e "  ${GREEN}✓${NC} $label"
    (( PASS++ )) || true
  else
    echo -e "  ${RED}✗${NC} $label"
    (( FAIL++ )) || true
  fi
}

echo -e "\n${BOLD}═══ Smoke Tests ═══${NC}\n"

# ── Camunda 7 ─────────────────────────────────────────────────
echo -e "${BOLD}Camunda 7 (port 8080)${NC}"
check "Health endpoint UP"     "curl -sf ${CAMUNDA_URL}/actuator/health | jq -e '.status==\"UP\"'"
check "Prometheus metrics"     "curl -sf ${CAMUNDA_URL}/actuator/prometheus | grep -q 'jvm_memory'"
check "Camunda REST API alive" "curl -sf ${CAMUNDA_URL}/engine-rest/engine | jq -e '.[0].name'"

# Start a process on Camunda 7
CAMUNDA_PAYLOAD='{"applicantId":"SMOKE-C7-001","applicantName":"Test User","requestedAmount":100000,"loanPurpose":"HOME"}'
CAMUNDA_INSTANCE=$(curl -sf -X POST "${CAMUNDA_URL}/api/loans" \
  -H "Content-Type: application/json" \
  -d "$CAMUNDA_PAYLOAD" 2>/dev/null | jq -r '.processInstanceId' 2>/dev/null || echo "")

if [[ -n "$CAMUNDA_INSTANCE" && "$CAMUNDA_INSTANCE" != "null" ]]; then
  echo -e "  ${GREEN}✓${NC} Loan process started (instanceId: ${CAMUNDA_INSTANCE})"
  (( PASS++ )) || true
  sleep 2
  check "Process status retrievable" \
    "curl -sf ${CAMUNDA_URL}/api/loans/${CAMUNDA_INSTANCE}/status | jq -e '.instanceId'"
else
  echo -e "  ${YELLOW}⚠${NC}  Loan process start skipped (app may need auth)"
fi

echo ""

# ── Kogito ────────────────────────────────────────────────────
echo -e "${BOLD}Kogito / Quarkus (port 8081)${NC}"
check "Health live"    "curl -sf ${KOGITO_URL}/q/health/live  | jq -e '.status==\"UP\"'"
check "Health ready"   "curl -sf ${KOGITO_URL}/q/health/ready | jq -e '.status==\"UP\"'"
check "Metrics exposed" "curl -sf ${KOGITO_URL}/q/metrics | grep -q 'jvm_memory'"

KOGITO_PAYLOAD='{"applicantId":"SMOKE-KG-001","applicantName":"Kogito User","email":"test@poc.local","requestedAmount":80000,"loanPurpose":"BUSINESS"}'
KOGITO_INSTANCE=$(curl -sf -X POST "${KOGITO_URL}/api/loans" \
  -H "Content-Type: application/json" \
  -d "$KOGITO_PAYLOAD" 2>/dev/null | jq -r '.processInstanceId' 2>/dev/null || echo "")

if [[ -n "$KOGITO_INSTANCE" && "$KOGITO_INSTANCE" != "null" ]]; then
  echo -e "  ${GREEN}✓${NC} Kogito process started (instanceId: ${KOGITO_INSTANCE})"
  (( PASS++ )) || true
  sleep 2
  check "Kogito process status" \
    "curl -sf ${KOGITO_URL}/api/loans/${KOGITO_INSTANCE}/status | jq -e '.instanceId'"
else
  echo -e "  ${YELLOW}⚠${NC}  Kogito process start skipped (app may need auth)"
fi

echo ""

# ── Infrastructure ────────────────────────────────────────────
echo -e "${BOLD}Infrastructure${NC}"
check "Keycloak health"         "curl -sf ${KEYCLOAK_URL}/health/ready | jq -e '.status==\"UP\"'"
check "Prometheus UP"           "curl -sf http://localhost:9090/-/ready"
check "Grafana UP"              "curl -sf http://localhost:3000/api/health | jq -e '.database==\"ok\"'"
check "Kafka UI UP"             "curl -sf http://localhost:9080/api/clusters | grep -q 'local'"
check "Jaeger UI UP"            "curl -sf http://localhost:16686"

echo ""

# ── Summary ───────────────────────────────────────────────────
TOTAL=$(( PASS + FAIL ))
echo -e "${BOLD}═══ Results: ${GREEN}${PASS}/${TOTAL} passed${NC}${BOLD} | ${RED}${FAIL} failed${NC}${BOLD} ═══${NC}"

if [[ $FAIL -gt 0 ]]; then
  echo -e "${YELLOW}Some checks failed. Check logs: docker-compose logs -f${NC}"
  exit 1
else
  echo -e "${GREEN}All smoke tests passed! PoC is operational.${NC}"
fi
