package com.poc.kogito.resource;

import com.poc.kogito.model.LoanDecision;
import com.poc.kogito.model.LoanRequest;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.kie.kogito.Model;
import org.kie.kogito.process.Process;
import org.kie.kogito.process.ProcessInstance;
import org.kie.kogito.process.ProcessInstances;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * LoanProcessResource (Epic 3.2 - Kogito REST API)
 *
 * MIGRATION FROM CAMUNDA 7:
 * ─────────────────────────
 * Before : Camunda REST API /engine-rest/process-definition/key/loan-approval/start
 *          Custom LoanProcessController wrapping RuntimeService
 *
 * After  : Kogito auto-generated REST + custom resource
 *          Secured via Keycloak OIDC (Epic 2.2)
 *          OpenAPI documented
 *
 * Note: Kogito auto-generates /loan-approval REST endpoints from BPMN.
 * This class adds custom secured endpoints and metrics.
 */
@ApplicationScoped
@Path("/api/loans")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "Loan Approval", description = "Loan process management API")
public class LoanProcessResource {

    private static final Logger log = LoggerFactory.getLogger(LoanProcessResource.class);

    @Inject
    @Named("loan-approval")
    Process<? extends Model> loanProcess;

    @Inject
    MeterRegistry meterRegistry;

    /**
     * Start a new loan approval process instance
     * Secured: any authenticated user can apply
     */
    @POST
    @Operation(summary = "Submit loan application")
    @RolesAllowed({"applicant", "loan-officer", "admin"})
    public Response startLoan(LoanRequest request) {
        log.info("[Kogito] Starting loan process: applicant={}", request.getApplicantId());

        Timer.Sample sample = Timer.start(meterRegistry);

        try {
            Model model = loanProcess.createModel();
            Map<String, Object> params = new HashMap<>();
            params.put("loanRequest", request);
            params.put("applicantId", request.getApplicantId());
            params.put("requestedAmount", request.getRequestedAmount());
            model.fromMap(params);

            ProcessInstance<? extends Model> instance = loanProcess.createInstance(model);
            instance.start();

            sample.stop(Timer.builder("loan.process.start.duration").register(meterRegistry));
            meterRegistry.counter("loan.process.started").increment();

            Map<String, String> response = new HashMap<>();
            response.put("processInstanceId", instance.id());
            response.put("applicantId", request.getApplicantId());
            response.put("status", instance.status().name());

            log.info("[Kogito] Process started: instanceId={}", instance.id());
            return Response.ok(response).build();

        } catch (Exception e) {
            log.error("[Kogito] Failed to start process for applicant={}", request.getApplicantId(), e);
            meterRegistry.counter("loan.process.errors").increment();
            return Response.serverError()
                    .entity(Map.of("error", e.getMessage()))
                    .build();
        }
    }

    /**
     * Get process instance status
     * Secured: all authenticated roles
     */
    @GET
    @Path("/{instanceId}/status")
    @Operation(summary = "Get loan process status")
    @RolesAllowed({"applicant", "loan-officer", "admin"})
    public Response getStatus(@PathParam("instanceId") String instanceId) {
        Optional<? extends ProcessInstance<? extends Model>> opt =
                loanProcess.instances().findById(instanceId);

        if (opt.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "Process instance not found: " + instanceId))
                    .build();
        }

        ProcessInstance<? extends Model> instance = opt.get();
        Map<String, Object> vars = instance.variables().toMap();

        Map<String, Object> response = new HashMap<>();
        response.put("instanceId", instanceId);
        response.put("status", instance.status().name());
        response.put("finalDecision", vars.getOrDefault("finalDecision", "PENDING"));
        response.put("creditScore", vars.getOrDefault("creditScore", null));
        response.put("applicationValid", vars.getOrDefault("applicationValid", null));

        return Response.ok(response).build();
    }

    /**
     * Submit manual review decision (loan officer only)
     * Secured: loan-officer role required (Epic 2.2)
     */
    @POST
    @Path("/{instanceId}/review")
    @Operation(summary = "Submit manual review decision")
    @RolesAllowed({"loan-officer", "admin"})
    public Response submitReview(
            @PathParam("instanceId") String instanceId,
            ReviewDecisionRequest reviewRequest) {

        log.info("[Kogito] Review submitted: instanceId={}, decision={}",
                instanceId, reviewRequest.decision());

        Optional<? extends ProcessInstance<? extends Model>> opt =
                loanProcess.instances().findById(instanceId);

        if (opt.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        ProcessInstance<? extends Model> instance = opt.get();

        // Complete the human task with review decision
        instance.workItems().stream()
                .filter(wi -> "Task_ManualReview".equals(wi.getName()))
                .findFirst()
                .ifPresent(wi -> instance.completeWorkItem(wi.getId(),
                        Map.of("finalDecision", reviewRequest.decision(),
                               "reviewedBy", reviewRequest.reviewedBy())));

        meterRegistry.counter("loan.review.submitted",
                "decision", reviewRequest.decision()).increment();

        return Response.ok(Map.of(
                "instanceId", instanceId,
                "decision", reviewRequest.decision(),
                "status", "REVIEW_SUBMITTED"
        )).build();
    }

    public record ReviewDecisionRequest(String decision, String reviewedBy, String comment) {}
}
