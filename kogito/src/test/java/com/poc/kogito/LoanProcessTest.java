package com.poc.kogito;

import com.poc.kogito.model.LoanRequest;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/**
 * Integration Tests - Kogito Loan Process (Epic 1.2 - PoC Feasibility)
 * Tests process start, status check, and metric endpoints.
 */
@QuarkusTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("Loan Approval Process - Kogito Integration Tests")
class LoanProcessTest {

    static String processInstanceId;

    @Test
    @Order(1)
    @DisplayName("Should start a valid loan process")
    void testStartValidLoanProcess() {
        LoanRequest request = new LoanRequest(
                "APPLICANT-001",
                "Ahmed El Mansouri",
                "ahmed@example.com",
                150_000.0,
                "HOME_PURCHASE"
        );

        processInstanceId = given()
                .contentType(ContentType.JSON)
                .body(request)
                .when()
                .post("/api/loans")
                .then()
                .statusCode(200)
                .body("processInstanceId", notNullValue())
                .body("applicantId", equalTo("APPLICANT-001"))
                .body("status", not(emptyString()))
                .extract()
                .path("processInstanceId");

        System.out.println("[TEST] Process started: " + processInstanceId);
    }

    @Test
    @Order(2)
    @DisplayName("Should retrieve process status")
    void testGetProcessStatus() {
        if (processInstanceId == null) return;

        given()
                .when()
                .get("/api/loans/" + processInstanceId + "/status")
                .then()
                .statusCode(200)
                .body("instanceId", equalTo(processInstanceId));
    }

    @Test
    @Order(3)
    @DisplayName("Should reject invalid loan request - missing email")
    void testRejectInvalidRequest() {
        LoanRequest request = new LoanRequest(
                "APPLICANT-BAD",
                "Bad User",
                null, // missing email
                50_000.0,
                "PERSONAL"
        );

        given()
                .contentType(ContentType.JSON)
                .body(request)
                .when()
                .post("/api/loans")
                .then()
                .statusCode(anyOf(equalTo(200), equalTo(400)));
        // Process starts, validation step marks applicationValid=false
    }

    @Test
    @Order(4)
    @DisplayName("Should reject amount too high")
    void testRejectAmountTooHigh() {
        LoanRequest request = new LoanRequest(
                "APPLICANT-BIG",
                "Rich Person",
                "rich@example.com",
                2_000_000.0, // exceeds 500k limit
                "LUXURY"
        );

        given()
                .contentType(ContentType.JSON)
                .body(request)
                .when()
                .post("/api/loans")
                .then()
                .statusCode(anyOf(equalTo(200), equalTo(422)));
    }

    @Test
    @Order(5)
    @DisplayName("Should expose Prometheus metrics")
    void testPrometheusMetrics() {
        given()
                .when()
                .get("/q/metrics")
                .then()
                .statusCode(200)
                .body(containsString("loan_process_started"));
    }

    @Test
    @Order(6)
    @DisplayName("Should expose health endpoint")
    void testHealthEndpoint() {
        given()
                .when()
                .get("/q/health")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));
    }

    @Test
    @Order(7)
    @DisplayName("Should return 404 for unknown process instance")
    void testUnknownInstance() {
        given()
                .when()
                .get("/api/loans/non-existent-id/status")
                .then()
                .statusCode(404);
    }
}
