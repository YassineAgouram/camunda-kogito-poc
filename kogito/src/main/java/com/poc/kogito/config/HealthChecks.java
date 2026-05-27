package com.poc.kogito.config;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Liveness;
import org.eclipse.microprofile.health.Readiness;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Custom Health Checks — Kogito (Epic 2.3)
 * Exposés sur /q/health/live et /q/health/ready
 * Scrappés par Prometheus via /q/metrics
 */
public class HealthChecks {

    /**
     * Liveness : l'application est-elle vivante ?
     * K8s redémarre le pod si cela échoue.
     */
    @Liveness
    @ApplicationScoped
    public static class KogitoLivenessCheck implements HealthCheck {

        @Override
        public HealthCheckResponse call() {
            return HealthCheckResponse.named("kogito-loan-live")
                    .status(true)
                    .withData("version", "1.0.0")
                    .withData("engine", "kogito")
                    .build();
        }
    }

    /**
     * Readiness : l'application est-elle prête à recevoir du trafic ?
     * K8s retire le pod du LoadBalancer si cela échoue.
     */
    @Readiness
    @ApplicationScoped
    public static class KogitoReadinessCheck implements HealthCheck {

        @Inject
        DataSource dataSource;

        @Override
        public HealthCheckResponse call() {
            try (Connection conn = dataSource.getConnection()) {
                boolean dbOk = conn.isValid(2);
                if (dbOk) {
                    return HealthCheckResponse.named("kogito-loan-ready")
                            .status(true)
                            .withData("db", "UP")
                            .withData("engine", "kogito")
                            .build();
                }
                return HealthCheckResponse.named("kogito-loan-ready")
                        .down()
                        .withData("db", "DOWN")
                        .build();
            } catch (Exception e) {
                return HealthCheckResponse.named("kogito-loan-ready")
                        .down()
                        .withData("db", "ERROR: " + e.getMessage())
                        .build();
            }
        }
    }
}
