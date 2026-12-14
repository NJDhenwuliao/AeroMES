create table reallocation_comparison(
 id uuid primary key,source_reservation_id uuid not null references reservation(id),
 warehouse_code varchar(40) not null references warehouse(code),material_code varchar(40) not null references material(code),
 source_snapshot jsonb not null,candidate_hash varchar(64) not null,rule_version varchar(30) not null,
 created_by bigint not null,created_at timestamptz not null default now(),expires_at timestamptz not null
);
alter table reallocation_proposal add column comparison_id uuid references reallocation_comparison(id);
alter table reallocation_proposal add column metrics jsonb;
alter table reallocation_proposal add column allocation_hash varchar(64);
create unique index comparison_strategy on reallocation_proposal(comparison_id,strategy) where comparison_id is not null;
create index comparison_source on reallocation_comparison(source_reservation_id,created_at desc,id desc);
