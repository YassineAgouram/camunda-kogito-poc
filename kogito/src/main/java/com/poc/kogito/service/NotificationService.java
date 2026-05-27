package com.poc.kogito.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.poc.kogito.model.LoanDecision;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * NotificationService (Epic 3.2 - Kogito CDI Bean)
 *
 * MIGRATION FROM CAMUNDA 7:
 * ─────────────────────────
 * Before : SendNotificationDelegate — direct KafkaTemplate call inside delegate
 *
 * After  : CDI bean with reactive messaging (SmallRye / MicroProfile)
 *          CloudEvents format (type, source, id, time headers)
 *          Decoupled from process engine
 */
@ApplicationScoped
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    @Inject
    @Channel("loan-notifications")
    Emitter<String> notificationEmitter;

    @Inject
    MeterRegistry meterRegistry;

    @Inject
    ObjectMapper objectMapper;

    /**
     * Send loan decision notification as CloudEvent on Kafka.
     * Called from Kogito process service task.
     */
    public void sendNotification(LoanDecision decision) {
        log.info("[Kogito] Sending notification: applicant={}, decision={}",
                decision.getApplicantId(), decision.getDecision());

        try {
            // Build CloudEvent envelope (Epic 3.1 - CloudEvents standard)
            Map<String, Object> cloudEvent = new HashMap<>();
            cloudEvent.put("specversion", "1.0");
            cloudEvent.put("id", UUID.randomUUID().toString());
            cloudEvent.put("type", "com.poc.loan.decision.v1");
            cloudEvent.put("source", "/kogito/loan-approval");
            cloudEvent.put("time", java.time.Instant.now().toString());
            cloudEvent.put("datacontenttype", "application/json");
            cloudEvent.put("data", decision);

            String payload = objectMapper.writeValueAsString(cloudEvent);

            notificationEmitter.send(Message.of(payload)
                    .withNack(throwable -> {
                        log.error("[Kogito] Failed to send notification for applicant={}",
                                decision.getApplicantId(), throwable);
                        return java.util.concurrent.CompletableFuture.completedFuture(null);
                    }));

            // Metrics (Epic 2.3)
            meterRegistry.counter("loan.notifications.sent",
                    "decision", decision.getDecision().name()
            ).increment();

            log.info("[Kogito] Notification sent: applicant={}", decision.getApplicantId());

        } catch (Exception e) {
            log.error("[Kogito] Notification error for applicant={}", decision.getApplicantId(), e);
            meterRegistry.counter("loan.notifications.errors").increment();
            throw new RuntimeException("Notification failed", e);
        }
    }
}
