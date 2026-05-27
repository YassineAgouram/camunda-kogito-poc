# Guide de Migration Camunda 7 → Kogito

## Table de correspondance complète des patterns

### 1. JavaDelegate → CDI Bean

**Camunda 7 :**
```java
@Component("myDelegate")
public class MyDelegate implements JavaDelegate {
    public void execute(DelegateExecution execution) {
        String val = (String) execution.getVariable("myVar");
        execution.setVariable("result", compute(val));
    }
}
// Dans BPMN: camunda:delegateExpression="${myDelegate}"
```

**Kogito :**
```java
@ApplicationScoped
public class MyService {
    public Map<String, Object> execute(String myVar) {
        return Map.of("result", compute(myVar));
    }
}
// Dans BPMN: operationRef pointant vers l'interface CDI
```

### 2. External Task → CloudEvent Kafka

**Camunda 7 :**
```java
@ExternalTaskSubscription("my-topic")
public class MyWorker implements ExternalTaskHandler {
    public void execute(ExternalTask task, ExternalTaskService svc) {
        // Polling toutes les N secondes (overhead réseau)
        svc.complete(task, Map.of("output", result));
    }
}
```

**Kogito :**
```java
@Incoming("my-topic-request")
@Outgoing("my-topic-response")
public Message<String> handle(Message<String> in) {
    // Push event-driven — zéro polling
    return Message.of(buildCloudEvent(process(in.getPayload())));
}
```

### 3. UserTask avec FormKey → Kogito Human Task

**Camunda 7 BPMN :**
```xml
<userTask camunda:assignee="${loanOfficer}"
          camunda:formKey="loan-review-form"/>
```

**Kogito BPMN :**
```xml
<userTask>
  <potentialOwner>
    <resourceAssignmentExpression>
      <formalExpression>loan-officers</formalExpression>
    </resourceAssignmentExpression>
  </potentialOwner>
</userTask>
```
API Human Task Kogito : `GET /loan-approval/{id}/Task_ManualReview`

### 4. History Level → Data Index

**Camunda 7 :**
```yaml
camunda.bpm.history-level: FULL
# → Tables ACT_HI_* en base
```

**Kogito :**
```properties
# Data Index expose une API GraphQL
kogito.data-index.url=http://data-index:8080
# Query:
# { ProcessInstances { id state nodes { name } } }
```

### 5. Camunda Identity → Keycloak OIDC

**Camunda 7 :**
```yaml
spring.security.oauth2.resourceserver.jwt.issuer-uri: ...
# + Camunda Authorization Engine
```

**Kogito :**
```properties
quarkus.oidc.auth-server-url=http://keycloak:8080/realms/loan-poc
quarkus.http.auth.permission.loan-officers.roles-allowed=loan-officer
```

---

## Checklist de migration par processus

Pour chaque processus Camunda 7 à migrer :

```
□ Identifier tous les JavaDelegates → créer CDI beans Quarkus
□ Identifier tous les External Tasks → créer consumers Kafka
□ Identifier les UserTasks → configurer Kogito Human Tasks
□ Convertir les variables Java Object → POJO JSON (Epic 3.3)
□ Remplacer camunda:expression → MVEL/Java dans Kogito BPMN
□ Tester les conditions de séquence (${var} → return var;)
□ Migrer les erreurs BPMN (errorCode mapping)
□ Configurer la persistance JDBC Kogito
□ Valider les metrics Prometheus (nommage custom)
□ Valider le tracing Jaeger end-to-end
□ Tester coexistence (nouvelles instances → Kogito, anciennes → Camunda 7)
```

---

## Points d'attention / Risques

| Risque                          | Mitigation                                      | Priorité |
|---------------------------------|-------------------------------------------------|----------|
| Sérialisation Java des variables | Conversion POJO JSON obligatoire avant migration | HAUTE    |
| Perte d'historique Camunda       | Audit trail PostgreSQL + Data Index             | HAUTE    |
| Expressions JUEL → MVEL         | Revue ligne par ligne des conditionExpression   | MOYENNE  |
| Formulaires Camunda Tasklist     | Remplacer par frontend custom + Kogito Task API | MOYENNE  |
| Job Executor → Jobs Service      | Valider timers et retry policy                  | MOYENNE  |
| Plugins moteur Camunda           | Pas d'équivalent direct → refactoring requis    | HAUTE    |
