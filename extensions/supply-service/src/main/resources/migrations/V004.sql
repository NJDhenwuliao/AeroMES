alter table outbox_event add column publish_state varchar(20) not null default 'PENDING' check(publish_state in ('PENDING','IN_FLIGHT','SENT','DEAD'));
alter table outbox_event add column attempt_count integer not null default 0;
alter table outbox_event add column cycle_attempts integer not null default 0;
alter table outbox_event add column next_attempt_at timestamptz not null default now();
alter table outbox_event add column lease_id uuid;
alter table outbox_event add column lease_until timestamptz;
alter table outbox_event add column last_error varchar(500);
alter table outbox_event add column version bigint not null default 0;
update outbox_event set publish_state='SENT' where published_at is not null;
create index outbox_due on outbox_event(next_attempt_at,created_at,id) where publish_state='PENDING';
create index outbox_lease on outbox_event(lease_until) where publish_state='IN_FLIGHT';
create table message_publish_attempt(id uuid primary key,event_id uuid not null references outbox_event(id),sequence integer not null,lease_id uuid not null,started_at timestamptz not null default now(),finished_at timestamptz,outcome varchar(30),error varchar(500),unique(event_id,sequence));
create table message_replay_action(request_id uuid primary key,event_id uuid not null references outbox_event(id),actor_id bigint not null,expected_version bigint not null,reason varchar(500) not null,result jsonb not null,created_at timestamptz not null default now());
-- Bootstrap existing alerts as full snapshots. Their own version is independent of the lot version.
insert into outbox_event(id,aggregate_type,aggregate_id,aggregate_version,event_type,payload)
select gen_random_uuid(),'SUPPLY_ALERT',a.id,a.version,'SUPPLY_ALERT_SNAPSHOT',
 jsonb_build_object('alertId',a.id,'lotId',a.lot_id,'kind',a.kind,'status',a.status,'reason',a.reason,'version',a.version,'materialCode',l.material_code,'warehouseCode',l.warehouse_code,'workshop',w.workshop,'supplierLot',l.supplier_lot)
from supply_alert a join material_lot l on l.id=a.lot_id join warehouse w on w.code=l.warehouse_code;
