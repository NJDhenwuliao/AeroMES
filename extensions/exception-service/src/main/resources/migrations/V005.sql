create table reservation_replacement_projection(
 id uuid primary key,event_id uuid not null unique,source_reservation_id uuid not null unique,target_reservation_id uuid not null unique,
 warehouse_code varchar(40) not null,material_code varchar(40) not null,wo_no varchar(60) not null,
 quantity numeric(18,4) not null check(quantity>0),unit varchar(10) not null,
 source_lot_ids jsonb not null,target_lot_ids jsonb not null,payload_hash varchar(64) not null,
 occurred_at timestamptz not null,projected_at timestamptz not null default now()
);
create index replacement_scope_history on reservation_replacement_projection(warehouse_code,occurred_at desc,id desc);
create index replacement_source_lots on reservation_replacement_projection using gin(source_lot_ids);
alter table supply_analysis_job add column proposal_id uuid;
