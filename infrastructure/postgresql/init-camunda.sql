-- ============================================================
-- Init DB Camunda 7 (Epic 2.4)
-- Camunda auto-creates its schema via schema-update: true
-- This file creates performance indexes and audit tables
-- ============================================================

-- Extension for UUID generation
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- Audit table for process events (complementary to Camunda history)
CREATE TABLE IF NOT EXISTS loan_audit_log (
    id              UUID DEFAULT gen_random_uuid() PRIMARY KEY,
    process_id      VARCHAR(64) NOT NULL,
    applicant_id    VARCHAR(64) NOT NULL,
    event_type      VARCHAR(64) NOT NULL,
    event_data      JSONB,
    created_at      TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_audit_applicant ON loan_audit_log(applicant_id);
CREATE INDEX IF NOT EXISTS idx_audit_process ON loan_audit_log(process_id);
CREATE INDEX IF NOT EXISTS idx_audit_created ON loan_audit_log(created_at);

-- Performance metrics table
CREATE TABLE IF NOT EXISTS process_metrics (
    id              SERIAL PRIMARY KEY,
    process_key     VARCHAR(128) NOT NULL,
    instance_id     VARCHAR(64) NOT NULL,
    start_time      TIMESTAMP WITH TIME ZONE,
    end_time        TIMESTAMP WITH TIME ZONE,
    duration_ms     BIGINT,
    decision        VARCHAR(32),
    credit_score    INTEGER,
    amount          NUMERIC(15,2)
);

CREATE INDEX IF NOT EXISTS idx_metrics_key ON process_metrics(process_key);
CREATE INDEX IF NOT EXISTS idx_metrics_start ON process_metrics(start_time);
