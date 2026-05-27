package com.poc.kogito;

import com.poc.kogito.model.LoanRequest;
import com.poc.kogito.service.CreditDecisionService;
import com.poc.kogito.service.ValidateApplicationService;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests unitaires — Services Kogito (Epic 3.2)
 * Tests DMN, Validation, et règles métier
 */
@QuarkusTest
@DisplayName("Kogito Services Unit Tests")
class KogitoServicesTest {

    @Inject
    ValidateApplicationService validateService;

    @Inject
    CreditDecisionService creditDecisionService;

    // ── Tests ValidateApplicationService ──────────────────────

    @Test
    @DisplayName("Validation: demande complète et valide")
    void testValidApplication() {
        LoanRequest req = new LoanRequest("APP-001", "Ahmed El Mansouri",
                "ahmed@poc.local", 100_000.0, "HOME_PURCHASE");

        Map<String, Object> result = validateService.validate(req, "proc-001");

        assertThat(result).containsEntry("applicationValid", true);
        assertThat(result).doesNotContainKey("rejectionReason")
                          .satisfies(r -> {
                              String reason = (String) r.get("rejectionReason");
                              assertThat(reason).isNullOrEmpty();
                          });
    }

    @Test
    @DisplayName("Validation: applicantId manquant → rejet")
    void testMissingApplicantId() {
        LoanRequest req = new LoanRequest(null, "Test", "t@t.com", 50_000.0, "HOME");

        Map<String, Object> result = validateService.validate(req, "proc-002");

        assertThat(result).containsEntry("applicationValid", false);
        assertThat(result).containsEntry("rejectionReason", "MISSING_APPLICANT_ID");
    }

    @Test
    @DisplayName("Validation: montant trop élevé → rejet")
    void testAmountTooHigh() {
        LoanRequest req = new LoanRequest("APP-003", "Big Spender",
                "big@poc.local", 1_000_000.0, "LUXURY");

        Map<String, Object> result = validateService.validate(req, "proc-003");

        assertThat(result).containsEntry("applicationValid", false);
        assertThat(result).containsEntry("rejectionReason", "AMOUNT_TOO_HIGH");
    }

    @Test
    @DisplayName("Validation: email invalide → rejet")
    void testInvalidEmail() {
        LoanRequest req = new LoanRequest("APP-004", "Bad Email",
                "not-an-email", 50_000.0, "HOME");

        Map<String, Object> result = validateService.validate(req, "proc-004");

        assertThat(result).containsEntry("applicationValid", false);
        assertThat(result).containsEntry("rejectionReason", "INVALID_EMAIL");
    }

    // ── Tests CreditDecisionService (DMN) ─────────────────────

    @ParameterizedTest(name = "Score={0}, Amount={1}, Purpose={2} → {3}")
    @CsvSource({
        "750, 150000.0, HOME_PURCHASE,  APPROVED",
        "650, 80000.0,  HOME_PURCHASE,  APPROVED",
        "580, 200000.0, PERSONAL,       MANUAL_REVIEW",
        "450, 50000.0,  PERSONAL,       REJECTED",
        "600, 120000.0, HOME_RENOVATION,APPROVED"
    })
    @DisplayName("DMN: règles de décision paramétrées")
    void testCreditDecisionDMN(int score, double amount, String purpose, String expectedDecision) {
        LoanRequest req = new LoanRequest("DMN-TEST", "DMN User",
                "dmn@poc.local", amount, purpose);

        Map<String, Object> result = creditDecisionService.evaluateEligibility(req, score);

        assertThat(result).containsKey("loanEligibility");
        assertThat(result.get("loanEligibility").toString())
                .as("Score=%d, Amount=%.0f, Purpose=%s", score, amount, purpose)
                .isEqualTo(expectedDecision);
    }

    @Test
    @DisplayName("DMN: résultat contient tous les champs attendus")
    void testDMNResultStructure() {
        LoanRequest req = new LoanRequest("DMN-STRUCT", "Struct User",
                "struct@poc.local", 100_000.0, "HOME_PURCHASE");

        Map<String, Object> result = creditDecisionService.evaluateEligibility(req, 720);

        assertThat(result)
                .containsKeys("loanEligibility", "decisionReason", "maxApprovedAmount", "creditScore");
        assertThat(result.get("creditScore")).isEqualTo(720);
    }
}
