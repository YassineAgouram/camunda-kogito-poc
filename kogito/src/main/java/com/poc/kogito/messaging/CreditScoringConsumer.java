package com.poc.kogito.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.Outgoing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/**
 * CreditScoringConsumer (Epic 3.2 - Kafka CloudEvent Bridge)
 *
 * MIGRATION FROM CAMUNDA 7:
 * ─────────────────────────
 * Before : External Task Worker polling /external-task endpoint
 *          camunda-external-client polling loop
 *
 * After  : Reactive Kafka consumer via SmallRye Messaging
 *          CloudEvents format with correlation ID
 *          No polling — event-driven push model
 *
 * Flow   : Process → Kafka[credit-scoring-request]
 *            → CreditScoringConsumer (this class, or external bureau)
 *            → Kafka[credit-scoring-response]
 *            → Process catches IntermediateCatchEvent
 */
@ApplicationScoped
public class CreditScoringConsumer {

    private static final Logger log = LoggerFactory.getLogger(CreditScoringConsumer.class);

    @Inject
    ObjectMapper objectMapper;

    @Inject
    MeterRegistry meterRegistry;

    /**
     * Consume credit scoring request, simulate scoring, publish response.
     * In production: call real credit bureau API instead of mock.
     */
    @Incoming("credit-scoring-request")
    @Outgoing("credit-scoring-response")
    public CompletionStage<Message<String>> processCreditScoringRequest(Message<String> message) {
        return message.ack().thenApply(v -> {
            try {
                JsonNode event = objectMapper.readTree(message.getPayload());
                JsonNode data = event.path("data");

                String applicantId = data.path("applicantId").asText();
                double amount = data.path("requestedAmount").asDouble();
                String correlationId = event.path("id").asText(UUID.randomUUID().toString());

                log.info("[Kogito] Processing credit scoring request: applicant={}, amount={}, correlationId={}",
                        applicantId, amount, correlationId);

                // ── Mock Credit Scoring Logic ──────────────────────────
                int creditScore = calculateCreditScore(applicantId, amount);

                meterRegistry.counter("loan.credit.scoring",
                        "range", scoreRange(creditScore)).increment();

                // ── Build CloudEvent Response ───────────────────────────
                Map<String, Object> responseData = new HashMap<>();
                responseData.put("applicantId", applicantId);
                responseData.put("creditScore", creditScore);
                responseData.put("scoringProvider", "MOCK_BUREAU_V2");
                responseData.put("scoredAt", java.time.Instant.now().toString());

                Map<String, Object> responseEvent = new HashMap<>();
                responseEvent.put("specversion", "1.0");
                responseEvent.put("id", UUID.randomUUID().toString());
                responseEvent.put("type", "com.poc.credit.scoring.response.v1");
                responseEvent.put("source", "/credit-bureau/mock");
                responseEvent.put("kogitoprocinstanceid", data.path("kogitoprocinstanceid").asText());
                responseEvent.put("kogitoreferencedata", correlationId);
                responseEvent.put("data", responseData);

                String responsePayload = objectMapper.writeValueAsString(responseEvent);

                log.info("[Kogito] Credit score computed: applicant={}, score={}", applicantId, creditScore);
                return Message.of(responsePayload);

            } catch (Exception e) {
                log.error("[Kogito] Credit scoring processing error", e);
                meterRegistry.counter("loan.credit.scoring.errors").increment();
                throw new RuntimeException("Credit scoring failed", e);
            }
        });
    }

    private int calculateCreditScore(String applicantId, double amount) {
        // Deterministic mock — same as Camunda 7 worker for comparability
        int base = Math.abs(applicantId.hashCode()) % 400;
        int amountPenalty = (amount > 200_000) ? 50 : 0;
        return 400 + base - amountPenalty;
    }

    private String scoreRange(int score) {
        if (score >= 700) return "HIGH";
        if (score >= 500) return "MEDIUM";
        return "LOW";
    }
}
