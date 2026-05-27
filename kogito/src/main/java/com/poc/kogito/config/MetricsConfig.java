package com.poc.kogito.config;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import jakarta.enterprise.context.ApplicationScoped;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MetricsConfig — Custom Micrometer Gauges (Epic 2.3)
 *
 * Métriques exposées pour Prometheus/Grafana :
 *   loan.process.active           : instances de processus actives
 *   loan.process.completed.total  : total processus terminés
 *   loan.credit.score.avg         : score moyen (glissant)
 *   kogito.engine.uptime.seconds  : uptime du moteur
 *
 * Dashboard Grafana : migration-poc.json
 */
@ApplicationScoped
public class MetricsConfig implements MeterBinder {

    private static final Logger log = LoggerFactory.getLogger(MetricsConfig.class);

    // ── Compteurs partagés (injectés dans les services) ───────
    public static final AtomicInteger  activeProcesses    = new AtomicInteger(0);
    public static final AtomicLong     completedProcesses = new AtomicLong(0);
    public static final AtomicLong     totalCreditScore   = new AtomicLong(0);
    public static final AtomicInteger  scoredApplications = new AtomicInteger(0);
    private static final long          START_TIME         = System.currentTimeMillis();

    @Override
    public void bindTo(MeterRegistry registry) {
        log.info("[Kogito] Registering custom metrics");

        // Gauge: instances de processus actives (utile pour HPA / alertes)
        Gauge.builder("loan.process.active", activeProcesses, AtomicInteger::get)
                .description("Number of currently active loan process instances")
                .tag("engine", "kogito")
                .register(registry);

        // Gauge: total processus terminés
        Gauge.builder("loan.process.completed.total", completedProcesses, AtomicLong::get)
                .description("Total loan processes completed since startup")
                .tag("engine", "kogito")
                .register(registry);

        // Gauge: score moyen glissant
        Gauge.builder("loan.credit.score.average", this, m -> {
            int n = scoredApplications.get();
            return n > 0 ? (double) totalCreditScore.get() / n : 0.0;
        })
        .description("Rolling average credit score of evaluated applications")
        .tag("engine", "kogito")
        .register(registry);

        // Gauge: uptime du moteur en secondes
        Gauge.builder("kogito.engine.uptime.seconds", this,
                m -> (System.currentTimeMillis() - START_TIME) / 1000.0)
                .description("Kogito engine uptime in seconds")
                .register(registry);

        log.info("[Kogito] Custom metrics registered successfully");
    }

    // ── Helpers statiques appelés depuis les services ─────────

    public static void processStarted() {
        activeProcesses.incrementAndGet();
    }

    public static void processCompleted() {
        activeProcesses.decrementAndGet();
        completedProcesses.incrementAndGet();
    }

    public static void recordCreditScore(int score) {
        totalCreditScore.addAndGet(score);
        scoredApplications.incrementAndGet();
    }
}
