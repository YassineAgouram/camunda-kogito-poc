package com.poc.camunda.service;

import lombok.extern.slf4j.Slf4j;
import org.camunda.bpm.client.spring.annotation.ExternalTaskSubscription;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.client.task.ExternalTaskHandler;
import org.camunda.bpm.client.task.ExternalTaskService;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * External Task Worker: Credit Scoring
 * Camunda 7 → Story 1.1 (External Task pattern)
 * Migration target: Kogito CloudEvent consumer / REST call
 */
@Slf4j
@Component
@ExternalTaskSubscription("credit-scoring")
public class CreditScoringWorker implements ExternalTaskHandler {

    private final Random random = new Random();

    @Override
    public void execute(ExternalTask externalTask, ExternalTaskService externalTaskService) {
        String applicantId = externalTask.getVariable("applicantId");
        Double requestedAmount = externalTask.getVariable("requestedAmount");

        log.info("[Camunda7] Processing credit scoring for applicant={}, amount={}",
                applicantId, requestedAmount);

        try {
            // Simulate credit scoring (in real scenario: call external credit bureau)
            int creditScore = calculateCreditScore(applicantId, requestedAmount);

            Map<String, Object> variables = new HashMap<>();
            variables.put("creditScore", creditScore);
            variables.put("scoringTimestamp", System.currentTimeMillis());
            variables.put("scoringProvider", "MOCK_BUREAU_V1");

            log.info("[Camunda7] Credit score calculated: applicant={}, score={}", applicantId, creditScore);
            externalTaskService.complete(externalTask, variables);

        } catch (Exception e) {
            log.error("[Camunda7] Credit scoring failed for applicant={}", applicantId, e);
            externalTaskService.handleFailure(externalTask,
                    "Credit scoring failed: " + e.getMessage(),
                    e.toString(), 3, 5000L);
        }
    }

    private int calculateCreditScore(String applicantId, Double amount) {
        // Deterministic mock based on applicantId hash for reproducibility
        int base = Math.abs(applicantId.hashCode()) % 400; // 0-399
        int amountPenalty = (amount > 200_000) ? 50 : 0;
        return 400 + base - amountPenalty; // Range: 350-799
    }
}
