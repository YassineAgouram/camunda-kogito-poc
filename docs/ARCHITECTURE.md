# Architecture Decision Records (ADR)

> Epic 2.1 — Target Architecture & Platform Foundation

---

## ADR-001 : Choix du moteur cible — Kogito sur Quarkus

**Statut** : Accepté  
**Date** : 2025-Q1  

### Contexte
Camunda 7 arrive en fin de support commercial (EOL). Besoin de migrer vers un moteur BPMN2 cloud-native.

### Options évaluées

| Critère                   | Camunda 8 (SaaS) | Flowable 7 | **Kogito/Quarkus** |
|---------------------------|-----------------|------------|--------------------|
| Cloud-native K8s          | ✅ (SaaS)        | Partiel    | ✅ natif            |
| Open Source               | Partiel (Core)   | ✅          | ✅ Apache 2.0       |
| Quarkus natif             | ❌               | ❌          | ✅                  |
| DMN intégré               | ✅               | ✅          | ✅                  |
| Reactive / non-blocking   | ❌               | ❌          | ✅ Vert.x           |
| Empreinte mémoire         | 512MB+           | 384MB+     | ~150MB JVM / 50MB native |
| Vendor lock-in            | Élevé (SaaS)     | Moyen      | Faible              |

**Décision** : Kogito sur Quarkus pour la liberté open-source, l'empreinte cloud-native et l'intégration native Kubernetes.

---

## ADR-002 : Stratégie de persistance — JDBC PostgreSQL

**Statut** : Accepté  

### Contexte
Kogito supporte plusieurs backends de persistance : in-memory, MongoDB, JDBC.

### Décision
PostgreSQL via `kogito-addons-quarkus-persistence-jdbc`.

**Raisons** :
- Opérateurs PostgreSQL matures sur K8s (CloudNativePG, Zalando)
- Outillage backup/restore éprouvé (pg_dump, Barman)
- Même technologie que Camunda 7 → moindre surface opérationnelle
- Transactions ACID pour cohérence des instances de processus
- Compatible avec audit trail métier (tables SQL lisibles)

**Rejets** :
- MongoDB : complexité supplémentaire, consistance éventuelle
- In-memory : pas de HA, perte de données au redémarrage

---

## ADR-003 : External Tasks → CloudEvents Kafka

**Statut** : Accepté  

### Contexte
Camunda 7 utilise le pattern External Task (polling HTTP). Kogito ne supporte pas ce pattern nativement.

### Décision
Remplacer les External Tasks par des **CloudEvents** sur Kafka via SmallRye Reactive Messaging.

**Mapping** :

```
Camunda 7 External Task Worker          →  Kogito CloudEvent Consumer
────────────────────────────────────────────────────────────────────
@ExternalTaskSubscription("topic")         @Incoming("topic-request")
Polling GET /external-task                 Push depuis Kafka
complete(task, vars)                       @Outgoing("topic-response")
```

**Avantages** :
- Élimination du polling (charge réseau -80%)
- Découplage complet worker ↔ moteur
- Compatible avec event sourcing et audit
- Format standard CloudEvents 1.0

**Risques / Mitigation** :
- At-least-once delivery → idempotence requise dans les workers (clé UUID)
- Ordering → partition par processInstanceId

---

## ADR-004 : Sécurité — Keycloak OIDC + K8s RBAC

**Statut** : Accepté  

### Contexte
Camunda 7 intègre son propre Identity (users/groups DB). Besoin d'un SSO centralisé.

### Décision
Keycloak 24 comme Identity Provider avec :
- OIDC JWT pour les services Quarkus (`quarkus-oidc`)
- RBAC Kubernetes pour l'isolation des pods
- NetworkPolicies pour l'isolation réseau entre namespaces
- Secrets externalisés (External Secrets Operator en prod)

**Rôles applicatifs** :

| Rôle         | Permissions                                    |
|--------------|------------------------------------------------|
| applicant    | Soumettre une demande (`POST /api/loans`)       |
| loan-officer | Revue manuelle (`POST /api/loans/*/review`)     |
| admin        | Toutes opérations + actuators                  |
| actuator     | Lecture métriques Prometheus                   |

---

## ADR-005 : Observabilité — Prometheus + Grafana + Jaeger

**Statut** : Accepté  

### Contexte
Camunda 7 expose des métriques via Spring Actuator/Micrometer. Besoin d'un stack complet.

### Décision
Stack standard CNCF :
- **Prometheus** : scraping métriques (pull model)
- **Grafana** : dashboards, alerting
- **OpenTelemetry** : instrumentation traces distribuées
- **Jaeger** : stockage et UI des traces

**Métriques clés Kogito** (vs Camunda 7) :

| Métrique                           | Camunda 7         | Kogito                          |
|------------------------------------|-------------------|---------------------------------|
| Instances actives                  | `ACT_RU_EXECUTION`| `kogito_process_instance_running_total` |
| Latence démarrage process          | Via Spring Actuator| `loan_process_start_duration`  |
| Erreurs                            | Via logs           | `loan_process_errors_total`    |
| Score crédit moyen                 | ❌ custom          | `loan_credit_score_average`    |

---

## ADR-006 : Stratégie de coexistence (Epic 1.3)

**Statut** : Accepté  

### Décision
**Pattern "New on Kogito / Old on Camunda"** :

```
          ┌─────────────────────────────────────────────────┐
          │           API Gateway / Ingress                  │
          └────────────────┬────────────────────────────────┘
                           │
              ┌────────────▼──────────────┐
              │      Routing Logic        │
              │  IF instance_id starts    │
              │  with "KG-" → Kogito      │
              │  ELSE        → Camunda 7  │
              └──────┬────────────┬───────┘
                     │            │
          ┌──────────▼──┐  ┌──────▼──────────┐
          │  Kogito PoC │  │  Camunda 7 Prod │
          │  (new inst) │  │  (legacy inst)  │
          └─────────────┘  └─────────────────┘
```

**Critères de bascule complète** :
1. Zéro instance active sur Camunda 7
2. 30 jours en production sur Kogito sans incident P1/P2
3. Toutes les métriques Kogito ≥ SLOs définis
4. Tests de charge ≥ pic de prod Camunda 7

**Plan de rollback** :
1. Rerouter tout le trafic vers Camunda 7 via Ingress
2. Vider les topics Kafka Kogito
3. Investiguer + corriger
4. Rebasculer progressivement (canary 10% → 50% → 100%)

---

## ADR-007 : Variables de processus — POJO JSON vs Java Serialization

**Statut** : Accepté  
**Référence** : Epic 3.3 — Story 3.3

### Problème Camunda 7
Variables stockées comme objets Java sérialisés → couplage fort avec les classes Java,
risques de `ClassNotFoundException` après refactoring.

### Décision Kogito
**Toutes les variables de processus sont des POJO sérialisables en JSON** :

```java
// ❌ INTERDIT (Java serialization)
execution.setVariable("data", new MyObject()); // stocké comme bytes Java

// ✅ OBLIGATOIRE (JSON via Jackson)
LoanRequest request = new LoanRequest(...);    // annoté @JsonInclude
Map.of("loanRequest", request)                 // sérialisé en JSON PostgreSQL
```

**Règles** :
- Pas de `java.io.Serializable` dans les variables de processus
- Toutes les classes variables : annotées `@JsonInclude(NON_NULL)`
- Pas de types `Date` → utiliser `java.time.Instant`
- Pas de collections `java.util.*` non typées → utiliser `List<T>`, `Map<K,V>`

---

## ADR-008 : Pattern de déploiement — Helm/Kustomize

**Statut** : Proposé (hors scope PoC)  

Pour la production, adopter **Helm Charts** + **Kustomize overlays** :
- Base chart pour Kogito process services
- Overlays par environnement (dev/staging/prod)
- GitOps avec ArgoCD ou Flux CD

Ce PoC utilise des manifests YAML bruts pour la simplicité.
