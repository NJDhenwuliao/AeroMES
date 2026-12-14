create table agent_run(
 id uuid primary key,actor_id bigint not null,actor_emp varchar(40) not null,lot_id uuid not null,warehouse_code varchar(40) not null,
 question varchar(1000) not null,intent varchar(20) not null check(intent in ('DIAGNOSE','PREPARE')),
 status varchar(30) not null check(status in ('QUEUED','RUNNING','WAITING_INPUT','WAITING_CONFIRMATION','NEEDS_AUTH','NEEDS_REPLAN','VERIFYING','COMPLETED','FAILED','CANCELLED')),
 checkpoint jsonb not null default '{}',report jsonb,version bigint not null default 0,
 generation integer not null default 0,lease_id uuid,lease_until timestamptz,
 model_calls integer not null default 0,tool_calls integer not null default 0,message varchar(500),
 created_at timestamptz not null default now(),updated_at timestamptz not null default now()
);
create unique index agent_run_active_lot on agent_run(actor_id,lot_id) where status in ('QUEUED','RUNNING');
create index agent_run_owner on agent_run(actor_id,created_at desc,id desc);
create table agent_step(
 id uuid primary key,run_id uuid not null references agent_run(id),generation integer not null,step_key varchar(60) not null,
 kind varchar(10) not null check(kind in ('TOOL','MODEL')),input_hash varchar(64) not null,
 status varchar(20) not null check(status in ('STARTED','COMPLETED','UNCERTAIN','FAILED')),result jsonb,
 started_at timestamptz not null default now(),completed_at timestamptz,unique(run_id,generation,step_key)
);
create table agent_resource(
 handle uuid primary key,run_id uuid not null references agent_run(id),generation integer not null,kind varchar(20) not null,
 object_id uuid not null,unique(run_id,generation,kind,object_id)
);
create table agent_prepared_action(
 id uuid primary key,run_id uuid not null references agent_run(id),generation integer not null,
 reservation_id uuid not null,proposal_id uuid not null,plan_hash varchar(64) not null,proposal_version bigint not null,
 command_id uuid not null unique,status varchar(20) not null check(status in ('READY','APPLYING','APPLIED','REJECTED','SUPERSEDED')),
 reason varchar(500),result jsonb,created_at timestamptz not null default now(),updated_at timestamptz not null default now(),
 unique(run_id,generation)
);
create table agent_event(
 id bigint generated always as identity primary key,run_id uuid not null references agent_run(id),
 kind varchar(30) not null,message varchar(500) not null,data jsonb not null default '{}',created_at timestamptz not null default now()
);
create index agent_event_replay on agent_event(run_id,id);
create table agent_transition(
 request_id uuid primary key,run_id uuid not null references agent_run(id),actor_id bigint not null,
 input_hash varchar(64) not null,created_at timestamptz not null default now()
);
