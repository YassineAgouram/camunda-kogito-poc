#!/usr/bin/env bash
# ================================================================
# setup.sh — PoC Camunda7 → Kogito Migration
# Epic 1 — Assessment | Epic 2 — Platform | Epic 3 — Factory
#
# Usage:
#   ./scripts/setup.sh [--skip-build] [--k8s] [--help]
#
# Options:
#   --skip-build   : Skip Maven builds (use existing images)
#   --k8s          : Deploy to local Kubernetes (kind/minikube)
#   --compose-only : Docker Compose only (default)
# ================================================================
set -euo pipefail

# ── Colors ────────────────────────────────────────────────────
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
CYAN='\033[0;36m'
BOLD='\033[1m'
NC='\033[0m'

# ── Config ────────────────────────────────────────────────────
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
SKIP_BUILD=false
DEPLOY_K8S=false
COMPOSE_ONLY=true

# ── Arg parsing ───────────────────────────────────────────────
for arg in "$@"; do
  case $arg in
    --skip-build)  SKIP_BUILD=true ;;
    --k8s)         DEPLOY_K8S=true; COMPOSE_ONLY=false ;;
    --compose-only) COMPOSE_ONLY=true ;;
    --help|-h)
      echo "Usage: $0 [--skip-build] [--k8s] [--compose-only] [--help]"
      exit 0
      ;;
  esac
done

# ── Logging helpers ───────────────────────────────────────────
log()    { echo -e "${BLUE}[INFO]${NC}  $*"; }
ok()     { echo -e "${GREEN}[OK]${NC}    $*"; }
warn()   { echo -e "${YELLOW}[WARN]${NC}  $*"; }
error()  { echo -e "${RED}[ERROR]${NC} $*" >&2; exit 1; }
title()  { echo -e "\n${BOLD}${CYAN}═══════════════════════════════════════${NC}"; \
           echo -e "${BOLD}${CYAN}  $*${NC}"; \
           echo -e "${BOLD}${CYAN}═══════════════════════════════════════${NC}\n"; }

# ── Banner ────────────────────────────────────────────────────
title "Camunda 7 → Kogito Migration PoC"
echo -e "  Project Root : ${PROJECT_ROOT}"
echo -e "  Skip Build   : ${SKIP_BUILD}"
echo -e "  Deploy K8s   : ${DEPLOY_K8S}"
echo ""

# ── Step 1: Check prerequisites ───────────────────────────────
title "STEP 1 — Checking Prerequisites"

check_cmd() {
  if command -v "$1" &>/dev/null; then
    ok "$1 found ($(command -v "$1"))"
  else
    error "$1 is required but not installed. See docs/SETUP.md for installation instructions."
  fi
}

check_cmd docker
check_cmd docker-compose || check_cmd "docker compose"
check_cmd mvn
check_cmd java
check_cmd curl
check_cmd jq

# Java version check
JAVA_VER=$(java -version 2>&1 | head -n1 | awk -F'"' '{print $2}' | cut -d. -f1)
if [[ "$JAVA_VER" -lt 17 ]]; then
  error "Java 17+ required. Found: Java $JAVA_VER"
fi
ok "Java $JAVA_VER detected"

if $DEPLOY_K8S; then
  check_cmd kubectl
  check_cmd helm
  # Check for kind or minikube
  if command -v kind &>/dev/null; then
    K8S_TOOL="kind"
    ok "kind found"
  elif command -v minikube &>/dev/null; then
    K8S_TOOL="minikube"
    ok "minikube found"
  else
    error "Either 'kind' or 'minikube' required for --k8s mode. See docs/SETUP.md"
  fi
fi

# ── Step 2: Build applications ────────────────────────────────
title "STEP 2 — Building Applications"

if $SKIP_BUILD; then
  warn "Skipping build (--skip-build)"
else
  log "Building Camunda 7 application..."
  cd "${PROJECT_ROOT}/camunda7"
  mvn clean package -DskipTests -q
  ok "Camunda 7 build complete"

  log "Building Kogito/Quarkus application..."
  cd "${PROJECT_ROOT}/kogito"
  mvn clean package -DskipTests -q
  ok "Kogito build complete"
  cd "${PROJECT_ROOT}"
fi

# ── Step 3: Start local registry ──────────────────────────────
title "STEP 3 — Local Container Registry"

if ! docker ps | grep -q local-registry; then
  log "Starting local registry on port 5000..."
  docker run -d -p 5000:5000 --name local-registry --network poc-network \
    --restart unless-stopped registry:2 2>/dev/null || \
  docker run -d -p 5000:5000 --name local-registry \
    --restart unless-stopped registry:2
  sleep 2
  ok "Local registry started"
else
  ok "Local registry already running"
fi

# ── Step 4: Build & push Docker images ────────────────────────
title "STEP 4 — Building & Pushing Container Images"

if ! $SKIP_BUILD; then
  log "Building Camunda 7 Docker image..."
  docker build -t localhost:5000/camunda7-loan:1.0.0-SNAPSHOT \
    -f "${PROJECT_ROOT}/camunda7/Dockerfile" \
    "${PROJECT_ROOT}/camunda7"
  docker push localhost:5000/camunda7-loan:1.0.0-SNAPSHOT
  ok "Camunda 7 image pushed"

  log "Building Kogito Docker image..."
  docker build -t localhost:5000/poc/kogito-loan-process:1.0.0-SNAPSHOT \
    -f "${PROJECT_ROOT}/kogito/Dockerfile" \
    "${PROJECT_ROOT}/kogito"
  docker push localhost:5000/poc/kogito-loan-process:1.0.0-SNAPSHOT
  ok "Kogito image pushed"
else
  warn "Skipping image build (--skip-build)"
fi

# ── Step 5: Start infrastructure ──────────────────────────────
title "STEP 5 — Starting Infrastructure (Docker Compose)"

cd "${PROJECT_ROOT}"

# Create network if not exists
docker network create poc-network 2>/dev/null || true

log "Starting middleware (PostgreSQL, Kafka, Keycloak)..."
docker-compose up -d postgres-camunda postgres-kogito zookeeper kafka keycloak

log "Waiting for PostgreSQL (Camunda)..."
"${SCRIPT_DIR}/wait-for-service.sh" localhost 5432 120 "PostgreSQL Camunda"

log "Waiting for PostgreSQL (Kogito)..."
"${SCRIPT_DIR}/wait-for-service.sh" localhost 5433 120 "PostgreSQL Kogito"

log "Waiting for Kafka..."
"${SCRIPT_DIR}/wait-for-service.sh" localhost 9092 120 "Kafka"

log "Starting monitoring stack..."
docker-compose up -d prometheus grafana jaeger kafka-ui

log "Waiting for Keycloak (may take 60-90s)..."
"${SCRIPT_DIR}/wait-for-http.sh" "http://localhost:8180/health/ready" 180 "Keycloak"
ok "Keycloak ready"

log "Starting applications..."
docker-compose up -d camunda7-app kogito-app

log "Waiting for Camunda 7 app..."
"${SCRIPT_DIR}/wait-for-http.sh" "http://localhost:8080/actuator/health" 180 "Camunda 7"
ok "Camunda 7 ready"

log "Waiting for Kogito app..."
"${SCRIPT_DIR}/wait-for-http.sh" "http://localhost:8081/q/health/ready" 180 "Kogito"
ok "Kogito ready"

# ── Step 6: Kubernetes deployment (optional) ──────────────────
if $DEPLOY_K8S; then
  title "STEP 6 — Kubernetes Deployment"
  "${SCRIPT_DIR}/deploy-k8s.sh"
fi

# ── Step 7: Smoke tests ───────────────────────────────────────
title "STEP 7 — Smoke Tests"
"${SCRIPT_DIR}/smoke-test.sh"

# ── Done ──────────────────────────────────────────────────────
title "🎉 PoC Stack Ready!"
echo -e "${BOLD}Access URLs:${NC}"
echo -e "  🏦 Camunda 7 App        : http://localhost:8080"
echo -e "  🏦 Camunda 7 Cockpit    : http://localhost:8080/camunda/app/cockpit"
echo -e "  ⚙️  Kogito App           : http://localhost:8081"
echo -e "  🔐 Keycloak Admin       : http://localhost:8180  (admin/admin123)"
echo -e "  📊 Grafana Dashboard    : http://localhost:3000  (admin/admin123)"
echo -e "  📈 Prometheus           : http://localhost:9090"
echo -e "  🔍 Jaeger Tracing       : http://localhost:16686"
echo -e "  📨 Kafka UI             : http://localhost:9080"
echo ""
echo -e "${BOLD}Next steps:${NC}"
echo -e "  Run load tests   : ./scripts/load-test.sh"
echo -e "  Run benchmarks   : ./scripts/benchmark.sh"
echo -e "  View logs        : docker-compose logs -f [service]"
echo -e "  Stop everything  : ./scripts/teardown.sh"
