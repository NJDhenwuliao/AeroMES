CREATE TABLE factory_inquiry (
    id uuid PRIMARY KEY,
    conversation_id uuid NOT NULL,
    actor_id bigint NOT NULL,
    actor_scope text NOT NULL,
    input_hash varchar(64) NOT NULL,
    question varchar(1000) NOT NULL,
    context jsonb NOT NULL,
    status varchar(16) NOT NULL,
    result jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz
);
CREATE INDEX ix_factory_inquiry_history ON factory_inquiry(actor_id, conversation_id, created_at DESC);
CREATE UNIQUE INDEX ux_factory_inquiry_active ON factory_inquiry(actor_id) WHERE status IN ('QUEUED','RUNNING');
CREATE TABLE factory_evidence (
    inquiry_id uuid NOT NULL REFERENCES factory_inquiry(id) ON DELETE CASCADE,
    step integer NOT NULL,
    tool varchar(40) NOT NULL,
    arguments jsonb NOT NULL,
    evidence jsonb,
    PRIMARY KEY (inquiry_id, step),
    UNIQUE (inquiry_id, tool, arguments)
);
CREATE INDEX ix_factory_inquiry_expiry ON factory_inquiry(created_at);
