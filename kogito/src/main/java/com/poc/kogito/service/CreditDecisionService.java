package com.poc.kogito.service;

import com.poc.kogito.model.LoanRequest;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.kie.kogito.decision.DecisionModel;
import org.kie.kogito.decision.DecisionModels;
import org.kie.dmn.api.core.DMNContext;
import org.kie.dmn.api.core.DMNResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * CreditDecisionService — Évalue les règles DMN Kogito (Epic 3.1)
 *
 * MIGRATION FROM CAMUNDA 7:
 * ─────────────────────────
 * Avant : logique de scoring inline dans CreditScoringWorker (Java pur)
 * Après : table de décision DMN externalisée, versionnée, testable
 *
 * Avantages DMN :
 * - Règles lisibles par les métiers (tableau de décision visuel)
 * - Versionnable indépendamment du code
 * - Testable via scenario tests DMN
 * - Pas de recompilation pour changer une règle
 */
@ApplicationScoped
public class CreditDecisionService {

    private static final Logger log = LoggerFactory.getLogger(CreditDecisionService.class);

    private static final String DMN_NAMESPACE = "https://poc.migration/kogito/dmn";
    private static final String DMN_MODEL_NAME = "Credit Scoring Rules";
    private static final String DECISION_NAME  = "Loan Eligibility";

    @Inject
    DecisionModels decisionModels;

    @Inject
    MeterRegistry meterRegistry;

    /**
     * Évalue la décision d'éligibilité via la table DMN.
     *
     * @param request     la demande de prêt
     * @param creditScore le score calculé par le bureau de crédit
     * @return Map contenant loanEligibility, decisionReason, maxApprovedAmount
     */
    public Map<String, Object> evaluateEligibility(LoanRequest request, int creditScore) {
        log.info("[Kogito DMN] Evaluating eligibility: applicant={}, score={}, amount={}",
                request.getApplicantId(), creditScore, request.getRequestedAmount());

        try {
            DecisionModel model = decisionModels.getDecisionModel(DMN_NAMESPACE, DMN_MODEL_NAME);

            // Préparer le contexte DMN
            DMNContext context = model.newContext(Map.of(
                    "creditScore",      creditScore,
                    "requestedAmount",  request.getRequestedAmount(),
                    "loanPurpose",      request.getLoanPurpose() != null ? request.getLoanPurpose() : ""
            ));

            // Évaluer toutes les décisions du modèle DMN
            DMNResult dmnResult = model.evaluateAll(context);

            if (dmnResult.hasErrors()) {
                log.error("[Kogito DMN] Evaluation errors: {}", dmnResult.getMessages());
                meterRegistry.counter("loan.dmn.errors").increment();
                // Fallback sécurisé : MANUAL_REVIEW
                return Map.of(
                        "loanEligibility",   "MANUAL_REVIEW",
                        "decisionReason",    "DMN_EVALUATION_ERROR",
                        "maxApprovedAmount", 0.0
                );
            }

            Map<String, Object> decisionResult = (Map<String, Object>)
                    dmnResult.getDecisionResultByName(DECISION_NAME).getResult();

            String eligibility = (String) decisionResult.getOrDefault("loanEligibility", "MANUAL_REVIEW");
            String reason      = (String) decisionResult.getOrDefault("decisionReason",  "UNKNOWN");
            Object maxAmount   = decisionResult.getOrDefault("maxApprovedAmount", 0.0);

            log.info("[Kogito DMN] Decision: applicant={}, eligibility={}, reason={}",
                    request.getApplicantId(), eligibility, reason);

            // Métriques (Epic 2.3)
            meterRegistry.counter("loan.dmn.evaluated",
                    "eligibility", eligibility,
                    "reason", reason
            ).increment();

            Map<String, Object> result = new HashMap<>();
            result.put("loanEligibility",   eligibility);
            result.put("decisionReason",    reason);
            result.put("maxApprovedAmount", maxAmount);
            result.put("creditScore",       creditScore);
            return result;

        } catch (Exception e) {
            log.error("[Kogito DMN] Unexpected error for applicant={}", request.getApplicantId(), e);
            meterRegistry.counter("loan.dmn.errors").increment();
            throw new RuntimeException("DMN evaluation failed", e);
        }
    }
}
