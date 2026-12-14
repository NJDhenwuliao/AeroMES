alter table agent_run drop constraint agent_run_intent_check;
alter table agent_run add constraint agent_run_intent_check check(intent in ('DIAGNOSE','PREPARE','COMPARE'));
alter table agent_run drop constraint agent_run_status_check;
alter table agent_run add constraint agent_run_status_check check(status in ('QUEUED','RUNNING','WAITING_INPUT','WAITING_PLAN','WAITING_CONFIRMATION','NEEDS_AUTH','NEEDS_REPLAN','VERIFYING','COMPLETED','FAILED','CANCELLED'));
create table agent_comparison(
 run_id uuid not null references agent_run(id),generation integer not null,
 comparison_id uuid not null,reservation_id uuid not null,selected_proposal_id uuid,
 created_at timestamptz not null default now(),primary key(run_id,generation)
);
