package com.poc.camunda.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.runtime.ProcessInstance;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * REST API to start and interact with Camunda 7 loan processes
 * Epic 1 — Assessment: demonstrates the existing API surface
 */
@Slf4j
@RestController
@RequestMapping("/api/loans")
@RequiredArgsConstructor
public class LoanProcessController {

    private final RuntimeService runtimeService;

    /**
     * Start a new loan approval process
     * POST /api/loans
     */
    @PostMapping
    public ResponseEntity<Map<String, String>> startLoanProcess(@RequestBody LoanRequest request) {
        log.info("[Camunda7] Starting loan process for applicant={}", request.applicantId());

        Map<String, Object> variables = new HashMap<>();
        variables.put("applicantId", request.applicantId());
        variables.put("applicantName", request.applicantName());
        variables.put("requestedAmount", request.requestedAmount());
        variables.put("loanPurpose", request.loanPurpose());

        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                "loan-approval", request.applicantId(), variables);

        Map<String, String> response = new HashMap<>();
        response.put("processInstanceId", instance.getId());
        response.put("applicantId", request.applicantId());
        response.put("status", "STARTED");

        log.info("[Camunda7] Process started: instanceId={}", instance.getId());
        return ResponseEntity.ok(response);
    }

    /**
     * Get process status
     * GET /api/loans/{instanceId}/status
     */
    @GetMapping("/{instanceId}/status")
    public ResponseEntity<Map<String, Object>> getStatus(@PathVariable String instanceId) {
        ProcessInstance instance = runtimeService.createProcessInstanceQuery()
                .processInstanceId(instanceId)
                .singleResult();

        Map<String, Object> response = new HashMap<>();
        response.put("instanceId", instanceId);

        if (instance != null) {
            response.put("status", "RUNNING");
            response.put("activityId", instance.getActivityId());
            Map<String, Object> vars = runtimeService.getVariables(instanceId);
            response.put("finalDecision", vars.getOrDefault("finalDecision", "PENDING"));
            response.put("creditScore", vars.getOrDefault("creditScore", null));
        } else {
            response.put("status", "COMPLETED");
        }

        return ResponseEntity.ok(response);
    }

    public record LoanRequest(
            String applicantId,
            String applicantName,
            Double requestedAmount,
            String loanPurpose
    ) {}
}
