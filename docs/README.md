# PoC — Migration Camunda 7 → Kogito / Quarkus / Kubernetes

> **Proof of Concept** : Évaluation de faisabilité et de performance de la migration
> d'un workflow de prêt bancaire de Camunda 7 vers Kogito sur Quarkus/Kubernetes,
> avec streaming Kafka, persistance PostgreSQL, sécurité Keycloak et observabilité Prometheus/Grafana.

---

## Table des Matières

1. [Vue d'ensemble](#vue-densemble)
2. [Architecture](#architecture)
3. [Prérequis](#prérequis)
4. [Démarrage rapide](#démarrage-rapide)
5. [Structure du projet](#structure-du-projet)
6. [Phases du PoC](#phases-du-poc)
7. [Comparaison technique](#comparaison-technique)
8. [Observabilité](#observabilité)
9. [Sécurité](#sécurité)
10. [Tests et benchmarks](#tests-et-benchmarks)
11. [Checklist Epic](#checklist-epic)

---

## Vue d'ensemble

Ce PoC implémente et migre un **processus d'approbation de prêt** pour étudier :

- La **faisabilité** de la migration Camunda 7 → Kogito
- Les **patterns de remplacement** (JavaDelegate → CDI, External Task → CloudEvent)
- Les **performances** comparées des deux moteurs
- La **stratégie de coexistence** pendant la transition

### Workflow métier

```
Demande de prêt → Validation → Scoring crédit → Décision (auto/manuel) → Notification
```

---

## Architecture

```
┌─────────────────────────────────────────────────────────────────────────┐
│                        Kubernetes Cluster (local)                        │
│                                                                           │
│  ┌──────────────────┐    ┌────────────────────────────────────────────┐  │
│  │  Namespace:       │    │  Namespace: kogito-poc                      │  │
│  │  camunda7-poc     │    │                                             │  │
│  │                   │    │  ┌─────────────────┐  ┌─────────────────┐  │  │
│  │  ┌─────────────┐  │    │  │  Kogito Process │  │  Kogito Jobs    │  │  │
│  │  │  Camunda 7  │  │    │  │  Service (x2)   │  │  Service        │  │  │
│  │  │  Spring Boot│  │    │  │  Quarkus 3.8    │  │                 │  │  │
│  │  │  (Legacy)   │  │    │  └────────┬────────┘  └─────────────────┘  │  │
│  │  └──────┬──────┘  │    │           │                                 │  │
│  │         │         │    │  ┌─────────────────┐                       │  │
│  └─────────┼─────────┘    │  │   Data Index    │                       │  │
│            │              │  │  (History API)  │                       │  │
│            │              │  └─────────────────┘                       │  │
│            │              └────────────────────────────────────────────┘  │
│            │                              │                               │
│   ┌────────▼──────────────────────────────▼───────────────────────────┐   │
│   │                   Namespace: messaging                              │   │
│   │         ┌─────────────────────────────────────────┐                │   │
│   │         │  Kafka (Strimzi)                         │                │   │
│   │         │  Topics: credit-scoring-request/response │                │   │
│   │         │          loan-notifications               │                │   │
│   │         └─────────────────────────────────────────┘                │   │
│   └────────────────────────────────────────────────────────────────────┘   │
│                                                                           │
│   ┌────────────────────────────────────────────────────────────────────┐   │
│   │                   Infrastructure                                    │   │
│   │   PostgreSQL (Camunda) │ PostgreSQL (Kogito) │ Keycloak (OIDC)     │   │
│   └────────────────────────────────────────────────────────────────────┘   │
│                                                                           │
│   ┌────────────────────────────────────────────────────────────────────┐   │
│   │  Namespace: monitoring — Prometheus │ Grafana │ Jaeger              │   │
│   └────────────────────────────────────────────────────────────────────┘   │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Prérequis

| Outil          | Version min | Installation                                      |
|----------------|-------------|---------------------------------------------------|
| Docker         | 24+         | https://docs.docker.com/get-docker/               |
| Docker Compose | 2.x         | Inclus avec Docker Desktop                        |
| Java JDK       | 17+         | `brew install openjdk@17` / adoptium.net           |
| Maven          | 3.9+        | `brew install maven`                              |
| curl, jq       | any         | `brew install curl jq`                            |
| **Optionnel**  |             |                                                   |
| kubectl        | 1.28+       | https://kubernetes.io/docs/tasks/tools/           |
| kind           | 0.22+       | `brew install kind`                               |
| hey            | latest      | `go install github.com/rakyll/hey@latest`         |

---

## Démarrage Rapide

```bash
# 1. Cloner / extraire le projet
cd camunda-kogito-poc

# 2. Rendre les scripts exécutables
chmod +x scripts/*.sh

# 3. Lancer le PoC complet (build + infra + smoke tests)
./scripts/setup.sh

# 4. Pour deployer sur Kubernetes local (kind)
./scripts/setup.sh --k8s

# 5. Pour sauter le build (images déjà construites)
./scripts/setup.sh --skip-build
```

### URLs après démarrage

| Service             | URL                            | Credentials        |
|---------------------|--------------------------------|--------------------|
| Camunda 7 App       | http://localhost:8080          | —                  |
| Camunda 7 Cockpit   | http://localhost:8080/camunda  | admin / admin123   |
| Kogito App          | http://localhost:8081          | —                  |
| Keycloak Admin      | http://localhost:8180          | admin / admin123   |
| Grafana             | http://localhost:3000          | admin / admin123   |
| Prometheus          | http://localhost:9090          | —                  |
| Jaeger Tracing      | http://localhost:16686         | —                  |
| Kafka UI            | http://localhost:9080          | —                  |

---

## Structure du projet

```
camunda-kogito-poc/
│
├── camunda7/                          # Epic 1 — Source Engine
│   ├── pom.xml                        # Spring Boot + Camunda 7.20
│   ├── Dockerfile
│   └── src/main/
│       ├── java/com/poc/camunda/
│       │   ├── CamundaLoanApplication.java
│       │   ├── delegate/
│       │   │   ├── ValidateApplicationDelegate.java  # JavaDelegate
│       │   │   └── SendNotificationDelegate.java     # Kafka publisher
│       │   └── service/
│       │       ├── CreditScoringWorker.java           # External Task Worker
│       │       └── LoanProcessController.java         # REST API
│       └── resources/
│           ├── application.yml
│           └── processes/loan-approval.bpmn           # BPMN source
│
├── kogito/                            # Epic 3 — Target Engine
│   ├── pom.xml                        # Quarkus 3.8 + Kogito
│   ├── Dockerfile
│   └── src/main/
│       ├── java/com/poc/kogito/
│       │   ├── model/
│       │   │   ├── LoanRequest.java    # Typed variable (Epic 3.3)
│       │   │   └── LoanDecision.java
│       │   ├── service/
│       │   │   ├── ValidateApplicationService.java   # CDI Bean (→ JavaDelegate)
│       │   │   └── NotificationService.java          # CloudEvent emitter
│       │   ├── messaging/
│       │   │   └── CreditScoringConsumer.java        # CloudEvent (→ External Task)
│       │   └── resource/
│       │       └── LoanProcessResource.java          # REST API sécurisée
│       └── resources/
│           ├── application.properties
│           ├── processes/loan-approval.bpmn           # BPMN migré (Kogito)
│           └── k8s/
│               ├── 00-namespaces-rbac.yml
│               ├── 01-secrets-configmaps.yml
│               └── 02-deployments.yml
│
├── infrastructure/
│   ├── postgresql/
│   │   ├── init-camunda.sql
│   │   └── init-kogito.sql
│   ├── keycloak/
│   │   └── realm-export.json          # Realm loan-poc pré-configuré
│   └── monitoring/
│       ├── prometheus/prometheus.yml
│       └── grafana/
│           ├── provisioning/
│           └── dashboards/migration-poc.json
│
├── scripts/
│   ├── setup.sh                       # Point d'entrée principal
│   ├── smoke-test.sh                  # Validation rapide
│   ├── benchmark.sh                   # Comparaison perf (Epic 1.2)
│   ├── deploy-k8s.sh                  # Déploiement Kubernetes
│   ├── teardown.sh                    # Nettoyage
│   ├── wait-for-service.sh
│   └── wait-for-http.sh
│
├── docs/
│   ├── README.md                      # Ce fichier
│   ├── MIGRATION-GUIDE.md             # Guide détaillé de migration
│   ├── ARCHITECTURE.md                # Décisions d'architecture (ADR)
│   └── PERFORMANCE-REPORT.md         # Template rapport benchmark
│
└── docker-compose.yml                 # Stack locale complète
```

---

## Phases du PoC

### Phase 1 — Epic 1 : Discovery & Assessment

**Objectif** : Inventorier l'existant et valider la stratégie de migration.

Artefacts de référence dans ce PoC :
- `camunda7/src/main/resources/processes/loan-approval.bpmn` — processus source
- `camunda7/.../delegate/ValidateApplicationDelegate.java` — JavaDelegate type
- `camunda7/.../service/CreditScoringWorker.java` — External Task type

**Scoring de complexité du processus `loan-approval`** :

| Critère                  | Niveau      | Note                               |
|--------------------------|-------------|------------------------------------|
| JavaDelegates            | Moyen       | 2 delegates, logique simple        |
| External Tasks           | Haut        | → CloudEvent Kafka (changement majeur) |
| User Tasks               | Moyen       | → Kogito Human Tasks              |
| Variables                | Bas         | Remplacé par POJO typé             |
| History                  | Moyen       | → Data Index                       |
| Score global             | **MEDIUM**  | Candidat au pilote ✓               |

### Phase 2 — Epic 2 : Platform Foundation

Infrastructure déployée par `docker-compose.yml` :
- ✅ PostgreSQL x2 (isolation Camunda/Kogito)
- ✅ Kafka (Strimzi-like via Confluent CP)
- ✅ Keycloak 24 (realm `loan-poc`, 3 rôles, 3 users)
- ✅ Prometheus + Grafana + Jaeger
- ✅ NetworkPolicies K8s (namespace isolation)
- ✅ RBAC Kubernetes (ServiceAccount, Role, RoleBinding)

### Phase 3 — Epic 3 : Migration Factory

Patterns de migration implémentés :

| Pattern Camunda 7                | Pattern Kogito                    | Fichier                         |
|----------------------------------|-----------------------------------|---------------------------------|
| `JavaDelegate`                   | CDI `@ApplicationScoped` Bean     | `ValidateApplicationService`    |
| External Task Worker             | `@Incoming` Kafka Consumer        | `CreditScoringConsumer`         |
| `KafkaTemplate.send()`           | `@Outgoing` Reactive Emitter      | `NotificationService`           |
| `RuntimeService.startProcess()`  | `Process<M>.createInstance()`     | `LoanProcessResource`           |
| Camunda History Level FULL       | Data Index + Audit Trail DB       | `init-kogito.sql`               |
| Camunda Identity / Webapp Auth   | Keycloak OIDC + Quarkus RBAC      | `application.properties`        |

---

## Comparaison Technique

### Avant / Après : External Task

**Camunda 7** (polling, couplé au moteur) :
```java
@ExternalTaskSubscription("credit-scoring")
public class CreditScoringWorker implements ExternalTaskHandler {
    public void execute(ExternalTask task, ExternalTaskService service) {
        // Poll /external-task toutes les N secondes
        service.complete(task, variables);
    }
}
```

**Kogito** (event-driven, découplé) :
```java
@Incoming("credit-scoring-request")
@Outgoing("credit-scoring-response")
public CompletionStage<Message<String>> process(Message<String> message) {
    // Déclenché uniquement sur arrivée de l'événement Kafka
    return message.ack().thenApply(v -> Message.of(responsePayload));
}
```

### Avant / Après : Variables de processus

**Camunda 7** (non typé, risque de sérialisation Java) :
```java
execution.setVariable("applicantId", (String) "ABC");
execution.setVariable("amount", (Object) 150000.0); // danger: Java serialization
```

**Kogito** (POJO JSON typé, Epic 3.3) :
```java
LoanRequest request = new LoanRequest("ABC", "Ahmed", "ahmed@poc.local", 150000.0, "HOME");
Map<String, Object> params = Map.of("loanRequest", request);
// Stocké en JSON PostgreSQL — pas de sérialisation Java
```

---

## Observabilité

### Grafana Dashboard

Accès : http://localhost:3000 (admin/admin123)
Dashboard : `Migration PoC > Camunda7 → Kogito Migration PoC Dashboard`

Panels disponibles :
- Throughput comparé Camunda 7 vs Kogito
- Distribution des scores de crédit (pie)
- Décisions APPROVED/REJECTED/MANUAL (pie)
- Latence p95 de validation
- Usage mémoire JVM comparé
- Kafka consumer lag
- HTTP request rate par endpoint

### Prometheus

Métriques clés :
```promql
# Taux de démarrage de processus
rate(loan_process_started_total[1m])

# Latence validation p95
histogram_quantile(0.95, rate(loan_validation_duration_seconds_bucket[5m]))

# Décisions par type
sum by (decision) (loan_notifications_sent_total)

# Instances actives Kogito
sum(kogito_process_instance_running_total)
```

### Jaeger

Accès : http://localhost:16686
Service : `kogito-loan-process`
Traces : end-to-end depuis REST → process → Kafka → response

---

## Sécurité

### Keycloak — Realm `loan-poc`

| Utilisateur  | Mot de passe | Rôles                        |
|--------------|--------------|------------------------------|
| applicant1   | password123  | applicant                    |
| officer1     | password123  | loan-officer, applicant      |
| admin        | admin123     | admin, loan-officer, applicant |

### Obtenir un token JWT

```bash
# Token pour applicant1
TOKEN=$(curl -sf -X POST \
  http://localhost:8180/realms/loan-poc/protocol/openid-connect/token \
  -d "client_id=loan-frontend&grant_type=password&username=applicant1&password=password123" \
  | jq -r '.access_token')

# Appel sécurisé à Kogito
curl -X POST http://localhost:8081/api/loans \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"applicantId":"A001","applicantName":"Ahmed","email":"ahmed@poc.local","requestedAmount":100000,"loanPurpose":"HOME"}'
```

---

## Tests et Benchmarks

```bash
# Smoke tests (validation rapide)
./scripts/smoke-test.sh

# Benchmarks comparatifs Camunda 7 vs Kogito
./scripts/benchmark.sh

# Tests unitaires et intégration
cd kogito && mvn test

# Benchmarks avec 'hey' (recommandé)
go install github.com/rakyll/hey@latest
hey -n 500 -c 20 -m POST \
  -H "Content-Type: application/json" \
  -d '{"applicantId":"B001","applicantName":"Bench","email":"b@poc.local","requestedAmount":75000,"loanPurpose":"AUTO"}' \
  http://localhost:8081/api/loans
```

---

## Commandes utiles

```bash
# Logs en temps réel
docker-compose logs -f kogito-app
docker-compose logs -f camunda7-app

# Status des services
docker-compose ps

# Accès PostgreSQL Kogito
docker exec -it postgres-kogito psql -U kogito -d kogito

# Accès PostgreSQL Camunda
docker exec -it postgres-camunda psql -U camunda -d camunda7

# Liste des processus Camunda 7
curl -s http://localhost:8080/engine-rest/process-instance | jq '.[].id'

# Arrêt et nettoyage
./scripts/teardown.sh

# Arrêt avec suppression cluster K8s
./scripts/teardown.sh --k8s
```

---

## Checklist Epic

### Epic 1 — Discovery & Assessment
- [x] Story 1.1 — Inventaire des assets (BPMN, Delegates, External Tasks, Variables)
- [x] Story 1.2 — Scoring de complexité du processus `loan-approval`
- [x] Story 1.3 — Stratégie de coexistence (namespaces séparés + Kafka partagé)

### Epic 2 — Target Architecture & Platform Foundation
- [x] Story 2.1 — Architecture Kogito sur Kubernetes (namespaces, deployments, HPA, ingress)
- [x] Story 2.2 — Sécurité (Keycloak OIDC, RBAC K8s, NetworkPolicies, Secrets)
- [x] Story 2.3 — Observabilité (Prometheus, Grafana, Jaeger/OTEL, alertes)
- [x] Story 2.4 — Middleware (PostgreSQL x2, Kafka, Jobs Service config)

### Epic 3 — Migration Factory & Standards
- [x] Story 3.1 — Standards BPMN/DMN Kogito (conventions variables, erreurs, timers)
- [x] Story 3.2 — Templates Quarkus/Kogito (process, CDI beans, messaging)
- [x] Story 3.3 — Stratégie de persistance (POJO JSON, audit trail, PII)
