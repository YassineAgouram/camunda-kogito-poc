package com.poc.camunda.delegate;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Delegate: Send Notification via Kafka
 * Camunda 7 → Story 1.1 (Java Delegate + Kafka integration)
 * Migration target: Kogito event-driven node with CloudEvents
 */
@Slf4j
@Component("sendNotificationDelegate")
@RequiredArgsConstructor
public class SendNotificationDelegate implements JavaDelegate {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    @Override
    public void execute(DelegateExecution execution) {
        String applicantId = (String) execution.getVariable("applicantId");
        Boolean applicationValid = (Boolean) execution.getVariable("applicationValid");
        Integer creditScore = (Integer) execution.getVariable("creditScore");
        String reviewDecision = (String) execution.getVariable("reviewDecision");

        // Determine final decision
        String decision;
        if (Boolean.FALSE.equals(applicationValid)) {
            decision = "REJECTED";
        } else if (reviewDecision != null) {
            decision = reviewDecision;
        } else if (creditScore != null && creditScore >= 700) {
            decision = "APPROVED";
        } else {
            decision = "REJECTED";
        }

        Map<String, Object> notification = new HashMap<>();
        notification.put("applicantId", applicantId);
        notification.put("decision", decision);
        notification.put("processInstanceId", execution.getProcessInstanceId());
        notification.put("timestamp", System.currentTimeMillis());
        notification.put("source", "camunda7");

        log.info("[Camunda7] Sending notification: applicant={}, decision={}", applicantId, decision);

        kafkaTemplate.send("loan-notifications", applicantId, notification);

        execution.setVariable("finalDecision", decision);
        execution.setVariable("notificationSent", true);
    }
}
