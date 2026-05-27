package com.poc.kogito.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * LoanRequest - Process variable model (Epic 3.3)
 * Migration note: replaces scattered Camunda process variables (String/Object)
 * with a typed JSON-serializable POJO, avoiding Java serialization pitfalls.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LoanRequest {

    private String applicantId;
    private String applicantName;
    private String email;
    private Double requestedAmount;
    private String loanPurpose;
    private String nationalId;
    private Instant submittedAt;

    // ─── Constructors ─────────────────────────────────────────
    public LoanRequest() {}

    public LoanRequest(String applicantId, String applicantName, String email,
                       Double requestedAmount, String loanPurpose) {
        this.applicantId = applicantId;
        this.applicantName = applicantName;
        this.email = email;
        this.requestedAmount = requestedAmount;
        this.loanPurpose = loanPurpose;
        this.submittedAt = Instant.now();
    }

    // ─── Getters / Setters ────────────────────────────────────
    public String getApplicantId() { return applicantId; }
    public void setApplicantId(String applicantId) { this.applicantId = applicantId; }

    public String getApplicantName() { return applicantName; }
    public void setApplicantName(String applicantName) { this.applicantName = applicantName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public Double getRequestedAmount() { return requestedAmount; }
    public void setRequestedAmount(Double requestedAmount) { this.requestedAmount = requestedAmount; }

    public String getLoanPurpose() { return loanPurpose; }
    public void setLoanPurpose(String loanPurpose) { this.loanPurpose = loanPurpose; }

    public String getNationalId() { return nationalId; }
    public void setNationalId(String nationalId) { this.nationalId = nationalId; }

    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }

    @Override
    public String toString() {
        return "LoanRequest{applicantId='" + applicantId + "', amount=" + requestedAmount + "}";
    }
}
