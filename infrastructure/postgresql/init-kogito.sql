-- ============================================================
-- Init DB Kogito (Epic 2.4 + Epic 3.3)
-- Kogito JDBC persistence schema
-- ============================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- Kogito Process Instances (auto-managed by kogito-addons-quarkus-persistence-jdbc)
CREATE TABLE IF NOT EXISTS process_instances (
    id              VARCHAR(36) NOT NULL,
    payload         BYTEA NOT NULL,
    process_id      VARCHAR(4000),
    version         BIGINT,
    tags            BYTEA,
    PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_pi_process_id ON process_instances(process_id);

-- Kogito Tasks (user tasks persistence)
CREATE TABLE IF NOT EXISTS tasks (
    id                      VARCHAR(36) NOT NULL,
    correlation_key         VARCHAR(4000),
    name                    VARCHAR(4000),
    description             VARCHAR(4000),
    priority                VARCHAR(4000),
    status                  VARCHAR(4000),
    actual_owner            VARCHAR(4000),
    last_update             TIMESTAMP WITH TIME ZONE,
    process_instance_id     VARCHAR(36),
    process_id              VARCHAR(4000),
    process_version         VARCHAR(4000),
    PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS idx_tasks_pi ON tasks(process_instance_id);
CREATE INDEX IF NOT EXISTS idx_tasks_status ON tasks(status);
CREATE INDEX IF NOT EXISTS idx_tasks_owner ON tasks(actual_owner);

-- Data Index Tables (replaces Camunda history DB - Epic 1.3)
CREATE TABLE IF NOT EXISTS process_instance_events (
    id                  UUID DEFAULT uuid_generate_v4() PRIMARY KEY,
    kogito_process_id   VARCHAR(4000),
    kogito_instance_id  VARCHAR(36),
    event_type          VARCHAR(64),
    event_data          JSONB,
    created_at          TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Loan-specific audit trail (Epic 3.3 - Data Retention)
CREATE TABLE IF NOT EXISTS loan_audit_trail (
    id              UUID DEFAULT uuid_generate_v4() PRIMARY KEY,
    applicant_id    VARCHAR(64) NOT NULL,
    process_id      VARCHAR(36),
    decision        VARCHAR(32),
    credit_score    INTEGER,
    amount          NUMERIC(15,2),
    rejection_reason VARCHAR(128),
    reviewed_by     VARCHAR(128),
    decided_at      TIMESTAMP WITH TIME ZONE,
    source          VARCHAR(32) DEFAULT 'kogito',
    created_at      TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_loan_audit_applicant ON loan_audit_trail(applicant_id);
CREATE INDEX IF NOT EXISTS idx_loan_audit_decision ON loan_audit_trail(decision);
CREATE INDEX IF NOT EXISTS idx_loan_audit_date ON loan_audit_trail(decided_at);

-- PII Data will be purged after retention period (Epic 3.3)
COMMENT ON TABLE loan_audit_trail IS 'Retention: 7 years per regulatory requirement. PII fields: applicant_id, reviewed_by';
