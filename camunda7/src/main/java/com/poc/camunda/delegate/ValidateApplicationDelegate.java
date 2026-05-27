package com.poc.camunda.delegate;

import lombok.extern.slf4j.Slf4j;
import org.camunda.bpm.engine.delegate.DelegateExecution;
import org.camunda.bpm.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;

/**
 * Delegate: Validate Loan Application
 * Camunda 7 → Story 1.1 (Java Delegate pattern)
 * Migration target: Kogito WorkItemHandler or CDI Bean
 */
@Slf4j
@Component("validateApplicationDelegate")
public class ValidateApplicationDelegate implements JavaDelegate {

    @Override
    public void execute(DelegateExecution execution) {
        String applicantId = (String) execution.getVariable("applicantId");
        Double requestedAmount = (Double) execution.getVariable("requestedAmount");
        String applicantName = (String) execution.getVariable("applicantName");

        log.info("[Camunda7] Validating application for applicant={}, amount={}",
                applicantId, requestedAmount);

        boolean isValid = applicantId != null
                && !applicantId.isBlank()
                && requestedAmount != null
                && requestedAmount > 0
                && requestedAmount <= 500_000
                && applicantName != null
                && !applicantName.isBlank();

        execution.setVariable("applicationValid", isValid);
        execution.setVariable("validationTimestamp", System.currentTimeMillis());

        if (!isValid) {
            execution.setVariable("rejectionReason", "INVALID_APPLICATION_DATA");
            log.warn("[Camunda7] Application invalid for applicantId={}", applicantId);
        } else {
            log.info("[Camunda7] Application valid for applicantId={}", applicantId);
        }
    }
}
