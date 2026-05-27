#!/usr/bin/env bash
# teardown.sh — Stop and clean up all PoC resources
set -euo pipefail
RED='\033[0;31m'; YELLOW='\033[1;33m'; NC='\033[0m'
warn() { echo -e "${YELLOW}[TEARDOWN]${NC} $*"; }
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"

warn "Stopping Docker Compose stack..."
cd "$PROJECT_ROOT" && docker-compose down -v --remove-orphans || true

warn "Removing local registry..."
docker rm -f local-registry 2>/dev/null || true

warn "Removing Docker network..."
docker network rm poc-network 2>/dev/null || true

# Optional: remove kind cluster
if [[ "${1:-}" == "--k8s" ]]; then
  warn "Destroying kind cluster..."
  kind delete cluster --name poc-cluster 2>/dev/null || true
fi

echo -e "${RED}[DONE]${NC} All PoC resources removed."
