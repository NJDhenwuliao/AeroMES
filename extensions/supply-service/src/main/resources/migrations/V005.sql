create table reallocation_proposal(
 id uuid primary key,source_reservation_id uuid not null references reservation(id),requirement_id uuid not null references requirement(id),
 warehouse_code varchar(40) not null references warehouse(code),material_code varchar(40) not null references material(code),
 quantity numeric(18,4) not null check(quantity>0),strategy varchar(30) not null,rule_version varchar(30) not null,
 source_snapshot jsonb not null,plan_hash varchar(64) not null,
 status varchar(20) not null check(status in ('READY','BLOCKED','APPLIED','CANCELLED')),
 block_code varchar(40),block_reason varchar(500),shortage_qty numeric(18,4) not null default 0,
 expires_at timestamptz not null,created_by bigint not null,created_at timestamptz not null default now(),
 applied_command_id uuid unique references business_command(id),version bigint not null default 0
);
create index reallocation_source_history on reallocation_proposal(source_reservation_id,created_at desc,id desc);
create table reallocation_proposal_line(
 id uuid primary key,proposal_id uuid not null references reallocation_proposal(id),lot_id uuid not null references material_lot(id),
 balance_id uuid not null references stock_balance(id),quantity numeric(18,4) not null check(quantity>0),
 kept_qty numeric(18,4) not null check(kept_qty>=0 and kept_qty<=quantity),
 lot_version bigint not null,balance_version bigint not null,selection_reason varchar(100) not null,
 unique(proposal_id,balance_id)
);
create table reservation_replacement(
 id uuid primary key,proposal_id uuid not null unique references reallocation_proposal(id),
 command_id uuid not null unique references business_command(id),
 source_reservation_id uuid not null unique references reservation(id),
 target_reservation_id uuid not null unique references reservation(id),
 quantity numeric(18,4) not null check(quantity>0),reason varchar(500) not null,
 actor_id bigint not null,created_at timestamptz not null default now(),
 check(source_reservation_id<>target_reservation_id)
);
create index reservation_line_balance on reservation_line(balance_id,reservation_id);
create index issue_line_reservation_line on issue_line(reservation_line_id);
create index outbox_aggregate_history on outbox_event(aggregate_type,aggregate_id,created_at desc,id desc);
