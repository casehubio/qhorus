CREATE TABLE corpus_candidate (
    id              UUID PRIMARY KEY,
    namespace       VARCHAR(255) NOT NULL,
    template_name   VARCHAR(255) NOT NULL,
    pattern         TEXT NOT NULL,
    candidate_type  VARCHAR(20)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    variables       TEXT,
    applicable_types VARCHAR(255),
    source_message_id BIGINT,
    created_by      VARCHAR(255) NOT NULL,
    reviewed_by     VARCHAR(255),
    rejection_reason TEXT,
    tenancy_id      VARCHAR(255) NOT NULL DEFAULT 'default',
    created_at      TIMESTAMP    NOT NULL,
    reviewed_at     TIMESTAMP
);

CREATE INDEX idx_cc_status ON corpus_candidate(status);
CREATE INDEX idx_cc_namespace ON corpus_candidate(namespace);
CREATE INDEX idx_cc_namespace_status ON corpus_candidate(namespace, status);
