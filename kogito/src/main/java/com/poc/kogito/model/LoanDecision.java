package com.poc.kogito.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * LoanDecision - Output model (Epic 3.3)
 * Replaces scattered Camunda variables: finalDecision, creditScore, rejectionReason
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LoanDecision {

    public enum Decision { APPROVED, REJECTED, PENDING_REVIEW }

    private String applicantId;
    private Decision decision;
    private Integer creditScore;
    private String rejectionReason;
    private String reviewedBy;
    private String processInstanceId;
    private Instant decidedAt;
    private String source; // "auto" | "manual-review"

    public LoanDecision() {}

    public static LoanDecision approved(String applicantId, int creditScore, String processId) {
        LoanDecision d = new LoanDecision();
        d.applicantId = applicantId;
        d.decision = Decision.APPROVED;
        d.creditScore = creditScore;
        d.processInstanceId = processId;
        d.decidedAt = Instant.now();
        d.source = "auto";
        return d;
    }

    public static LoanDecision rejected(String applicantId, String reason, String processId) {
        LoanDecision d = new LoanDecision();
        d.applicantId = applicantId;
        d.decision = Decision.REJECTED;
        d.rejectionReason = reason;
        d.processInstanceId = processId;
        d.decidedAt = Instant.now();
        d.source = "auto";
        return d;
    }

    // ─── Getters / Setters ────────────────────────────────────
    public String getApplicantId() { return applicantId; }
    public void setApplicantId(String applicantId) { this.applicantId = applicantId; }

    public Decision getDecision() { return decision; }
    public void setDecision(Decision decision) { this.decision = decision; }

    public Integer getCreditScore() { return creditScore; }
    public void setCreditScore(Integer creditScore) { this.creditScore = creditScore; }

    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }

    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }

    public String getProcessInstanceId() { return processInstanceId; }
    public void setProcessInstanceId(String processInstanceId) { this.processInstanceId = processInstanceId; }

    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
}
