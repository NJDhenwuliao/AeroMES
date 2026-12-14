CREATE TABLE terminal_command (
 id uuid PRIMARY KEY, owner_id bigint NOT NULL, owner_emp varchar(40) NOT NULL, reported_for varchar(40) NOT NULL,
 device_id varchar(100) NOT NULL, wo_no varchar(60) NOT NULL, op_seq integer NOT NULL CHECK(op_seq>0), workshop varchar(60) NOT NULL,
 captured_at timestamptz NOT NULL, received_at timestamptz NOT NULL DEFAULT now(), observed_revision bigint NOT NULL,
 reviewed_revision bigint, payload jsonb NOT NULL, payload_hash varchar(64) NOT NULL, snapshot jsonb NOT NULL,
 status varchar(24) NOT NULL DEFAULT 'REGISTERED' CHECK(status IN ('REGISTERED','SENDING','ACCEPTED','REJECTED','UNKNOWN','REVIEW','ABANDONED')),
 uncertain boolean NOT NULL DEFAULT false, dispatched boolean NOT NULL DEFAULT false, prior_submission boolean NOT NULL DEFAULT false,
 version bigint NOT NULL DEFAULT 0, lease_id uuid, lease_until timestamptz,
 attempt_count integer NOT NULL DEFAULT 0, receipt jsonb, message varchar(600) NOT NULL DEFAULT '已登记，生产尚未确认',
 labor_state varchar(24) NOT NULL DEFAULT 'UNKNOWN', progress_state varchar(24) NOT NULL DEFAULT 'UNKNOWN',
 updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_command_owner ON terminal_command(owner_id,received_at DESC,id DESC);
CREATE INDEX ix_command_workshop ON terminal_command(workshop,received_at DESC,id DESC);
CREATE INDEX ix_command_wo ON terminal_command(wo_no,op_seq);
CREATE INDEX ix_command_lease ON terminal_command(lease_until) WHERE status='SENDING';
CREATE TABLE command_attempt (
 id uuid PRIMARY KEY, command_id uuid NOT NULL REFERENCES terminal_command(id), sequence integer NOT NULL,
 actor_id bigint NOT NULL, action varchar(24) NOT NULL, previous_uncertain boolean NOT NULL,
 started_at timestamptz NOT NULL DEFAULT now(), completed_at timestamptz, outcome varchar(40), error_code varchar(40),
 message varchar(600), outbound boolean NOT NULL DEFAULT false, UNIQUE(command_id,sequence)
);
CREATE TABLE exception_case (
 id uuid PRIMARY KEY, command_id uuid NOT NULL UNIQUE REFERENCES terminal_command(id), kind varchar(40) NOT NULL,
 status varchar(24) NOT NULL DEFAULT 'OPEN' CHECK(status IN ('OPEN','CLAIMED','IN_PROGRESS','VERIFYING','RESOLVED')),
 assignee_id bigint, assignee_emp varchar(40), version bigint NOT NULL DEFAULT 0,
 created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(), message varchar(600)
);
CREATE INDEX ix_case_status ON exception_case(status,created_at DESC,id DESC);
CREATE TABLE case_action (
 id uuid PRIMARY KEY, case_id uuid NOT NULL REFERENCES exception_case(id), actor_id bigint NOT NULL, actor_emp varchar(40) NOT NULL,
 action varchar(40) NOT NULL, reason varchar(500) NOT NULL, before_state varchar(24), after_state varchar(24),
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_action_case ON case_action(case_id,created_at,id);
CREATE TABLE evidence_snapshot (
 id uuid PRIMARY KEY, command_id uuid NOT NULL REFERENCES terminal_command(id), attempt_id uuid REFERENCES command_attempt(id),
 kind varchar(40) NOT NULL, data jsonb NOT NULL, collected_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_evidence_command ON evidence_snapshot(command_id,collected_at DESC,id DESC);
