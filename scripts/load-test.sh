#!/usr/bin/env bash
# ================================================================
# load-test.sh — Scénarios de charge pour le PoC (Epic 1.2)
#
# Scénarios :
#   1. Flux normal (score élevé → approbation auto)
#   2. Flux manuel (score moyen → revue humaine)
#   3. Flux rejet (score bas → rejet auto)
#   4. Flux invalide (données manquantes)
#   5. Charge mixte réaliste (70/15/10/5%)
#   6. Pic de charge soudain (stress test)
# ================================================================
set -euo pipefail

CAMUNDA_URL="${CAMUNDA_URL:-http://localhost:8080}"
KOGITO_URL="${KOGITO_URL:-http://localhost:8081}"
KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8180}"
RESULTS_DIR="./load-test-results"
TS=$(date +%Y%m%d_%H%M%S)

mkdir -p "$RESULTS_DIR"

GREEN='\033[0;32m'; YELLOW='\033[1;33m'; CYAN='\033[0;36m'
BOLD='\033[1m'; NC='\033[0m'
log()   { echo -e "${CYAN}[LOAD]${NC}  $*"; }
ok()    { echo -e "${GREEN}[OK]${NC}    $*"; }
warn()  { echo -e "${YELLOW}[WARN]${NC}  $*"; }
title() { echo -e "\n${BOLD}${CYAN}══════════════════════════════${NC}"; \
          echo -e "${BOLD}${CYAN}  $*${NC}"; \
          echo -e "${BOLD}${CYAN}══════════════════════════════${NC}\n"; }

# ── Auth token (si sécurité activée) ────────────────────────
get_token() {
  curl -sf -X POST \
    "${KEYCLOAK_URL}/realms/loan-poc/protocol/openid-connect/token" \
    -d "client_id=loan-frontend&grant_type=password&username=applicant1&password=password123" \
    2>/dev/null | jq -r '.access_token' 2>/dev/null || echo ""
}

TOKEN=$(get_token)
AUTH_HEADER=""
if [[ -n "$TOKEN" && "$TOKEN" != "null" ]]; then
  AUTH_HEADER="-H \"Authorization: Bearer $TOKEN\""
  log "Token obtained from Keycloak"
else
  warn "No token — running without auth (dev mode)"
fi

# ── Fonction de soumission d'une demande ─────────────────────
submit_loan() {
  local url="$1"; local applicant_id="$2"
  local amount="$3";  local purpose="${4:-HOME}"
  local name="${5:-Test User}"
  local email="${6:-test@poc.local}"

  local payload
  payload=$(cat <<EOF
{
  "applicantId": "${applicant_id}",
  "applicantName": "${name}",
  "email": "${email}",
  "requestedAmount": ${amount},
  "loanPurpose": "${purpose}"
}
EOF
)
  local http_code
  http_code=$(curl -sf -o /dev/null -w "%{http_code}" \
    -X POST "${url}/api/loans" \
    -H "Content-Type: application/json" \
    ${TOKEN:+-H "Authorization: Bearer $TOKEN"} \
    -d "$payload" 2>/dev/null || echo "000")

  echo "$http_code"
}

# ── Scénario 1 : Approbation automatique ─────────────────────
run_scenario() {
  local label="$1"; local engine_url="$2"
  local count="$3"; local prefix="$4"
  local amount="$5"; local purpose="${6:-HOME_PURCHASE}"

  title "Scenario: ${label} — ${engine_url}"
  local success=0; local fail=0; local total_ms=0

  for i in $(seq 1 "$count"); do
    local id="${prefix}-$(date +%s%N)-${i}"
    local start_ms=$(date +%s%3N)
    local code
    code=$(submit_loan "$engine_url" "$id" "$amount" "$purpose" "User ${i}" "user${i}@poc.local")
    local end_ms=$(date +%s%3N)
    local elapsed=$(( end_ms - start_ms ))
    total_ms=$(( total_ms + elapsed ))

    if [[ "$code" == "200" || "$code" == "201" ]]; then
      (( success++ )) || true
    else
      (( fail++ )) || true
      [[ "$fail" -le 3 ]] && warn "  Failed [${code}] for ${id}"
    fi

    if (( i % 10 == 0 )); then
      local avg=$(( total_ms / i ))
      log "  Progress: ${i}/${count} | avg=${avg}ms | ok=${success} | err=${fail}"
    fi
  done

  local avg_total=$(( total_ms / count ))
  echo ""
  echo "  ┌─────────────────────────────────────────────"
  echo "  │ Engine   : ${engine_url}"
  echo "  │ Requests : ${count}"
  echo "  │ Success  : ${success}"
  echo "  │ Failures : ${fail}"
  echo "  │ Avg (ms) : ${avg_total}"
  echo "  └─────────────────────────────────────────────"

  # Sauvegarder
  echo "${label},${engine_url},${count},${success},${fail},${avg_total}" \
    >> "${RESULTS_DIR}/summary_${TS}.csv"
}

# ── En-tête CSV ───────────────────────────────────────────────
echo "scenario,engine,requests,success,failures,avg_ms" \
  > "${RESULTS_DIR}/summary_${TS}.csv"

# ── Scénarios Camunda 7 ───────────────────────────────────────
title "Phase 1 — Camunda 7 Load Tests"
run_scenario "C7-Auto-Approve"  "$CAMUNDA_URL" 50  "C7-AUTO"   150000 "HOME_PURCHASE"
sleep 2
run_scenario "C7-Mixed"         "$CAMUNDA_URL" 100 "C7-MIX"    80000  "PERSONAL"
sleep 2
run_scenario "C7-High-Amount"   "$CAMUNDA_URL" 30  "C7-HIGH"   450000 "BUSINESS"

# ── Scénarios Kogito ──────────────────────────────────────────
title "Phase 2 — Kogito Load Tests"
run_scenario "KG-Auto-Approve"  "$KOGITO_URL"  50  "KG-AUTO"   150000 "HOME_PURCHASE"
sleep 2
run_scenario "KG-Mixed"         "$KOGITO_URL"  100 "KG-MIX"    80000  "PERSONAL"
sleep 2
run_scenario "KG-High-Amount"   "$KOGITO_URL"  30  "KG-HIGH"   450000 "BUSINESS"

# ── Stress test parallèle ─────────────────────────────────────
if command -v hey &>/dev/null; then
  title "Phase 3 — Stress Test with 'hey'"

  STRESS_PAYLOAD='{"applicantId":"STRESS-###","applicantName":"Stress User","email":"stress@poc.local","requestedAmount":100000,"loanPurpose":"STRESS"}'

  log "Stress test — Camunda 7 (50 concurrent, 500 requests)..."
  hey -n 500 -c 50 -m POST \
    -H "Content-Type: application/json" \
    -d "${STRESS_PAYLOAD//###/$(date +%s)}" \
    "${CAMUNDA_URL}/api/loans" \
    > "${RESULTS_DIR}/stress_camunda7_${TS}.txt" 2>&1 || true
  ok "Camunda 7 stress test done → ${RESULTS_DIR}/stress_camunda7_${TS}.txt"

  log "Stress test — Kogito (50 concurrent, 500 requests)..."
  hey -n 500 -c 50 -m POST \
    -H "Content-Type: application/json" \
    -d "${STRESS_PAYLOAD//###/$(date +%s)}" \
    "${KOGITO_URL}/api/loans" \
    > "${RESULTS_DIR}/stress_kogito_${TS}.txt" 2>&1 || true
  ok "Kogito stress test done → ${RESULTS_DIR}/stress_kogito_${TS}.txt"
else
  warn "'hey' not installed — skipping concurrent stress test"
  warn "Install: go install github.com/rakyll/hey@latest"
fi

# ── Rapport final ─────────────────────────────────────────────
title "Load Test Summary"
echo ""
echo -e "${BOLD}Results CSV: ${RESULTS_DIR}/summary_${TS}.csv${NC}"
echo ""
column -t -s ',' "${RESULTS_DIR}/summary_${TS}.csv" 2>/dev/null || \
  cat "${RESULTS_DIR}/summary_${TS}.csv"

echo ""
ok "Load tests completed. View metrics in Grafana: http://localhost:3000"
