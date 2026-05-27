package com.poc.kogito.service;

import com.poc.kogito.model.LoanRequest;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jbpm.process.core.datatype.impl.type.BooleanDataType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ValidateApplicationService (Epic 3.2 - Kogito CDI Bean)
 *
 * MIGRATION FROM CAMUNDA 7:
 * ─────────────────────────
 * Before : ValidateApplicationDelegate implements JavaDelegate
 *          execution.setVariable("applicationValid", bool)
 *
 * After  : CDI @ApplicationScoped bean injected in Kogito process
 *          Returns typed result, no engine coupling
 *
 * Key differences:
 * - No DelegateExecution dependency → pure business logic
 * - Metrics via Micrometer (not Camunda metrics DB)
 * - Structured logging with correlation via process instance id
 */
@ApplicationScoped
public class ValidateApplicationService {

    private static final Logger log = LoggerFactory.getLogger(ValidateApplicationService.class);

    private static final double MAX_LOAN_AMOUNT = 500_000.0;
    private static final double MIN_LOAN_AMOUNT = 1_000.0;

    @Inject
    MeterRegistry meterRegistry;

    private final AtomicInteger validationCounter = new AtomicInteger(0);

    /**
     * Validate a loan application.
     * Called by Kogito process engine via WorkItemHandler.
     *
     * @param request the loan application data
     * @param processInstanceId for tracing/correlation
     * @return Map of output process variables
     */
    public Map<String, Object> validate(LoanRequest request, String processInstanceId) {
        log.info("[Kogito] Validating application: applicant={}, amount={}, processId={}",
                request.getApplicantId(), request.getRequestedAmount(), processInstanceId);

        Timer.Sample sample = Timer.start(meterRegistry);

        try {
            ValidationResult result = performValidation(request);

            // Record metrics (Epic 2.3)
            meterRegistry.counter("loan.validation",
                    "result", result.valid() ? "valid" : "invalid",
                    "reason", result.reason() != null ? result.reason() : "none"
            ).increment();

            sample.stop(Timer.builder("loan.validation.duration")
                    .description("Time spent on loan application validation")
                    .register(meterRegistry));

            log.info("[Kogito] Validation result: applicant={}, valid={}, reason={}",
                    request.getApplicantId(), result.valid(), result.reason());

            return Map.of(
                    "applicationValid", result.valid(),
                    "rejectionReason", result.reason() != null ? result.reason() : "",
                    "validationTimestamp", System.currentTimeMillis()
            );

        } catch (Exception e) {
            log.error("[Kogito] Validation error for applicant={}", request.getApplicantId(), e);
            meterRegistry.counter("loan.validation.errors").increment();
            throw e;
        }
    }

    private ValidationResult performValidation(LoanRequest request) {
        if (request.getApplicantId() == null || request.getApplicantId().isBlank()) {
            return ValidationResult.invalid("MISSING_APPLICANT_ID");
        }
        if (request.getApplicantName() == null || request.getApplicantName().isBlank()) {
            return ValidationResult.invalid("MISSING_APPLICANT_NAME");
        }
        if (request.getRequestedAmount() == null) {
            return ValidationResult.invalid("MISSING_AMOUNT");
        }
        if (request.getRequestedAmount() < MIN_LOAN_AMOUNT) {
            return ValidationResult.invalid("AMOUNT_TOO_LOW");
        }
        if (request.getRequestedAmount() > MAX_LOAN_AMOUNT) {
            return ValidationResult.invalid("AMOUNT_TOO_HIGH");
        }
        if (request.getEmail() == null || !request.getEmail().contains("@")) {
            return ValidationResult.invalid("INVALID_EMAIL");
        }
        return ValidationResult.valid();
    }

    private record ValidationResult(boolean valid, String reason) {
        static ValidationResult valid() { return new ValidationResult(true, null); }
        static ValidationResult invalid(String reason) { return new ValidationResult(false, reason); }
    }
}
