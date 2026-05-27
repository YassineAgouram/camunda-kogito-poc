#!/usr/bin/env bash
# ================================================================
# init-kafka-topics.sh — Crée tous les topics Kafka du PoC
# Epic 2.4 — Middleware deployment
# À exécuter une fois après démarrage de Kafka
# ================================================================
set -euo pipefail

KAFKA_CONTAINER="${KAFKA_CONTAINER:-kafka}"
KAFKA_BROKER="${KAFKA_BROKER:-kafka:29092}"

GREEN='\033[0;32m'; BLUE='\033[0;34m'; NC='\033[0m'
log() { echo -e "${BLUE}[KAFKA]${NC} $*"; }
ok()  { echo -e "${GREEN}[OK]${NC}   $*"; }

create_topic() {
  local name="$1"
  local partitions="${2:-3}"
  local retention_ms="${3:-604800000}"   # 7 jours par défaut
  local cleanup_policy="${4:-delete}"

  log "Creating topic: ${name} (partitions=${partitions}, retention=${retention_ms}ms)"

  docker exec "$KAFKA_CONTAINER" \
    kafka-topics --create \
      --bootstrap-server "$KAFKA_BROKER" \
      --topic "$name" \
      --partitions "$partitions" \
      --replication-factor 1 \
      --config "retention.ms=${retention_ms}" \
      --config "cleanup.policy=${cleanup_policy}" \
      --if-not-exists 2>&1 | grep -v "already exists" || true

  ok "Topic ready: ${name}"
}

echo ""
log "Initializing Kafka topics for Camunda7 → Kogito PoC"
echo ""

# ── Topics Métier ─────────────────────────────────────────────
create_topic "loan-notifications"        3  604800000  "delete"   # 7j  — notifications décisions
create_topic "credit-scoring-request"    3  3600000    "delete"   # 1h  — demandes scoring
create_topic "credit-scoring-response"   3  3600000    "delete"   # 1h  — réponses scoring

# ── Topics Événements Process ─────────────────────────────────
create_topic "process-events"            6  2592000000 "delete"   # 30j — audit trail
create_topic "process-instance-events"   3  2592000000 "delete"   # 30j — Data Index feed
create_topic "kogito-process-error"      3  604800000  "delete"   # 7j  — dead letter queue

# ── Topics Coexistence (Epic 1.3) ─────────────────────────────
create_topic "migration-routing"         1  86400000   "delete"   # 1j  — routage Camunda/Kogito

echo ""
log "Listing all topics:"
docker exec "$KAFKA_CONTAINER" \
  kafka-topics --list --bootstrap-server "$KAFKA_BROKER"

echo ""
ok "All Kafka topics initialized successfully"
