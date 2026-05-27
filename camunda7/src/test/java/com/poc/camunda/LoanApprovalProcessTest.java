package com.poc.camunda;

import com.poc.camunda.delegate.ValidateApplicationDelegate;
import org.camunda.bpm.engine.test.Deployment;
import org.camunda.bpm.engine.test.ProcessEngineRule;
import org.camunda.bpm.engine.test.mock.Mocks;
import org.camunda.bpm.extension.process_test_coverage.junit.rules.TestCoverageProcessEngineRuleBuilder;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.camunda.bpm.engine.runtime.ProcessInstance;

import static org.camunda.bpm.engine.test.assertions.bpmn.BpmnAwareTests.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests unitaires — Processus Camunda 7 (Epic 1.1)
 * Utilise camunda-bpm-assert pour les assertions BPMN
 */
public class LoanApprovalProcessTest {

    @Rule
    public ProcessEngineRule engineRule =
        TestCoverageProcessEngineRuleBuilder.create().build();

    @Before
    public void setUp() {
        // Enregistrer les mocks de delegates
        Mocks.register("validateApplicationDelegate", new ValidateApplicationDelegate());
    }

    @Test
    @Deployment(resources = "processes/loan-approval.bpmn")
    public void testHappyPath_ValidApplicationHighScore() {
        // Démarrer le processus
        ProcessInstance instance = runtimeService()
            .createProcessInstanceByKey("loan-approval")
            .setVariable("applicantId", "TEST-001")
            .setVariable("applicantName", "Ahmed Test")
            .setVariable("requestedAmount", 100000.0)
            .execute();

        assertThat(instance).isActive();

        // Après validation — doit être valide
        assertThat(instance).isWaitingAtExactly("Task_CreditScoring");

        // Simuler le score élevé (External Task)
        complete(externalTask("credit-scoring"),
            withVariables("creditScore", 750));

        // Devrait passer en Task_SendApproval puis terminer
        assertThat(instance).isEnded();
    }

    @Test
    @Deployment(resources = "processes/loan-approval.bpmn")
    public void testRejectionPath_InvalidApplication() {
        ProcessInstance instance = runtimeService()
            .createProcessInstanceByKey("loan-approval")
            .setVariable("applicantId", "")  // Invalid: empty
            .setVariable("applicantName", "")
            .setVariable("requestedAmount", 100000.0)
            .execute();

        // Validation échoue → rejet direct
        assertThat(instance).isEnded();
    }

    @Test
    @Deployment(resources = "processes/loan-approval.bpmn")
    public void testManualReviewPath_MediumScore() {
        ProcessInstance instance = runtimeService()
            .createProcessInstanceByKey("loan-approval")
            .setVariable("applicantId", "TEST-003")
            .setVariable("applicantName", "Sara Test")
            .setVariable("requestedAmount", 200000.0)
            .execute();

        // Score moyen → manual review task
        complete(externalTask("credit-scoring"),
            withVariables("creditScore", 580));

        assertThat(instance).isWaitingAtExactly("Task_HumanReview");

        // Officer approuve
        complete(task("Task_HumanReview"),
            withVariables("reviewDecision", "APPROVED"));

        assertThat(instance).isEnded();
    }
}
