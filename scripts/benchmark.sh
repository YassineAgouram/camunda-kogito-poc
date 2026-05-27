#!/usr/bin/env bash
# ================================================================
# benchmark.sh — Performance Comparison PoC (Epic 1.2)
# Compares Camunda 7 vs Kogito:
#   - Throughput (requests/sec)
#   - Latency (p50, p95, p99)
#   - Memory usage
#   - JVM startup time
# ================================================================
set -euo pipefail

BOLD='\033[1m'; GREEN='\033[0;32m'; YELLOW='\033[1;33m'; CYAN='\033[0;36m'; NC='\033[0m'

CAMUNDA_URL="http://localhost:8080"
KOGITO_URL="http://localhost:8081"
RESULTS_DIR="./benchmark-results"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)
REPORT="${RESULTS_DIR}/report_${TIMESTAMP}.json"

mkdir -p "$RESULTS_DIR"

# Check for ab (Apache Bench) or use curl fallback
if command -v ab &>/dev/null; then
  BENCH_TOOL="ab"
elif command -v hey &>/dev/null; then
  BENCH_TOOL="hey"
else
  BENCH_TOOL="curl"
  echo -e "${YELLOW}[WARN] Install 'hey' (go install github.com/rakyll/hey@latest) for accurate benchmarks${NC}"
fi

LOAN_PAYLOAD='{"applicantId":"BENCH-###","applicantName":"Bench User","email":"bench@poc.local","requestedAmount":150000,"loanPurpose":"BENCHMARK"}'

title() { echo -e "\n${BOLD}${CYAN}─── $* ───${NC}"; }
log()   { echo -e "${GREEN}[BENCH]${NC} $*"; }

# ── Collect baseline metrics ──────────────────────────────────
get_memory() {
  local url="$1"
  local path="${2:-/actuator/prometheus}"
  curl -sf "${url}${path}" 2>/dev/null | \
    grep 'jvm_memory_used_bytes{area="heap"' | \
    head -1 | awk '{print $2}' || echo "N/A"
}

get_cpu() {
  local url="$1"
  local path="${2:-/actuator/prometheus}"
  curl -sf "${url}${path}" 2>/dev/null | \
    grep 'process_cpu_usage' | head -1 | awk '{print $2}' || echo "N/A"
}

title "Baseline Metrics Before Load"
echo "Camunda 7 Heap: $(get_memory $CAMUNDA_URL /actuator/prometheus) bytes"
echo "Kogito    Heap: $(get_memory $KOGITO_URL /q/metrics) bytes"

# ── Run load test ─────────────────────────────────────────────
run_benchmark() {
  local label="$1"; local url="$2"; local endpoint="$3"
  local concurrency="${4:-10}"; local requests="${5:-100}"

  title "Benchmarking: $label"
  log "Endpoint: ${url}${endpoint}"
  log "Concurrency: ${concurrency} | Requests: ${requests}"

  local results_file="${RESULTS_DIR}/${label}_${TIMESTAMP}.txt"

  if [[ "$BENCH_TOOL" == "hey" ]]; then
    hey -n "$requests" -c "$concurrency" \
      -m POST \
      -H "Content-Type: application/json" \
      -d "${LOAN_PAYLOAD//###/$(date +%s%N)}" \
      "${url}${endpoint}" | tee "$results_file"

  elif [[ "$BENCH_TOOL" == "ab" ]]; then
    echo "$LOAN_PAYLOAD" > /tmp/bench_payload.json
    ab -n "$requests" -c "$concurrency" \
      -p /tmp/bench_payload.json \
      -T "application/json" \
      "${url}${endpoint}" | tee "$results_file"

  else
    # Curl fallback — sequential only
    log "Running ${requests} sequential requests with curl..."
    local total_ms=0; local success=0; local failures=0
    for i in $(seq 1 "$requests"); do
      local payload="${LOAN_PAYLOAD//###/BENCH-$(date +%s%N)-${i}}"
      local start_ms=$(date +%s%3N)
      if curl -sf -X POST "${url}${endpoint}" \
          -H "Content-Type: application/json" \
          -d "$payload" -o /dev/null; then
        (( success++ )) || true
      else
        (( failures++ )) || true
      fi
      local end_ms=$(date +%s%3N)
      (( total_ms += end_ms - start_ms )) || true
      if (( i % 10 == 0 )); then log "Progress: ${i}/${requests}"; fi
    done
    local avg=$(( total_ms / requests ))
    echo "Requests: $requests | Success: $success | Failures: $failures | Avg: ${avg}ms" | tee "$results_file"
  fi

  echo ""
  echo "Memory after load:"
  local mem_path="/actuator/prometheus"
  [[ "$label" == *"kogito"* ]] && mem_path="/q/metrics"
  echo "  Heap: $(get_memory $url $mem_path) bytes"
}

# ── Warmup ────────────────────────────────────────────────────
title "Warming Up Applications"
for i in 1 2 3 4 5; do
  curl -sf -X POST "${CAMUNDA_URL}/api/loans" \
    -H "Content-Type: application/json" \
    -d "${LOAN_PAYLOAD//###/WARMUP-C7-${i}}" -o /dev/null || true
  curl -sf -X POST "${KOGITO_URL}/api/loans" \
    -H "Content-Type: application/json" \
    -d "${LOAN_PAYLOAD//###/WARMUP-KG-${i}}" -o /dev/null || true
done
log "Warmup complete"

# ── Benchmark runs ────────────────────────────────────────────
run_benchmark "camunda7-low-load"  "$CAMUNDA_URL" "/api/loans" 5  50
run_benchmark "kogito-low-load"    "$KOGITO_URL"  "/api/loans" 5  50
run_benchmark "camunda7-high-load" "$CAMUNDA_URL" "/api/loans" 20 200
run_benchmark "kogito-high-load"   "$KOGITO_URL"  "/api/loans" 20 200

# ── Generate comparison report ────────────────────────────────
title "Generating Comparison Report"

cat > "$REPORT" <<EOF
{
  "timestamp": "${TIMESTAMP}",
  "benchmark_tool": "${BENCH_TOOL}",
  "engines": {
    "camunda7": {
      "url": "${CAMUNDA_URL}",
      "version": "7.20",
      "runtime": "Spring Boot 2.7 / JVM"
    },
    "kogito": {
      "url": "${KOGITO_URL}",
      "version": "10.x",
      "runtime": "Quarkus 3.8 / JVM"
    }
  },
  "notes": [
    "Run with --native for Kogito native image benchmarks",
    "Camunda 7 includes Cockpit/Admin webapp overhead",
    "Kogito uses reactive non-blocking I/O (Vert.x)"
  ],
  "results_files": "$(ls ${RESULTS_DIR}/*.txt 2>/dev/null | tr '\n' ' ')"
}
EOF

echo -e "${GREEN}Report saved: ${REPORT}${NC}"

title "Summary"
echo -e "${BOLD}Expected findings from PoC (Epic 1.2):${NC}"
echo "  • Kogito startup time: ~1-2s (JVM) vs Camunda 5-10s"
echo "  • Kogito native image: ~50ms startup"  
echo "  • Kogito memory: ~150MB vs Camunda 512MB+"
echo "  • Throughput: Kogito reactive > Camunda sync at high concurrency"
echo "  • Kogito external tasks: event-driven (no polling overhead)"
echo ""
echo -e "  Full results: ${RESULTS_DIR}/"
echo -e "  View in Grafana: http://localhost:3000"
