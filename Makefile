# ================================================================
# Makefile — Camunda 7 → Kogito Migration PoC
# Usage: make <target>
# ================================================================
.DEFAULT_GOAL := help
SHELL := /bin/bash

# ── Config ────────────────────────────────────────────────────
PROJECT_NAME := camunda-kogito-poc
CAMUNDA_URL  := http://localhost:8080
KOGITO_URL   := http://localhost:8081

.PHONY: help setup build up down logs test smoke benchmark load-test k8s-deploy k8s-teardown clean

## Show available targets
help:
	@echo ""
	@echo "  ╔═══════════════════════════════════════════════╗"
	@echo "  ║  PoC Camunda 7 → Kogito — Available Commands  ║"
	@echo "  ╚═══════════════════════════════════════════════╝"
	@echo ""
	@grep -E '^##' $(MAKEFILE_LIST) | sed 's/## /  /'
	@echo ""

## Full setup: build + start infra + smoke tests
setup:
	chmod +x scripts/*.sh
	./scripts/setup.sh

## Build Maven projects only (no Docker)
build:
	cd camunda7 && mvn clean package -DskipTests -q
	cd kogito    && mvn clean package -DskipTests -q
	@echo "✅ Build complete"

## Build with tests
build-test:
	cd camunda7 && mvn clean verify -q
	cd kogito    && mvn clean verify -q

## Start all Docker Compose services
up:
	docker-compose up -d
	@echo "✅ Stack started. Run: make smoke"

## Stop all services
down:
	docker-compose down

## Tail logs (service=<name>, e.g. make logs service=kogito-app)
logs:
	docker-compose logs -f $(or $(service),kogito-app)

## Run smoke tests
smoke:
	./scripts/smoke-test.sh

## Run unit + integration tests
test:
	cd kogito && mvn test -q
	cd camunda7 && mvn test -q
	@echo "✅ All tests passed"

## Initialize Kafka topics
kafka-init:
	./scripts/init-kafka-topics.sh

## Run performance benchmarks
benchmark:
	./scripts/benchmark.sh

## Run load test scenarios
load-test:
	./scripts/load-test.sh

## Deploy to local Kubernetes (kind)
k8s-deploy:
	./scripts/setup.sh --k8s --skip-build

## Teardown Kubernetes cluster
k8s-teardown:
	./scripts/teardown.sh --k8s

## Clean up all resources (Docker + images)
clean:
	./scripts/teardown.sh
	docker rmi localhost:5000/camunda7-loan:1.0.0-SNAPSHOT 2>/dev/null || true
	docker rmi localhost:5000/poc/kogito-loan-process:1.0.0-SNAPSHOT 2>/dev/null || true
	@echo "✅ Cleanup complete"

## Open all dashboards in browser
dashboards:
	@which open 2>/dev/null && open http://localhost:3000 || xdg-open http://localhost:3000 2>/dev/null || true
	@which open 2>/dev/null && open http://localhost:9090 || xdg-open http://localhost:9090 2>/dev/null || true
	@which open 2>/dev/null && open http://localhost:16686 || xdg-open http://localhost:16686 2>/dev/null || true
	@which open 2>/dev/null && open http://localhost:9080 || xdg-open http://localhost:9080 2>/dev/null || true

## Status of all running services
status:
	docker-compose ps

## Print token for manual API testing
token:
	@curl -sf -X POST \
	  http://localhost:8180/realms/loan-poc/protocol/openid-connect/token \
	  -d "client_id=loan-frontend&grant_type=password&username=applicant1&password=password123" \
	  | python3 -c "import sys,json; t=json.load(sys.stdin)['access_token']; print('TOKEN=' + t[:50] + '...')"

## Submit a test loan to Kogito
test-kogito:
	@curl -sf -X POST $(KOGITO_URL)/api/loans \
	  -H "Content-Type: application/json" \
	  -d '{"applicantId":"MAKE-001","applicantName":"Makefile User","email":"make@poc.local","requestedAmount":120000,"loanPurpose":"HOME_PURCHASE"}' \
	  | python3 -m json.tool

## Submit a test loan to Camunda 7
test-camunda:
	@curl -sf -X POST $(CAMUNDA_URL)/api/loans \
	  -H "Content-Type: application/json" \
	  -d '{"applicantId":"MAKE-C7-001","applicantName":"Camunda User","requestedAmount":120000,"loanPurpose":"HOME_PURCHASE"}' \
	  | python3 -m json.tool
