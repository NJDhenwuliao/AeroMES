create table supply_risk_followup(
 id uuid primary key default gen_random_uuid(),
 alert_id uuid not null references supply_alert_projection(alert_id),
 opened_version bigint not null,
 opened_event_id uuid not null,
 opened_at timestamptz not null,
 warehouse_code varchar(40) not null,
 reason varchar(500) not null,
 status varchar(20) not null default 'OPEN' check(status in ('OPEN','RELEASED','SUPERSEDED')),
 closed_version bigint,
 closed_event_id uuid,
 closed_at timestamptz,
 unique(alert_id,opened_version),
 check((status='OPEN' and closed_version is null and closed_event_id is null and closed_at is null)
    or (status<>'OPEN' and closed_version is not null and closed_version>opened_version and closed_event_id is not null and closed_at is not null))
);
create unique index supply_risk_one_open on supply_risk_followup(alert_id) where status='OPEN';
create index supply_risk_scope on supply_risk_followup(warehouse_code,opened_at desc,id desc);
create index supply_risk_open_scope on supply_risk_followup(warehouse_code,opened_at desc,id desc) where status='OPEN';
insert into supply_risk_followup(alert_id,opened_version,opened_event_id,opened_at,warehouse_code,reason)
 select alert_id,source_version,last_event_id,source_occurred_at,warehouse_code,reason
 from supply_alert_projection where source_status='OPEN';
alter table agent_run add column risk_followup_id uuid references supply_risk_followup(id);
create unique index agent_run_risk_intent on agent_run(risk_followup_id,actor_id,intent) where risk_followup_id is not null;
